/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.services.external.rest.v2.controllers.support

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactor.mono
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.taktik.couchdb.entity.ComplexKey
import org.taktik.icure.asyncservice.ExchangeDataService
import org.taktik.icure.cache.ReactorCacheInjector
import org.taktik.icure.config.SharedPaginationConfig
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.DataOwnerType
import org.taktik.icure.exceptions.NotFoundRequestException
import org.taktik.icure.pagination.PaginatedFlux
import org.taktik.icure.pagination.asPaginatedFlux
import org.taktik.icure.pagination.mapElements
import org.taktik.icure.services.external.rest.v2.dto.ExchangeDataDto
import org.taktik.icure.services.external.rest.v2.dto.IdWithRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsDto
import org.taktik.icure.services.external.rest.v2.mapper.ExchangeDataV2Mapper
import org.taktik.icure.utils.JsonString
import org.taktik.icure.utils.injectReactorContext
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

@RestController("exchangeDataControllerV2")
@Profile("app")
@RequestMapping("/rest/v2/exchangedata")
@Tag(name = "exchangeData")
class ExchangeDataController(
	private val exchangeDataLogic: ExchangeDataService,
	private val exchangeDataMapper: ExchangeDataV2Mapper,
	private val paginationConfig: SharedPaginationConfig,
	private val reactorCacheInjector: ReactorCacheInjector,
	private val objectMapper: ObjectMapper,
) {
	@Operation(summary = "Creates new exchange data")
	@PostMapping
	fun createExchangeData(
		@RequestBody exchangeData: ExchangeDataDto,
	): Mono<ExchangeDataDto> = mono {
		exchangeDataMapper.map(exchangeDataLogic.createExchangeData(exchangeDataMapper.map(exchangeData)))
	}

	@Operation(summary = "Creates new exchange data in bulk")
	@PostMapping("/bulk")
	fun createExchangeDataInBulk(
		@RequestBody exchangeDatas: List<ExchangeDataDto>,
	): Flux<IdWithRevDto> = flow {
		emitAll(
			exchangeDataLogic.createExchangeDatas(
				exchangeDatas.map { exchangeDataMapper.map(it) },
			).map {
				IdWithRevDto(it.id, it.rev!!)
			}
		)
	}.injectReactorContext()

	@Operation(summary = "Modifies existing exchange data")
	@PutMapping
	fun modifyExchangeData(
		@RequestBody exchangeData: ExchangeDataDto,
	): Mono<ExchangeDataDto> = reactorCacheInjector.monoWithCachedContext(10) {
		exchangeDataMapper.map(exchangeDataLogic.modifyExchangeData(exchangeDataMapper.map(exchangeData)))
	}

	@Operation(summary = "Get exchange data with a specific id")
	@GetMapping("/{exchangeDataId}")
	fun getExchangeDataById(
		@PathVariable exchangeDataId: String,
	): Mono<ExchangeDataDto> = mono {
		exchangeDataMapper.map(
			exchangeDataLogic.getExchangeDataById(exchangeDataId)
				?: throw NotFoundRequestException("Could not find exchange data with id $exchangeDataId"),
		)
	}

	@Operation(summary = "Get exchange data with specific ids")
	@PostMapping("/byIds")
	fun getExchangeDataByIds(
		@RequestBody exchangeDataIds: ListOfIdsDto,
	): Flux<ExchangeDataDto> = exchangeDataLogic.getExchangeDataByIds(exchangeDataIds.ids.distinct()).map(exchangeDataMapper::map).injectReactorContext()

	@Operation(summary = "Get exchange data with a specific participant")
	@GetMapping("/byParticipant/{dataOwnerId}")
	fun getExchangeDataByParticipant(
		@PathVariable dataOwnerId: String,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
	): PaginatedFlux<ExchangeDataDto> = getExchangeDataByParticipantQuery(dataOwnerId, startDocumentId, limit)

	@Operation(summary = "Get exchange data with a specific participant. Doesn't allow `/` in dataOwnerId.")
	@GetMapping("/byParticipant")
	fun getExchangeDataByParticipantQuery(
		@RequestParam(required = true) dataOwnerId: String,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
	): PaginatedFlux<ExchangeDataDto> {
		val paginationOffset = PaginationOffset<String>(limit ?: paginationConfig.defaultLimit, startDocumentId)
		return exchangeDataLogic
			.findExchangeDataByParticipant(dataOwnerId, paginationOffset)
			.mapElements(exchangeDataMapper::map)
			.asPaginatedFlux()
	}

	@Operation(
		summary = "Get exchange data with a specific participant, created or modified at or after a certain time",
		description = "Returns the exchange data where the data owner is delegator and/or delegate, whose recipient is one of " +
			"`recipients`, and whose modification timestamp (or creation timestamp, or 0 for exchange data created before the " +
			"introduction of the timestamps) is greater than or equal to `since`. The recipients are a json array: null matches " +
			"the exchange data that has no recipient, that is the exchange data that is not for a simple-type data owner group " +
			"(in this version, all exchange data). Results are grouped by recipient, in the order of `recipients`, and sorted " +
			"by timestamp within each recipient; pass the same `recipients` to get the following pages. The timestamps are " +
			"assigned before the exchange data is stored, so callers should query with some safety margin from the latest " +
			"timestamp they have seen.",
	)
	@GetMapping("/byParticipant/modifiedAfter")
	fun getExchangeDataByParticipantModifiedAfter(
		@RequestParam(required = true) dataOwnerId: String,
		@Parameter(description = "Json array of the recipients of the exchange data to get, null for exchange data without recipient") @RequestParam(required = true) recipients: String,
		@Parameter(description = "Unix epoch timestamp in ms") @RequestParam(required = true) since: Long,
		@Parameter(description = "The start key for pagination") @RequestParam(required = false) startKey: JsonString?,
		@RequestParam(required = false) startDocumentId: String?,
		@RequestParam(required = false) limit: Int?,
	): PaginatedFlux<ExchangeDataDto> {
		val paginationOffset = PaginationOffset(
			startKey?.let { objectMapper.readValue<ComplexKey>(it) },
			startDocumentId,
			null,
			limit ?: paginationConfig.defaultLimit,
		)
		return exchangeDataLogic
			.findExchangeDataByParticipantModifiedAfter(dataOwnerId, recipients.toFilterRecipients(objectMapper), since, paginationOffset)
			.mapElements(exchangeDataMapper::map)
			.asPaginatedFlux()
	}

	@Operation(summary = "Get exchange data with a specific delegator-delegate pair. Doesn't allow `/` in delegator or delegate id")
	@GetMapping("/byDelegatorDelegate/{delegatorId}/{delegateId}")
	fun getExchangeDataByDelegatorDelegate(
		@PathVariable delegatorId: String,
		@PathVariable delegateId: String,
	): Flux<ExchangeDataDto> = getExchangeDataByDelegatorDelegateQuery(delegatorId, delegateId)

	@Operation(summary = "Get exchange data with a specific delegator-delegate pair")
	@GetMapping("/byDelegatorDelegate")
	fun getExchangeDataByDelegatorDelegateQuery(
		@RequestParam(required = true) delegatorId: String,
		@RequestParam(required = true) delegateId: String,
	): Flux<ExchangeDataDto> = flow {
		emitAll(exchangeDataLogic.findExchangeDataByDelegatorDelegatePair(delegatorId, delegateId).map { exchangeDataMapper.map(it) })
	}.injectReactorContext()

	@Operation(
		summary =
		"Get the ids of all delegates in exchange data where the data owner is delegator and all delegators" +
			" in exchange data where the data owner is delegate. Return only counterparts if that are data owners of " +
			"the specified type. Doesn't allow `/` in dataOwnerId",
	)
	@GetMapping("/byParticipant/{dataOwnerId}/counterparts")
	fun getParticipantCounterparts(
		@PathVariable dataOwnerId: String,
		@RequestParam(required = true) counterpartsTypes: String,
		@RequestParam(required = false) ignoreOnEntryForFingerprint: String? = null,
	): Mono<List<String>> = getParticipantCounterpartsQuery(dataOwnerId, counterpartsTypes, ignoreOnEntryForFingerprint)

	@Operation(
		summary =
		"Get the ids of all delegates in exchange data where the data owner is delegator and all delegators" +
			" in exchange data where the data owner is delegate. Return only counterparts if that are data owners of " +
			"the specified type.",
	)
	@GetMapping("/byParticipant/counterparts")
	fun getParticipantCounterpartsQuery(
		@RequestParam(required = true) dataOwnerId: String,
		@RequestParam(required = true) counterpartsTypes: String,
		@RequestParam(required = false) ignoreOnEntryForFingerprint: String? = null,
	): Mono<List<String>> = mono {
		exchangeDataLogic
			.getParticipantCounterparts(
				dataOwnerId,
				counterpartsTypes.split(",").map { DataOwnerType.valueOf(it.uppercase()) },
				ignoreOnEntryForFingerprint,
			).toList()
	}
}

/**
 * Parses the `recipients` request parameter of the exchange data searches filtered by recipient, a json array where null
 * stands for the exchange data that has no recipient.
 */
fun String.toFilterRecipients(objectMapper: ObjectMapper): List<String?> = objectMapper.readValue<List<String?>>(this)
