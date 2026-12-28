/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.services.external.rest.v2.controllers.core

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.reactor.mono
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType.APPLICATION_JSON_VALUE
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import org.taktik.couchdb.DocIdentifier
import org.taktik.couchdb.entity.ComplexKey
import org.taktik.couchdb.entity.IdAndRev
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asyncservice.MessageService
import org.taktik.icure.cache.ReactorCacheInjector
import org.taktik.icure.config.SharedPaginationConfig
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.Message
import org.taktik.icure.entities.conflicts.ConflictResolutionStrategy
import org.taktik.icure.pagination.PaginatedFlux
import org.taktik.icure.pagination.asPaginatedFlux
import org.taktik.icure.pagination.mapElements
import org.taktik.icure.services.external.rest.v2.dto.IcureStubDto
import org.taktik.icure.services.external.rest.v2.dto.IdWithRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsAndRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsDto
import org.taktik.icure.services.external.rest.v2.dto.MessageDto
import org.taktik.icure.services.external.rest.v2.dto.MessagesReadStatusUpdate
import org.taktik.icure.services.external.rest.v2.dto.PaginatedList
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionRequestDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionResultDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionStrategyDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.MergeResultDto
import org.taktik.icure.services.external.rest.v2.dto.couchdb.DocIdentifierDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import org.taktik.icure.services.external.rest.v2.dto.filter.chain.FilterChain
import org.taktik.icure.services.external.rest.v2.dto.notification.BulkRequestWithNotificationsDto
import org.taktik.icure.services.external.rest.v2.dto.notification.BulkShareWithNotificationsDto
import org.taktik.icure.services.external.rest.v2.dto.notification.EntityWithNotificationsDto
import org.taktik.icure.services.external.rest.v2.dto.requests.BulkShareOrUpdateMetadataParamsDto
import org.taktik.icure.services.external.rest.v2.dto.requests.EntityBulkShareResultDto
import com.icure.cardinal.customentities.config.StandardRootEntitiesExtensionConfig
import com.icure.cardinal.customentities.util.CachedCustomEntitiesConfigurationProvider
import com.icure.cardinal.customentities.util.ExtendableBuiltinEntityValidatorMapperConfigsProvider
import com.icure.cardinal.errorreporting.MapperScopePathProvider
import org.taktik.icure.entities.dao.IdWithValue
import org.taktik.icure.pagination.PaginationElement
import org.taktik.icure.services.external.rest.v2.dto.dao.IdWithValueDto
import org.taktik.icure.services.external.rest.v2.dto.filter.CustomFilterDto
import org.taktik.icure.services.external.rest.v2.mapper.IdWithRevV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.MessageV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.MappersWithCustomExtensions.mapFromDtoWithExtension
import org.taktik.icure.services.external.rest.v2.mapper.StubV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionStrategyV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.MergeResultV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.couchdb.DocIdentifierV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.dao.IdWithValueV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterChainV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.MessageCustomFilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.EntityShareOrMetadataUpdateRequestV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.MessageBulkShareResultV2Mapper
import org.taktik.icure.services.external.rest.v2.utils.paginatedList
import org.taktik.icure.utils.FuzzyValues
import org.taktik.icure.utils.JsonString
import org.taktik.icure.utils.injectCachedReactorContext
import org.taktik.icure.utils.injectReactorContext
import org.taktik.icure.utils.orThrow
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

