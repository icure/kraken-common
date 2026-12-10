/*
 * Copyright (c) 2026. Taktik SA, All rights reserved.
 */
package org.taktik.icure.domain.filter.impl.service

import org.taktik.icure.domain.filter.AbstractFilter
import org.taktik.icure.domain.filter.VersionFiltering
import org.taktik.icure.entities.base.HasEncryptionMetadata
import org.taktik.icure.entities.embed.Service
import org.taktik.icure.entities.embed.withEncryptionMetadata
import org.taktik.icure.utils.FuzzyDates

data class ServiceByDataOwnerTagDateFilter(
	override val desc: String? = null,
	override val dataOwnerId: String,
	override val tagType: String,
	override val tagCode: String,
	override val startValueDate: Long? = null,
	override val endValueDate: Long? = null,
	override val descending: Boolean = false,
	override val filterVersion: VersionFiltering? = null,
) : AbstractFilter<Service>,
	org.taktik.icure.domain.filter.service.ServiceByDataOwnerTagDateFilter {

	override val canBeUsedInWebsocket = false
	override val requiresSecurityPrecondition: Boolean = false
	override val isHeavyFilter: Boolean
		get() =
			startValueDate == null ||
			endValueDate == null
	override fun requestedDataOwnerIds(): Set<String> = setOf(dataOwnerId)

	// Cannot verify in memory whether the item is the latest version of the service: checks only the other criteria.
	// A service without value date and opening date sorts before any date: it is excluded by a start bound, not by an end bound.
	override fun matches(item: Service, searchKeyMatcher: (String, HasEncryptionMetadata) -> Boolean): Boolean {
		val date = item.valueDate ?: item.openingDate
		return item.endOfLife == null &&
			(item.withEncryptionMetadata()?.let { searchKeyMatcher(dataOwnerId, it) } == true) &&
			(item.tags.any { it.type == tagType && it.code == tagCode }) &&
			(startValueDate == null || (date != null && FuzzyDates.isFuzzyDateAfterOrEqual(date, startValueDate))) &&
			(endValueDate == null || date == null || FuzzyDates.isFuzzyDateBeforeOrEqual(date, endValueDate))
	}
}
