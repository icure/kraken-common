/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.asyncservice

import org.taktik.icure.asynclogic.DEPRECATED_IDENTIFIER_LOOKUP
import kotlinx.coroutines.flow.Flow
import org.springframework.security.access.AccessDeniedException
import org.taktik.couchdb.DocIdentifier
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.couchdb.entity.IdAndRev
import org.taktik.icure.asyncservice.base.EntityWithConflictResolutionService
import org.taktik.icure.asyncservice.base.EntityWithFilterService
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.User
import org.taktik.icure.entities.base.PropertyStub
import org.taktik.icure.exceptions.ConflictRequestException
import org.taktik.icure.exceptions.NotFoundRequestException
import org.taktik.icure.pagination.PaginationElement

interface UserService : EntityWithConflictResolutionService<User>, EntityWithFilterService<User> {

	// region create

	suspend fun createUser(user: User): User
	fun createUsers(users: List<User>): Flow<User>

	// endregion

	// region get

	suspend fun getUser(id: String, includeMetadataFromGlobalUser: Boolean): User?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.WARNING)
	suspend fun getUserByEmail(email: String): User?

	/**
	 * Get a user matching the given identifier in the same group as the current user.
	 * The generic identifier can be an id, login, email or phone number, and the search is done in this order.
	 * This means for example that if the given [genericIdentifier] matches the [User.id] of a user and the [User.login]
	 * of a different user, the user with the matching [User.id] will be returned.
	 * @param genericIdentifier the identifier to search for.
	 * @return a user matching the given identifier in the given group, or null if no user matches the given identifier
	 */
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.ERROR)
	suspend fun getUserByGenericIdentifier(genericIdentifier: String): User?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.ERROR)
	suspend fun getUserByLogin(login: String): User?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.WARNING)
	suspend fun getUserByPhone(phone: String): User?
	fun listUserIdsByHcpartyId(hcpartyId: String): Flow<String>
	fun findByPatientId(patientId: String): Flow<String>
	fun findByNameEmailPhone(searchString: String, pagination: PaginationOffset<String>): Flow<ViewQueryResultEvent>

	/**
	 * Retrieves multiple users by their [ids]. All the ids that do not correspond to existing users will be ignored.
	 * Also, this method will filter out all the [User]s that the current user is not allowed to access.
	 *
	 * @param ids the ids of the users to retrieve
	 * @return a [Flow] of [User].
	 * @throws AccessDeniedException if the current user does not meet the precondition to retrieve users.
	 */
	fun getUsers(ids: List<String>): Flow<User>
	fun getUsersByLogin(login: String): Flow<User>

	/**
	 * Retrieves all the [User]s in a group in a format for pagination.
	 * If [skipPatients] is true, only the users where [User.patientId] is null or [User.healthcarePartyId] is not null
	 * will be returned (this is because there are legacy users that can be both, and they should be considered as
	 * healthcare party users for the scope of this method).
	 * This method will filter out all the entities that the current user is not allowed to access, but it will guarantee
	 * that the limit specified in the [paginationOffset] is reached as long as there are available entities.
	 *
	 * @param paginationOffset a [PaginationOffset] of [String] for pagination.
	 * @param skipPatients true if the patient-only users should be skipped.
	 * @return a [Flow] of [PaginationElement] containing the [User]s.
	 * @throws AccessDeniedException if the current user does not meet the precondition to search any user.
	 */
	fun listUsers(paginationOffset: PaginationOffset<String>, skipPatients: Boolean): Flow<PaginationElement>

	// endregion

	// region modify

	suspend fun modifyUser(modifiedUser: User): User
	fun modifyUsers(users: List<User>): Flow<User>

	suspend fun setProperties(userId: String, properties: List<PropertyStub>): User?
	suspend fun removeProperties(userId: String, propertyTypeIdentifiers: Set<String>): User?

	/**
	 * Revokes the authentication token with the provided [key] of the user [userId], if any.
	 * Differently from other modifications of user secrets this operation does not require an elevated security
	 * context, since revoking a token can only reduce the access of the user.
	 * @return the updated user.
	 */
	suspend fun deleteAuthenticationToken(userId: String, key: String): User

	/**
	 * Revokes all the authentication tokens of the user [userId], except those with a key in [keysToSkip].
	 * Differently from other modifications of user secrets this operation does not require an elevated security
	 * context, since revoking a token can only reduce the access of the user.
	 * @return the updated user.
	 */
	suspend fun deleteAllAuthenticationTokens(userId: String, keysToSkip: Set<String>): User
	suspend fun disableUser(userId: String): User? // TODO use?
	suspend fun enableUser(userId: String): User? // TODO use?

	/**
	 * Create a token for a user matching the generic identifier [userIdentifier] in the current user group.
	 * If there is already a token for [key] in the user it will be replaced by a new token.
	 * @param userIdentifier the identifier of the user to create a token for. This can be an id, login, email or a phone number.
	 * @param key the key to associate with the token
	 * @param tokenValidity the validity of the token in seconds
	 * @param token the token to use. If null a token will be automatically generated
	 * @param useShortToken if true and [token] is null the generated token will be a short numeric token, else it will be a full uuid.
	 * @return the created token
	 */
	@Deprecated("Accepts any identifier of the user and takes the first user found with it in the group (see DEPRECATED_IDENTIFIER_LOOKUP). Use createOrUpdateTokenForUserId, which only accepts the id of the user")
	suspend fun createOrUpdateToken(userIdentifier: String, key: String, tokenValidity: Long = 3600, token: String? = null, useShortToken: Boolean = false): String

	/**
	 * Create a token for the user with id [userId] in the current user group.
	 * If there is already a token for [key] in the user it will be replaced by a new token.
	 * @param userId the id of the user to create a token for.
	 * @param key the key to associate with the token
	 * @param tokenValidity the validity of the token in seconds
	 * @param token the token to use. If null a token will be automatically generated
	 * @param useShortToken if true and [token] is null the generated token will be a short numeric token, else it will be a full uuid.
	 * @return the created token
	 */
	suspend fun createOrUpdateTokenForUserId(userId: String, key: String, tokenValidity: Long = 3600, token: String? = null, useShortToken: Boolean = false): String

	/**
	 * Change user email of the user if it matches the provided [previousEmail], conflict otherwise.
	 * This is useful if the user revision is unknown or might change after the SDK calls the corresponding method,
	 * for example, if a new authentication token was created by a secret provider following a "requireElevatedSecurity".
	 */
	suspend fun changeUserEmail(userId: String, newEmail: String, previousEmail: String?): User

	/**
	 * Change or remove user mobile phone of the user if it matches the provided [previousMobilePhone], conflict otherwise.
	 * This is useful if the user revision is unknown or might change after the SDK calls the corresponding method,
	 * for example, if a new authentication token was created by a secret provider following a "requireElevatedSecurity".
	 */
	suspend fun changeUserMobilePhone(userId: String, newMobilePhone: String?, previousMobilePhone: String?): User

	/**
	 * Changes the password of the user.
	 * The previous password is not required, to allow this method to be used even as a "forgot password" flow.
	 */
	suspend fun changeUserPassword(userId: String, newPassword: String): User

	// endregion

	// region delete

	/**
	 * Marks an entity as deleted.
	 * The data of the entity is preserved, but the entity won't appear in most queries.
	 *
	 * @param id the id of the entity to delete.
	 * @param rev the latest rev of the entity to delete.
	 * @return the deleted [User].
	 * @throws AccessDeniedException if the current user doesn't have the permission to delete the entity.
	 * @throws NotFoundRequestException if the entity with the specified [id] does not exist.
	 * @throws ConflictRequestException if the entity rev doesn't match.
	 */
	suspend fun deleteUser(id: String, rev: String?): User
	fun deleteUsers(userIds: List<IdAndRev>): Flow<DocIdentifier>

	/**
	 * Deletes an entity.
	 * An entity deleted this way can't be restored.
	 * To delete an entity this way, the user needs purge permission in addition to write access to the entity.
	 *
	 * The user is soft-deleted before being purged. If the purge then fails, the user stays soft-deleted, with a new
	 * revision: get the user again and retry with that revision. The error is usually a [ConflictRequestException] (409),
	 * the same as for a [rev] that doesn't match, in which case nothing changed: in both cases the user must be read
	 * again. If a database can't be reached the error is the one of the database instead, not a 409, and the user may
	 * be soft-deleted too.
	 *
	 * What a user created again with the id of a purged one gets from it is undefined, and may change between versions.
	 *
	 * @param id the id of the entity
	 * @param rev the latest known revision of the entity.
	 * @throws AccessDeniedException if the current user doesn't have the permission to purge the entity.
	 * @throws NotFoundRequestException if the entity with the specified [id] does not exist.
	 * @throws ConflictRequestException if the entity rev doesn't match, or if the user was soft-deleted but could not be
	 * purged.
	 */
	suspend fun purgeUser(id: String, rev: String): DocIdentifier

	/**
	 * Purges users as [purgeUser]. Those that could not be purged are left out of the result instead of failing, and may
	 * be left soft-deleted, with a new revision. If a database can't be reached the whole call fails, when some of the
	 * users may have been purged already.
	 */
	fun purgeUsers(userIds: List<IdAndRev>): Flow<DocIdentifier>

	/**
	 * Restores an entity marked as deleted.
	 * The current user needs the permissions both to delete and to create the user.
	 * @param id the id of the entity marked to restore
	 * @param rev the revision of the entity after it was marked as deleted
	 * @return the restored entity
	 */
	suspend fun undeleteUser(id: String, rev: String): User
	fun undeleteUsers(userIds: List<IdAndRev>): Flow<User>
	// endregion
}
