/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.asynclogic.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.toSet
import org.taktik.couchdb.DocIdentifier
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.couchdb.entity.IdAndRev
import org.taktik.couchdb.exception.DocumentNotFoundException
import org.taktik.icure.asyncdao.UserDAO
import org.taktik.icure.asyncdao.getEntitiesWithExpectedRev
import org.taktik.icure.asyncdao.getEntityWithExpectedRev
import org.taktik.icure.asyncdao.results.BulkSaveResult
import org.taktik.icure.asyncdao.results.filterSuccessfulUpdates
import org.taktik.icure.asynclogic.ConflictResolutionLogic
import org.taktik.icure.asynclogic.UserLogic
import org.taktik.icure.asynclogic.impl.filter.Filters
import org.taktik.icure.config.SecurityAndValidationConfiguration
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.constants.Users
import org.taktik.icure.datastore.DatastoreInstanceProvider
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.domain.filter.chain.FilterChain
import org.taktik.icure.entities.EnhancedUser
import org.taktik.icure.entities.User
import org.taktik.icure.entities.base.PropertyStub
import org.taktik.icure.entities.security.AuthenticationToken
import org.taktik.icure.exceptions.ConflictRequestException
import org.taktik.icure.exceptions.DuplicateUserException
import org.taktik.icure.exceptions.DuplicateUserException.UniqueFieldType
import org.taktik.icure.exceptions.IdentifierChangeRefusedException
import org.taktik.icure.exceptions.NonRespectedUnicityException
import org.taktik.icure.exceptions.NotFoundRequestException
import org.taktik.icure.exceptions.SecretsChangeRefusedException
import org.taktik.icure.mergers.Merger
import org.taktik.icure.pagination.limitIncludingKey
import org.taktik.icure.pagination.toPaginatedFlow
import org.taktik.icure.security.credentials.SecretType
import org.taktik.icure.security.credentials.SecretValidator
import org.taktik.icure.security.user.ExternallyHeldIdentifiers
import org.taktik.icure.security.user.GlobalUserUpdater
import org.taktik.icure.security.user.SecretsChangeValidator
import org.taktik.icure.security.user.UserEnhancer
import org.taktik.icure.validation.aspect.Fixer
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

