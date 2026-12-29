package org.taktik.icure.exceptions

import org.taktik.icure.security.user.ExternallyHeldIdentifiers

/**
 * A change of the login, email or mobile phone of a user was refused because the field already holds as many released
 * values as allowed (ADR 12, decision 10): the change could only be applied once the oldest of them is no longer held.
 * Answered with 429, without `Retry-After`.
 *
 * Clients recognise the reason by [EXCEPTION_DETAIL], never by the message.
 */
class IdentifierChangeRefusedException(
	val field: ExternallyHeldIdentifiers.Field,
	userId: String,
) : Exception("The $field of user $userId changed too often recently: try again later") {
	companion object {
		const val EXCEPTION_DETAIL = "TooManyIdentifierChanges"
	}
}