@RestController("messageControllerV2")
@Profile("app")
@RequestMapping("/rest/v2/message")
@Tag(name = "message")
class MessageController(
	private val messageService: MessageService,
	private val sessionLogic: SessionInformationProvider,
	private val messageV2Mapper: MessageV2Mapper,
	private val objectMapper: ObjectMapper,
	private val bulkShareResultV2Mapper: MessageBulkShareResultV2Mapper,
	private val entityShareOrMetadataUpdateRequestV2Mapper: EntityShareOrMetadataUpdateRequestV2Mapper,
	private val filterChainV2Mapper: FilterChainV2Mapper,
	private val filterV2Mapper: FilterV2Mapper,
	private val docIdentifierV2Mapper: DocIdentifierV2Mapper,
	private val reactorCacheInjector: ReactorCacheInjector,
	private val idWithRevV2Mapper: IdWithRevV2Mapper,
	private val stubV2Mapper: StubV2Mapper,
	private val paginationConfig: SharedPaginationConfig,
	private val conflictResolutionV2Mapper: ConflictResolutionV2Mapper,
	private val mergeResultV2Mapper: MergeResultV2Mapper,
	private val conflictResolutionStrategyV2Mapper: ConflictResolutionStrategyV2Mapper,
	private val customEntitiesConfigurationProvider: CachedCustomEntitiesConfigurationProvider,
	private val scopePathProvider: MapperScopePathProvider,
	private val builtinValidationConfigsProvider: ExtendableBuiltinEntityValidatorMapperConfigsProvider,
	private val messageCustomFilterV2Mapper: MessageCustomFilterV2Mapper,
	private val idWithValueV2Mapper: IdWithValueV2Mapper
) {
	companion object {
		private val logger = LoggerFactory.getLogger(this::class.java)
	}

	private suspend fun MessageDto.toDomain(): Message =
		mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::message,
			messageV2Mapper::map,
			scopePathProvider.getScopePathFor("Message"),
			builtinValidationConfigsProvider,
		)

	private suspend fun List<MessageDto>.toDomain(): List<Message> =
		mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::message,
			messageV2Mapper::map,
			scopePathProvider.getScopePathFor("Message"),
			builtinValidationConfigsProvider,
		)

	private fun Message.toDto(): MessageDto = messageV2Mapper.map(this)
	private fun Flow<Message>.toDto(): Flow<MessageDto> = map { it.toDto() }
	@JvmName("toDtoPagination")
	private fun Flow<PaginationElement>.toDto(): Flow<PaginationElement> = mapElements<Message, MessageDto> { it.toDto() }
	private fun toDtoLambda(): (Message) -> MessageDto = { it.toDto() }

	@Operation(summary = "Creates a Message")
	@PostMapping
	fun createMessage(
		@RequestBody messageDto: MessageDto,
	): Mono<MessageDto> = mono {
		messageService.createMessage(messageDto.toDomain()).toDto()
	}

	@Operation(summary = "Create a message and notify the given data owners")
	@PostMapping("/withNotifications")
	fun createMessageWithNotifications(
		@RequestBody message: EntityWithNotificationsDto<MessageDto>,
	): Mono<MessageDto> = mono {
		messageService.createMessage(
			message.entity.toDomain(),
			message.notify
		).toDto()
	}

	@Operation(summary = "Creates a batch of Message")
	@PostMapping("/batch")
	fun createMessages(
		@RequestBody messageDtos: List<MessageDto>,
	): Flux<MessageDto> = flow {
		emitAll(
			messageService
				.createMessages(messageDtos.toDomain())
				.toDto()
		)
	}.injectReactorContext()

	@Operation(summary = "Create messages in bulk and notify the given data owners")
	@PostMapping("/withNotifications/batch")
	fun createMessagesWithNotifications(
		@RequestBody messages: List<EntityWithNotificationsDto<MessageDto>>,
	): Flux<MessageDto> = flow {
		emitAll(
			messageService.createMessages(
				messages.map { it.entity }.toDomain(),
				messages.associate { it.entity.id to it.notify },
			).toDto()
		)
	}.injectReactorContext()


	@Operation(summary = "Deletes multiple Messages")
	@PostMapping("/delete/batch")
	fun deleteMessages(
		@RequestBody messageIds: ListOfIdsDto,
	): Flux<DocIdentifierDto> = messageService
		.deleteMessages(
			messageIds.ids.map { IdAndRev(it, null) },
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Delete messages in bulk and notify the given data owners")
	@PostMapping("/withNotifications/delete/batch")
	fun deleteMessagesWithNotifications(
		@RequestBody messages: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<DocIdentifierDto> = flow {
		emitAll(
			messageService.deleteMessages(
				messages.map { idWithRevV2Mapper.map(it.entity) },
				messages.associate { it.entity.id to it.notify },
			).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) },
		)
	}.injectReactorContext()

	@Operation(summary = "Deletes multiple Messages if they match the provided revs")
	@PostMapping("/delete/batch/withrev")
	fun deleteMessagesWithRev(
		@RequestBody messageIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = messageService
		.deleteMessages(
			messageIds.ids.map(idWithRevV2Mapper::map),
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Deletes a Message")
	@DeleteMapping("/{messageId}")
	fun deleteMessage(
		@PathVariable messageId: String,
		@RequestParam(required = false) rev: String? = null,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		messageService.deleteMessage(messageId, rev).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@Operation(summary = "Delete a message and notify the given data owners")
	@PostMapping("/withNotifications/delete")
	fun deleteMessageWithNotifications(
		@RequestBody message: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<DocIdentifierDto> = mono {
		messageService.deleteMessage(message.entity.id, message.entity.rev, message.notify).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@PostMapping("/undelete/{messageId}")
	fun undeleteMessage(
		@PathVariable messageId: String,
		@RequestParam(required = true) rev: String,
	): Mono<MessageDto> = reactorCacheInjector.monoWithCachedContext(10) {
		messageService.undeleteMessage(messageId, rev).toDto()
	}

	@Operation(summary = "Undelete a message and notify the given data owners")
	@PostMapping("/withNotifications/undelete")
	fun undeleteMessageWithNotifications(
		@RequestBody message: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<MessageDto> = mono {
		messageService.undeleteMessage(
			message.entity.id,
			requireNotNull(message.entity.rev) { "The rev of the message to undelete is required" },
			message.notify,
		).toDto()
	}

	@PostMapping("/undelete/batch")
	fun undeleteMessages(
		@RequestBody messageIds: ListOfIdsAndRevDto,
	): Flux<MessageDto> = messageService
		.undeleteMessages(
			messageIds.ids.map(idWithRevV2Mapper::map),
		).toDto()
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Undelete messages in bulk and notify the given data owners")
	@PostMapping("/withNotifications/undelete/batch")
	fun undeleteMessagesWithNotifications(
		@RequestBody messages: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<MessageDto> = flow {
		emitAll(
			messageService.undeleteMessages(
				messages.map { idWithRevV2Mapper.map(it.entity) },
				messages.associate { it.entity.id to it.notify },
			).map { it.toDto() },
		)
	}.injectReactorContext()

	@DeleteMapping("/purge/{messageId}")
	fun purgeMessage(
		@PathVariable messageId: String,
		@RequestParam(required = true) rev: String,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		messageService.purgeMessage(messageId, rev).let(docIdentifierV2Mapper::map)
	}

	@PostMapping("/purge/batch")
	fun purgeMessages(
		@RequestBody messageIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = messageService
		.purgeMessages(
			messageIds.ids.map(idWithRevV2Mapper::map),
		).map(docIdentifierV2Mapper::map)
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Gets a message")
	@GetMapping("/{messageId}")
	fun getMessage(
		@PathVariable messageId: String,
	): Mono<MessageDto> = mono {
		messageService.getMessage(messageId)?.toDto()
			?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Message not found")
				.also { logger.error(it.message) }
	}

	@Operation(summary = "Gets multiple messages by their ids")
	@PostMapping("/byIds")
	fun getMessages(
		@RequestBody messageIds: ListOfIdsDto,
	): Flux<MessageDto> {
		require(messageIds.ids.isNotEmpty()) { "You must specify at least one id." }
		return messageService.getMessages(messageIds.ids).toDto().injectReactorContext()
	}

	@Operation(summary = "List message stubs found by ids.")
	@PostMapping("/delegations")
	fun findMessagesDelegationsStubsByIds(
		@RequestBody messageIds: ListOfIdsDto,
	): Flux<IcureStubDto> = messageService
		.getMessages(messageIds.ids)
		.map { message -> stubV2Mapper.mapToStub(message) }
		.injectReactorContext()

	@Operation(summary = "Get all messages for current HC Party and provided transportGuids")
	@PostMapping("/byTransportGuid/list")
	fun listMessagesByTransportGuids(
		@RequestParam("hcpId") hcpId: String,
		@RequestBody transportGuids: ListOfIdsDto,
	): Flux<MessageDto> = messageService.getMessagesByTransportGuids(hcpId, transportGuids.ids.toSet()).toDto().injectReactorContext()

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listMessageIdsByDataOwnerPatientSentDate instead")
	@Operation(summary = "List messages found by healthcare party and secret foreign keys.", description = "Keys must be delimited by comma.")
	@GetMapping("/byHcPartySecretForeignKeys")
	fun findMessagesByHCPartyPatientForeignKeys(
		@RequestParam secretFKeys: String,
	): Flux<MessageDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		return messageService
			.listMessagesByCurrentHCPartySecretPatientKeys(secretPatientKeys)
			.toDto()
			.injectReactorContext()
	}

	@Operation(summary = "Find Messages ids by data owner id, patient secret keys and sent date")
	@PostMapping("/byDataOwnerPatientSentDate", produces = [APPLICATION_JSON_VALUE])
	fun listMessageIdsByDataOwnerPatientSentDate(
		@RequestParam dataOwnerId: String,
		@RequestParam(required = false) startDate: Long?,
		@RequestParam(required = false) endDate: Long?,
		@RequestParam(required = false) descending: Boolean?,
		@RequestBody secretPatientKeys: ListOfIdsDto,
	): Flux<String> {
		require(secretPatientKeys.ids.isNotEmpty()) {
			"You need to provide at least one secret patient key"
		}
		return messageService
			.listMessageIdsByDataOwnerPatientSentDate(
				dataOwnerId = dataOwnerId,
				secretForeignKeys = secretPatientKeys.ids.toSet(),
				startDate = startDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				endDate = endDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				descending = descending ?: false,
			).injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listMessageIdsByDataOwnerPatientSentDate instead")
	@Operation(summary = "List messages found by healthcare party and secret foreign keys.")
	@PostMapping("/byHcPartySecretForeignKeys")
	fun findMessagesByHCPartyPatientForeignKeys(
		@RequestBody secretPatientKeys: List<String>,
	): Flux<MessageDto> = messageService
		.listMessagesByCurrentHCPartySecretPatientKeys(secretPatientKeys)
		.toDto()
		.injectReactorContext()

	@Operation(summary = "Get all messages (paginated) for current HC Party")
	@GetMapping
	fun findMessages(
		@RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
	): PaginatedFlux<MessageDto> {
		val startKeyElements = startKey?.let { objectMapper.readValue<ComplexKey>(it) }
		val paginationOffset = PaginationOffset(startKeyElements, startDocumentId, null, limit ?: paginationConfig.defaultLimit)

		return messageService
			.findForCurrentHcPartySortedByReceived(paginationOffset)
			.toDto()
			.asPaginatedFlux()
	}

	@Operation(summary = "Get children messages of provided message")
	@GetMapping("/{messageId}/children")
	fun getChildrenMessages(
		@PathVariable messageId: String,
	): Flux<MessageDto> = messageService.getMessageChildren(messageId).toDto().injectReactorContext()

	@Operation(summary = "Get children messages of provided message")
	@PostMapping("/children/batch")
	fun getMessagesChildren(
		@RequestBody parentIds: ListOfIdsDto,
	): Flux<MessageDto> = messageService
		.getMessagesChildren(parentIds.ids)
		.toDto()
		.injectReactorContext()

	@Operation(summary = "Get children messages of provided message")
	@PostMapping("/byInvoice")
	fun listMessagesByInvoices(
		@RequestBody ids: ListOfIdsDto,
	): Flux<MessageDto> = messageService.listMessagesByInvoiceIds(ids.ids).toDto().injectReactorContext()

	@Operation(summary = "Get all messages (paginated) for current HC Party and provided transportGuid")
	@GetMapping("/byTransportGuid")
	fun findMessagesByTransportGuid(
		@RequestParam(required = false) transportGuid: String?,
		@RequestParam(required = false) received: Boolean?,
		@RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
		@RequestParam(required = false) hcpId: String?,
	): PaginatedFlux<MessageDto> = flow {
		val hcpIdOrCurrentDataOwnerId = hcpId ?: sessionLogic.getCurrentDataOwnerId()
		val startKeyElements = startKey?.let { startKeyArray -> objectMapper.readValue<ComplexKey>(startKeyArray) }
		val paginationOffset = PaginationOffset(startKeyElements, startDocumentId, null, limit ?: paginationConfig.defaultLimit)
		if (received == true) {
			emitAll(messageService.findMessagesByTransportGuidReceived(hcpIdOrCurrentDataOwnerId, transportGuid, paginationOffset))
		} else {
			emitAll(messageService.findMessagesByTransportGuid(hcpIdOrCurrentDataOwnerId, transportGuid, paginationOffset))
		}
	}.toDto().asPaginatedFlux()

	@Operation(summary = "Get all messages starting by a prefix between two date")
	@GetMapping("/byTransportGuidSentDate")
	fun findMessagesByTransportGuidSentDate(
		@RequestParam(required = true) transportGuid: String,
		@RequestParam(required = true) from: Long,
		@RequestParam(required = true) to: Long,
		@RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
		@RequestParam(required = false) hcpId: String?,
	): PaginatedFlux<MessageDto> = flow {
		val startKeyElements = startKey?.let { objectMapper.readValue<ComplexKey>(it) }
		val paginationOffset = PaginationOffset(startKeyElements, startDocumentId, null, limit ?: paginationConfig.defaultLimit)
		emitAll(
			messageService.findMessagesByTransportGuidSentDate(
				hcpId ?: sessionLogic.getCurrentDataOwnerId(),
				transportGuid,
				from,
				to,
				paginationOffset,
			),
		)
	}.toDto().asPaginatedFlux()

	@Operation(summary = "Get all messages (paginated) for current HC Party and provided to address")
	@GetMapping("/byToAddress")
	fun findMessagesByToAddress(
		@RequestParam(required = true) toAddress: String,
		@RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
		@RequestParam(required = false) reverse: Boolean?,
		@RequestParam(required = false) hcpId: String?,
	): PaginatedFlux<MessageDto> = flow {
		val startKeyElements = startKey?.let { objectMapper.readValue<ComplexKey>(it) }
		val paginationOffset = PaginationOffset(startKeyElements, startDocumentId, null, limit ?: paginationConfig.defaultLimit)
		val hcpIdOrCurrentDataOwnerId = hcpId ?: sessionLogic.getCurrentDataOwnerId()
		emitAll(messageService.findMessagesByToAddress(hcpIdOrCurrentDataOwnerId, toAddress, paginationOffset, reverse ?: false))
	}.toDto().asPaginatedFlux()

	@Operation(summary = "Get all messages (paginated) for current HC Party and provided from address")
	@GetMapping("/byFromAddress")
	fun findMessagesByFromAddress(
		@RequestParam(required = true) fromAddress: String,
		@RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
		@RequestParam(required = false) hcpId: String?,
	): PaginatedFlux<MessageDto> = flow {
		val startKeyElements = startKey?.let { objectMapper.readValue<ComplexKey>(it) }
		val paginationOffset = PaginationOffset(startKeyElements, startDocumentId, null, limit ?: paginationConfig.defaultLimit)
		val hcpIdOrCurrentDataOwnerId = hcpId ?: sessionLogic.getCurrentDataOwnerId()
		emitAll(messageService.findMessagesByFromAddress(hcpIdOrCurrentDataOwnerId, fromAddress, paginationOffset))
	}.toDto().asPaginatedFlux()

	@Operation(summary = "Updates a Message")
	@PutMapping
	fun modifyMessage(
		@RequestBody messageDto: MessageDto,
	): Mono<MessageDto> = reactorCacheInjector.monoWithCachedContext(10) {
		messageService.modifyMessage(messageDto.toDomain()).toDto()
	}

	@Operation(summary = "Modify a message and notify the given data owners")
	@PutMapping("/withNotifications")
	fun modifyMessageWithNotifications(
		@RequestBody message: EntityWithNotificationsDto<MessageDto>,
	): Mono<MessageDto> = mono {
		messageService.modifyMessage(message.entity.toDomain(), message.notify).toDto()
	}

	@Operation(summary = "Updates a batch of Messages")
	@PutMapping("/batch")
	fun modifyMessages(
		@RequestBody messageDtos: List<MessageDto>,
	): Flux<MessageDto> = flow {
		emitAll(
			messageService
				.modifyMessages(messageDtos.toDomain())
				.toDto()
		)
	}.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Modify messages in bulk and notify the given data owners")
	@PutMapping("/withNotifications/batch")
	fun modifyMessagesWithNotifications(
		@RequestBody messages: List<EntityWithNotificationsDto<MessageDto>>,
	): Flux<MessageDto> = flow {
		emitAll(
			messageService.modifyMessages(
				messages.map { it.entity }.toDomain(),
				messages.associate { it.entity.id to it.notify },
			).toDto()
		)
	}.injectReactorContext()

	@Operation(summary = "Set status bits for given list of Messages")
	@PutMapping("/status/{status}")
	fun setMessagesStatusBits(
		@PathVariable status: Int,
		@RequestBody messageIds: ListOfIdsDto,
	): Flux<MessageDto> = messageService.setStatus(messageIds.ids, status).toDto().injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Set read status for given list of Messages")
	@PutMapping("/readstatus")
	fun setMessagesReadStatus(
		@RequestBody data: MessagesReadStatusUpdate,
	): Flux<MessageDto> = flow {
		data.ids?.takeIf { it.isNotEmpty() }?.let { ids ->
			emitAll(
				messageService
					.setReadStatus(
						ids,
						data.userId,
						data.status ?: false,
						data.time,
					).toDto(),
			)
		}
	}.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Set status bits for given list of Messages and notify the given data owners")
	@PutMapping("/withNotifications/status/{status}")
	fun setMessagesStatusBitsWithNotifications(
		@PathVariable status: Int,
		@RequestBody request: BulkRequestWithNotificationsDto<ListOfIdsDto>,
	): Flux<MessageDto> = messageService.setStatus(
		request.request.ids,
		status,
		request.notify,
	).map { messageV2Mapper.map(it) }.injectReactorContext()

	@Operation(summary = "Set read status for given list of Messages and notify the given data owners")
	@PutMapping("/withNotifications/readstatus")
	fun setMessagesReadStatusWithNotifications(
		@RequestBody request: BulkRequestWithNotificationsDto<MessagesReadStatusUpdate>,
	): Flux<MessageDto> = flow {
		request.request.ids?.takeIf { it.isNotEmpty() }?.let { ids ->
			emitAll(
				messageService
					.setReadStatus(
						ids,
						request.request.userId,
						request.request.status ?: false,
						request.request.time,
						request.notify,
					).map { messageV2Mapper.map(it) },
			)
		}
	}.injectReactorContext()

	@Operation(description = "Shares one or more messages with one or more data owners")
	@PutMapping("/bulkSharedMetadataUpdate")
	fun bulkShare(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<MessageDto>> = flow {
		emitAll(
			messageService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share messages in bulk and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdate")
	fun bulkShareWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<MessageDto>> = flow {
		emitAll(
			messageService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(description = "Shares one or more messages with one or more data owners but does not return the updated entity.")
	@PutMapping("/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimal(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		emitAll(
			messageService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share messages in bulk without returning them and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimalWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		emitAll(
			messageService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(
		summary = "List messages for the current user (HcParty) or the given hcparty in the filter ",
		description = "Returns a list of messages along with next start keys and Document ID. If the nextStartKey is Null it means that this is the last page.",
	)
	@PostMapping("/filter")
	fun filterMessagesBy(
		@Parameter(description = "A Message document ID") @RequestParam(required = false) startDocumentId: String?,
		@Parameter(description = "Number of rows") @RequestParam(required = false) limit: Int?,
		@RequestBody filterChain: FilterChain<MessageDto>,
	): Mono<PaginatedList<MessageDto>> = mono {
		val realLimit = limit ?: paginationConfig.defaultLimit

		val paginationOffset = PaginationOffset(null, startDocumentId, null, realLimit + 1)
		val messages = messageService.filterEntitiesBy(paginationOffset, filterChainV2Mapper.tryMap(filterChain).orThrow())

		messages.paginatedList(toDtoLambda(), realLimit, objectMapper = objectMapper)
	}

	@Operation(summary = "Get ids of the Messages matching the provided filter.")
	@PostMapping("/match", produces = [APPLICATION_JSON_VALUE])
	fun matchMessagesBy(
		@RequestBody filter: AbstractFilterDto<MessageDto>,
	): Flux<String> = messageService
		.matchEntitiesBy(
			filter = filterV2Mapper.tryMap(filter).orThrow(),
		).injectReactorContext()

	@GetMapping("/conflicts", produces = [APPLICATION_JSON_VALUE])
	fun getConflictingEntitiesIds(): Flux<String> =
		messageService.getConflictingEntitiesIds().injectReactorContext()

	@GetMapping("/conflicts/of")
	fun getConflictsForEntity(
		@RequestParam entityId: String,
	): Flux<MessageDto> =
		messageService.getConflictsFor(entityId)
			.toDto()
			.injectReactorContext()

	@PostMapping("/conflicts/winner")
	fun declareConflictWinner(
		@RequestBody request: ConflictResolutionRequestDto<MessageDto>
	): Mono<ConflictResolutionResultDto<MessageDto>> = reactorCacheInjector.monoWithCachedContext(10) {
		val result = messageService.declareConflictWinner(
			entity = request.document.toDomain(),
			conflictsToPurge = request.conflictsToPurge
		)
		conflictResolutionV2Mapper.map(result) { it.toDto() }
	}

	@PostMapping("/conflicts/solve")
	fun autoSolveConflicts(
		@RequestBody entityIds: List<String>,
		@RequestParam strategy: ConflictResolutionStrategyDto?
	): Flux<MergeResultDto> = messageService
		.solveConflicts(
			limit = null,
			ids = entityIds,
			strategy = strategy?.let {
				conflictResolutionStrategyV2Mapper.map(strategy)
			} ?: ConflictResolutionStrategy.FullMergeability
		)
		.map(mergeResultV2Mapper::map)
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@PostMapping("/matchByCustom")
	fun matchMessagesByCustomFilter(
		@RequestBody filter: CustomFilterDto,
	): PaginatedFlux<IdWithValueDto> = messageService.matchByCustomFilter(
		filter = messageCustomFilterV2Mapper.map(filter),
	).mapElements<IdWithValue, IdWithValueDto> {
		idWithValueV2Mapper.map(it)
	}.asPaginatedFlux()
}
