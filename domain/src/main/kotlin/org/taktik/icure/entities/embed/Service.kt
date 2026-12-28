/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.entities.embed

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.icure.cardinal.entities.RawJson
import org.taktik.icure.entities.base.CodeStub
import org.taktik.icure.entities.base.Extendable
import org.taktik.icure.entities.base.HasEncryptionMetadata
import org.taktik.icure.entities.base.HasIdentifier
import org.taktik.icure.entities.base.HasMedicalLocation
import org.taktik.icure.entities.base.ICureDocument
import org.taktik.icure.entities.base.LinkQualification
import org.taktik.icure.entities.base.hasDataOwnerOrDelegationKey
import org.taktik.icure.entities.utils.Base64String
import org.taktik.icure.mergers.annotations.MergeStrategyIgnore
import org.taktik.icure.mergers.annotations.MergeStrategyNotBlank
import org.taktik.icure.mergers.annotations.MergeStrategyUse
import org.taktik.icure.mergers.annotations.Mergeable
import org.taktik.icure.serializers.ServiceQualifiedLinkDeserializer
import org.taktik.icure.validation.AutoFix
import org.taktik.icure.validation.NotNull
import org.taktik.icure.validation.ValidCode
import java.util.*

/**
 * This entity represents a Service.
 * A Service is created in the course a contact. Information like temperature, blood pressure, etc. are the temporal structural element of a medical file.
 * A contact contains a series of services (acts, observations, exchanges) performed on the patient. These services can be linked to healthcare elements
 *
 * A Service conforms to a series of interfaces:
 * - StoredICureDocument
 * - Encryptable
 *
 * @property id The Id of the Service. We encourage using either a v4 UUID or a HL7 Id.
 * @property identifier The identifier of the Service.
 * @property contactId Id of the contact during which the service is provided
 * @property subContactIds List of IDs of all sub-contacts that link the service to structural elements. Only used when the Service is emitted outside its contact
 * @property plansOfActionIds List of IDs of all plans of actions (healthcare approaches) as a part of which the Service is provided. Only used when the Service is emitted outside its contact
 * @property healthElementsIds List of IDs of all healthcare elements for which the service is provided. Only used when the Service is emitted outside its contact
 * @property formIds List of Ids of all forms linked to the Service. Only used when the Service is emitted outside its contact.
 * @property secretForeignKeys The secret patient key, encrypted in the patient document, in clear here. Only used when the Service is emitted outside its contact
 * @property cryptedForeignKeys The public patient key, encrypted here for separate Crypto Actors. Only used when the Service is emitted outside its contact
 * @property delegations The delegations giving access to connected healthcare information. Only used when the Service is emitted outside its contact
 * @property encryptionKeys The contact secret encryption key used to encrypt the secured properties (like services for example), encrypted for separate Crypto Actors. Only used when the Service is emitted outside its contact
 * @property label Description / Unambiguous qualification (LOINC code) of the type of information contained in the service. Could be a code to qualify temperature, complaint, diagnostic, ...
 * @property dataClassName Deprecated : Do not use it anymore
 * @property index Used for sorting services inside an upper object (A contact, a transaction, a FHIR bundle, ...)
 * @property content Information contained in the service. Content is localized, using ISO language code as key.
 * @property textIndexes
 * @property valueDate The date (YYYYMMDDhhmmss) when the Service is noted to have started and also closes on the same date
 * @property openingDate The date (YYYYMMDDhhmmss) of the start of the Service.
 * @property closingDate The date (YYYYMMDDhhmmss) marking the end of the Service.
 * @property formId Id of the form used during the Service.
 * @property created The timestamp (unix epoch in ms) of creation of the Service, will be filled automatically if missing. Not enforced by the application server.
 * @property modified The date (unix epoch in ms) of the latest modification of the Service, will be filled automatically if missing. Not enforced by the application server.
 * @property endOfLife Soft delete (unix epoch in ms) timestamp of the object. A service is deleted by adding a new version
 * of it (in a new contact) that is only a stub: the id of the service and its endOfLife, without tags, codes or content.
 * The filters on tags and codes do not look at endOfLife, so a deleted version that keeps its tags or codes is still
 * found, while a stub is never matched and, as the latest version, hides the older ones from the filters keeping only
 * the latest version.
 * @property author The id of the User that has created this service, will be filled automatically if missing. Not enforced by the application server.
 * @property responsible The id of the HealthcareParty that is responsible for this service, will be filled automatically if missing. Not enforced by the application server.
 * @property medicalLocationId The id of the medical location where the service was recorded.
 * @property comment Text, comments on the Service provided
 * @property invoicingCodes List of invoicing codes
 * @property notes Comments - Notes recorded by a HCP about this service
 * @property qualifiedLinks Links towards related services (possibly in other contacts)
 * @property codes Codes that identify or qualify this particular service.
 * @property tags Tags that qualify the service as being member of a certain class.
 * @property encryptedSelf The encrypted fields of this service.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
@Mergeable(["id"])
data class Service(
	@param:JsonProperty("_id") override val id: String = UUID.randomUUID().toString(),
	val transactionId: String? = null, // Used when a single service had to be split into parts for technical reasons. Several services with the same non null transaction id form one single service
	override val identifier: List<Identifier> = emptyList(),
	@MergeStrategyIgnore @JsonIgnore val subContactIds: Set<String>? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val plansOfActionIds: Set<String>? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val healthElementsIds: Set<String>? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val formIds: Set<String>? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val secretForeignKeys: Set<String>? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val cryptedForeignKeys: Map<String, Set<Delegation>> = emptyMap(), // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val delegations: Map<String, Set<Delegation>> = emptyMap(), // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val encryptionKeys: Map<String, Set<Delegation>> = emptyMap(), // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val contactId: String? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyIgnore @JsonIgnore val securityMetadata: SecurityMetadata? = null, // Only used when the Service is emitted outside its contact
	@MergeStrategyNotBlank
	val label: String? = null,
	@Deprecated("Deleted in V2") val dataClassName: String? = null,
	val index: Long? = null, // Used for sorting
	val content: Map<String /* ISO language code */, Content> = emptyMap(), // Localized, in the case when the service contains a document, the document id is the SerializableValue
	@Deprecated("use encryptedSelf instead") val encryptedContent: String? = null, // Crypted (AES+base64) version of the above, deprecated, use encryptedSelf instead
	val textIndexes: Map<String, String> = emptyMap(), // Same structure as content but used for full text indexation
	@field:NotNull(autoFix = AutoFix.FUZZYNOW) val valueDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20140101235960.
	@field:NotNull(autoFix = AutoFix.FUZZYNOW) val openingDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20140101235960.
	val closingDate: Long? = null, // YYYYMMDDHHMMSS if unknown, 00, ex:20010800000000. Note that to avoid all confusion: 2015/01/02 00:00:00 is encoded as 20140101235960.
	val formId: String? = null, // Used to group logically related services - legacy, use subContacts
	@field:NotNull(autoFix = AutoFix.NOW) override val created: Long? = null,
	@field:NotNull(autoFix = AutoFix.NOW) override val modified: Long? = null,
	override val endOfLife: Long? = null,
	@field:NotNull(autoFix = AutoFix.CURRENTUSERID, applyOnModify = false) override val author: String? = null, // userId
	@field:NotNull(autoFix = AutoFix.CURRENTDATAOWNERID, applyOnModify = false) override val responsible: String? = null, // healthcarePartyId
	override val medicalLocationId: String? = null,
	val comment: String? = null,
	val status: Int? = null, // bit 0: active/inactive, bit 1: relevant/irrelevant, bit2 : present/absent, ex: 0 = active,relevant and present
	val invoicingCodes: Set<String> = emptySet(),
	val notes: List<Annotation> = emptyList(),
	@MergeStrategyUse(
		canMerge = "canMergeMapsOfMergeable({{LEFT}}.{{PROP}}, {{RIGHT}}.{{PROP}}) { a, b -> canMergeMap(a, b) }",
		merge = "mergeMapsOfMergeable({{LEFT}}.{{PROP}}, {{RIGHT}}.{{PROP}}) { a, b -> b + a }",
	)
	@param:JsonDeserialize(using = ServiceQualifiedLinkDeserializer::class)
	val qualifiedLinks: Map<LinkQualification, Map<String, String>> = emptyMap(), // Links towards related services (possibly in other contacts)
	@field:ValidCode(autoFix = AutoFix.NORMALIZECODE) override val codes: Set<CodeStub> = emptySet(), // stub object of the Code used to qualify the content of the Service
	@field:ValidCode(autoFix = AutoFix.NORMALIZECODE) override val tags: Set<CodeStub> = emptySet(), // stub object of the tag used to qualify the type of the Service
	override val encryptedSelf: String? = null,
	override val extensions: RawJson.JsonObject? = null,
	val contactCustomisedModelVersion: Int? = null, // Filled only when service is emitted as standalone, required to do proper migration on client side
) : Encryptable,
	ICureDocument<String>,
	HasMedicalLocation,
	HasIdentifier,
	Comparable<Service>,
	Extendable {

	override fun compareTo(other: Service): Int {
		if (this == other) {
			return 0
		}
		var idx = if (index != null && other.index != null) index.compareTo(other.index) else 0
		if (idx != 0) return idx
		idx = id.compareTo(other.id)
		return if (idx != 0) idx else 1
	}

	override fun withTimestamps(created: Long?, modified: Long?) = when {
		created != null && modified != null -> this.copy(created = created, modified = modified)
		created != null -> this.copy(created = created)
		modified != null -> this.copy(modified = modified)
		else -> this
	}
}

