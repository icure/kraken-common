/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.asyncdao

import kotlinx.coroutines.flow.Flow
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.User

interface UserDAO : ConflictDAO<User> {
	fun listUserIdsByNameEmailPhone(datastoreInformation: IDatastoreInformation, searchString: String): Flow<String>
	fun listUsersByUsername(datastoreInformation: IDatastoreInformation, username: String): Flow<User>

	/**
	 * @return for each item of [usernames] that is the [User.login] of a user not deleted, the value and the id of that
	 * user (once per user holding it).
	 */
	fun findUsedUsernames(datastoreInformation: IDatastoreInformation, usernames: Collection<String>): Flow<UsedIdentifier>
	fun listUsersByEmail(datastoreInformation: IDatastoreInformation, searchString: String): Flow<User>

	/**
	 * @return for each item of [emails] that is the [User.email] of a user not deleted, the value and the id of that
	 * user (once per user holding it).
	 */
	fun findUsedEmails(datastoreInformation: IDatastoreInformation, emails: Collection<String>): Flow<UsedIdentifier>
	fun listUsersByPhone(datastoreInformation: IDatastoreInformation, phone: String): Flow<User>


	/**
	 * Retrieves all the [User]s in a group in a format for pagination.
	 * If [skipPatients] is true, only the users where [User.patientId] is null or [User.healthcarePartyId] is not null
	 * will be returned (this is because there are legacy users that can be both, and they should be considered as
	 * healthcare party users for the scope of this method).
	 *
	 * @param datastoreInformation an instance of [IDatastoreInformation] to identify group and CouchDB instance.
	 * @param pagination a [PaginationOffset] of [String] for pagination.
	 * @param skipPatients true if the patient-only users should be skipped.
	 * @return a [Flow] of [ViewQueryResultEvent] containing the [User]s.
	 */
	fun findUsers(datastoreInformation: IDatastoreInformation, pagination: PaginationOffset<String>, skipPatients: Boolean = false): Flow<ViewQueryResultEvent>

	/**
	 * Retrieves all the [User]s where [User.healthcarePartyId] is equal to [hcPartyId].
	 *
	 * @param datastoreInformation an instance of [IDatastoreInformation] to identify group and CouchDB instance.
	 * @param hcPartyId the healthcare party id to use as key.
	 * @return a [Flow] of [User]s.
	 */
	fun listUsersByHcpId(datastoreInformation: IDatastoreInformation, hcPartyId: String): Flow<User>

	/**
	 * Retrieves the ids of all the [User]s where [User.patientId] is equal to [patientId].
	 *
	 * @param datastoreInformation an instance of [IDatastoreInformation] to identify group and CouchDB instance.
	 * @param patientId the patient id to use as key.
	 * @return a [Flow] of [User.id]s.
	 */
	fun listUsersByPatientId(datastoreInformation: IDatastoreInformation, patientId: String): Flow<User>
	suspend fun getUserOnUserDb(datastoreInformation: IDatastoreInformation, userId: String, bypassCache: Boolean, rev: String? = null): User
	suspend fun findUserOnUserDb(datastoreInformation: IDatastoreInformation, userId: String, bypassCache: Boolean): User?
	fun getUsersOnDb(datastoreInformation: IDatastoreInformation): Flow<User>
	fun findUsersByIds(datastoreInformation: IDatastoreInformation, userIds: Flow<String>): Flow<ViewQueryResultEvent>
	fun findUsersByNameEmailPhone(datastoreInformation: IDatastoreInformation, searchString: String, pagination: PaginationOffset<String>): Flow<ViewQueryResultEvent>

	/**
	 * Retrieves the ids of all the [User]s where [User.healthcarePartyId] is equal to [hcPartyId].
	 *
	 * @param datastoreInformation an instance of [IDatastoreInformation] to identify group and CouchDB instance.
	 * @param hcPartyId the healthcare party id to use as key.
	 * @return a [Flow] of [User.id]s.
	 */
	fun listUserIdsByHcpId(datastoreInformation: IDatastoreInformation, hcPartyId: String): Flow<String>

	/**
	 * Retrieves the ids of all the [User]s where [User.patientId] is equal to [patientId].
	 *
	 * @param datastoreInformation an instance of [IDatastoreInformation] to identify group and CouchDB instance.
	 * @param patientId the patient id to use as key.
	 * @return a [Flow] of [User.id]s.
	 */
	fun listUserIdsByPatientId(datastoreInformation: IDatastoreInformation, patientId: String): Flow<String>

	/**
	 * A login or email already used by a user, as found by [findUsedUsernames] and [findUsedEmails].
	 *
	 * @param value the login or email.
	 * @param userId the id of the user that uses it.
	 */
	data class UsedIdentifier(
		val value: String,
		val userId: String,
	)
}
