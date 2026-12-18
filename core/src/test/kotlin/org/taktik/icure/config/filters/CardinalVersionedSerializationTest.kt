package org.taktik.icure.config.filters

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.springframework.core.codec.Encoder
import org.taktik.icure.config.SharedWebFluxConfiguration
import org.taktik.icure.entities.utils.SemanticVersion
import org.taktik.icure.services.external.rest.v2.dto.DocumentDto
import org.taktik.icure.services.external.rest.v2.dto.GroupDto
import org.taktik.icure.services.external.rest.v2.dto.HealthElementDto
import org.taktik.icure.services.external.rest.v2.dto.InsuranceDto
import org.taktik.icure.services.external.rest.v2.dto.base.CodeStubDto
import org.taktik.icure.services.external.rest.v2.dto.embed.CareTeamMemberDto
import org.taktik.icure.services.external.rest.v2.dto.embed.DataAttachmentDto
import org.taktik.icure.services.external.rest.v2.dto.embed.GroupStatusDto

/**
 * Exposes the protected mappers built by [SharedWebFluxConfiguration] so that tests can serialize DTOs with the
 * exact same [CardinalMappersProviderImpl] wiring used in production (mixins registered per SDK version, as
 * generated from the `@SerializationPolicy`/`@LegacyField`/`@ActiveField` annotations on the DTOs).
 */
private class TestCardinalConfig : SharedWebFluxConfiguration(CardinalMappersProviderImpl()) {
	val mappers get() = cardinalMappers
	val legacyMapper get() = legacyObjectMapper

	override fun getJackson2JsonEncoder(): Encoder<Any> = throw UnsupportedOperationException("not used in tests")
}

private val config = TestCardinalConfig()

/**
 * Picks the mapper that would be used to serialize a response for the given (nullable) requested cardinal
 * [version] and legacy-compatibility flag, mirroring [org.taktik.icure.spring.encoder.MultiMapperHttpMessageEncoder].
 * A null [version] means no version header was provided at all, in which case the legacy mapper is always used.
 */
private fun mapperFor(version: String?, includingLegacyFields: Boolean = false): ObjectMapper =
	version
		?.let { config.mappers.getForVersion(SemanticVersion(it), includingLegacyFields) }
		?: config.legacyMapper

private fun ObjectMapper.toTree(value: Any): JsonNode = this.valueToTree(value)

