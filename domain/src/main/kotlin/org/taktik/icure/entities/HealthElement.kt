/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.entities

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.icure.cardinal.entities.RawJson
import jakarta.validation.Valid
import org.taktik.couchdb.entity.Attachment
import org.taktik.icure.entities.base.CodeStub
import org.taktik.icure.entities.base.Extendable
import org.taktik.icure.entities.base.HasEncryptionMetadata
import org.taktik.icure.entities.base.HasMedicalLocation
import org.taktik.icure.entities.base.StoredICureDocument
import org.taktik.icure.entities.embed.Annotation
import org.taktik.icure.entities.embed.CareTeamMember
import org.taktik.icure.entities.embed.Delegation
import org.taktik.icure.entities.embed.Encryptable
import org.taktik.icure.entities.embed.Episode
import org.taktik.icure.entities.base.CustomisableBuiltinRoot
import org.taktik.icure.entities.embed.HealthElementAsserter
import org.taktik.icure.entities.embed.HealthElementQualifiedLink
import org.taktik.icure.entities.embed.Identifier
import org.taktik.icure.entities.embed.Laterality
import org.taktik.icure.entities.embed.PlanOfAction
import org.taktik.icure.entities.embed.RevisionInfo
import org.taktik.icure.entities.embed.SecurityMetadata
import org.taktik.icure.mergers.annotations.MergeStrategyMax
import org.taktik.icure.mergers.annotations.MergeStrategyMin
import org.taktik.icure.mergers.annotations.MergeStrategyUse
import org.taktik.icure.mergers.annotations.Mergeable
import org.taktik.icure.validation.AutoFix
import org.taktik.icure.validation.NotNull
import org.taktik.icure.validation.ValidCode

