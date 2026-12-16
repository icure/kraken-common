package org.taktik.icure.entities.security

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class AuthenticationTokenTest : StringSpec({
	fun token(creationTime: Instant, validity: Long) = AuthenticationToken(token = "token", creationTime = creationTime, validity = validity)

	"a token is active within its validity and inactive after it" {
		token(Instant.now().minusSeconds(10), 60).isInactive() shouldBe false
		token(Instant.now().minusSeconds(120), 60).isInactive() shouldBe true
	}

	"a token is inactive before its creation time, but not expired: it becomes usable later" {
		token(Instant.now().plusSeconds(120), 600).isInactive() shouldBe true
		token(Instant.now().plusSeconds(120), 600).isExpiredAt(Instant.now()) shouldBe false
	}

	"a token with non-positive validity is always inactive, except long-living tokens" {
		token(Instant.now().minusSeconds(10), 0).isInactive() shouldBe true
		token(Instant.now().minusSeconds(10), -5).isInactive() shouldBe true
		token(Instant.now().minusSeconds(10), AuthenticationToken.LONG_LIVING_TOKEN_VALIDITY).isInactive() shouldBe false
	}

	"a huge validity doesn't overflow" {
		token(Instant.now().minusSeconds(10), Long.MAX_VALUE).isInactive() shouldBe false
		token(Instant.MAX, Long.MAX_VALUE).isInactive() shouldBe true
	}
})