class CardinalVersionedSerializationTest : StringSpec({
	"a field annotated with SerializationPolicy(Since(Filtered) -> Since(ActiveField)) is filtered out only strictly before the ActiveField version, in both default and legacy-compatible mappers" {
		val document = DocumentDto(id = "doc", mainAttachmentStoredDataSize = 123L)

		// No version header at all: always the legacy mapper, field always included.
		mapperFor(version = null).toTree(document).has("mainAttachmentStoredDataSize") shouldBe true

		// Filtered in both regimes below 2.4.0...
		mapperFor("2.0.0", includingLegacyFields = false).toTree(document).has("mainAttachmentStoredDataSize") shouldBe false
		mapperFor("2.0.0", includingLegacyFields = true).toTree(document).has("mainAttachmentStoredDataSize") shouldBe false
		mapperFor("2.3.9", includingLegacyFields = false).toTree(document).has("mainAttachmentStoredDataSize") shouldBe false
		mapperFor("2.3.9", includingLegacyFields = true).toTree(document).has("mainAttachmentStoredDataSize") shouldBe false

		// ...and included again from 2.4.0 onwards, in both regimes.
		mapperFor("2.4.0", includingLegacyFields = false).toTree(document).has("mainAttachmentStoredDataSize") shouldBe true
		mapperFor("2.4.0", includingLegacyFields = true).toTree(document).has("mainAttachmentStoredDataSize") shouldBe true
		mapperFor("2.13.0", includingLegacyFields = false).toTree(document).has("mainAttachmentStoredDataSize") shouldBe true
	}

	"the same Filtered -> ActiveField transition applies to DataAttachmentDto.storedDataSize" {
		val attachment = DataAttachmentDto(storedDataSize = 456L)

		mapperFor(version = null).toTree(attachment).has("storedDataSize") shouldBe true
		mapperFor("2.0.0", includingLegacyFields = false).toTree(attachment).has("storedDataSize") shouldBe false
		mapperFor("2.0.0", includingLegacyFields = true).toTree(attachment).has("storedDataSize") shouldBe false
		mapperFor("2.4.0", includingLegacyFields = false).toTree(attachment).has("storedDataSize") shouldBe true
		mapperFor("2.4.0", includingLegacyFields = true).toTree(attachment).has("storedDataSize") shouldBe true
	}

	"GroupDto's cockpit-managed fields are filtered out only strictly before their ActiveField version (2.7.0)" {
		val group = GroupDto(id = "group", designDocSchemaVersions = setOf(1), defaultChildrenSchemaVersion = 5)

		mapperFor(version = null).toTree(group).let {
			it.has("designDocSchemaVersions") shouldBe true
			it.has("defaultChildrenSchemaVersion") shouldBe true
		}
		mapperFor("2.0.0", includingLegacyFields = false).toTree(group).let {
			it.has("designDocSchemaVersions") shouldBe false
			it.has("defaultChildrenSchemaVersion") shouldBe false
		}
		mapperFor("2.0.0", includingLegacyFields = true).toTree(group).let {
			it.has("designDocSchemaVersions") shouldBe false
			it.has("defaultChildrenSchemaVersion") shouldBe false
		}
		mapperFor("2.4.0", includingLegacyFields = false).toTree(group).has("designDocSchemaVersions") shouldBe false
		mapperFor("2.7.0", includingLegacyFields = false).toTree(group).let {
			it.has("designDocSchemaVersions") shouldBe true
			it.has("defaultChildrenSchemaVersion") shouldBe true
		}
		mapperFor("2.7.0", includingLegacyFields = true).toTree(group).let {
			it.has("designDocSchemaVersions") shouldBe true
			it.has("defaultChildrenSchemaVersion") shouldBe true
		}
	}

	"a field annotated with SerializationPolicy(Since(Filtered)) with no later ActiveField stays filtered for every version, in both regimes" {
		val insurance = InsuranceDto(
			id = "ins",
			privateInsurance = true,
			hospitalisationInsurance = true,
			ambulatoryInsurance = true,
		)
		fun JsonNode.hasAnyDeprecatedInsuranceField() =
			has("privateInsurance") || has("hospitalisationInsurance") || has("ambulatoryInsurance")

		mapperFor(version = null).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe true

		// Not yet filtered before the Since("2.9.0") threshold.
		mapperFor("2.0.0", includingLegacyFields = false).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe true
		mapperFor("2.7.0", includingLegacyFields = false).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe true

		// Filtered from 2.9.0 onwards, regardless of the legacy-compatibility flag.
		mapperFor("2.9.0", includingLegacyFields = false).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe false
		mapperFor("2.9.0", includingLegacyFields = true).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe false
		mapperFor("2.13.0", includingLegacyFields = false).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe false
		mapperFor("2.13.0", includingLegacyFields = true).toTree(insurance).hasAnyDeprecatedInsuranceField() shouldBe false
	}

	"a field annotated with @LegacyField is serialized only when no version is requested, or when legacy compatibility is explicitly requested" {
		val healthElement = HealthElementDto(id = "he", status = 7)

		// No version header: legacy mapper, field included.
		mapperFor(version = null).toTree(healthElement).has("status") shouldBe true

		// Any cardinal version without the legacy-compatibility flag: field excluded.
		mapperFor("2.0.0", includingLegacyFields = false).toTree(healthElement).has("status") shouldBe false
		mapperFor("2.13.0", includingLegacyFields = false).toTree(healthElement).has("status") shouldBe false

		// Same cardinal versions, but with the legacy-compatibility flag: field included again.
		mapperFor("2.0.0", includingLegacyFields = true).toTree(healthElement).has("status") shouldBe true
		mapperFor("2.13.0", includingLegacyFields = true).toTree(healthElement).has("status") shouldBe true
	}

	"GroupDto.status is filtered out strictly before 2.13.5, in both regimes" {
		val group = GroupDto(id = "group", status = GroupStatusDto.PAYING, designDocSchemaVersions = setOf(1))

		mapperFor(version = null).toTree(group)["status"].asText() shouldBe "PAYING"
		listOf("2.0.0", "2.7.0", "2.13.0", "2.13.4").forEach { version ->
			mapperFor(version, includingLegacyFields = false).toTree(group).has("status") shouldBe false
			mapperFor(version, includingLegacyFields = true).toTree(group).has("status") shouldBe false
		}
		listOf("2.13.5", "3.0.0-preview-5", "3.0.0").forEach { version ->
			mapperFor(version, includingLegacyFields = false).toTree(group).let {
				it["status"].asText() shouldBe "PAYING"
				// The policies of the previous versions still apply
				it.has("designDocSchemaVersions") shouldBe true
			}
			mapperFor(version, includingLegacyFields = true).toTree(group)["status"].asText() shouldBe "PAYING"
		}
		// The policies of the other DTOs are carried over to the new version
		mapperFor("2.13.5", includingLegacyFields = false).toTree(HealthElementDto(id = "he", status = 7)).has("status") shouldBe false
		mapperFor("2.13.5", includingLegacyFields = false).toTree(InsuranceDto(id = "ins", privateInsurance = true)).has("privateInsurance") shouldBe false
		mapperFor("2.13.5", includingLegacyFields = false).toTree(DocumentDto(id = "doc", mainAttachmentStoredDataSize = 123L)).has("mainAttachmentStoredDataSize") shouldBe true
	}

	"CareTeamMemberDto tags and codes are filtered out strictly before 2.17.0, in both regimes, also when nested in a HealthElementDto" {
		val member = CareTeamMemberDto(
			id = "member",
			healthcarePartyId = "hcp",
			tags = setOf(CodeStubDto(id = "CD|tag|1", type = "CD", code = "tag", version = "1")),
			codes = setOf(CodeStubDto(id = "CD|code|1", type = "CD", code = "code", version = "1")),
		)
		val healthElement = HealthElementDto(id = "he", careTeam = listOf(member))
		fun JsonNode.careTeamMember(): JsonNode = this["careTeam"][0]

		mapperFor(version = null).toTree(healthElement).careTeamMember().let {
			it.has("tags") shouldBe true
			it.has("codes") shouldBe true
		}
		listOf("2.0.0", "2.13.5", "2.16.0", "2.16.10").forEach { version ->
			listOf(false, true).forEach { includingLegacyFields ->
				mapperFor(version, includingLegacyFields).toTree(healthElement).careTeamMember().let {
					it.has("tags") shouldBe false
					it.has("codes") shouldBe false
					// The other fields of the member are still serialized
					it["healthcarePartyId"].asText() shouldBe "hcp"
				}
			}
		}
		listOf("2.17.0", "3.0.0").forEach { version ->
			listOf(false, true).forEach { includingLegacyFields ->
				mapperFor(version, includingLegacyFields).toTree(healthElement).careTeamMember().let {
					it["tags"][0]["id"].asText() shouldBe "CD|tag|1"
					it["codes"][0]["id"].asText() shouldBe "CD|code|1"
				}
			}
		}
		// The HealthElementDto's own tags and codes are not affected by the CareTeamMemberDto policy
		mapperFor("2.16.0").toTree(
			HealthElementDto(id = "he", tags = setOf(CodeStubDto(id = "CD|tag|1")), codes = setOf(CodeStubDto(id = "CD|code|1"))),
		).let {
			it.has("tags") shouldBe true
			it.has("codes") shouldBe true
		}
	}

	"CodeStubDto annotationId is filtered out strictly before 2.19.0, in both regimes, also when nested in another DTO" {
		val tag = CodeStubDto(id = "CD|tag|1", type = "CD", code = "tag", version = "1", annotationId = "annotation")
		val healthElement = HealthElementDto(id = "he", tags = setOf(tag))
		fun JsonNode.tag(): JsonNode = this["tags"][0]

		mapperFor(version = null).toTree(healthElement).tag()["annotationId"].asText() shouldBe "annotation"
		listOf("2.0.0", "2.17.0", "2.18.0", "2.18.10").forEach { version ->
			listOf(false, true).forEach { includingLegacyFields ->
				mapperFor(version, includingLegacyFields).toTree(healthElement).tag().let {
					it.has("annotationId") shouldBe false
					// The other fields of the stub are still serialized
					it["id"].asText() shouldBe "CD|tag|1"
				}
			}
		}
		listOf("2.19.0", "3.0.0").forEach { version ->
			listOf(false, true).forEach { includingLegacyFields ->
				mapperFor(version, includingLegacyFields).toTree(healthElement).tag()["annotationId"].asText() shouldBe "annotation"
			}
		}
	}

	"CodeStubDto label stays a legacy field from 2.19.0" {
		val tag = CodeStubDto(id = "CD|tag|1", label = mapOf("en" to "Tag"))
		listOf("2.18.0", "2.19.0").forEach { version ->
			mapperFor(version, includingLegacyFields = false).toTree(tag).has("label") shouldBe false
			mapperFor(version, includingLegacyFields = true).toTree(tag)["label"]["en"].asText() shouldBe "Tag"
		}
	}
})
