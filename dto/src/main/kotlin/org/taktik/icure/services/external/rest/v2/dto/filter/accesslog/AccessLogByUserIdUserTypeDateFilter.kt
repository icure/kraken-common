package org.taktik.icure.services.external.rest.v2.dto.filter.accesslog

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import org.taktik.icure.handlers.JsonPolymorphismRoot
import org.taktik.icure.services.external.rest.v2.dto.AccessLogDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import java.time.Instant
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import org.taktik.icure.utils.InstantDeserializer
import org.taktik.icure.utils.InstantSerializer
import com.fasterxml.jackson.annotation.JsonFilter
import org.taktik.icure.dto.annotations.filtering.ActiveField

@JsonPolymorphismRoot(AbstractFilterDto::class)
@JsonDeserialize(using = JsonDeserializer.None::class)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
/**
 * Filter that matches access logs by user identifier, access type, and start date.
 */
data class AccessLogByUserIdUserTypeDateFilter(
	/** The identifier of the user who created the access log. */
	@ActiveField val userId: String,
	/** The type of access to filter on. */
	@ActiveField val accessType: String?,
	/** The start date from which to retrieve access logs. */
	@param:JsonSerialize(using = InstantSerializer::class)
	@param:JsonDeserialize(using = InstantDeserializer::class)
	@ActiveField val startDate: Instant?,
	/** Whether to return results in descending order. */
	@ActiveField val descending: Boolean?,
	/** Optional description of this filter. */
	override val desc: String? = null,
) : AbstractFilterDto<AccessLogDto>
