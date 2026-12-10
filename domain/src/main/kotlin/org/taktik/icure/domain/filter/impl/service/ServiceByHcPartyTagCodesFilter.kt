/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.domain.filter.impl.service

import org.taktik.icure.domain.filter.AbstractFilter
import org.taktik.icure.domain.filter.service.ServiceByHcPartyTagCodesFilter
import org.taktik.icure.entities.base.HasEncryptionMetadata
import org.taktik.icure.entities.embed.Service
import org.taktik.icure.entities.embed.withEncryptionMetadata
import org.taktik.icure.utils.FuzzyDates
import org.taktik.icure.utils.ServiceValueDateMonths

data class ServiceByHcPartyTagCodesFilter(
	override val desc: String? = null,
	override val healthcarePartyId: String,
	override val tagCodes: Map<String, Collection<String>>,
	override val startValueDate: Long? = null,
	override val endValueDate: Long? = null,
) : AbstractFilter<Service>,
	ServiceByHcPartyTagCodesFilter
{

	init {
		// Refuses invalid bounds at creation: see ServiceValueDateMonths
		ServiceValueDateMonths.monthRange(startValueDate, endValueDate)
	}

	override val isHeavyFilter: Boolean
		get() = false
	override val canBeUsedInWebsocket = false
	override val requiresSecurityPrecondition: Boolean = false
	override fun requestedDataOwnerIds(): Set<String> = setOf(healthcarePartyId)

	override fun matches(item: Service, searchKeyMatcher: (String, HasEncryptionMetadata) -> Boolean): Boolean = (
		item.endOfLife == null &&
			(item.withEncryptionMetadata()?.let { searchKeyMatcher(healthcarePartyId, it) } == true) &&
			(item.tags.any { tagCodes[it.type]?.let { codes -> it.code in codes } == true }) &&
			(startValueDate == null || (item.valueDate ?: item.openingDate)?.let { FuzzyDates.isFuzzyDateAfterOrEqual(it, startValueDate) } == true) &&
			(endValueDate == null || (item.valueDate ?: item.openingDate)?.let { FuzzyDates.isFuzzyDateBeforeOrEqual(it, endValueDate) } == true)
		)
}
