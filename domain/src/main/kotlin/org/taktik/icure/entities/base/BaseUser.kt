package org.taktik.icure.entities.base

import org.taktik.icure.entities.security.BaseAuthenticationToken
import org.taktik.icure.mergers.annotations.MergeStrategyUse
import java.time.Instant

interface BaseUser {
	/**
	 * Hashed version of the password (BCrypt is used for hashing).
	 */
	val passwordHash: String?

	/**
	 * Epoch time since when the password was valid. If null the password should be considered as always valid.
	 */
	val passwordValidityStart: Instant?

	/**
	 * Secret token used to verify 2fa
	 */
	val secret: String?

	/**
	 * Whether the user has activated two factors authentication
	 */
	val use2fa: Boolean?

	/**
	 * Deprecated : Use authenticationTokens instead - Long lived authentication tokens used for inter-applications authentication
	 */
	val applicationTokens: Map<String, String>?

	/**
	 * Encrypted and time-limited Authentication tokens used for inter-applications authentication
	 */
	@MergeStrategyUse(
		canMerge = "true",
		merge = "mergeAuthenticationTokens({{LEFT}}.{{PROP}}, {{RIGHT}}.{{PROP}})",
		imports = ["org.taktik.icure.entities.User.Companion.mergeAuthenticationTokens"]
	)
	val authenticationTokens: Map<String, BaseAuthenticationToken>
}
