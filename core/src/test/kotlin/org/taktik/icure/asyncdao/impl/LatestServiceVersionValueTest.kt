package org.taktik.icure.asyncdao.impl

import com.fasterxml.jackson.databind.ObjectMapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class LatestServiceVersionValueTest : StringSpec({

	val objectMapper = ObjectMapper()
	fun parse(json: String): LatestServiceVersionValue = objectMapper.readValue(json, LatestServiceVersionValue::class.java)

	// Values of `by_service_latest?group=true` in the shape each reduce function gives them

	"Reads the latest contact id from the value of the custom reduce" {
		parse("""[1755606048834,1755606048900,"11df4a19-2a1f-42b4-a367-fdf4a2352453"]""").contactId shouldBe "11df4a19-2a1f-42b4-a367-fdf4a2352453"
		parse("""[null,null,"c3"]""").contactId shouldBe "c3"
	}

	"Reads the latest contact id from the value of the built-in _top_1 reducer" {
		parse("""[[1755606048834,1755606048900,"11df4a19-2a1f-42b4-a367-fdf4a2352453"]]""").contactId shouldBe "11df4a19-2a1f-42b4-a367-fdf4a2352453"
		parse("""[[null,null,"c3"]]""").contactId shouldBe "c3"
	}

	"Rejects values in an unexpected shape" {
		listOf(
			"""[1755606048834,1755606048900]""",
			"""[1755606048834,1755606048900,"c1","extra"]""",
			"""[1755606048834,1755606048900,42]""",
			"""[[1755606048834,1755606048900,"c1"],[1755606048833,1755606048800,"c2"]]""",
			"""[[1755606048834,"c1"]]""",
		).forEach {
			shouldThrow<IllegalStateException> { parse(it) }
		}
	}
})
