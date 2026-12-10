/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.services.external.rest.v2.dto.filter.service

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import org.taktik.icure.handlers.JsonPolymorphismRoot
import org.taktik.icure.services.external.rest.v2.dto.embed.ServiceDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import com.fasterxml.jackson.annotation.JsonFilter
import org.taktik.icure.dto.annotations.filtering.ActiveField

@JsonPolymorphismRoot(AbstractFilterDto::class)
@JsonDeserialize(using = JsonDeserializer.None::class)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
/**
 * Filter that matches services by healthcare party and code prefix.
 */
data class ServiceByHcPartyCodePrefixFilter(
	/** The identifier of the healthcare party. */
	@ActiveField val healthcarePartyId: String,
	/** The type of the code to match. */
	@ActiveField val codeType: String,
	/** The code prefix to match. */
	@ActiveField val codeCodePrefix: String,
	/** Optional description of this filter. */
	override val desc: String? = null,
	/**
	 * Optional minimum value date (inclusive) of the service ([ServiceDto.valueDate], or [ServiceDto.openingDate] if null),
	 * as a fuzzy date time `YYYYMMDDhhmmss`, e.g. `20240101000000` for the start of 1 January 2024.
	 * When [startValueDate] is set and the range spans at most 24 months, the filter is resolved month by month and both bounds must be full fuzzy date times (`YYYYMMDDhhmmss`, 14 digits): otherwise the request is rejected with a 400. Always pass 14-digit values to be safe.
	 * An 8-digit `YYYYMMDD` date or a timestamp in milliseconds is not a valid value.
	 */
	@ActiveField val startValueDate: Long? = null,
	/**
	 * Optional maximum value date (inclusive) of the service ([ServiceDto.valueDate], or [ServiceDto.openingDate] if null),
	 * as a fuzzy date time `YYYYMMDDhhmmss`, e.g. `20240131235959` for the end of 31 January 2024.
	 * When [startValueDate] is set and the range spans at most 24 months, the filter is resolved month by month and both bounds must be full fuzzy date times (`YYYYMMDDhhmmss`, 14 digits): otherwise the request is rejected with a 400. Always pass 14-digit values to be safe.
	 * An 8-digit `YYYYMMDD` date or a timestamp in milliseconds is not a valid value.
	 */
	@ActiveField val endValueDate: Long? = null,
	) : AbstractFilterDto<ServiceDto>
