package org.taktik.icure.services.external.rest.v1.dto.notification

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import org.taktik.icure.entities.utils.HexString
import org.taktik.icure.services.external.rest.v1.dto.base.IdentifiableDto
import org.taktik.icure.services.external.rest.v1.dto.filter.chain.FilterChain

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
data class SubscriptionDto<O : IdentifiableDto<String>>(
	val eventTypes: List<EventType>,
	val entityClass: String,
	val filter: FilterChain<O>?,
	/**
	 * Deprecated and ignored: kept so that existing clients can still send it. Access control keys never grant access to
	 * the events of a subscription.
	 */
	val accessControlKeys: List<HexString>? = null,
	val useCardinalModelSerialization: Boolean? = null,
	val cardinalSdkVersion: String? = null,
) : java.io.Serializable {
	enum class EventType {
		CREATE,
		UPDATE,
		DELETE,
		SECURITY_METADATA_UPDATE,
	}
}
