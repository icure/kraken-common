package org.taktik.icure.security.user

import org.taktik.icure.asyncdao.UserDAO
import org.taktik.icure.datastore.IDatastoreInformation
import java.time.Instant

/**
 * The logins, emails and mobile phones held by the users of a group outside the database of the group (ADR 12,
 * decision 10): on kraken-cloud by the GlobalUsers, which hold the values released by their users for a while, the
 * values reserved for when a hold ends, and the values of deleted users. The logic layer counts them as taken, and
 * refuses the changes that couldn't be applied right away.
 */
interface ExternallyHeldIdentifiers {
	/**
	 * The fields of a user whose values are held.
	 */
	enum class Field {
		Login,
		Email,
		MobilePhone,
	}

	/**
	 * A change of [field] of the user with id [userId] to [value] (null to remove it).
	 */
	data class IdentifierChange(
		val userId: String,
		val field: Field,
		val value: String?,
	)

	/**
	 * The users of the group of [userDbDatastoreInformation] holding any of [values] in [field] at [now], in any state
	 * (current, reserved or held, deleted and disabled users included), once per user holding each value.
	 */
	suspend fun findHolders(
		userDbDatastoreInformation: IDatastoreInformation,
		field: Field,
		values: Collection<String>,
		now: Instant,
	): List<UserDAO.UsedIdentifier>

	/**
	 * The changes of [changes], to users of the group of [userDbDatastoreInformation], that can't be applied at [now]:
	 * the value of the field would only be reserved, until a hold of the field ends.
	 */
	suspend fun findDeferredChanges(
		userDbDatastoreInformation: IDatastoreInformation,
		changes: List<IdentifierChange>,
		now: Instant,
	): List<IdentifierChange>
}
