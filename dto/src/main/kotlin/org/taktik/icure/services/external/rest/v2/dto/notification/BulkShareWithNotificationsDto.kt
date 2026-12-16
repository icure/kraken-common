package org.taktik.icure.services.external.rest.v2.dto.notification

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import org.taktik.icure.dto.annotations.filtering.ActiveField
import org.taktik.icure.services.external.rest.v2.dto.requests.BulkShareOrUpdateMetadataParamsDto

/**
 * Requests to share entities or to update their shared metadata, with the data owners to notify of the change of each
 * entity.
 * The server can't identify the data owners that access an entity only through anonymous delegations, so the writer
 * names them: their subscriptions receive the event for an entity even though the server can't verify their access.
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = false)
data class BulkShareWithNotificationsDto(
	/**
	 * The share or shared metadata update requests.
	 */
	@param:Schema(required = true)
	@ActiveField val request: BulkShareOrUpdateMetadataParamsDto,
	/**
	 * Ids of the data owners to notify of the change of each entity, by entity id, in addition to the subscribers that the
	 * server can identify as having access to the entity. They are only used to publish the event, and are not stored.
	 */
	@ActiveField val dataOwnersToNotify: Map<String, Set<String>> = emptyMap(),
)
