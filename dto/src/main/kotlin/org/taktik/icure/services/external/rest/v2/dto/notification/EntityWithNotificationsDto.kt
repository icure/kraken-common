package org.taktik.icure.services.external.rest.v2.dto.notification

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import org.taktik.icure.dto.annotations.filtering.ActiveField

/**
 * An entity to create, modify, delete or undelete, with the data owners to notify of the change.
 * The server can't identify the data owners that access an entity only through anonymous delegations, so the writer
 * names them: their subscriptions receive the event for this entity even though the server can't verify their access.
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = false)
data class EntityWithNotificationsDto<T>(
	/**
	 * The entity to create or modify, or the id and revision of the entity to delete or undelete.
	 */
	@param:Schema(required = true)
	@ActiveField val entity: T,
	/**
	 * Ids of the data owners to notify of the change, in addition to the subscribers that the server can identify as
	 * having access to the entity. They are only used to publish the event, and are not stored.
	 */
	@ActiveField val dataOwnersToNotify: Set<String> = emptySet(),
)
