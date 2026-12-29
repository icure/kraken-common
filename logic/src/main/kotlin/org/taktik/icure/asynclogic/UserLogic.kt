/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.asynclogic

import kotlinx.coroutines.flow.Flow
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.EnhancedUser
import org.taktik.icure.entities.User
import org.taktik.icure.entities.base.PropertyStub
import org.taktik.icure.pagination.PaginationElement

/**
 * Why the lookups of a user by login, email, phone or generic identifier in a group database are deprecated.
 *
 * Deprecated (ADR 12, decision 10): these lookups take the first user found in the group database, ignoring the ranking of
 * the users sharing an identifier that the login applies (holds, acquisition times), so they may return a user the
 * login wouldn't, or not always the same one. They are kept, with their behaviour, for the existing callers only, at the
 * logic and at the service level:
 * - Those reachable through the API (by email and by phone, and the generic identifier used by the token endpoints, which
 * accept any identifier of the user) are deprecated as warnings until the endpoints are.
 * - The others are deprecated as errors, so that no new caller compiles: the existing ones opt in on the statement with
 * `@Suppress("DEPRECATION_ERROR")`.
 */
const val DEPRECATED_IDENTIFIER_LOOKUP = "A lookup in the group database that takes the first user found: it ignores the ranking of users sharing an identifier (ADR 12, decision 10), so it may return a user the login would not, or a different user each time. Kept for the existing endpoints only"

interface UserLogic : EntityPersister<User>, ConflictResolutionLogic<User> {

	companion object {
		fun formatLogin(login: String) = login.trim { it <= ' ' }

		/**
		 * The login of [user] as it is saved: when missing it defaults to the email, then to the mobile phone.
		 */
		fun effectiveLogin(user: User): String? = user.login ?: user.email ?: user.mobilePhone
	}

	// region create

	suspend fun createUser(user: User): EnhancedUser

	// endregion

	// region get

	suspend fun getUser(id: String, includeMetadataFromGlobalUser: Boolean, rev: String? = null): EnhancedUser?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.WARNING)
	suspend fun getUserByEmail(email: String): EnhancedUser?

	/**
	 * Get a user matching the given identifier in the same group as the current user.
	 * The generic identifier can be an id, login, email or phone number, and the search is done in this order.
	 * This means for example that if the given [genericIdentifier] matches the [User.id] of a user and the [User.login]
	 * of a different user, the user with the matching [User.id] will be returned.
	 * @param genericIdentifier the identifier to search for.
	 * @return a user matching the given identifier in the given group, or null if no user matches the given identifier
	 */
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.WARNING)
	suspend fun getUserByGenericIdentifier(genericIdentifier: String): User?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.ERROR)
	suspend fun getUserByLogin(login: String): User?
	@Deprecated(DEPRECATED_IDENTIFIER_LOOKUP, level = DeprecationLevel.WARNING)
	suspend fun getUserByPhone(phone: String): EnhancedUser?
	fun listUserIdsByHcpartyId(hcpartyId: String): Flow<String>
	fun findByPatientId(patientId: String): Flow<String>
	fun findByNameEmailPhone(searchString: String, pagination: PaginationOffset<String>): Flow<ViewQueryResultEvent>
	fun getUsers(ids: List<String>): Flow<User>
	fun getUsersByLogin(login: String): Flow<EnhancedUser>

	/**
	 * Retrieves all the [User]s in a group in a format for pagination.
	 * If [skipPatients] is true, only the users where [User.patientId] is null or [User.healthcarePartyId] is not null
	 * will be returned (this is because there are legacy users that can be both, and they should be considered as
	 * healthcare party users for the scope of this method).
	 *
	 * @param paginationOffset a [PaginationOffset] of [String] for pagination.
	 * @param skipPatients true if the patient-only users should be skipped.
	 * @return a [Flow] of [PaginationElement] containing the [User]s.
	 */
	fun listUsers(paginationOffset: PaginationOffset<String>, skipPatients: Boolean): Flow<PaginationElement>

	// endregion

	// region modify

	suspend fun modifyUser(modifiedUser: User): EnhancedUser
	suspend fun setProperties(userId: String, properties: List<PropertyStub>): User?
	suspend fun removeProperties(userId: String, propertyTypeIdentifiers: Set<String>): User?

	/**
	 * Removes the authentication token with the provided [key] from the user with id [userId].
	 * If no token exists for the key the user is returned unchanged.
	 * @throws org.taktik.icure.exceptions.NotFoundRequestException if the user does not exist.
	 */
	suspend fun deleteAuthenticationToken(userId: String, key: String): User

	/**
	 * Removes all the authentication tokens of the user with id [userId], except those with a key in [keysToSkip].
	 * If no token is removed the user is returned unchanged.
	 * @throws org.taktik.icure.exceptions.NotFoundRequestException if the user does not exist.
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
	suspend fun createOrUpdateToken(userIdentifier: String, key: String, tokenValidity: Long = 3600, token: String? = null, useShortToken: Boolean = false): String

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
}
