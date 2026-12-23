package org.taktik.icure.config

import org.taktik.icure.entities.Agenda
import org.taktik.icure.entities.CalendarItem
import org.taktik.icure.entities.CalendarItemType
import org.taktik.icure.entities.EntityReference
import org.taktik.icure.entities.Tarification
import org.taktik.icure.entities.base.Code
import org.taktik.icure.validation.EntityIdValidation
import kotlin.reflect.KClass

/**
 * Security and validation options that can vary between applications.
 *
 * Currently only builtin configurations are supported ([StandardSecurityAndValidationConfiguration] and
 * [LegacySecurityAndValidationConfiguration]), in the future each application will be able to configure part of its
 * requirements.
 */
interface SecurityAndValidationConfiguration {
	/**
	 * How the ids of new entities are validated.
	 */
	val entityIdValidation: EntityIdValidationConfiguration

	/**
	 * If true, a calendar item created without an hcpId gets the healthcare party of the user of its agenda.
	 */
	val fillMissingCalendarItemHcpIdFromAgenda: Boolean

	/**
	 * If true, a health element created or modified without a healthElementId gets a new random one.
	 */
	val fillMissingHealthElementId: Boolean

	/**
	 * If true, a user can't get a login equal to the email of another user of the same group, nor an email equal to the
	 * login of another user of the same group, since the login lookup searches a typed string in both fields.
	 * Logins and emails are always unique within their own field.
	 * Mobile phones are never compared.
	 */
	val crossFieldIdentifierUniqueness: Boolean

	/**
	 * If true, users of the group can log in with their mobile phone, and every lookup of a user by identifier also
	 * searches mobile phones. Otherwise a mobile phone is only a contact field (verification, SMS), never used to find
	 * a user. Mobile phones are never unique, so users may share one in any case (ADR 12, decision 10).
	 */
	val mobilePhoneLogin: Boolean
}

/**
 * The configuration for applications without specific requirements.
 */
open class StandardSecurityAndValidationConfiguration : SecurityAndValidationConfiguration {
	override val entityIdValidation: EntityIdValidationConfiguration = EntityIdValidationConfiguration(
		defaultMode = EntityIdValidation.Mode.NO_FORBIDDEN_CHARACTERS,
	)

	override val fillMissingCalendarItemHcpIdFromAgenda: Boolean = false

	override val fillMissingHealthElementId: Boolean = false

	override val crossFieldIdentifierUniqueness: Boolean = true

	override val mobilePhoneLogin: Boolean = false
}

/**
 * The configuration for applications that still rely on behaviours that [StandardSecurityAndValidationConfiguration]
 * doesn't allow: creating some entities with ids that don't pass its validation, and the automatic filling of the
 * hcpId of calendar items and of the healthElementId of health elements.
 */
open class LegacySecurityAndValidationConfiguration : SecurityAndValidationConfiguration {
	override val entityIdValidation: EntityIdValidationConfiguration = EntityIdValidationConfiguration(
		defaultMode = EntityIdValidation.Mode.NO_FORBIDDEN_CHARACTERS,
		modeByEntityClass = listOf(
			Agenda::class,
			CalendarItem::class,
			CalendarItemType::class,
			Code::class,
			EntityReference::class,
			Tarification::class,
		).associateWith { EntityIdValidation.Mode.NONE },
	)

	override val fillMissingCalendarItemHcpIdFromAgenda: Boolean = true

	override val fillMissingHealthElementId: Boolean = true

	override val crossFieldIdentifierUniqueness: Boolean = true

	override val mobilePhoneLogin: Boolean = true
}

/**
 * Validation of the ids of new entities, per entity class.
 *
 * @param defaultMode the mode for the entity classes that are not in [modeByEntityClass].
 * @param modeByEntityClass the mode for specific entity classes, overriding [defaultMode].
 */
data class EntityIdValidationConfiguration(
	val defaultMode: EntityIdValidation.Mode,
	val modeByEntityClass: Map<KClass<*>, EntityIdValidation.Mode> = emptyMap(),
) {
	fun modeFor(entityClass: KClass<*>): EntityIdValidation.Mode =
		modeByEntityClass[entityClass] ?: defaultMode
}

/**
 * Provides the [SecurityAndValidationConfiguration] that applies to the current request.
 */
interface SecurityAndValidationConfigurationProvider {
	suspend fun getCurrentConfiguration(): SecurityAndValidationConfiguration
}
