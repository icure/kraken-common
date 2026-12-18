package org.taktik.icure.asynclogic.impl

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.taktik.icure.asynclogic.impl.UserLogicImpl.Companion.formatShortToken
import org.taktik.icure.asynclogic.impl.UserLogicImpl.Companion.generateShortToken

class ShortTokenFormatTest : StringSpec({
	"Generated short tokens are always exactly 6 digits" {
		repeat(10_000) {
			generateShortToken() shouldMatch Regex("^[0-9]{6}$")
		}
	}

	"Short tokens are zero-padded to 6 digits" {
		formatShortToken(0) shouldBe "000000"
		formatShortToken(12_345) shouldBe "012345"
		formatShortToken(999_999) shouldBe "999999"
	}
})
