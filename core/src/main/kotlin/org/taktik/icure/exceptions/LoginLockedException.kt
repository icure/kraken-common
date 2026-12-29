package org.taktik.icure.exceptions

/**
 * The login was refused because every identifier form it searched is temporarily locked after too many authentication
 * failures (ADR-12, decision 7). Answered with 429 whatever the outcome of the password check, also for a correct
 * password.
 *
 * Clients recognise it by [EXCEPTION_DETAIL], never by the message.
 */
class LoginLockedException(
	msg: String = "Temporary lock, too many authentication failures",
) : Exception(msg) {
	companion object {
		const val EXCEPTION_DETAIL = "LoginLockedException"
	}
}
