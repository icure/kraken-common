package org.taktik.icure.asynclogic.base

import org.taktik.couchdb.entity.Revisionable
import org.taktik.icure.config.SecurityAndValidationConfiguration
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.validation.EntityIdValidation
import org.taktik.icure.validation.aspect.Fixer

abstract class AutoFixableLogic<E : Revisionable<String>>(
	private val fixer: Fixer,
	protected open val securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
) {

	/**
	 * Checks that [entity] can be created: it has no revision, and its id is valid according to the id validation
	 * mode configured for its class in the current [SecurityAndValidationConfiguration].
	 */
	protected suspend fun checkValidityForCreation(entity: E) =
		checkValidityForCreation(entity, securityAndValidationConfigurationProvider.getCurrentConfiguration())

	/**
	 * Checks that [entity] can be created: it has no revision, and its id is valid according to the id validation
	 * mode configured for its class in [configuration].
	 * Use this variant when the entity is not created in the current group, as the configuration may vary between
	 * groups.
	 */
	protected fun checkValidityForCreation(entity: E, configuration: SecurityAndValidationConfiguration) {
		if (entity.rev != null) {
			throw IllegalArgumentException("An entity with a non-null revision is not valid for creation")
		}
		EntityIdValidation.checkValidForCreation(entity.id, configuration.entityIdValidation.modeFor(entity::class))
	}

	/**
	 * Applies autofix on a [doc] of type [E], automatically filling the null parameters according to the auto-fixing
	 * configuration provided in the entity class and then applies to it the function [next].
	 * Each class parameter that is annotated with an annotation that has the autofix parameter, will be set to a
	 * default value based on the strategy defined in the [fixer].
	 *
	 * @param doc an [E] to autofix.
	 * @param isCreate true if the fix is for a create operation or not.
	 * @param next a suspend function that takes as input the auto-fixed document [E] and returns an [R].
	 * @return the output [R] of next.
	 */
	protected suspend fun <R> fix(doc: E, isCreate: Boolean, next: suspend (doc: E) -> R): R = next(fix(doc, isCreate))

	/**
	 * Applies autofix on a [doc] of type [E], see the variant with the configuration.
	 *
	 * @param doc an [E] to autofix.
	 * @param isCreate true if the fix is for a create operation or not.
	 * @return an auto-fixed [E].
	 */
	protected suspend fun fix(doc: E, isCreate: Boolean): E = fix(doc, isCreate, lazyCurrentConfiguration())

	/**
	 * Applies autofix on a [doc] of type [E], automatically filling the null parameters according to the auto-fixing
	 * configuration provided in the entity class.
	 * Each class parameter that is annotated with an annotation that has the autofix parameter, will be set to a
	 * default value based on the strategy defined in the [fixer].
	 * Can be overridden to apply additional fixes specific to [E], which may depend on the [configuration].
	 *
	 * @param doc an [E] to autofix.
	 * @param isCreate true if the fix is for a create operation or not.
	 * @param configuration the configuration of the group where [doc] is created or modified. Operations on several
	 * entities should share the same instance, so that the configuration is loaded at most once.
	 * @return an auto-fixed [E].
	 */
	protected open suspend fun fix(doc: E, isCreate: Boolean, configuration: LazySecurityAndValidationConfiguration): E =
		fixer.fix(doc, isCreate)

	/**
	 * @return the configuration of the current group, loaded only if needed.
	 */
	protected fun lazyCurrentConfiguration(): LazySecurityAndValidationConfiguration =
		LazySecurityAndValidationConfiguration.of(securityAndValidationConfigurationProvider::getCurrentConfiguration)
}
