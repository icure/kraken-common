package org.taktik.icure.security.user

import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.entities.User
import org.taktik.icure.entities.security.AuthenticationToken
import java.time.Instant

/**
 * Validates changes to a user's secrets, such as password and authentication tokens.
 * This verifies both limits on how many changes are done and limits on how many tokens are on the user.
 */
interface SecretsChangeValidator {
	sealed interface ValidationResult {
		/**
		 * This result as a [Failure], or null if the change is valid.
		 */
		val failureOrNull: Failure? get() = when (this) {
			Valid -> null
			is Failure -> this
		}

		data object Valid : ValidationResult

		/**
		 * Why a change is refused. When several limits are exceeded, the one reported is the first that waiting
		 * doesn't fix: too many long-lived tokens, then too many short-lived tokens, then too many changes.
		 */
		sealed interface Failure : ValidationResult

		/**
		 * The user would hold more tokens of a kind than allowed, counting active and pending tokens not past their
		 * end (ADR 12, decision 6).
		 */
		sealed interface TooManyTokens : Failure

		data object TooManyLongLivedTokens : TooManyTokens

		data object TooManyShortLivedTokens : TooManyTokens

		/**
		 * The window of the user would contain too many activations (ADR 12, decision 6).
		 */
		data object TooManyChanges : Failure
	}

	/**
	 * Validates the changes to the secrets of several users of the same user database at once, so that implementations
	 * can fetch what they need for all of them in a single request.
	 *
	 * @param now the instant at which the changes take effect: the same must be given to the [GlobalUserUpdater] when
	 * saving them, so that what is accepted here is applied as validated.
	 * @return one result for each element of [changes], in the same order.
	 */
	suspend fun isValidChanges(
		userDbDatastoreInformation: IDatastoreInformation,
		changes: List<SecretsChanges>,
		now: Instant,
	): List<ValidationResult>

	suspend fun isValidChanges(
		userDbDatastoreInformation: IDatastoreInformation,
		changes: SecretsChanges,
		now: Instant,
	): ValidationResult = isValidChanges(userDbDatastoreInformation, listOf(changes), now).single()

	suspend fun isValidChanges(
		userDbDatastoreInformation: IDatastoreInformation,
		existingUser: User?,
		updatedUser: User,
		now: Instant,
	): ValidationResult = isValidChanges(userDbDatastoreInformation, SecretsChanges.between(existingUser, updatedUser), now)

	/**
	 * The changes to the secrets of a user.
	 *
	 * @param existingUser the user before the change (also when deleted), null on creation: a new user has no history,
	 * so only the secrets it is created with count.
	 * @param createsTokens the tokens added; a token changed under the same key is in both [deletesTokens] and here.
	 */
	data class SecretsChanges(
		val existingUser: User?,
		val updatesPassword: PasswordChange,
		val deletesTokens: Set<String>,
		val createsTokens: Map<String, AuthenticationToken>,
	) {
		companion object {
			fun between(existingUser: User?, updatedUser: User): SecretsChanges {
				val tokenChanges = identifyTokenChanges(
					previousTokens = existingUser?.authenticationTokens ?: emptyMap(),
					updatedTokens = updatedUser.authenticationTokens
				)
				return SecretsChanges(
					existingUser = existingUser,
					updatesPassword = identifyPasswordChange(existingUser?.passwordHash, updatedUser.passwordHash),
					deletesTokens = tokenChanges.deletesTokens,
					createsTokens = tokenChanges.createsTokens,
				)
			}
		}
	}

	data class TokenChanges(
		val deletesTokens: Set<String>,
		val createsTokens: Map<String, AuthenticationToken>
	)

	enum class PasswordChange {
		Removes,
		UpdatesOrCreates,
		None;

		/**
		 * Whether the password differs after the change: set, changed or removed.
		 */
		val isChange: Boolean get() = when (this) {
			Removes, UpdatesOrCreates -> true
			None -> false
		}
	}

	companion object {
		fun identifyPasswordChange(
			previousHash: String?,
			updatedHash: String?,
		): PasswordChange = when {
			previousHash == updatedHash -> PasswordChange.None
			updatedHash == null -> PasswordChange.Removes
			else -> PasswordChange.UpdatesOrCreates
		}

		fun identifyTokenChanges(
			previousTokens: Map<String, AuthenticationToken>,
			updatedTokens: Map<String, AuthenticationToken>,
		): TokenChanges {
			val deletesTokens = mutableSetOf<String>().apply {
				previousTokens.forEach { (k, v) ->
					if (v.deletionDate == null && updatedTokens[k].let { it == null || it.deletionDate != null }) {
						add(k)
					}
				}
			}
			val newRequestedTokens = mutableMapOf<String, AuthenticationToken>()
			updatedTokens.forEach { requestedToken ->
				if (requestedToken.value.deletionDate == null) {
					val previousRequestedToken = previousTokens[requestedToken.key]
					when {
						previousRequestedToken == null || previousRequestedToken.deletionDate != null -> {
							newRequestedTokens[requestedToken.key] = requestedToken.value
						}
						previousRequestedToken != requestedToken.value -> {
							// Maybe we might do something a bit more lenient by checking what actually changed (the
							// actual token is a big change, extending the validity of a not-yet expired token would
							// not be a problem), but it is not a usual change; considering any of these changes as
							// a delete + create is the simplest approach and still safe.
							deletesTokens.add(requestedToken.key)
							newRequestedTokens[requestedToken.key] = requestedToken.value
						}
					}
				}
			}
			return TokenChanges(deletesTokens, newRequestedTokens)
		}
	}
}