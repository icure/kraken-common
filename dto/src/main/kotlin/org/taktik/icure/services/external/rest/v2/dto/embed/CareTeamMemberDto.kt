/*
 *  iCure Data Stack. Copyright (c) 2020 Taktik SA
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU Affero General Public License as
 *     published by the Free Software Foundation, either version 3 of the
 *     License, or (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful, but
 *     WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 *     Affero General Public License for more details.
 *
 *     You should have received a copy of the GNU Affero General Public
 *     License along with this program.  If not, see
 *     <https://www.gnu.org/licenses/>.
 */

package org.taktik.icure.services.external.rest.v2.dto.embed

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.icure.cardinal.entities.RawJson
import org.taktik.icure.services.external.rest.v2.dto.base.CodeStubDto
import org.taktik.icure.services.external.rest.v2.dto.base.HasCodesDto
import org.taktik.icure.services.external.rest.v2.dto.base.HasTagsDto
import org.taktik.icure.services.external.rest.v2.dto.base.ExtendableDto
import org.taktik.icure.services.external.rest.v2.dto.base.IdentifiableDto
import org.taktik.icure.services.external.rest.v2.dto.specializations.Base64StringDto
import java.io.Serializable
import org.taktik.icure.dto.annotations.filtering.ActiveField
import org.taktik.icure.dto.annotations.filtering.Omit
import org.taktik.icure.dto.annotations.filtering.SerializationPolicy
import org.taktik.icure.dto.annotations.filtering.Since

/**
 * Represents a member of a care team involved in a patient's care, linking a healthcare party with their role.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
data class CareTeamMemberDto(
	/** The unique identifier of this care team member. */
	override val id: String,
	/** Tags qualifying this care team member. */
	@SerializationPolicy(
		Since("2.0.0", Omit::class),
		Since("2.17.0", ActiveField::class),
	)
	override val tags: Set<CodeStubDto> = emptySet(),
	/** Codes qualifying this care team member. */
	@SerializationPolicy(
		Since("2.0.0", Omit::class),
		Since("2.17.0", ActiveField::class),
	)
	override val codes: Set<CodeStubDto> = emptySet(),
	/** The type of care team member (physician, specialist, or other). */
	@ActiveField val careTeamMemberType: CareTeamMemberTypeDto? = null,
	/** The identifier of the associated healthcare party. */
	@ActiveField val healthcarePartyId: String? = null,
	/** A code describing the quality or qualification of this care team member. */
	@ActiveField val quality: CodeStubDto? = null,
	/** The base64-encoded encrypted content of this care team member. */
	override val encryptedSelf: Base64StringDto? = null,
	override val extensions: RawJson.JsonObject? = null,
) : EncryptableDto,
	Serializable,
	HasTagsDto,
	HasCodesDto,
	IdentifiableDto<String>,
	ExtendableDto
