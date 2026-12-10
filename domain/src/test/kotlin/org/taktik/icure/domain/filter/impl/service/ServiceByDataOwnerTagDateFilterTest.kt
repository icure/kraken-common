package org.taktik.icure.domain.filter.impl.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.taktik.icure.entities.base.CodeStub
import org.taktik.icure.entities.embed.Service

class ServiceByDataOwnerTagDateFilterTest : StringSpec({

	fun service(valueDate: Long? = null, openingDate: Long? = null) = Service(
		id = "s",
		contactId = "c",
		tags = setOf(CodeStub.fromId("type|code|1")),
		valueDate = valueDate,
		openingDate = openingDate,
	)

	fun matches(service: Service, start: Long? = null, end: Long? = null) = ServiceByDataOwnerTagDateFilter(
		dataOwnerId = "owner",
		tagType = "type",
		tagCode = "code",
		startValueDate = start,
		endValueDate = end,
	).matches(service) { _, _ -> true }

	"A service without value date and opening date matches unless a start value date is set" {
		val undated = service()
		matches(undated) shouldBe true
		matches(undated, end = 20240101000000) shouldBe true
		matches(undated, start = 20240101000000) shouldBe false
		matches(undated, start = 20230101000000, end = 20240101000000) shouldBe false
	}

	"A dated service matches when its value date, or else its opening date, is within the inclusive bounds" {
		listOf(service(valueDate = 20240615120000), service(openingDate = 20240615120000)).forEach { dated ->
			matches(dated) shouldBe true
			matches(dated, start = 20240615120000, end = 20240615120000) shouldBe true
			matches(dated, end = 20240615115959) shouldBe false
			matches(dated, start = 20240615120001) shouldBe false
		}
	}
})
