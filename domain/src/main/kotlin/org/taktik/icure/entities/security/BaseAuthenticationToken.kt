package org.taktik.icure.entities.security

import java.time.Instant

/**
 * A token a user can log in with, as the login checks it.
 */
interface BaseAuthenticationToken {
	/**
	 * Encrypted token.
	 */
	val token: String

	/**
	 * Hard delete (unix epoch in ms) timestamp of the token: a deleted token can't be used.
	 */
	val deletionDate: Long?

	/**
	 * Whether the token was requested with a validity of at most
	 * [AuthenticationToken.MAX_SHORT_LIVING_TOKEN_VALIDITY]: short-lived and long-lived tokens have separate limits.
	 */
	val isShortLived: Boolean

	/**
	 * True if the token is past its end OR is not usable yet at [instant], therefore can't be used for login.
	 */
	fun isInactiveAt(instant: Instant): Boolean
}
