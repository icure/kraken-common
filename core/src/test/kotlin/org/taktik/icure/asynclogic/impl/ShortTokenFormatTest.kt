package org.taktik.icure.asynclogic.impl

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.taktik.icure.asynclogic.impl.UserLogicImpl.Companion.formatShortToken
import java.util.UUID

class ShortTokenFormatTest : StringSpec({
	val sixDigits = Regex("^[0-9]{6}$")

	"Short tokens are always exactly 6 digits, also for negative random values" {
		listOf(
			Long.MIN_VALUE,
			-1_000_001L,
			-1_000_000L,
			-12_345L,
			-1L,
			0L,
			1L,
			12_345L,
			999_999L,
			1_000_000L,
			Long.MAX_VALUE,
		).forEach { formatShortToken(it) shouldMatch sixDigits }
	}

	"Short tokens use a floor modulo of the random value" {
		formatShortToken(0L) shouldBe "000000"
		formatShortToken(12_345L) shouldBe "012345"
		formatShortToken(-1L) shouldBe "999999"
		formatShortToken(-12_345L) shouldBe "987655"
		formatShortToken(Long.MIN_VALUE) shouldBe "224192"
		formatShortToken(Long.MAX_VALUE) shouldBe "775807"
	}

	"Short tokens generated from random UUIDs are always 6 digits" {
		repeat(10_000) {
			formatShortToken(UUID.randomUUID().leastSignificantBits) shouldMatch sixDigits
		}
	}
})
