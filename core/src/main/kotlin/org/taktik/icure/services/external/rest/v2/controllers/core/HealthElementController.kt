/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.services.external.rest.v2.controllers.core

import com.fasterxml.jackson.databind.ObjectMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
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
import org.taktik.couchdb.entity.IdAndRev
import org.taktik.icure.asyncservice.HealthElementService
import org.taktik.icure.cache.ReactorCacheInjector
import org.taktik.icure.config.SharedPaginationConfig
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.HealthElement
import org.taktik.icure.entities.conflicts.ConflictResolutionStrategy
import org.taktik.icure.services.external.rest.v2.dto.HealthElementDto
import org.taktik.icure.services.external.rest.v2.dto.IcureStubDto
import org.taktik.icure.services.external.rest.v2.dto.IdWithRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsAndRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsDto
import org.taktik.icure.services.external.rest.v2.dto.PaginatedList
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionRequestDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionResultDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionStrategyDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.MergeResultDto
import org.taktik.icure.services.external.rest.v2.dto.couchdb.DocIdentifierDto
import org.taktik.icure.services.external.rest.v2.dto.filter.AbstractFilterDto
import org.taktik.icure.services.external.rest.v2.dto.filter.chain.FilterChain
import org.taktik.icure.services.external.rest.v2.dto.notification.BulkShareWithNotificationsDto
import org.taktik.icure.services.external.rest.v2.dto.notification.EntityWithNotificationsDto
import org.taktik.icure.services.external.rest.v2.dto.requests.BulkShareOrUpdateMetadataParamsDto
import org.taktik.icure.services.external.rest.v2.dto.requests.EntityBulkShareResultDto
import com.icure.cardinal.customentities.config.StandardRootEntitiesExtensionConfig
import com.icure.cardinal.customentities.util.CachedCustomEntitiesConfigurationProvider
import com.icure.cardinal.customentities.util.ExtendableBuiltinEntityValidatorMapperConfigsProvider
import com.icure.cardinal.errorreporting.MapperScopePathProvider
import org.taktik.icure.entities.dao.IdWithValue
import org.taktik.icure.pagination.PaginatedFlux
import org.taktik.icure.pagination.asPaginatedFlux
import org.taktik.icure.pagination.mapElements
import org.taktik.icure.services.external.rest.v2.dto.dao.IdWithValueDto
import org.taktik.icure.services.external.rest.v2.dto.filter.CustomFilterDto
import org.taktik.icure.services.external.rest.v2.mapper.HealthElementV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.IdWithRevV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.MappersWithCustomExtensions.mapFromDtoWithExtension
import org.taktik.icure.services.external.rest.v2.mapper.StubV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionStrategyV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.MergeResultV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.couchdb.DocIdentifierV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.dao.IdWithValueV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterChainV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.HealthElementCustomFilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.EntityShareOrMetadataUpdateRequestV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.HealthElementBulkShareResultV2Mapper
import org.taktik.icure.services.external.rest.v2.utils.paginatedList
import org.taktik.icure.utils.FuzzyValues
import org.taktik.icure.utils.injectCachedReactorContext
import org.taktik.icure.utils.injectReactorContext
import org.taktik.icure.utils.orThrow
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

