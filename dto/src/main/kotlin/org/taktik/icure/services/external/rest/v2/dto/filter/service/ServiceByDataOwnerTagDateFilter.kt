/*
 * Copyright (c) 2026. Taktik SA, All rights reserved.
 */
package org.taktik.icure.services.external.rest.v2.dto.filter.service

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import org.taktik.icure.dto.annotations.filtering.ActiveField
import org.taktik.icure.handlers.JsonPolymorphismRoot
import org.taktik.icure.services.external.rest.v2.dto.embed.ServiceDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import org.taktik.icure.services.external.rest.v2.dto.filter.VersionFilteringDto

/**
 * Filter that matches services shared with a data owner, having a tag with the given type and code, optionally within a
 * value date range, sorted by value date.
 * The sort key is the value date of the service (or its opening date if there is no value date), ascending unless
 * [descending] is true.
 * A service with neither a value date nor an opening date sorts before all the others: it is returned unless a start
 * value date is set.
 * With [filterVersion] = [VersionFilteringDto.ANY] (default) a service appears once, at its first matching version in the
 * requested direction; with [VersionFilteringDto.LATEST] only services whose latest version matches are returned, at the
 * position of their latest version.
 * The filter does not look at the endOfLife of the services: a deleted service is still found through any of its versions
 * having the tag. The correct way to delete a service is to add a new version that is only a stub, with the id of the
 * service and its endOfLife, and without any tag or code that a filter could match. With [VersionFilteringDto.LATEST] the
 * stub is the latest version and matches nothing, so the service is never returned.
 * The date order is kept by the match endpoint (matchServicesBy) and by paginated filtering (filterServicesBy), whose
 * pages follow that order. An Intersection filter keeps the order of its first filter. A Union filter returns the
 * results of its filters one after the other, so its result is not sorted by date as a whole.
 */
@JsonPolymorphismRoot(AbstractFilterDto::class)
@JsonDeserialize(using = JsonDeserializer.None::class)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
data class ServiceByDataOwnerTagDateFilter(
	/** The id of the data owner. */
	@ActiveField val dataOwnerId: String,
	/** The type of the tag the services must have. */
	@ActiveField val tagType: String,
	/** The code of the tag the services must have. */
	@ActiveField val tagCode: String,
	/** Optional minimum value date (fuzzy date, inclusive). A day-precision bound covers the whole day. */
	@ActiveField val startValueDate: Long? = null,
	/** Optional maximum value date (fuzzy date, inclusive). A day-precision bound covers the whole day. */
	@ActiveField val endValueDate: Long? = null,
	/** If true, the services are sorted by descending value date; defaults to false (ascending). */
	@ActiveField val descending: Boolean = false,
	/** Optional version filtering; defaults to ANY. */
	@ActiveField val filterVersion: VersionFilteringDto? = null,
	override val desc: String? = null,
) : AbstractFilterDto<ServiceDto>
