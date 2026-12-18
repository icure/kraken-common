package org.taktik.icure.config

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.taktik.icure.entities.Agenda
import org.taktik.icure.entities.CalendarItem
import org.taktik.icure.entities.CalendarItemType
import org.taktik.icure.entities.EntityReference
import org.taktik.icure.entities.Patient
import org.taktik.icure.entities.Tarification
import org.taktik.icure.entities.base.Code
import org.taktik.icure.validation.EntityIdValidation

class SecurityAndValidationConfigurationTest : StringSpec({
	val entitiesWithLegacyIds = listOf(
		Agenda::class,
		CalendarItem::class,
		CalendarItemType::class,
		Code::class,
		EntityReference::class,
		Tarification::class,
	)

	"the standard configuration should check forbidden characters in the ids of all entities" {
		(entitiesWithLegacyIds + Patient::class).forEach {
			StandardSecurityAndValidationConfiguration().entityIdValidation.modeFor(it) shouldBe
				EntityIdValidation.Mode.NO_FORBIDDEN_CHARACTERS
		}
	}

	"the legacy configuration should only skip the validation of the ids of the entities that need it" {
		entitiesWithLegacyIds.forEach {
			LegacySecurityAndValidationConfiguration().entityIdValidation.modeFor(it) shouldBe EntityIdValidation.Mode.NONE
		}
		LegacySecurityAndValidationConfiguration().entityIdValidation.modeFor(Patient::class) shouldBe
			EntityIdValidation.Mode.NO_FORBIDDEN_CHARACTERS
	}

	"only the legacy configuration should fill missing values: hcpId of calendar items and healthElementId of health elements" {
		StandardSecurityAndValidationConfiguration().fillMissingCalendarItemHcpIdFromAgenda shouldBe false
		LegacySecurityAndValidationConfiguration().fillMissingCalendarItemHcpIdFromAgenda shouldBe true
		StandardSecurityAndValidationConfiguration().fillMissingHealthElementId shouldBe false
		LegacySecurityAndValidationConfiguration().fillMissingHealthElementId shouldBe true
	}
})
