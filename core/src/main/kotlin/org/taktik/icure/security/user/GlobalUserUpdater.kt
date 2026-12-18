package org.taktik.icure.security.user

import kotlinx.coroutines.flow.Flow
import org.taktik.couchdb.entity.IdAndRev
import org.taktik.icure.entities.User
import java.time.Instant

interface GlobalUserUpdater {
	/**
	 * Does any required global user updates then returns [updatedUser]
	 *
	 * @param now the instant at which changes to secrets take effect: for a change validated by a
	 * [SecretsChangeValidator], the same instant given to it, so that what was accepted is applied without delay.
	 */
	suspend fun tryUpdate(updatedUser: User, now: Instant): User

	/**
	 * Does any required global user updates as the returned flow is consumed.
	 * Consumes [updatedUsers] and emits the same results.
	 *
	 * @param now see [tryUpdate].
	 */
	fun tryingUpdates(updatedUsers: Flow<User>, now: Instant): Flow<User>

	/**
	 * Purges the global user corresponding to a purged local user
	 */
	suspend fun tryPurge(
		localId: String,
		localRev: String,
	)

	suspend fun tryPurge(userIds: List<IdAndRev>)
}
