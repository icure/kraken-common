package org.taktik.icure.asynclogic.base

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.taktik.icure.config.SecurityAndValidationConfiguration

/**
 * A [SecurityAndValidationConfiguration] that is loaded only the first time it is needed, and then reused.
 * Lets an operation on several entities share a single load of the configuration, without loading it at all when none
 * of the entities need it.
 */
class LazySecurityAndValidationConfiguration private constructor(
	private var load: (suspend () -> SecurityAndValidationConfiguration)?,
	@Volatile private var value: SecurityAndValidationConfiguration?,
) {
	private val mutex = Mutex()

	suspend fun get(): SecurityAndValidationConfiguration = value ?: mutex.withLock {
		value ?: checkNotNull(load) { "Configuration loader already consumed" }().also {
			value = it
			load = null
		}
	}

	companion object {
		/**
		 * @return a configuration that is loaded with [load] the first time it is needed.
		 */
		fun of(load: suspend () -> SecurityAndValidationConfiguration) = LazySecurityAndValidationConfiguration(load, null)

		/**
		 * @return a configuration that was already loaded.
		 */
		fun loaded(configuration: SecurityAndValidationConfiguration) = LazySecurityAndValidationConfiguration(null, configuration)
	}
}
