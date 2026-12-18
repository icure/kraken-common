package org.taktik.icure.exceptions

import org.taktik.icure.security.user.SecretsChangeValidator.ValidationResult

/**
 * A change to the secrets of a user (password or authentication tokens) was refused because it exceeds a limit (ADR 12,
 * decision 6). Answered with 429 for [ValidationResult.TooManyChanges] and 400 for [ValidationResult.TooManyTokens],
 * without `Retry-After`.
 *
 * Clients recognise the reason by [exceptionDetail], never by the message.
 */
class SecretsChangeRefusedException(
	val reason: ValidationResult.Failure,
	userId: String,
) : Exception(
	when (reason) {
		ValidationResult.TooManyLongLivedTokens -> "User $userId would hold too many long-lived authentication tokens"
		ValidationResult.TooManyShortLivedTokens -> "User $userId would hold too many short-lived authentication tokens"
		ValidationResult.TooManyChanges -> "The secrets of user $userId changed too often recently: try again later"
	},
) {
	val exceptionDetail: String get() = when (reason) {
		ValidationResult.TooManyLongLivedTokens -> TOO_MANY_LONG_LIVED_TOKENS_EXCEPTION_DETAIL
		ValidationResult.TooManyShortLivedTokens -> TOO_MANY_SHORT_LIVED_TOKENS_EXCEPTION_DETAIL
		ValidationResult.TooManyChanges -> TOO_MANY_SECRETS_CHANGES_EXCEPTION_DETAIL
	}

	companion object {
		const val TOO_MANY_LONG_LIVED_TOKENS_EXCEPTION_DETAIL = "TooManyLongLivedTokens"
		const val TOO_MANY_SHORT_LIVED_TOKENS_EXCEPTION_DETAIL = "TooManyShortLivedTokens"
		const val TOO_MANY_SECRETS_CHANGES_EXCEPTION_DETAIL = "TooManySecretsChanges"
	}
}
