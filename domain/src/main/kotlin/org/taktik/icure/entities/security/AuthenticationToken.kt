package org.taktik.icure.entities.security

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import org.taktik.icure.utils.InstantDeserializer
import org.taktik.icure.utils.InstantSerializer
import java.io.Serializable
import java.time.Duration
import java.time.Instant

/**
 * Token used for inter-applications authentication. Always as a period of validity before to expire
 * @property token Encrypted token
 * @property creationTime Validity starting time of the token (misleading name: might actually be created at a different
 * time)
 * @property validity Token validity in seconds. If no validity is passed, then the token never expires. (Retro compatibility for applicationTokens)
 * @property deletionDate hard delete (unix epoch in ms) timestamp of the object. The deletion date will actually never be saved in the database because the corresponding tokens will be deleted from the user.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
data class AuthenticationToken(
	override val token: String,

	@param:JsonSerialize(using = InstantSerializer::class)
	@param:JsonInclude(JsonInclude.Include.NON_NULL)
	@param:JsonDeserialize(using = InstantDeserializer::class)
	val creationTime: Instant = Instant.now(),

	val validity: Long = 3600,

	override val deletionDate: Long? = null,
) : Cloneable,
	Serializable,
	BaseAuthenticationToken {
	companion object {
		const val LONG_LIVING_TOKEN_VALIDITY = -1L
		const val MAX_SHORT_LIVING_TOKEN_VALIDITY = (10 * 60L) // 10 minutes
	}

	/**
	 * True if the token is expired, therefore can be safely removed from the user.
	 * If the token is not yet valid returns false.
	 */
	fun isExpiredAt(instant: Instant): Boolean =
		validity != LONG_LIVING_TOKEN_VALIDITY &&
			Duration.between(creationTime, instant) >= Duration.ofSeconds(validity)

	/**
	 * True if the token has expired OR is not yet valid, therefore can't be used for login.
	 */
	@JsonIgnore
	fun isInactive(): Boolean = isInactiveAt(Instant.now())
	override fun isInactiveAt(instant: Instant): Boolean =
		instant < creationTime || isExpiredAt(instant)

	@get:JsonIgnore
	override val isShortLived: Boolean get() = validity in 1..MAX_SHORT_LIVING_TOKEN_VALIDITY
}