@RestController("healthElementControllerV2")
@Profile("app")
@RequestMapping("/rest/v2/helement")
@Tag(name = "healthElement")
class HealthElementController(
	private val healthElementService: HealthElementService,
	private val healthElementV2Mapper: HealthElementV2Mapper,
	private val filterChainV2Mapper: FilterChainV2Mapper,
	private val filterV2Mapper: FilterV2Mapper,
	private val stubV2Mapper: StubV2Mapper,
	private val bulkShareResultV2Mapper: HealthElementBulkShareResultV2Mapper,
	private val entityShareOrMetadataUpdateRequestV2Mapper: EntityShareOrMetadataUpdateRequestV2Mapper,
	private val docIdentifierV2Mapper: DocIdentifierV2Mapper,
	private val idWithRevV2Mapper: IdWithRevV2Mapper,
	private val reactorCacheInjector: ReactorCacheInjector,
	private val objectMapper: ObjectMapper,
	private val paginationConfig: SharedPaginationConfig,
	private val conflictResolutionV2Mapper: ConflictResolutionV2Mapper,
	private val mergeResultV2Mapper: MergeResultV2Mapper,
	private val conflictResolutionStrategyV2Mapper: ConflictResolutionStrategyV2Mapper,
	private val customEntitiesConfigurationProvider: CachedCustomEntitiesConfigurationProvider,
	private val scopePathProvider: MapperScopePathProvider,
	private val builtinValidationConfigsProvider: ExtendableBuiltinEntityValidatorMapperConfigsProvider,
	private val healthElementCustomFilterV2Mapper: HealthElementCustomFilterV2Mapper,
	private val idWithValueV2Mapper: IdWithValueV2Mapper
) {
	private val logger = LoggerFactory.getLogger(javaClass)

	private suspend fun HealthElementDto.toDomain(): HealthElement =
		mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::healthElement,
			healthElementV2Mapper::map,
			scopePathProvider.getScopePathFor("HealthElement"),
			builtinValidationConfigsProvider,
		)

	private suspend fun List<HealthElementDto>.toDomain(): List<HealthElement> =
		mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::healthElement,
			healthElementV2Mapper::map,
			scopePathProvider.getScopePathFor("HealthElement"),
			builtinValidationConfigsProvider,
		)

	private fun HealthElement.toDto(): HealthElementDto = healthElementV2Mapper.map(this)

	private fun Flow<HealthElement>.toDto(): Flow<HealthElementDto> = map { it.toDto() }

	private fun toDtoLambda(): (HealthElement) -> HealthElementDto = { it.toDto() }

	@Operation(
		summary = "Create a health element with the current user",
		description = "Returns an instance of created health element.",
	)
	@PostMapping
	fun createHealthElement(
		@RequestBody c: HealthElementDto,
	): Mono<HealthElementDto> = mono {
		healthElementService.createHealthElement(c.toDomain()).toDto()
	}

	@Operation(summary = "Create a health element and notify the given data owners")
	@PostMapping("/withNotifications")
	fun createHealthElementWithNotifications(
		@RequestBody healthElement: EntityWithNotificationsDto<HealthElementDto>,
	): Mono<HealthElementDto> = mono {
		healthElementService.createHealthElement(
			healthElement.entity.toDomain(),
			healthElement.notify
		).toDto()
	}

	@Operation(summary = "Get a health element")
	@GetMapping("/{healthElementId}")
	fun getHealthElement(
		@PathVariable healthElementId: String,
	): Mono<HealthElementDto> = mono {
		val element =
			healthElementService.getHealthElement(healthElementId)
				?: throw ResponseStatusException(
					HttpStatus.NOT_FOUND,
					"Getting health element failed. Possible reasons: no such health element exists, or server error. Please try again or read the server log.",
				)

		element.toDto()
	}

	@Operation(summary = "Get healthElements by batch", description = "Get a list of healthElement by ids/keys.")
	@PostMapping("/byIds")
	fun getHealthElements(
		@RequestBody healthElementIds: ListOfIdsDto,
	): Flux<HealthElementDto> {
		require(healthElementIds.ids.isNotEmpty()) { "You must specify at least one id." }
		return healthElementService.getHealthElements(healthElementIds.ids).toDto().injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementIdsByDataOwnerPatientOpeningDate instead")
	@Operation(
		summary = "List health elements found By Healthcare Party and secret foreign key element ids.",
		description = "Keys must be delimited by comma",
	)
	@GetMapping("/byHcPartySecretForeignKeys")
	fun listHealthElementsByHCPartyAndPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestParam secretFKeys: String,
	): Flux<HealthElementDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		val elementList = healthElementService.listHealthElementsByHcPartyAndSecretPatientKeys(hcPartyId, secretPatientKeys)

		return elementList
			.toDto()
			.injectReactorContext()
	}

	@Operation(summary = "Find Health Element ids by data owner id, patient secret keys and opening date")
	@PostMapping("/byDataOwnerPatientOpeningDate", produces = [APPLICATION_JSON_VALUE])
	fun listHealthElementIdsByDataOwnerPatientOpeningDate(
		@RequestParam dataOwnerId: String,
		@RequestParam(required = false) startDate: Long?,
		@RequestParam(required = false) endDate: Long?,
		@RequestParam(required = false) descending: Boolean?,
		@RequestBody secretPatientKeys: ListOfIdsDto,
	): Flux<String> {
		require(secretPatientKeys.ids.isNotEmpty()) {
			"You need to provide at least one secret patient key"
		}
		return healthElementService
			.listHealthElementIdsByDataOwnerPatientOpeningDate(
				dataOwnerId = dataOwnerId,
				secretForeignKeys = secretPatientKeys.ids.toSet(),
				startDate = startDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				endDate = endDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				descending = descending ?: false,
			).injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementIdsByDataOwnerPatientOpeningDate instead")
	@Operation(summary = "List healthcare elements found By Healthcare Party and secret foreign keys.")
	@PostMapping("/byHcPartySecretForeignKeys")
	fun findHealthElementsByHCPartyPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestBody secretPatientKeys: List<String>,
	): Flux<HealthElementDto> {
		val elementList = healthElementService.listHealthElementsByHcPartyAndSecretPatientKeys(hcPartyId, secretPatientKeys)

		return elementList
			.toDto()
			.injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementsDelegationsStubById instead")
	@Operation(
		summary = "List helement stubs found By Healthcare Party and secret foreign keys.",
		description = "Keys must be delimited by comma",
	)
	@GetMapping("/byHcPartySecretForeignKeys/delegations")
	fun listHealthElementsDelegationsStubsByHCPartyAndPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestParam secretFKeys: String,
	): Flux<IcureStubDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		return healthElementService
			.listHealthElementsByHcPartyAndSecretPatientKeys(hcPartyId, secretPatientKeys)
			.map { healthElement -> stubV2Mapper.mapToStub(healthElement) }
			.injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementsDelegationsStubById instead")
	@Operation(summary = "List helement stubs found By Healthcare Party and secret foreign keys.")
	@PostMapping("/byHcPartySecretForeignKeys/delegations")
	fun findHealthElementsDelegationsStubsByHCPartyPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestBody secretPatientKeys: List<String>,
	): Flux<IcureStubDto> = healthElementService
		.listHealthElementsByHcPartyAndSecretPatientKeys(hcPartyId, secretPatientKeys)
		.map { healthElement -> stubV2Mapper.mapToStub(healthElement) }
		.injectReactorContext()

	@Operation(summary = "List health element stubs found by ids.")
	@PostMapping("/delegations")
	fun listHealthElementsDelegationsStubById(
		@RequestBody healthElementIds: ListOfIdsDto,
	): Flux<IcureStubDto> = healthElementService
		.getHealthElements(healthElementIds.ids)
		.map { healthElement -> stubV2Mapper.mapToStub(healthElement) }
		.injectReactorContext()

	@Operation(summary = "Deletes multiple HealthElements")
	@PostMapping("/delete/batch")
	fun deleteHealthElements(
		@RequestBody healthElementIds: ListOfIdsDto,
	): Flux<DocIdentifierDto> = healthElementService
		.deleteHealthElements(
			healthElementIds.ids.map { IdAndRev(it, null) },
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Delete health elements in bulk and notify the given data owners")
	@PostMapping("/withNotifications/delete/batch")
	fun deleteHealthElementsWithNotifications(
		@RequestBody healthElements: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<DocIdentifierDto> = flow {
		emitAll(
			healthElementService.deleteHealthElements(
				healthElements.map { idWithRevV2Mapper.map(it.entity) },
				healthElements.associate { it.entity.id to it.notify },
			).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) },
		)
	}.injectReactorContext()

	@Operation(summary = "Deletes multiple HealthElements if they match the provided revs")
	@PostMapping("/delete/batch/withrev")
	fun deleteHealthElementsWithRev(
		@RequestBody healthElementIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = healthElementService
		.deleteHealthElements(
			healthElementIds.ids.map(idWithRevV2Mapper::map),
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Deletes a HealthElement")
	@DeleteMapping("/{healthElementId}")
	fun deleteHealthElement(
		@PathVariable healthElementId: String,
		@RequestParam(required = false) rev: String? = null,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		healthElementService.deleteHealthElement(healthElementId, rev).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@Operation(summary = "Delete a health element and notify the given data owners")
	@PostMapping("/withNotifications/delete")
	fun deleteHealthElementWithNotifications(
		@RequestBody healthElement: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<DocIdentifierDto> = mono {
		healthElementService.deleteHealthElement(
			healthElement.entity.id,
			healthElement.entity.rev,
			healthElement.notify,
		).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@PostMapping("/undelete/{healthElementId}")
	fun undeleteHealthElement(
		@PathVariable healthElementId: String,
		@RequestParam(required = true) rev: String,
	): Mono<HealthElementDto> = reactorCacheInjector.monoWithCachedContext(10) {
		healthElementService.undeleteHealthElement(healthElementId, rev).toDto()
	}

	@Operation(summary = "Undelete a health element and notify the given data owners")
	@PostMapping("/withNotifications/undelete")
	fun undeleteHealthElementWithNotifications(
		@RequestBody healthElement: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<HealthElementDto> = mono {
		healthElementService.undeleteHealthElement(
			healthElement.entity.id,
			requireNotNull(healthElement.entity.rev) { "The rev of the health element to undelete is required" },
			healthElement.notify,
		).toDto()
	}

	@PostMapping("/undelete/batch")
	fun undeleteHealthElements(
		@RequestBody healthElementIds: ListOfIdsAndRevDto,
	): Flux<HealthElementDto> = healthElementService
		.undeleteHealthElements(
			healthElementIds.ids.map(idWithRevV2Mapper::map),
		).toDto()
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Undelete health elements in bulk and notify the given data owners")
	@PostMapping("/withNotifications/undelete/batch")
	fun undeleteHealthElementsWithNotifications(
		@RequestBody healthElements: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<HealthElementDto> = flow {
		emitAll(
			healthElementService.undeleteHealthElements(
				healthElements.map { idWithRevV2Mapper.map(it.entity) },
				healthElements.associate { it.entity.id to it.notify },
			).map { it.toDto() },
		)
	}.injectReactorContext()

	@DeleteMapping("/purge/{healthElementId}")
	fun purgeHealthElement(
		@PathVariable healthElementId: String,
		@RequestParam(required = true) rev: String,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		healthElementService.purgeHealthElement(healthElementId, rev)
			.let(docIdentifierV2Mapper::map)
	}

	@PostMapping("/purge/batch")
	fun purgeHealthElements(
		@RequestBody healthElementIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = healthElementService
		.purgeHealthElements(
			healthElementIds.ids.map(idWithRevV2Mapper::map),
		).map(docIdentifierV2Mapper::map)
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Modify a health element", description = "Returns the modified health element.")
	@PutMapping
	fun modifyHealthElement(
		@RequestBody healthElementDto: HealthElementDto,
	): Mono<HealthElementDto> = reactorCacheInjector.monoWithCachedContext(10) {
		val modifiedHealthElement =
			healthElementService.modifyHealthElement(healthElementDto.toDomain())
		modifiedHealthElement.toDto()
	}

	@Operation(summary = "Modify a health element and notify the given data owners")
	@PutMapping("/withNotifications")
	fun modifyHealthElementWithNotifications(
		@RequestBody healthElement: EntityWithNotificationsDto<HealthElementDto>,
	): Mono<HealthElementDto> = mono {
		healthElementService.modifyHealthElement(healthElement.entity.toDomain(), healthElement.notify).toDto()
	}

	@Operation(summary = "Modify a batch of health elements", description = "Returns the modified health elements.")
	@PutMapping("/batch")
	fun modifyHealthElements(
		@RequestBody healthElementDtos: List<HealthElementDto>,
	): Flux<HealthElementDto> = flow {
		val hes = healthElementService.modifyEntities(
			healthElementDtos.toDomain().asFlow()
		)
		emitAll(hes.toDto())
	}.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Modify health elements in bulk and notify the given data owners")
	@PutMapping("/withNotifications/batch")
	fun modifyHealthElementsWithNotifications(
		@RequestBody healthElements: List<EntityWithNotificationsDto<HealthElementDto>>,
	): Flux<HealthElementDto> = flow {
		emitAll(
			healthElementService.modifyEntities(
				healthElements.map { it.entity }.toDomain().asFlow(),
				healthElements.associate { it.entity.id to it.notify },
			).toDto()
		)
	}.injectReactorContext()

	@Operation(summary = "Create a batch of healthcare elements", description = "Returns the created healthcare elements.")
	@PostMapping("/batch")
	fun createHealthElements(
		@RequestBody healthElementDtos: List<HealthElementDto>,
	): Flux<HealthElementDto> = flow {
		emitAll(
			healthElementService.createEntities(
				healthElementDtos.toDomain().asFlow()
			).toDto()
		)
	}.injectReactorContext()

	@Operation(summary = "Create health elements in bulk and notify the given data owners")
	@PostMapping("/withNotifications/batch")
	fun createHealthElementsWithNotifications(
		@RequestBody healthElements: List<EntityWithNotificationsDto<HealthElementDto>>,
	): Flux<HealthElementDto> = flow {
		emitAll(
			healthElementService.createEntities(
				healthElements.map { it.entity }.toDomain().asFlow(),
				healthElements.associate { it.entity.id to it.notify },
			).toDto()
		)
	}.injectReactorContext()

	@Operation(
		summary = "Filter health elements for the current user (HcParty)",
		description = "Returns a list of health elements along with next start keys and Document ID. If the nextStartKey is Null it means that this is the last page.",
	)
	@PostMapping("/filter")
	fun filterHealthElementsBy(
		@Parameter(description = "A HealthElement document ID") @RequestParam(required = false) startDocumentId: String?,
		@Parameter(description = "Number of rows") @RequestParam(required = false) limit: Int?,
		@RequestBody filterChain: FilterChain<HealthElementDto>,
	): Mono<PaginatedList<HealthElementDto>> = mono {
		val realLimit = limit ?: paginationConfig.defaultLimit
		val paginationOffset = PaginationOffset(null, startDocumentId, null, realLimit + 1)

		val healthElements = healthElementService.filterEntitiesBy(paginationOffset, filterChainV2Mapper.tryMap(filterChain).orThrow())

		healthElements.paginatedList(toDtoLambda(), realLimit, objectMapper = objectMapper)
	}

	@Operation(description = "Shares one or more health elements with one or more data owners")
	@PutMapping("/bulkSharedMetadataUpdate")
	fun bulkShare(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<HealthElementDto>> = flow {
		emitAll(
			healthElementService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share health elements in bulk and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdate")
	fun bulkShareWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<HealthElementDto>> = flow {
		emitAll(
			healthElementService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Get the ids of the Health Elements matching the provided filter.")
	@PostMapping("/match", produces = [APPLICATION_JSON_VALUE])
	fun matchHealthElementsBy(
		@RequestBody filter: AbstractFilterDto<HealthElementDto>,
	): Flux<String> = healthElementService
		.matchEntitiesBy(
			filter = filterV2Mapper.tryMap(filter).orThrow(),
		).injectReactorContext()

	@Operation(description = "Shares one or more health elements with one or more data owners but does not return the updated entity.")
	@PutMapping("/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimal(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		emitAll(
			healthElementService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share health elements in bulk without returning them and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimalWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		emitAll(
			healthElementService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@GetMapping("/conflicts", produces = [APPLICATION_JSON_VALUE])
	fun getConflictingEntitiesIds(): Flux<String> =
		healthElementService.getConflictingEntitiesIds().injectReactorContext()

	@GetMapping("/conflicts/of")
	fun getConflictsForEntity(
		@RequestParam entityId: String,
	): Flux<HealthElementDto> =
		healthElementService.getConflictsFor(entityId)
			.toDto()
			.injectReactorContext()

	@PostMapping("/conflicts/winner")
	fun declareConflictWinner(
		@RequestBody request: ConflictResolutionRequestDto<HealthElementDto>
	): Mono<ConflictResolutionResultDto<HealthElementDto>> = reactorCacheInjector.monoWithCachedContext(10) {
		val result = healthElementService.declareConflictWinner(
			entity = request.document.toDomain(),
			conflictsToPurge = request.conflictsToPurge
		)
		conflictResolutionV2Mapper.map(result) { it.toDto() }
	}

	@PostMapping("/conflicts/solve")
	fun autoSolveConflicts(
		@RequestBody entityIds: List<String>,
		@RequestParam strategy: ConflictResolutionStrategyDto?
	): Flux<MergeResultDto> = healthElementService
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
	fun matchHealthElementsByCustomFilter(
		@RequestBody filter: CustomFilterDto,
	): PaginatedFlux<IdWithValueDto> = healthElementService.matchByCustomFilter(
		filter = healthElementCustomFilterV2Mapper.map(filter),
	).mapElements<IdWithValue, IdWithValueDto> {
		idWithValueV2Mapper.map(it)
	}.asPaginatedFlux()
}
