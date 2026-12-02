package org.taktik.icure.serialization.cardinal.filters

import com.fasterxml.jackson.module.kotlin.readValue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.taktik.icure.serialization.cardinal.CardinalObjectMappers
import org.taktik.icure.services.external.rest.v2.dto.AccessLogDto
import org.taktik.icure.services.external.rest.v2.dto.DocumentDto
import org.taktik.icure.services.external.rest.v2.dto.MessageDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import org.taktik.icure.services.external.rest.v2.dto.filter.accesslog.AccessLogByDataOwnerPatientDateFilter
import org.taktik.icure.services.external.rest.v2.dto.filter.accesslog.AccessLogByDateFilter
import org.taktik.icure.services.external.rest.v2.dto.filter.accesslog.AccessLogByUserIdUserTypeDateFilter
import org.taktik.icure.services.external.rest.v2.dto.filter.document.DocumentByDataOwnerPatientDateFilter
import org.taktik.icure.services.external.rest.v2.dto.filter.message.MessageByDataOwnerPatientSentDateFilter
import org.taktik.icure.services.external.rest.v2.dto.filter.message.MessageByDataOwnerTransportGuidSentDateFilter
import java.time.Instant

/**
 * The SDK sends the [Instant] fields of filters as epoch milliseconds: the request mapper must be able to read them
 * (it has no JavaTimeModule, the fields must carry their own deserializer).
 */
class FilterInstantDeserializationTest :
	StringSpec({
		val mapper = CardinalObjectMappers.requestObjectMapper()
		val start = 1_700_000_000_123L
		val end = 1_700_000_999_456L

		"AccessLogByDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<AccessLogDto>>(
				"""{"${'$'}type":"AccessLogByDateFilter","startDate":$start,"endDate":$end,"descending":true}""",
			)
			f.shouldBeInstanceOf<AccessLogByDateFilter>()
			f.startDate shouldBe Instant.ofEpochMilli(start)
			f.endDate shouldBe Instant.ofEpochMilli(end)
		}

		"AccessLogByDataOwnerPatientDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<AccessLogDto>>(
				"""{"${'$'}type":"AccessLogByDataOwnerPatientDateFilter","dataOwnerId":"d","startDate":$start,"endDate":$end,"secretPatientIds":["s"],"descending":false}""",
			)
			f.shouldBeInstanceOf<AccessLogByDataOwnerPatientDateFilter>()
			f.startDate shouldBe Instant.ofEpochMilli(start)
			f.endDate shouldBe Instant.ofEpochMilli(end)
		}

		"AccessLogByUserIdUserTypeDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<AccessLogDto>>(
				"""{"${'$'}type":"AccessLogByUserIdUserTypeDateFilter","userId":"u","startDate":$start,"descending":false}""",
			)
			f.shouldBeInstanceOf<AccessLogByUserIdUserTypeDateFilter>()
			f.startDate shouldBe Instant.ofEpochMilli(start)
		}

		"DocumentByDataOwnerPatientDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<DocumentDto>>(
				"""{"${'$'}type":"DocumentByDataOwnerPatientDateFilter","dataOwnerId":"d","secretPatientKeys":["s"],"startDate":$start,"endDate":$end}""",
			)
			f.shouldBeInstanceOf<DocumentByDataOwnerPatientDateFilter>()
			f.startDate shouldBe Instant.ofEpochMilli(start)
			f.endDate shouldBe Instant.ofEpochMilli(end)
		}

		"MessageByDataOwnerPatientSentDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<MessageDto>>(
				"""{"${'$'}type":"MessageByDataOwnerPatientSentDateFilter","dataOwnerId":"d","secretPatientKeys":["s"],"startDate":$start,"endDate":$end}""",
			)
			f.shouldBeInstanceOf<MessageByDataOwnerPatientSentDateFilter>()
			f.startDate shouldBe Instant.ofEpochMilli(start)
			f.endDate shouldBe Instant.ofEpochMilli(end)
		}

		"MessageByDataOwnerTransportGuidSentDateFilter reads epoch millis" {
			val f = mapper.readValue<AbstractFilterDto<MessageDto>>(
				"""{"${'$'}type":"MessageByDataOwnerTransportGuidSentDateFilter","dataOwnerId":"d","transportGuid":"t","fromDate":$start,"toDate":$end}""",
			)
			f.shouldBeInstanceOf<MessageByDataOwnerTransportGuidSentDateFilter>()
			f.fromDate shouldBe Instant.ofEpochMilli(start)
			f.toDate shouldBe Instant.ofEpochMilli(end)
		}
	})