open class UserLogicImpl(
	datastoreInstanceProvider: DatastoreInstanceProvider,
	filters: Filters,
	protected val userDAO: UserDAO,
	protected val secretValidator: SecretValidator,
	private val userEnhancer: UserEnhancer,
	fixer: Fixer,
	securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
	private val globalUserUpdater: GlobalUserUpdater,
	userMerger: Merger<User>,
	private val secretsChangeValidator: SecretsChangeValidator,
	private val externallyHeldIdentifiers: ExternallyHeldIdentifiers,
) : GenericLogicImpl<User, UserDAO>(fixer, securityAndValidationConfigurationProvider, datastoreInstanceProvider, filters),
	ConflictResolutionLogic<User> by ConflictResolutionLogicImpl(userDAO, userMerger, datastoreInstanceProvider),
	UserLogic {
	override suspend fun getUser(
		id: String,
		includeMetadataFromGlobalUser: Boolean,
		rev: String?
	): EnhancedUser? {
		val datastoreInformation = getInstanceAndGroup()
		return userEnhancer.enhance(userDAO.getUserOnUserDb(datastoreInformation, userId = id, bypassCache = false, rev = rev), includeMetadataFromGlobalUser)
	}

	override suspend fun getUserByPhone(phone: String): EnhancedUser? {
		val datastoreInformation = getInstanceAndGroup()
		val findByPhone = userDAO.listUsersByPhone(datastoreInformation, phone).toList()

		return findByPhone.firstOrNull()?.let { userEnhancer.enhance(it, false) }
	}

	override fun findByPatientId(patientId: String): Flow<String> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userDAO.listUserIdsByPatientId(datastoreInformation, patientId))
	}

	override suspend fun getUserByEmail(email: String): EnhancedUser? {
		val datastoreInformation = getInstanceAndGroup()
		val findByEmail = userDAO.listUsersByEmail(datastoreInformation, email).toList()

		return findByEmail.firstOrNull()?.let { userEnhancer.enhance(it, false) }
	}

	override fun listUserIdsByHcpartyId(hcpartyId: String): Flow<String> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userDAO.listUserIdsByHcpId(datastoreInformation, hcpartyId))
	}

	override fun findByNameEmailPhone(
		searchString: String,
		pagination: PaginationOffset<String>,
	): Flow<ViewQueryResultEvent> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userEnhancer.enhanceViewFlow(userDAO.findUsersByNameEmailPhone(datastoreInformation, searchString, pagination), false))
	}

	override fun getUsersByLogin(login: String): Flow<EnhancedUser> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			userEnhancer.enhanceFlow(
				userDAO.listUsersByUsername(datastoreInformation, UserLogic.formatLogin(login)),
				false,
			),
		)
	}

	override suspend fun getUserByLogin(login: String): EnhancedUser? {
		val datastoreInformation = getInstanceAndGroup()
		return userDAO
			.listUsersByUsername(datastoreInformation, UserLogic.formatLogin(login))
			.firstOrNull()
			?.let { userEnhancer.enhance(it, false) }
	}

	override suspend fun createUser(user: User): EnhancedUser {
		checkValidityForCreation(user)
		return createOrModifyUser(user)
	}

	override suspend fun modifyUser(modifiedUser: User): EnhancedUser {
		checkValidityForModification(modifiedUser)
		return createOrModifyUser(modifiedUser)
	}

	private suspend fun createOrModifyUser(user: User): EnhancedUser {
		val now = secretsChangeInstant()
		val created: User =
			doCreateOrModifyUsers(
				getInstanceAndGroup(),
				listOf(user),
				true,
				now,
				securityAndValidationConfigurationProvider.getCurrentConfiguration(),
			).single().entityOrThrow()
		return userEnhancer.enhance(globalUserUpdater.tryUpdate(created, now), false)
	}

	override fun createEntities(entities: Collection<User>): Flow<EnhancedUser> = flow {
		val configuration = securityAndValidationConfigurationProvider.getCurrentConfiguration()
		entities.forEach { checkValidityForCreation(it, configuration) }
		emitAll(
			createOrModifyEntities(entities)
		)
	}

	/**
	 * Refuses the whole batch if one of its users takes a login or an email that another user of the batch would be
	 * saved with, or, if [SecurityAndValidationConfiguration.crossFieldIdentifierUniqueness] is enabled, takes as email
	 * the login of another or as login the email of another (a user's own login can be its email). Mobile phones are
	 * not compared: they are not unique (ADR 12, decision 10). The users already saved are compared by
	 * [checkOrFilterDuplicates].
	 *
	 * A user takes a value when the batch sets it or changes it, compared with the user in [usersHoldingIdentifiers].
	 * Values that two users of the batch already share are unchanged, so they don't prevent other changes to those users,
	 * as for the users already saved (see [changedValues]).
	 * A user saved as deleted takes nothing, but its values still count as those of another user of the batch.
	 *
	 * @param usersHoldingIdentifiers the version currently in the database of each user of the batch, by id. It is used
	 * to tell which logins and emails the batch changes: a value equal to the one in this map is unchanged.
	 * The map leaves out the users that the batch creates and the users that the batch undeletes. For those users every
	 * login and email counts as taken by the batch, because a created user has no previous value and an undeleted user
	 * gets back identifiers that another user may have taken while it was deleted.
	 */
	private fun ensureIdentifiersAreUniqueInBatch(
		users: Collection<User>,
		usersHoldingIdentifiers: Map<String, User>,
		configuration: SecurityAndValidationConfiguration,
	) {
		val usersTakingIdentifiers = users.filter { it.deletionDate == null }
		val takenLogins = changedValues(usersTakingIdentifiers, usersHoldingIdentifiers) { it.effectiveLogin() }
		val takenEmails = changedValues(usersTakingIdentifiers, usersHoldingIdentifiers) { it.email }
		fun isOfAnotherUser(userId: String, value: String, field: (User) -> String?) =
			users.any { other -> other.id != userId && field(other) == value }
		takenLogins.firstOrNull { (userId, login) -> isOfAnotherUser(userId, login) { it.effectiveLogin() } }?.also { (_, login) ->
			throw IllegalArgumentException("User login $login is duplicated in the batch")
		}
		takenEmails.firstOrNull { (userId, email) -> isOfAnotherUser(userId, email) { it.email } }?.also { (_, email) ->
			throw IllegalArgumentException("User email $email is duplicated in the batch")
		}
		if (configuration.crossFieldIdentifierUniqueness) {
			takenEmails.firstOrNull { (userId, email) -> isOfAnotherUser(userId, email) { it.effectiveLogin() } }?.also { (_, email) ->
				throw IllegalArgumentException("User email $email is the login of another user in the batch")
			}
			takenLogins.firstOrNull { (userId, login) -> isOfAnotherUser(userId, login) { it.email } }?.also { (_, login) ->
				throw IllegalArgumentException("User login $login is the email of another user in the batch")
			}
		}
	}

	override fun modifyEntities(entities: Collection<User>): Flow<User> {
		entities.forEach { checkValidityForModification(it) }
		return createOrModifyEntities(entities)
	}

	private fun createOrModifyEntities(entities: Collection<User>): Flow<EnhancedUser> = flow {
		val configuration = securityAndValidationConfigurationProvider.getCurrentConfiguration()
		val now = secretsChangeInstant()
		emitAll(
			userEnhancer.enhanceFlow(
				globalUserUpdater.tryingUpdates(
					doCreateOrModifyUsers(
						getInstanceAndGroup(),
						entities,
						false,
						now,
						configuration,
					).filterSuccessfulUpdates(),
					now,
				),
				includeMetadataFromGlobalUser = false,
			),
		)
	}

	override suspend fun createOrUpdateToken(
		userIdentifier: String,
		key: String,
		tokenValidity: Long,
		token: String?,
		useShortToken: Boolean,
	): String {
		val datastoreInformation = getInstanceAndGroup()
		val now = secretsChangeInstant()
		return doCreateToken(key, tokenValidity, token, useShortToken, datastoreInformation, now) {
			getUserByGenericIdentifier(userIdentifier)
				?: throw DocumentNotFoundException("User $userIdentifier not found")
		}.let {
			globalUserUpdater.tryUpdate(it.first, now)
			it.second
		}
	}

	override suspend fun disableUser(userId: String): User? = getUser(userId, false)?.let { user ->
		val datastoreInformation = getInstanceAndGroup()
		userDAO.save(datastoreInformation, user.copy(status = Users.Status.DISABLED)).also {
			globalUserUpdater.tryUpdate(it, secretsChangeInstant())
		}
	}

	override suspend fun enableUser(userId: String): User? = getUser(userId, false)?.let { user ->
		val datastoreInformation = getInstanceAndGroup()
		userDAO.save(datastoreInformation, user.copy(status = Users.Status.ACTIVE)).also {
			globalUserUpdater.tryUpdate(it, secretsChangeInstant())
		}
	}

	override fun getEntities(): Flow<EnhancedUser> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userEnhancer.enhanceFlow(userDAO.getEntities(datastoreInformation), false))
	}

	override fun getEntityIds(): Flow<String> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userDAO.getEntityIds(datastoreInformation))
	}

	override suspend fun hasEntities(): Boolean {
		val datastoreInformation = getInstanceAndGroup()
		return userDAO.hasAny(datastoreInformation)
	}

	override suspend fun exists(id: String): Boolean {
		val datastoreInformation = getInstanceAndGroup()
		return userDAO.contains(datastoreInformation, id)
	}

	override suspend fun getEntity(id: String, rev: String?): User? =
		getUser(id, includeMetadataFromGlobalUser = false, rev = rev)

	override fun listUsers(
		paginationOffset: PaginationOffset<String>,
		skipPatients: Boolean,
	) = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			userEnhancer
				.enhanceViewFlow(
					userDAO.findUsers(datastoreInformation, paginationOffset.limitIncludingKey(), skipPatients),
					false,
				).toPaginatedFlow<User>(paginationOffset.limit),
		)
	}

	override fun filterEntitiesBy(
		paginationOffset: PaginationOffset<Nothing>,
		filter: FilterChain<User>,
	): Flow<ViewQueryResultEvent> = flow {
		val datastoreInformation = getInstanceAndGroup()
		val ids = filters.resolve(filter.filter, datastoreInformation)
		val sortedIds =
			paginationOffset
				.takeUnless {
					it.startDocumentId == null
				}?.let { paginationOffset ->
					// Sub-set starting from startDocId to the end (including last element)
					ids.dropWhile { id -> id != paginationOffset.startDocumentId }
				} ?: ids

		val selectedIds = sortedIds.take(paginationOffset.limit + 1) // Fetching one more healthcare parties for the start key of the next page
		emitAll(userEnhancer.enhanceViewFlow(userDAO.findUsersByIds(datastoreInformation, selectedIds), false))
	}

	override suspend fun setProperties(
		userId: String,
		properties: List<PropertyStub>,
	): User? {
		val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
		val updatedProperties =
			properties.fold(user.properties) { props, p ->
				val prop = user.properties.find { pp -> pp.type?.identifier == p.type?.identifier }
				prop?.let {
					props -
						it +
						it.copy(
							type = if (it.type?.type != null) it.type else it.type?.copy(type = p.typedValue?.type),
							typedValue = p.typedValue,
						)
				} ?: (props + p)
			}
		return modifyUser(user.copy(properties = updatedProperties))
	}

	override suspend fun removeProperties(
		userId: String,
		propertyTypeIdentifiers: Set<String>,
	): User? {
		val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
		val updatedProperties = user.properties.filterNot { it.type?.identifier in propertyTypeIdentifiers }.toSet()
		return if (updatedProperties.size == user.properties.size) user else modifyUser(user.copy(properties = updatedProperties))
	}

	override suspend fun deleteAuthenticationToken(userId: String, key: String): User =
		deleteAuthenticationTokens(userId, setOf(key))

	override suspend fun deleteAllAuthenticationTokens(userId: String, keysToSkip: Set<String>): User {
		val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
		return deleteAuthenticationTokens(user, user.authenticationTokens.keys - keysToSkip)
	}

	private suspend fun deleteAuthenticationTokens(userId: String, keys: Set<String>): User =
		deleteAuthenticationTokens(getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found"), keys)

	private suspend fun deleteAuthenticationTokens(user: User, keys: Set<String>): User {
		val updatedTokens = user.authenticationTokens - keys
		return if (updatedTokens.size == user.authenticationTokens.size) user else modifyUser(user.copy(authenticationTokens = updatedTokens))
	}

	override fun getUsers(ids: List<String>): Flow<EnhancedUser> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(userEnhancer.enhanceFlow(userDAO.getEntities(datastoreInformation, ids), false))
	}

	override fun getGenericDAO(): UserDAO = userDAO

	override suspend fun getUserByGenericIdentifier(genericIdentifier: String): User? = getUser(genericIdentifier, false)
		?: getUserByLogin(genericIdentifier)
		?: getUserByEmail(genericIdentifier)
		?: getUserByPhone(genericIdentifier)

	/**
	 * Creates a new user, abstracting all the differences between the different implementations of the user logic.
	 * The responsibilities of this function are:
	 * - To check that no other user of the group already has the login or the email of a user, in the same field or, if
	 * [SecurityAndValidationConfiguration.crossFieldIdentifierUniqueness] is enabled, in the other one (ADR 12,
	 * decision 10). Mobile phones are not unique. Users of [users] are also compared with each other, before any request:
	 * a conflict between them refuses all of them with an [IllegalArgumentException], whatever [throwOnRefusal]. The
	 * values held outside the group database ([ExternallyHeldIdentifiers]: released and still held, reserved, or of
	 * deleted users) count as taken too, except by the user holding them.
	 * - To check that each change of login, email or mobile phone can be applied right away, without waiting for a hold
	 * to end ([ExternallyHeldIdentifiers.findDeferredChanges]). Saving a user as deleted is never refused.
	 * - To remove all the system fields that do not belong to the user (roles, permissions, application tokens).
	 * - To hash the password, if set.
	 * - To remove tokens already past their end (never usable again).
	 * - To revoke the tokens of users saved as deleted, and to refuse changes to the password or new tokens on users
	 * already deleted (their tokens were revoked on deletion, so undeleting them never sets new credentials).
	 * - To check that the secrets set respect the limits (ADR 12, decision 6), on creation as on modification.
	 * - To create the user.
	 *
	 * @param throwOnRefusal what to do with a user that is refused (login or email held by another user of the group,
	 * change of an identifier that would wait for a hold, change to the secrets of a deleted user, limits on secrets): if
	 * true an exception is thrown (a [DuplicateUserException] or [NonRespectedUnicityException] for duplicates, an
	 * [IdentifierChangeRefusedException] for a change that would wait, a [SecretsChangeRefusedException] for the limits
	 * on secrets), as for a single user; otherwise the user is left out and the others are saved, as for batches.
	 * @param now the instant of the change (see [secretsChangeInstant]), to give also to the [GlobalUserUpdater].
	 * @param configuration the configuration of the group the users are saved in.
	 */
	protected fun doCreateOrModifyUsers(
		datastoreInformation: IDatastoreInformation,
		users: Collection<User>,
		throwOnRefusal: Boolean,
		now: Instant,
		configuration: SecurityAndValidationConfiguration,
	): Flow<BulkSaveResult<User>> = flow {
		val existingUsers =
			users
				.filter { it.rev != null }
				.takeIf { it.isNotEmpty() }
				?.let { updates ->
					userDAO.getEntities(datastoreInformation, updates.map { it.id }).toList().associateBy { it.id }
				}.orEmpty()
		users.forEach { validateUser(it, existingUsers[it.id]) }
		val nonDuplicateUsers = users.toMutableList()
		checkOrFilterIdentifiers(datastoreInformation, nonDuplicateUsers, existingUsers, throwOnRefusal, now, configuration)
		nonDuplicateUsers
			.map { user ->
				fix(
					user
						.copy(
							status = user.status ?: Users.Status.ACTIVE,
							login = user.effectiveLogin(),
							email = user.savedEmail(),
							mobilePhone = user.savedMobilePhone(),
							applicationTokens = emptyMap(),
							authenticationTokens = user.authenticationTokens.withoutExpiredAt(now),
						).hashPasswordAndTokens(secretValidator::encodeAndValidateSecretsIfNotHashed),
					isCreate = user.rev == null,
				)
			}.mapNotNull { user ->
				// Prepared on the user as it will be saved, with its secrets hashed: existing hashes are kept as is, so
				// only the secrets actually changed are counted.
				val preparedSave = prepareSave(existingUsers[user.id], user)
				if (preparedSave == null && throwOnRefusal) throw IllegalArgumentException(
					"User ${user.id} is deleted: its password and tokens can't be changed, except to remove tokens"
				)
				preparedSave
			}.let { preparedSaves ->
				// A single call for all the users, so that the validator can fetch what it needs at once
				val results = if (preparedSaves.isEmpty()) emptyList() else secretsChangeValidator.isValidChanges(
					datastoreInformation,
					preparedSaves.map { it.secretsChanges },
					now,
				)
				check(results.size == preparedSaves.size) { "Expected one validation result per user" }
				preparedSaves.zip(results).mapNotNull { (preparedSave, result) ->
					val userToSave = preparedSave.userToSave
					val failure = result.failureOrNull
					if (failure != null) {
						if (throwOnRefusal) throw SecretsChangeRefusedException(failure, userToSave.id)
						null
					} else {
						userToSave
					}
				}
			}.takeIf { it.isNotEmpty() }
			?.also {
				emitAll(userDAO.saveBulk(datastoreInformation, it))
			}
	}

	/**
	 * Refuses the users of [users] taking a login or email held by another user of the group, or changing an identifier
	 * in a way that would wait for a hold (see [doCreateOrModifyUsers]): if [throwOnRefusal] an exception is thrown,
	 * otherwise they are removed from [users]. Whatever [throwOnRefusal], an [IllegalArgumentException] is thrown if a
	 * user takes a value of another user of [users] (see [ensureIdentifiersAreUniqueInBatch]).
	 *
	 * @param existingUsers the users as saved, by id: only the values changed from them are checked. Except for a user
	 * undeleted, by an undeletion or by a modification: it takes all its identifiers again, and another user may have
	 * taken them while it was deleted (the views of the group database leave out deleted users), so all are checked.
	 */
	private suspend fun checkOrFilterIdentifiers(
		datastoreInformation: IDatastoreInformation,
		users: MutableList<User>,
		existingUsers: Map<String, User>,
		throwOnRefusal: Boolean,
		now: Instant,
		configuration: SecurityAndValidationConfiguration,
	) {
		val undeletedUserIds = users.filter { it.deletionDate == null && existingUsers[it.id]?.deletionDate != null }.mapTo(mutableSetOf()) { it.id }
		val usersHoldingIdentifiers = existingUsers - undeletedUserIds
		// Before any other request: a batch where two users conflict is refused as a whole, we can't tell which should win
		ensureIdentifiersAreUniqueInBatch(users, usersHoldingIdentifiers, configuration)
		// Each field is compared with the same field of the other users and, if crossFieldIdentifierUniqueness, with the
		// other field too: login looks up an identifier both as a login and as an email. A single query per view, for
		// all the values to check.
		val changedEmails = changedValues(users, usersHoldingIdentifiers) { it.email }
		val changedLogins = changedValues(users, usersHoldingIdentifiers) { it.effectiveLogin() }
		val crossField = configuration.crossFieldIdentifierUniqueness
		val emailHolders = findHolders(changedEmails, changedLogins.takeIf { crossField }) {
			userDAO.findUsedEmails(datastoreInformation, it).toList() +
				externallyHeldIdentifiers.findHolders(datastoreInformation, ExternallyHeldIdentifiers.Field.Email, it, now)
		}
		val loginHolders = findHolders(changedLogins, changedEmails.takeIf { crossField }) {
			userDAO.findUsedUsernames(datastoreInformation, it).toList() +
				externallyHeldIdentifiers.findHolders(datastoreInformation, ExternallyHeldIdentifiers.Field.Login, it, now)
		}
		// Email first: on a duplicate email the caller may notify the address's owner (kraken-cloud does it when
		// registering patients and HCPs), on a duplicate login there is no one to notify.
		checkOrFilterDuplicates(users, throwOnRefusal, UniqueFieldType.Email, changedEmails) { email ->
			emailHolders[email].orEmpty() + (if (crossField) loginHolders[email].orEmpty() else emptyList())
		}
		// The login as it will be saved, which defaults to the email or the mobile phone
		checkOrFilterDuplicates(users, throwOnRefusal, UniqueFieldType.Login, changedLogins) { login ->
			loginHolders[login].orEmpty() + (if (crossField) emailHolders[login].orEmpty() else emptyList())
		}
		checkOrFilterDeferredChanges(datastoreInformation, users, usersHoldingIdentifiers, throwOnRefusal, now)
	}

	/**
	 * The value of [field] of each user, as pairs of user id and value, for the users where it is set and changed from
	 * [existingUsers]: an unchanged value is not checked, we trust it is still unique, and existing duplicates must not
	 * prevent other changes to their users.
	 */
	private inline fun changedValues(
		users: Collection<User>,
		existingUsers: Map<String, User>,
		field: (User) -> String?,
	): List<Pair<String, String>> = users.mapNotNull { user ->
		field(user)
			?.takeIf { it != existingUsers[user.id]?.let(field) }
			?.let { user.id to it }
	}

	/**
	 * The ids of the users holding each of the values of [checkedValues] and [otherCheckedValues], as found by
	 * [findUsers] in a single call (none if there is nothing to look for).
	 */
	private suspend inline fun findHolders(
		checkedValues: List<Pair<String, String>>,
		otherCheckedValues: List<Pair<String, String>>?,
		findUsers: (Collection<String>) -> List<UserDAO.UsedIdentifier>,
	): Map<String, List<String>> {
		val values = (checkedValues + otherCheckedValues.orEmpty()).mapTo(mutableSetOf()) { it.second }
		if (values.isEmpty()) return emptyMap()
		return findUsers(values).groupBy({ it.value }, { it.userId })
	}

	/**
	 * Refuses the users still in [users] changing their login, email or mobile phone (from [existingUsers], or setting
	 * them on creation) in a way that would have to wait for a hold of the field to end
	 * ([ExternallyHeldIdentifiers.findDeferredChanges]): if [throwOnRefusal] an [IdentifierChangeRefusedException] is
	 * thrown, otherwise they are removed from [users]. Only the fields changed are checked, so a change pending from
	 * elsewhere (a reservation) doesn't prevent other changes to the user. Users saved as deleted are not checked: a
	 * deletion is never refused.
	 */
	private suspend fun checkOrFilterDeferredChanges(
		datastoreInformation: IDatastoreInformation,
		users: MutableList<User>,
		existingUsers: Map<String, User>,
		throwOnRefusal: Boolean,
		now: Instant,
	) {
		val changes = users.filter { it.deletionDate == null }.flatMap { user ->
			val existing = existingUsers[user.id]
			listOf<Pair<ExternallyHeldIdentifiers.Field, (User) -> String?>>(
				ExternallyHeldIdentifiers.Field.Login to { it.effectiveLogin() },
				ExternallyHeldIdentifiers.Field.Email to { it.savedEmail() },
				ExternallyHeldIdentifiers.Field.MobilePhone to { it.savedMobilePhone() },
			).mapNotNull { (field, value) ->
				val updated = value(user)
				ExternallyHeldIdentifiers.IdentifierChange(user.id, field, updated).takeIf { updated != existing?.let(value) }
			}
		}
		if (changes.isEmpty()) return
		val deferred = externallyHeldIdentifiers.findDeferredChanges(datastoreInformation, changes, now)
		if (deferred.isEmpty()) return
		if (throwOnRefusal) throw IdentifierChangeRefusedException(deferred.first().field, deferred.first().userId)
		val deferredUserIds = deferred.mapTo(mutableSetOf()) { it.userId }
		users.removeAll { it.id in deferredUserIds }
	}

	/**
	 * Refuses the users of [checkedValues] (pairs of user id and value) still in [users] whose value is held by another
	 * user, according to [holders]: if [throwOnDuplicate] an exception is thrown, otherwise they are removed from
	 * [users]. A user is never a duplicate of itself (for example a login equal to its own email).
	 */
	private inline fun checkOrFilterDuplicates(
		users: MutableList<User>,
		throwOnDuplicate: Boolean,
		fieldType: UniqueFieldType,
		checkedValues: List<Pair<String, String>>,
		holders: (String) -> List<String>,
	) {
		val remainingUserIds = users.mapTo(mutableSetOf()) { it.id }
		val duplicates = checkedValues.filter { (userId, value) ->
			userId in remainingUserIds && holders(value).any { it != userId }
		}
		if (duplicates.isEmpty()) return
		if (throwOnDuplicate) {
			if (users.size == 1) {
				// Can give more precise exception if only one user is being created/modified
				throw DuplicateUserException(fieldType, duplicates.single().second)
			}
			throw NonRespectedUnicityException("Users with $fieldType ${duplicates.map { it.second }.toSet()} already exist")
		}
		val duplicateUserIds = duplicates.mapTo(mutableSetOf()) { it.first }
		users.removeAll { it.id in duplicateUserIds }
	}

	private fun User.effectiveLogin(): String? = UserLogic.effectiveLogin(this)

	/**
	 * The email and mobile phone as saved (see [doCreateOrModifyUsers]): blank values are removed.
	 */
	private fun User.savedEmail(): String? = email?.takeIf { it.isNotBlank() }

	private fun User.savedMobilePhone(): String? = mobilePhone?.takeIf { it.isNotBlank() }

	private val EMAIL_REGEX = Regex(".+@.+")
	private val PHONE_REGEX = Regex("\\+?[0-9]{6,20}")

	fun validateUser(
		user: User,
		existingUser: User?,
	) {
		require(
			!user.login.isNullOrBlank() ||
				!user.email.isNullOrBlank() ||
				!user.mobilePhone.isNullOrBlank(),
		) {
			"Invalid user ${user.id} - one of `login`, `email` or `mobilePhone` must be not blank"
		}
		require(
			user.mobilePhone?.let {
				it == existingUser?.mobilePhone || PHONE_REGEX.matchEntire(it) != null
			} ?: true,
		) {
			"Invalid mobilePhone \"${user.mobilePhone}\" for user ${user.id}"
		}
		require(
			user.email?.let {
				it == existingUser?.email || EMAIL_REGEX.matchEntire(it) != null
			} ?: true,
		) {
			"Invalid email \"${user.email}\" for user ${user.id}"
		}
	}

	/**
	 * Creates a new authentication token for a [User].
	 * This method will format the token, ensure that its validity it is within the bounds and will update the user.
	 *
	 * @param key a key for the token.
	 * @param tokenValidity the validity duration of the token, in seconds.
	 * @param token the token to create. If it is null, a random one will be generated using a different strategy
	 * according to the value of the [useShortToken] parameter.
	 * @param useShortToken whether to use a short token (6 digits) or a long token. A short token duration cannot
	 * exceed 600 seconds.
	 * @param datastoreInformation an [IDatastoreInformation] that specifies where to save the user.
	 * @param now the instant of the change (see [secretsChangeInstant]), to give also to the [GlobalUserUpdater]: the
	 * new token is created at this instant.
	 * @param getUser a suspend function that will return the [User] to update.
	 * @return the generated token.
	 */
	protected suspend fun doCreateToken(
		key: String,
		tokenValidity: Long,
		token: String?,
		useShortToken: Boolean,
		datastoreInformation: IDatastoreInformation,
		now: Instant,
		getUser: suspend () -> User,
	): Pair<User, String> {
		val user = getUser()
		require(user.deletionDate == null) { "User ${user.id} is deleted: it can't get new tokens" }

		val authenticationToken =
			token ?: (
				if (useShortToken) {
					generateShortToken()
				} else {
					UUID.randomUUID().toString()
				}
			)

		val tokenValidityWithinBounds =
			if (useShortToken || authenticationToken.length < SecretValidator.MIN_LONG_LIVED_TOKEN_LENGTH)
				tokenValidity.coerceAtLeast(1).coerceAtMost(600)
			else
				tokenValidity

		val updatedUser = user.copy(
			authenticationTokens =
			user.authenticationTokens.withoutExpiredAt(now) +
				(
					key to
						AuthenticationToken(
							secretValidator.encodeAndValidateSecret(
								secret = authenticationToken,
								secretType = if (tokenValidityWithinBounds in 1..AuthenticationToken.MAX_SHORT_LIVING_TOKEN_VALIDITY) {
									SecretType.SHORT_TOKEN
								} else {
									SecretType.LONG_TOKEN
								},
							),
							creationTime = now,
							validity = tokenValidityWithinBounds,
						)
					),
		)
		secretsChangeValidator.isValidChanges(datastoreInformation, user, updatedUser, now).failureOrNull?.let {
			throw SecretsChangeRefusedException(it, user.id)
		}
		return Pair(
			userDAO.save(datastoreInformation, updatedUser),
			authenticationToken,
		)
	}

	/**
	 * The instant at which a change to users takes effect: the same instant is used to validate changes to secrets and
	 * given to the [GlobalUserUpdater], so that it applies what was accepted without delay. Truncated to the
	 * millisecond, the precision at which activations of secrets are recorded, so that a token created at this instant
	 * is accepted with its creation time unchanged.
	 */
	protected fun secretsChangeInstant(): Instant = Instant.now().truncatedTo(ChronoUnit.MILLIS)

	/**
	 * Without the tokens already past their end, which can never be used again: removed whenever a user is saved, so
	 * they don't pile up. Pending tokens (activation in the future) are kept: they are not expired.
	 */
	private fun Map<String, AuthenticationToken>.withoutExpiredAt(now: Instant): Map<String, AuthenticationToken> =
		filterValues { !it.isExpiredAt(now) }

	/**
	 * A user ready to be saved, and the changes to its secrets to validate before saving it.
	 */
	private data class PreparedUserSave(
		val userToSave: User,
		val secretsChanges: SecretsChangeValidator.SecretsChanges,
	)

	/**
	 * Prepares saving [requestedUser] over [existingUser] (null on creation), applying the rules on the secrets of
	 * deleted users (ADR 12, decision 6):
	 * - A deleted user holds no token: saved as deleted, or saved while deleted (whether it stays deleted or is
	 * undeleted), its tokens are revoked. Tokens are revoked on deletion, but a deleted user can still hold some if it
	 * was deleted before this rule, or if they were written directly in the database while it was deleted: undeleting
	 * never brings them back.
	 * - The password and tokens of a deleted user can't be set: only removing tokens is allowed.
	 * - Undeleting brings back the password the user already had, which counts as setting the password: kraken-cloud
	 * treats the undeletion of a user with a password as a new password, which takes a slot in the window. Counting it
	 * here refuses the undeletion when the window is full, instead of an undeletion that succeeds with a password usable
	 * only later.
	 *
	 * Shared by modifications (which may also delete or undelete the user) and undeletions.
	 *
	 * @return the user to save and the changes to validate, or null if refused because it sets secrets of a deleted user.
	 */
	private fun prepareSave(existingUser: User?, requestedUser: User): PreparedUserSave? {
		if (existingUser?.deletionDate != null) {
			if (setsSecrets(existingUser, requestedUser)) return null
			val userToSave = requestedUser.copy(authenticationTokens = emptyMap())
			return PreparedUserSave(
				userToSave = userToSave,
				secretsChanges = SecretsChangeValidator.SecretsChanges.between(
					if (userToSave.deletionDate == null) existingUser.copy(passwordHash = null) else existingUser,
					userToSave,
				),
			)
		}
		val userToSave = if (requestedUser.deletionDate != null) requestedUser.copy(authenticationTokens = emptyMap()) else requestedUser
		return PreparedUserSave(userToSave, SecretsChangeValidator.SecretsChanges.between(existingUser, userToSave))
	}

	/**
	 * Prepares the undeletion of the deleted [user], see [prepareSave].
	 */
	private fun prepareUndeletion(user: User): PreparedUserSave =
		checkNotNull(prepareSave(user, user.copy(deletionDate = null))) { "Undeleting doesn't set secrets" }

	/**
	 * Whether [updatedUser] changes the password of [existingUser] (setting, changing or removing it) or adds or
	 * changes a token. Only removing tokens doesn't set secrets.
	 */
	private fun setsSecrets(existingUser: User, updatedUser: User): Boolean =
		SecretsChangeValidator.identifyPasswordChange(existingUser.passwordHash, updatedUser.passwordHash).isChange ||
			SecretsChangeValidator.identifyTokenChanges(existingUser.authenticationTokens, updatedUser.authenticationTokens).createsTokens.isNotEmpty()

	override fun deleteEntities(identifiers: Collection<IdAndRev>): Flow<User> =
		globalUserUpdater.tryingUpdates(super.deleteEntities(identifiers), secretsChangeInstant())

	override suspend fun undeleteEntity(
		id: String,
		rev: String?,
	): User {
		val datastoreInformation = getInstanceAndGroup()
		val now = secretsChangeInstant()
		return globalUserUpdater.tryUpdate(
			doUndeleteUser(
				datastoreInformation,
				userDAO.getEntityWithExpectedRev(datastoreInformation, id, rev),
				now,
				securityAndValidationConfigurationProvider.getCurrentConfiguration(),
			),
			now,
		)
	}

	override fun undeleteEntities(identifiers: Collection<IdAndRev>): Flow<User> = flow {
		val now = secretsChangeInstant()
		emitAll(
			globalUserUpdater.tryingUpdates(
				flow {
					val datastoreInformation = getInstanceAndGroup()
					emitAll(
						doUndeleteUsers(
							datastoreInformation,
							userDAO.getEntitiesWithExpectedRev(datastoreInformation, identifiers),
							now,
							securityAndValidationConfigurationProvider.getCurrentConfiguration(),
						)
					)
				},
				now,
			)
		)
	}

	/**
	 * Undeletes [user], revoking any token it still holds, or throws if another user of the group took one of its
	 * identifiers while it was deleted (a [DuplicateUserException], see [checkOrFilterIdentifiers]), if getting them back
	 * would wait for a hold (an [IdentifierChangeRefusedException]), or if this would exceed the limits on secrets (a
	 * [SecretsChangeRefusedException], see [prepareSave]).
	 *
	 * @param configuration the configuration of the group of the user.
	 */
	protected suspend fun doUndeleteUser(
		datastoreInformation: IDatastoreInformation,
		user: User,
		now: Instant,
		configuration: SecurityAndValidationConfiguration,
	): User {
		if (user.deletionDate == null) return userDAO.unRemove(datastoreInformation, user)
		// Checked as it will be saved, not deleted: saving a user as deleted is never refused
		checkOrFilterIdentifiers(datastoreInformation, mutableListOf(user.copy(deletionDate = null)), mapOf(user.id to user), throwOnRefusal = true, now, configuration)
		val preparedUndeletion = prepareUndeletion(user)
		secretsChangeValidator.isValidChanges(datastoreInformation, preparedUndeletion.secretsChanges, now).failureOrNull?.let {
			throw SecretsChangeRefusedException(it, user.id)
		}
		return userDAO.unRemove(datastoreInformation, preparedUndeletion.userToSave)
	}

	/**
	 * Undeletes [users], revoking any token they still hold, and leaving out those that would get back an identifier
	 * another user of the group took while they were deleted, or that would wait for a hold, or that would exceed the
	 * limits on secrets (see [doUndeleteUser]). Two of the users undeleted getting the same identifier refuse the whole
	 * batch, as for creations: otherwise deleting a user, creating another with its identifier, deleting it too and
	 * undeleting both at once would bring back two holders.
	 *
	 * @param configuration the configuration of the group of the users.
	 */
	protected fun doUndeleteUsers(
		datastoreInformation: IDatastoreInformation,
		users: Collection<User>,
		now: Instant,
		configuration: SecurityAndValidationConfiguration,
	): Flow<User> = flow {
		val (deletedUsers, notDeletedUsers) = users.partition { it.deletionDate != null }
		// Checked as they will be saved, not deleted: saving a user as deleted is never refused
		val undeletableUserIds = deletedUsers.mapTo(mutableListOf()) { it.copy(deletionDate = null) }.also {
			checkOrFilterIdentifiers(datastoreInformation, it, deletedUsers.associateBy { user -> user.id }, throwOnRefusal = false, now, configuration)
		}.mapTo(mutableSetOf()) { it.id }
		val preparedUndeletions = deletedUsers.filter { it.id in undeletableUserIds }.map { prepareUndeletion(it) }
		// A single call for all the users, so that the validator can fetch what it needs at once
		val results = if (preparedUndeletions.isEmpty()) emptyList() else secretsChangeValidator.isValidChanges(
			datastoreInformation,
			preparedUndeletions.map { it.secretsChanges },
			now,
		)
		check(results.size == preparedUndeletions.size) { "Expected one validation result per user" }
		val validUsers = notDeletedUsers + preparedUndeletions.zip(results).mapNotNull { (preparedUndeletion, result) ->
			preparedUndeletion.userToSave.takeIf { result.failureOrNull == null }
		}
		if (validUsers.isNotEmpty()) {
			emitAll(userDAO.unRemove(datastoreInformation, validUsers).filterSuccessfulUpdates())
		}
	}

	override suspend fun deleteEntity(
		id: String,
		rev: String?,
	): User = globalUserUpdater.tryUpdate(super.deleteEntity(id, rev), secretsChangeInstant())

	override suspend fun purgeEntity(
		id: String,
		rev: String,
	): DocIdentifier = doPurgeUser(getInstanceAndGroup(), id, rev, globalUserUpdater::purge)

	override fun purgeEntities(identifiers: Collection<IdAndRev>): Flow<DocIdentifier> = flow {
		emitAll(doPurgeUsers(getInstanceAndGroup(), identifiers, globalUserUpdater::purge))
	}

	/**
	 * Purges a user in three steps: soft-deletes it, purges its global user, and only then purges the user. A user
	 * created again with the same id could otherwise inherit from a global user that was not purged (ADR 12, decision 6).
	 *
	 * If a step after the soft deletion fails the user stays soft-deleted, and the purge can be retried with its new
	 * revision.
	 *
	 * @param purgeGlobalUsers see [GlobalUserUpdater.purge].
	 * @throws ConflictRequestException if [rev] is not the current revision (nothing changed), or if the global user could
	 * not be purged (the user is soft-deleted). Errors reaching a database are thrown as they are.
	 */
	protected suspend fun doPurgeUser(
		datastoreInformation: IDatastoreInformation,
		id: String,
		rev: String,
		purgeGlobalUsers: suspend (List<IdAndRev>) -> Set<String>,
	): DocIdentifier {
		val user = userDAO.getEntityWithExpectedRev(datastoreInformation, id, rev)
		val deletedUser = if (user.deletionDate != null) user else userDAO.remove(datastoreInformation, user)
		if (id !in purgeGlobalUsers(listOf(IdAndRev(deletedUser.id, deletedUser.rev)))) {
			throw ConflictRequestException("User $id was deleted but could not be purged: retry with its latest revision")
		}
		return userDAO.purge(datastoreInformation, deletedUser)
	}

	/**
	 * Purges users as [doPurgeUser], leaving out those that could not be purged, which may be left soft-deleted.
	 */
	protected fun doPurgeUsers(
		datastoreInformation: IDatastoreInformation,
		identifiers: Collection<IdAndRev>,
		purgeGlobalUsers: suspend (List<IdAndRev>) -> Set<String>,
	): Flow<DocIdentifier> = flow {
		identifiers.chunked(200).forEach { chunk ->
			val (deletedUsers, notDeletedUsers) = userDAO.getEntitiesWithExpectedRev(datastoreInformation, chunk)
				.partition { it.deletionDate != null }
			val usersToPurge = if (notDeletedUsers.isEmpty()) deletedUsers else {
				deletedUsers + userDAO.remove(datastoreInformation, notDeletedUsers).filterSuccessfulUpdates().toList()
			}
			if (usersToPurge.isNotEmpty()) {
				val purgeableIds = purgeGlobalUsers(usersToPurge.map { IdAndRev(it.id, it.rev) })
				val purgeableUsers = usersToPurge.filter { it.id in purgeableIds }
				if (purgeableUsers.isNotEmpty()) {
					emitAll(userDAO.purge(datastoreInformation, purgeableUsers).filterSuccessfulUpdates())
				}
			}
		}
	}

	override suspend fun changeUserEmail(
		userId: String,
		newEmail: String,
		previousEmail: String?
	): User {
		tailrec suspend fun withRetry(attemptsLeft: Int): User {
			val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
			if (user.email != previousEmail) {
				throw ConflictRequestException("User email does not match expected")
			}
			try {
				return modifyUser(user.copy(email = newEmail))
			} catch (e: ConflictRequestException) {
				if (attemptsLeft <= 0) {
					throw e
				}
			}
			return withRetry(attemptsLeft - 1)
		}
		return withRetry(3)
	}

	override suspend fun changeUserMobilePhone(
		userId: String,
		newMobilePhone: String?,
		previousMobilePhone: String?
	): User {
		tailrec suspend fun withRetry(attemptsLeft: Int): User {
			val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
			if (user.mobilePhone != previousMobilePhone) {
				throw ConflictRequestException("User mobile phone does not match expected")
			}
			try {
				return modifyUser(user.copy(mobilePhone = newMobilePhone))
			} catch (e: ConflictRequestException) {
				if (attemptsLeft <= 0) throw e
			}
			return withRetry(attemptsLeft - 1)
		}
		return withRetry(3)
	}

	override suspend fun changeUserPassword(
		userId: String,
		newPassword: String
	): User {
		tailrec suspend fun withRetry(attemptsLeft: Int): User {
			val user = getUser(userId, false) ?: throw NotFoundRequestException("User with id $userId not found")
			try {
				return modifyUser(user.copy(passwordHash = newPassword))
			} catch (e: ConflictRequestException) {
				if (attemptsLeft <= 0) throw e
			}
			return withRetry(attemptsLeft - 1)
		}
		return withRetry(3)
	}

	companion object {
		private val shortTokenRandom = SecureRandom()

		/**
		 * Generates a short token of exactly 6 digits (000000 to 999999), uniformly distributed.
		 */
		internal fun generateShortToken(): String = formatShortToken(shortTokenRandom.nextInt(1_000_000))

		/**
		 * Formats [value] (in 0 until 1000000) as a short token of exactly 6 digits.
		 */
		internal fun formatShortToken(value: Int): String = value.toString().padStart(6, '0')
	}
}
