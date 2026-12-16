package org.taktik.icure.entities

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.AnnotationIntrospector
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.cfg.MapperConfig
import com.fasterxml.jackson.databind.introspect.Annotated
import com.fasterxml.jackson.databind.introspect.JacksonAnnotationIntrospector
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.fasterxml.jackson.module.kotlin.readValue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

// Keeps the explicitly ignored properties of the class but drops ignoreUnknown, as if it was removed from the entity
private class NoIgnoreUnknownIntrospector : JacksonAnnotationIntrospector() {
	override fun findPropertyIgnoralByName(config: MapperConfig<*>?, a: Annotated?): JsonIgnoreProperties.Value =
		super.findPropertyIgnoralByName(config, a).withoutIgnoreUnknown()
}

class PatientJsonTest :
	StringSpec({
		fun mapper(introspector: AnnotationIntrospector = JacksonAnnotationIntrospector()) = ObjectMapper()
			.setAnnotationIntrospector(introspector)
			.registerModule(
				KotlinModule.Builder()
					.configure(KotlinFeature.NullIsSameAsDefault, true)
					.configure(KotlinFeature.NullToEmptyCollection, true)
					.configure(KotlinFeature.NullToEmptyMap, true)
					.build(),
			)

		val mapper = mapper()
		val strictMapper = mapper(NoIgnoreUnknownIntrospector())

		"isValidForStore should not be serialized" {
			val json = mapper.readTree(mapper.writeValueAsString(Patient(id = "p", firstName = "John")))
			json.has("validForStore") shouldBe false
			json.has("isValidForStore") shouldBe false
			json["firstName"].asText() shouldBe "John"
		}

		"Deserialization should succeed regardless of validForStore being in the input" {
			listOf(mapper, strictMapper).forEach { m ->
				m.readValue<Patient>("""{ "_id": "p", "firstName": "John" }""") shouldBe Patient(id = "p", firstName = "John")
				m.readValue<Patient>("""{ "_id": "p", "firstName": "John", "validForStore": false }""") shouldBe Patient(id = "p", firstName = "John")
			}
		}

		"Strict mapper should still reject other unknown properties" {
			shouldThrow<UnrecognizedPropertyException> {
				strictMapper.readValue<Patient>("""{ "_id": "p", "somethingUnknown": 1 }""")
			}
		}
	})