/**
 * A Healthcare Element
 *
 * This entity is a root level object. It represents a healthcare element. It is serialized in JSON and saved in the underlying CouchDB database.
 *
 * A healthcare element is a patient centric representation of a healthcare problem.
 * The healthcare element embeds the patient's view of their own health problem. It evolves over time in its name/label and characteristics.
 * For example, a healthcare element that had been initially labelled “headache” by a patient, might evolve into a “migraine” after a consultation with a physician.
 * The new and the old version of the healthcare element share the same healthElementId if they represent an evolution of the same problem.
 *
 * A healthcare element is a central element in the organisation of the electronic health record. All sorts of services (biometrics, technical acts, diagnosis, lab requests, results, ...) will be linked to it.
 * Healthcare elements are used to filter the data inside a medical file in a meaningful way.
 *
 * A Healthcare Element conforms to a series of interfaces:
 *
 * - StoredICureDocument
 * - Encryptable
 *
 * @property id The Id of the healthcare element. We encourage using either a v4 UUID or a HL7 Id.
 * @property rev The revision of the patient in the database, used for conflict management / optimistic locking.
 * @property healthElementId The logical id of the healthcare element, used to link together different versions of the same healthcare element. We encourage using either a v4 UUID or a HL7 Id.
 * @property created The timestamp (unix epoch in ms) of creation of the healthcare element, will be filled automatically if missing. Not enforced by the application server.
 * @property modified The date (unix epoch in ms) of latest modification of the healthcare element, will be filled automatically if missing. Not enforced by the application server.
 * @property author The id of the User that has created this healthcare element, will be filled automatically if missing. Not enforced by the application server.
 * @property responsible The id of the HealthcareParty that is responsible for this healthcare element, will be filled automatically if missing. Not enforced by the application server.
 * @property medicalLocationId The id of the medical location where the healthcare element is recorded
 * @property tags Tags that qualify the healthcare element as a member of a certain class.
 * @property codes Codes that identify or qualify this particular healthcare element.
 * @property endOfLife Soft delete (unix epoch in ms) timestamp of the object.
 * @property deletionDate Hard delete (unix epoch in ms) timestamp of the object.
 * @property valueDate The date (unix epoch in ms) when the healthcare element is noted to have started and also closes on the same date
 * @property openingDate The date (unix epoch in ms) of the start of the healthcare element.
 * @property closingDate The date (unix epoch in ms) marking the end of the healthcare element.
 * @property descr Description of the healthcare element.
 * @property note A text note (can be confidential, encrypted by default).
 * @property relevant If the healthcare element is relevant or not (Set relevant by default).
 * @property idOpeningContact Id of the opening contact when the healthcare element was created.
 * @property idClosingContact Id of the closing contact for the healthcare element.
 * @property idService Id of the service when a service is used to create a healthcare element.
 * @property status bit 0: active/inactive, bit 1: relevant/irrelevant, bit 2 : present/absent, ex: 0 = active,relevant and present
 * @property laterality Left or Right dominance/preference.
 * @property plansOfAction List of healthcare approaches.
 * @property episodes List of episodes of occurrences of the healthcare element.
 * @property careTeam List of care team members assigned for the healthcare element.
 * @property qualifiedLinks Directed links towards related healthcare elements. Links should be created in a single
 * direction: the reverse link can be found through a view. This field is indexed by views and must stay in clear text
 * (it must not be part of the encrypted fields).
 * @property asserters The parties (0..*) asserting that the patient has this healthcare element, i.e. on whose word
 * the healthcare element is held to be true. Each entry names its party either by a reference to a record stored in
 * this instance or by a business identifier issued by another system. Unlike [qualifiedLinks], which must stay in clear
 * text because views index it, this field is encrypted: it belongs in [encryptedSelf].
 * @property delegations The delegations giving access to all connected healthcare information.
 * @property encryptionKeys The patient secret encryption key used to encrypt the secured properties (like note for example), encrypted for separate Crypto Actors.
 * @property encryptedSelf The encrypted fields of this healthcare element.
 *
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
@Mergeable(["id"])
data class HealthElement(
	@param:JsonProperty("_id") override val id: String,
	@param:JsonProperty("_rev") override val rev: String? = null,
	val identifiers: List<Identifier> = emptyList(),
	@field:NotNull(autoFix = AutoFix.NOW) override val created: Long? = null,
	@field:NotNull(autoFix = AutoFix.NOW) override val modified: Long? = null,
	@field:NotNull(autoFix = AutoFix.CURRENTUSERID, applyOnModify = false) override val author: String? = null,
	@field:NotNull(autoFix = AutoFix.CURRENTDATAOWNERID, applyOnModify = false) override val responsible: String? = null,
	override val medicalLocationId: String? = null,
	@field:ValidCode(autoFix = AutoFix.NORMALIZECODE) override val tags: Set<CodeStub> = emptySet(),
	@field:ValidCode(autoFix = AutoFix.NORMALIZECODE) override val codes: Set<CodeStub> = emptySet(),
	override val endOfLife: Long? = null,
	@param:JsonProperty("deleted") override val deletionDate: Long? = null,

	// Several versions of the same healthcare element share the same healthElementId while having different ids.
	// Filled automatically if missing only if SecurityAndValidationConfiguration.fillMissingHealthElementId is true.
	val healthElementId: String? = null,
	// Usually one of the following is used (either valueDate or openingDate and closingDate)
	@MergeStrategyMin
	@field:NotNull(autoFix = AutoFix.FUZZYNOW)
	val valueDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20150101235960.
	@MergeStrategyMin
	@field:NotNull(autoFix = AutoFix.FUZZYNOW)
	val openingDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20150101235960.
	@MergeStrategyMax
	val closingDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20150101235960.
	val descr: String? = null,
	val note: String? = null,
	val notes: List<Annotation> = emptyList(),
	val relevant: Boolean = true,
	val idOpeningContact: String? = null,
	val idClosingContact: String? = null,
	val idService: String? = null, // When a service is used to create the healthElement
	val status: Int = 0, // bit 0: active/inactive, bit 1: relevant/irrelevant, bit 2 : present/absent, ex: 0 = active,relevant and present
	val laterality: Laterality? = null,
	@field:Valid val plansOfAction: List<PlanOfAction> = emptyList(),
	@field:Valid val episodes: List<Episode> = emptyList(),
	@field:Valid val careTeam: List<CareTeamMember> = emptyList(),
	val qualifiedLinks: List<HealthElementQualifiedLink> = emptyList(),
	@MergeStrategyUse(
		canMerge = "true",
		merge = "mergeListsDistinct({{LEFT}}.{{PROP}}, {{RIGHT}}.{{PROP}})",
		imports = ["org.taktik.icure.entities.utils.MergeUtil.mergeListsDistinct"],
	)
	@field:JsonInclude(JsonInclude.Include.NON_EMPTY)
	val asserters: List<HealthElementAsserter> = emptyList(),

	override val secretForeignKeys: Set<String> = emptySet(),
	override val cryptedForeignKeys: Map<String, Set<Delegation>> = emptyMap(),
	override val delegations: Map<String, Set<Delegation>> = emptyMap(),
	override val encryptionKeys: Map<String, Set<Delegation>> = emptyMap(),
	override val encryptedSelf: String? = null,
	override val securityMetadata: SecurityMetadata? = null,
	@param:JsonProperty("_attachments") override val attachments: Map<String, Attachment>? = null,
	@param:JsonProperty("_revs_info") override val revisionsInfo: List<RevisionInfo>? = null,
	@param:JsonProperty("_conflicts") override val conflicts: List<String>? = null,

	override val extensions: RawJson.JsonObject? = null,
	override val customisedTypeId: String? = null,
	override val customisedModelVersion: Int? = null,
) : StoredICureDocument,
	HasMedicalLocation,
	HasEncryptionMetadata,
	Encryptable,
	CustomisableBuiltinRoot,
	Extendable {
	override fun withIdRev(id: String?, rev: String) = if (id != null) this.copy(id = id, rev = rev) else this.copy(rev = rev)
	override fun withDeletionDate(deletionDate: Long?) = this.copy(deletionDate = deletionDate)
	override fun withTimestamps(created: Long?, modified: Long?) = when {
		created != null && modified != null -> this.copy(created = created, modified = modified)
		created != null -> this.copy(created = created)
		modified != null -> this.copy(modified = modified)
		else -> this
	}
	override fun withEncryptionMetadata(
		secretForeignKeys: Set<String>,
		cryptedForeignKeys: Map<String, Set<Delegation>>,
		delegations: Map<String, Set<Delegation>>,
		encryptionKeys: Map<String, Set<Delegation>>,
		securityMetadata: SecurityMetadata?
	) = copy(
		secretForeignKeys = secretForeignKeys,
		cryptedForeignKeys = cryptedForeignKeys,
		delegations = delegations,
		encryptionKeys = encryptionKeys,
		securityMetadata = securityMetadata
	)
}
