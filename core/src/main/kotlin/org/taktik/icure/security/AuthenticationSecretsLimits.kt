package org.taktik.icure.security

object AuthenticationSecretsLimits {
	/**
	 * Duration in milliseconds of a window during which changes to authentication secrets for a user are limited to
	 * [newSecretsAllowedInWindow] additions.
	 */
	const val secretChangeWindowDurationMs = 1000L * 60 * 10

	/**
	 * How many secrets can be added to a single user in a single window (of duration [secretChangeWindowDurationMs]).
	 * Note that the following changes count towards the limit:
	 * - Re-introducing a token that was previously removed
	 * - Making an expired token valid again
	 * - Anticipating the start-of-validity for a token that was not yet valid
	 * - Changing the value of an existing authentication token
	 */
	const val newSecretsAllowedInWindow = 10

	/**
	 * Maximum number of long-lived tokens that can be associated with a single user.
	 */
	const val maximumAllowedLongLivedTokens = 800 // Will be reduced to 50 in the future

	/**
	 * Maximum number of short-lived tokens that can be associated with a single user.
	 */
	const val maximumAllowedShortLivedTokens = 20
}