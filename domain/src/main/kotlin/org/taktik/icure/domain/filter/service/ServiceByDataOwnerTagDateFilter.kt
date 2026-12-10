/*
 * Copyright (c) 2026. Taktik SA, All rights reserved.
 */
package org.taktik.icure.domain.filter.service

import org.taktik.icure.domain.filter.Filter
import org.taktik.icure.domain.filter.VersionFiltering
import org.taktik.icure.entities.embed.Service

/**
 * Retrieves the ids of the [Service]s shared with the data owner [dataOwnerId], having a tag with type [tagType] and code [tagCode],
 * and optionally a value date between [startValueDate] and [endValueDate].
 *
 * The results are sorted by value date, defined as [Service.valueDate] (or [Service.openingDate] if the value date is null),
 * normalised as `d < 99999999 ? d * 1000000 : d`. The order is ascending unless [descending] is true.
 * The bounds are inclusive, and a day-precision bound (less than 99999999) covers the whole day.
 * A service with neither a value date nor an opening date sorts before all the others: it is returned unless a start
 * value date is set.
 *
 * [filterVersion] controls how versions of a service (the same service id in multiple contacts) are handled:
 * - [VersionFiltering.ANY] (default when null): a service appears once, at its first matching row in the requested direction.
 * - [VersionFiltering.LATEST]: only services whose latest version matches are returned, at the position of their latest version.
 *
 * The date order is kept by the match endpoint (matchServicesBy) and by paginated filtering (filterServicesBy), whose
 * pages follow that order. An Intersection filter keeps the order of its first filter. A Union filter returns the
 * results of its filters one after the other, so its result is not sorted by date as a whole.
 */
interface ServiceByDataOwnerTagDateFilter : Filter<String, Service> {
	val dataOwnerId: String
	val tagType: String
	val tagCode: String
	val startValueDate: Long?
	val endValueDate: Long?
	val descending: Boolean
	val filterVersion: VersionFiltering?
}
