package org.taktik.icure.entities.designdoc

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import org.taktik.couchdb.entity.Attachment
import org.taktik.icure.entities.base.StoredDocument
import org.taktik.icure.entities.embed.RevisionInfo

@JsonIgnoreProperties(ignoreUnknown = true)
data class DesignDocSchema(
	@param:JsonProperty("_rev") override val rev: String?,
	@JsonIgnore
	val applicationGroupId: String,
	@JsonIgnore
	val version: Int,
	val committed: Boolean = false,
	/**
	 * The key of the outermost map is the entity name. In the inner map, the key is the view name and the value is
	 * the index of the partition where that view resides.
	 * The partition index will be 0 until the schema is committed and the indexation process is started.
	 */
	val viewsByEntity: Map<String, Map<String, Int>>,
	/**
	 * The custom views in [viewsByEntity] that do NOT include the data owner id (or secret access key) in the view key.
	 * The key of the view is the entity name, the value the name of the views.
	 */
	val viewsNotByDataOwner: Map<String, Set<String>> = emptyMap(),
	/**
	 * The key of the outermost map is the section in the form (feature, filters, legacy). Each value is a map that
	 * goes from Entity name or qualifier to the list of option selected.
	 */
	val cockpitFormChoices: Map<String, Map<String, List<String>>>,
	val customViewsVersion: Int? = null,
	@param:JsonProperty("deleted") override val deletionDate: Long? = null,
	@param:JsonProperty("_attachments") override val attachments: Map<String, Attachment>? = mapOf(),
	@param:JsonProperty("_revs_info") override val revisionsInfo: List<RevisionInfo>? = listOf(),
	@param:JsonProperty("_conflicts") override val conflicts: List<String>? = listOf(),
) : StoredDocument {

	companion object {
		private const val ID_PREFIX = "ddc"
		fun idOf(applicationGroupId: String, version: Int): String = "$ID_PREFIX:$applicationGroupId:$version"

		@JvmStatic
		@JsonCreator
		fun jsonConstructor(
			@JsonProperty("_id") id: String,
			@JsonProperty("_rev") rev: String?,
			// An empty map is not stored: a schema without views has no viewsByEntity
			viewsByEntity: Map<String, Map<String, Int>>? = null,
			committed: Boolean? = null,
			viewsNotByDataOwner: Map<String, Set<String>>? = null,
			cockpitFormChoices: Map<String, Map<String, List<String>>>? = null,
			deletionDate: Long? = null,
			customViewsVersion: Int? = null,
			@JsonProperty("_attachments") attachments: Map<String, Attachment>? = mapOf(),
			@JsonProperty("_revs_info") revisionsInfo: List<RevisionInfo>? = listOf(),
			@JsonProperty("_conflicts") conflicts: List<String>? = listOf()
		): DesignDocSchema {
			val (groupApplicationId, version) = id.split(":").let {
				require(it.size == 3) { "Invalid id for schema, should have 3 components" }
				require(it[0] == ID_PREFIX) { "Invalid id for configuration, should start with '$ID_PREFIX'" }
				requireNotNull(it[2].toIntOrNull()) { "Invalid id for schema, version must be an int" }
				it[1] to it[2].toInt()
			}
			return DesignDocSchema(
				rev = rev,
				applicationGroupId = groupApplicationId,
				version = version,
				committed = committed ?: false,
				viewsByEntity = viewsByEntity.orEmpty(),
				customViewsVersion = customViewsVersion,
				viewsNotByDataOwner = viewsNotByDataOwner.orEmpty(),
				cockpitFormChoices = cockpitFormChoices.orEmpty(),
				deletionDate = deletionDate,
				attachments = attachments,
				revisionsInfo = revisionsInfo,
				conflicts = conflicts
			)
		}
	}

	@JsonProperty("_id")
	override val id = "$ID_PREFIX:$applicationGroupId:$version"

	override fun withIdRev(
		id: String?,
		rev: String
	): DesignDocSchema {
		val (_, applicationId, version) = id?.split(":", limit = 3) ?: listOf("", applicationGroupId, "$version")
		return copy(
			rev = rev,
			applicationGroupId = applicationId,
			version = version.toInt()
		)
	}

	override fun withDeletionDate(deletionDate: Long?): DesignDocSchema = copy(deletionDate = deletionDate)
}