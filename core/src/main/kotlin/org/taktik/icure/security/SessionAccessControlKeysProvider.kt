package org.taktik.icure.security

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.reactor.ReactorContext
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.web.server.ServerWebExchange
import org.taktik.icure.security.SessionAccessControlKeysProvider.Companion.ACCESS_CONTROL_KEY_LENGTH_BYTES
import java.util.Base64
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

interface SessionAccessControlKeysProvider {
	companion object {
		const val ACCESS_CONTROL_KEY_LENGTH_BYTES = 16
	}

	suspend fun getAccessControlKeys(): List<ByteArray>

	/**
	 * Gives a coroutine context element that makes this provider return no access control keys,
	 * ignoring any keys sent in the request headers.
	 */
	fun contextWithoutAccessControlKeys(): CoroutineContext.Element
}

@Service
@Profile("app")
class SessionAccessControlKeysProviderImpl : SessionAccessControlKeysProvider {
	companion object {
		const val ACCESS_CONTROL_KEYS_HEADER = "Icure-Access-Control-Keys"
	}

	private object NoAccessControlKeysContext : AbstractCoroutineContextElement(Key) {
		object Key: CoroutineContext.Key<NoAccessControlKeysContext>
	}

	override suspend fun getAccessControlKeys(): List<ByteArray> =
		if (currentCoroutineContext()[NoAccessControlKeysContext.Key] != null) {
			emptyList()
		} else {
			getAccessControlKeysFromWebExchange()
				?: emptyList()
		}

	override fun contextWithoutAccessControlKeys(): CoroutineContext.Element = NoAccessControlKeysContext

	private suspend fun getAccessControlKeysFromWebExchange(): List<ByteArray>? = currentCoroutineContext()[ReactorContext]
		?.context
		?.getOrEmpty<ServerWebExchange>(ServerWebExchange::class.java)
		?.orElse(null)
		?.request
		?.headers
		?.get(ACCESS_CONTROL_KEYS_HEADER)
		?.let { values ->
			values.flatMap { value ->
				val valueBytes =
					try {
						Base64.getDecoder().decode(value)
					} catch (e: IllegalArgumentException) {
						throw IllegalArgumentException("Access control keys from headers should be encoded in Base64", e)
					}
				require(valueBytes.size % ACCESS_CONTROL_KEY_LENGTH_BYTES == 0) {
					"Access control keys should be ${valueBytes.size} long and concatenated without any separator."
				}
				valueBytes.toList().chunked(ACCESS_CONTROL_KEY_LENGTH_BYTES) { it.toByteArray() }
			}
		}
}
