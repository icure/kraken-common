/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.utils

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant

class InstantDeserializer : JsonDeserializer<Instant>() {
	override fun isCachable(): Boolean = true

	@Throws(IOException::class)
	override fun deserialize(jp: JsonParser, ctxt: DeserializationContext): Instant? = when {
		jp.currentToken.isNumeric -> jp.decimalValue
		jp.currentToken.isScalarValue -> BigDecimal(jp.valueAsString)
		else -> null
	}?.let { fromEpochMillis(it) }

	companion object {
		private val _1000000 = BigDecimal.valueOf(1000000)
		private val _1000 = BigDecimal.valueOf(1000)

		/**
		 * The instant at [epochMillis] milliseconds, as written by [InstantSerializer.toEpochMillis].
		 */
		fun fromEpochMillis(epochMillis: BigDecimal): Instant =
			Instant.ofEpochSecond(epochMillis.divide(_1000).toLong(), epochMillis.remainder(_1000).multiply(_1000000).toLong())
	}
}
