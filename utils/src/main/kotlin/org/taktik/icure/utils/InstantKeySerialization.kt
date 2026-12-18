package org.taktik.icure.utils

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.KeyDeserializer
import com.fasterxml.jackson.databind.SerializerProvider
import java.math.BigDecimal
import java.time.Instant

/**
 * Writes [Instant] map keys in epoch milliseconds, the same as [InstantSerializer] writes values.
 */
class InstantKeySerializer : JsonSerializer<Instant>() {
	override fun serialize(value: Instant, gen: JsonGenerator, serializers: SerializerProvider) {
		gen.writeFieldName(InstantSerializer.toEpochMillis(value).toPlainString())
	}
}

/**
 * Reads [Instant] map keys written by [InstantKeySerializer] (epoch milliseconds, the same as [InstantDeserializer]
 * reads values), or as ISO-8601 strings ([Instant.toString]).
 */
class InstantKeyDeserializer : KeyDeserializer() {
	override fun deserializeKey(key: String, ctxt: DeserializationContext): Instant =
		key.toBigDecimalOrNull()?.let(InstantDeserializer::fromEpochMillis) ?: Instant.parse(key)
}
