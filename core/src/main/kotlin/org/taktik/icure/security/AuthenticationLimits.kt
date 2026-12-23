package org.taktik.icure.security

/**
 * Limits on the authentication secrets and identifiers of a user (ADR 12).
 */
object AuthenticationLimits {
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

	/**
	 * How long a released value of an identifier (login, email, mobile phone) stays held (ADR 12, decisions 6 and 10):
	 * the time a new user needs to collect the most credentials a user can hold (its tokens and its password) at the
	 * rate of [newSecretsAllowedInWindow] per [secretChangeWindowDurationMs], `(N + 1) × W / B`.
	 */
	const val identifierHoldDurationMs =
		(maximumAllowedLongLivedTokens + maximumAllowedShortLivedTokens + 1) * secretChangeWindowDurationMs / newSecretsAllowedInWindow

	/**
	 * At most this many released values of each identifier field are held at once (ADR 12, decision 10): a change that
	 * would hold more is refused through the API, and reserved when it reaches the GlobalUser otherwise.
	 */
	const val heldValuesPerIdentifierField = 50
}