private data class ServiceWithEncryptionMetadataStub(
	override val secretForeignKeys: Set<String>,
	override val cryptedForeignKeys: Map<String, Set<Delegation>>,
	override val delegations: Map<String, Set<Delegation>>,
	override val encryptionKeys: Map<String, Set<Delegation>>,
	override val encryptedSelf: Base64String?,
	override val securityMetadata: SecurityMetadata?,
) : HasEncryptionMetadata,
	Encryptable {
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

/**
 * If the service is 'pimped' with contact information returns the service as an encryptable entity stub, allowing it
 * to be used with any [HasEncryptionMetadata] methods.
 */
fun Service.withEncryptionMetadata(): HasEncryptionMetadata? = if (
	contactId != null
) {
	ServiceWithEncryptionMetadataStub(
		secretForeignKeys = secretForeignKeys ?: emptySet(),
		cryptedForeignKeys = cryptedForeignKeys,
		delegations = delegations,
		encryptionKeys = encryptionKeys,
		encryptedSelf = encryptedSelf,
		securityMetadata = securityMetadata,
	)
} else {
	null
}

/**
 * If [this] is a pimped service works as [HasEncryptionMetadata.hasDataOwnerOrDelegationKey], else returns false.
 */
fun Service.hasDataOwnerOrDelegationKey(dataOwnerIdOrDelegationKey: String): Boolean = withEncryptionMetadata()?.hasDataOwnerOrDelegationKey(dataOwnerIdOrDelegationKey) ?: false
