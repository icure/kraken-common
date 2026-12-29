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
	 * Removes from the global users everything that belongs to users about to be purged, which must be soft-deleted
	 * already. Unlike [tryUpdate] a failure is not left to the replicator: a user whose global user could not be purged
	 * must not be purged either, or a user created again with the same id could inherit from it (ADR 12, decision 6).
	 *
	 * @param userIds the users to purge, with their revision after the soft deletion.
	 * @return the ids of the users of [userIds] that can now be purged, including those without a global user.
	 */
	suspend fun purge(userIds: List<IdAndRev>): Set<String>
}
