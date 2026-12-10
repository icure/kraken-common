package org.taktik.icure.entities.designdoc

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.fasterxml.jackson.module.kotlin.readValue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.taktik.icure.serialization.IcureDomainObjectMapper

class DesignDocSchemaSerializationTest :
	StringSpec({
		val mapper = IcureDomainObjectMapper.new()

		"DesignDocSchema should be preserved through a serialization round-trip" {
			val schema = DesignDocSchema(
				rev = "1-abc",
				applicationGroupId = "app-group",
				version = 3,
				committed = true,
				viewsByEntity = mapOf(
					"Patient" to mapOf("by_custom_key" to 1, "by_data_owner_custom" to 0),
					"Contact" to mapOf("by_date" to 2),
				),
				viewsNotByDataOwner = mapOf(
					"Patient" to setOf("by_custom_key"),
					"Contact" to setOf("by_date"),
				),
				customViewsVersion = 7,
				cockpitFormChoices = emptyMap(),
				deletionDate = 1234L,
			)
			mapper.readValue<DesignDocSchema>(mapper.writeValueAsString(schema)) shouldBe schema
		}

		// design-doc-manager stores the schemas with an ObjectMapper that omits empty values
		val nonEmptyMapper = ObjectMapper()
			.registerModule(KotlinModule.Builder().configure(KotlinFeature.NullIsSameAsDefault, true).build())
			.setDefaultPropertyInclusion(JsonInclude.Include.NON_EMPTY)

		listOf("IcureDomainObjectMapper" to mapper, "a NON_EMPTY ObjectMapper" to nonEmptyMapper).forEach { (mapperName, m) ->
			"A DesignDocSchema without views should be preserved through a serialization round-trip with $mapperName" {
				val schema = DesignDocSchema(
					rev = "1-abc",
					applicationGroupId = "app-group",
					version = 1,
					viewsByEntity = emptyMap(),
					cockpitFormChoices = emptyMap(),
				)
				m.readValue<DesignDocSchema>(m.writeValueAsString(schema)) shouldBe schema
			}

			"committed should be read from its serialized property name with $mapperName" {
				val json = m.writeValueAsString(
					DesignDocSchema(
						rev = null,
						applicationGroupId = "app-group",
						version = 2,
						committed = true,
						viewsByEntity = mapOf("Patient" to mapOf("all" to 0)),
						cockpitFormChoices = emptyMap(),
					),
				)
				m.readTree(json)["committed"].asBoolean() shouldBe true
				m.readValue<DesignDocSchema>(json).committed shouldBe true
				m.readValue<DesignDocSchema>("""{"_id": "ddc:app-group:2", "viewsByEntity": {}}""").committed shouldBe false
			}
		}

		"viewsNotByDataOwner should be read from its serialized property name" {
			val json = mapper.writeValueAsString(
				DesignDocSchema(
					rev = null,
					applicationGroupId = "app-group",
					version = 0,
					viewsByEntity = mapOf("Patient" to mapOf("by_custom_key" to 0)),
					viewsNotByDataOwner = mapOf("Patient" to setOf("by_custom_key")),
					cockpitFormChoices = emptyMap(),
				),
			)
			mapper.readTree(json).has("viewsNotByDataOwner") shouldBe true
			mapper.readValue<DesignDocSchema>(json).viewsNotByDataOwner shouldBe mapOf("Patient" to setOf("by_custom_key"))
		}
	})
