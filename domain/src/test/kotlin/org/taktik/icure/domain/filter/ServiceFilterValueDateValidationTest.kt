package org.taktik.icure.domain.filter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.taktik.icure.domain.filter.impl.service.ServiceByDataOwnerCodeCodesFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByDataOwnerTagCodesFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyCodePrefixFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyCodesFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyMonthCodePrefixFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyMonthTagPrefixFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyTagCodesFilter
import org.taktik.icure.domain.filter.impl.service.ServiceByHcPartyTagPrefixFilter

/**
 * The filters resolved month by month need strict fuzzy date times as bounds. An invalid bound must be refused when
 * the filter is created (request mapping, 400), not while resolving it: the end bound is only used for the last
 * month, when the ids of the previous months were already sent to the caller.
 */
class ServiceFilterValueDateValidationTest :
	StringSpec({
		val codes = mapOf("T" to listOf("C"))
		val builders: Map<String, (Long?, Long?) -> AbstractFilter<*>> = mapOf(
			"ServiceByDataOwnerTagCodesFilter" to { s, e -> ServiceByDataOwnerTagCodesFilter(dataOwnerId = "o", tagCodes = codes, startValueDate = s, endValueDate = e) },
			"ServiceByDataOwnerCodeCodesFilter" to { s, e -> ServiceByDataOwnerCodeCodesFilter(dataOwnerId = "o", codeCodes = codes, startValueDate = s, endValueDate = e) },
			"ServiceByHcPartyTagCodesFilter" to { s, e -> ServiceByHcPartyTagCodesFilter(healthcarePartyId = "o", tagCodes = codes, startValueDate = s, endValueDate = e) },
			"ServiceByHcPartyCodesFilter" to { s, e -> ServiceByHcPartyCodesFilter(healthcarePartyId = "o", codeCodes = codes, startValueDate = s, endValueDate = e) },
			"ServiceByHcPartyTagPrefixFilter" to { s, e -> ServiceByHcPartyTagPrefixFilter(healthcarePartyId = "o", tagType = "T", tagCodePrefix = "C", startValueDate = s, endValueDate = e) },
			"ServiceByHcPartyCodePrefixFilter" to { s, e -> ServiceByHcPartyCodePrefixFilter(healthcarePartyId = "o", codeType = "T", codeCodePrefix = "C", startValueDate = s, endValueDate = e) },
		)

		builders.forEach { (name, build) ->
			"$name refuses at creation an end value date that is not a fuzzy date time, in a range resolved by month" {
				shouldThrow<IllegalArgumentException> {
					build(20240101000000L, 20240215L)
				}.message shouldContain "endValueDate must be a valid fuzzy date time"
			}

			"$name refuses at creation a start value date that is not a fuzzy date time, in a range resolved by month" {
				shouldThrow<IllegalArgumentException> {
					build(20240101L, 20240215235959L)
				}.message shouldContain "startValueDate must be a valid fuzzy date time"
			}

			"$name accepts valid fuzzy date times, and bounds that are not resolved by month" {
				build(20240101000000L, 20240215235959L).let { it::class.simpleName shouldBe name }
				build(20240101000000L, null)
				build(null, 20240215L) // No start: not resolved by month
				build(20200101L, 20240215L) // More than 24 months: not resolved by month
			}
		}
	
		// These are always resolved on the views of a single month: the bounds are always checked.
		val monthBuilders: Map<String, (Long?, Long?) -> AbstractFilter<*>> = mapOf(
			"ServiceByHcPartyMonthTagPrefixFilter" to { s, e -> ServiceByHcPartyMonthTagPrefixFilter(healthcarePartyId = "o", year = 2024, month = 1, tagType = "T", tagCodePrefix = "C", startValueDate = s, endValueDate = e) },
			"ServiceByHcPartyMonthCodePrefixFilter" to { s, e -> ServiceByHcPartyMonthCodePrefixFilter(healthcarePartyId = "o", year = 2024, month = 1, codeType = "T", codeCodePrefix = "C", startValueDate = s, endValueDate = e) },
		)

		monthBuilders.forEach { (name, build) ->
			"$name refuses at creation value dates that are not fuzzy date times" {
				shouldThrow<IllegalArgumentException> {
					build(null, 20240115L)
				}.message shouldContain "endValueDate must be a valid fuzzy date time"
				shouldThrow<IllegalArgumentException> {
					build(20240101L, null)
				}.message shouldContain "startValueDate must be a valid fuzzy date time"
			}

			"$name accepts missing bounds and valid fuzzy date times" {
				build(null, null)
				build(20240101000000L, 20240115235959L)
			}
		}
	})
