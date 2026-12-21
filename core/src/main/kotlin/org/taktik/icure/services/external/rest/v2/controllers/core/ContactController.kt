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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactor.mono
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
import org.taktik.couchdb.exception.DocumentNotFoundException
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asyncservice.ContactService
import org.taktik.icure.cache.ReactorCacheInjector
import org.taktik.icure.config.CardinalVersionConfig
import org.taktik.icure.config.SharedPaginationConfig
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.Contact
import org.taktik.icure.entities.conflicts.ConflictResolutionStrategy
import org.taktik.icure.exceptions.ForbiddenException
import org.taktik.icure.pagination.PaginatedFlux
import org.taktik.icure.pagination.asPaginatedFlux
import org.taktik.icure.pagination.mapElements
import org.taktik.icure.services.external.rest.v2.dto.ContactDto
import org.taktik.icure.services.external.rest.v2.dto.IcureStubDto
import org.taktik.icure.services.external.rest.v2.dto.IdWithRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsAndRevDto
import org.taktik.icure.services.external.rest.v2.dto.ListOfIdsDto
import org.taktik.icure.services.external.rest.v2.dto.PaginatedDocumentKeyIdPair
import org.taktik.icure.services.external.rest.v2.dto.PaginatedList
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionRequestDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionResultDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.ConflictResolutionStrategyDto
import org.taktik.icure.services.external.rest.v2.dto.conflicts.MergeResultDto
import org.taktik.icure.services.external.rest.v2.dto.couchdb.DocIdentifierDto
import org.taktik.icure.services.external.rest.v2.dto.data.LabelledOccurenceDto
import org.taktik.icure.services.external.rest.v2.dto.embed.ContentDto
import org.taktik.icure.services.external.rest.v2.dto.embed.ServiceDto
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
import org.taktik.icure.pagination.PaginationElement
import org.taktik.icure.services.external.rest.v2.dto.dao.IdWithValueDto
import org.taktik.icure.services.external.rest.v2.dto.filter.CustomFilterDto
import org.taktik.icure.services.external.rest.v2.mapper.ContactV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.IdWithRevV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.MappersWithCustomExtensions.mapFromDtoWithExtension
import org.taktik.icure.services.external.rest.v2.mapper.StubV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.ConflictResolutionStrategyV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.conflicts.MergeResultV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.couchdb.DocIdentifierV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.dao.IdWithValueV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.embed.ServiceV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.ContactCustomFilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterChainV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.FilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.filter.ServiceCustomFilterV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.ContactBulkShareResultV2Mapper
import org.taktik.icure.services.external.rest.v2.mapper.requests.EntityShareOrMetadataUpdateRequestV2Mapper
import org.taktik.icure.services.external.rest.v2.utils.paginatedList
import org.taktik.icure.utils.FuzzyValues
import org.taktik.icure.utils.JsonString
import org.taktik.icure.utils.injectCachedReactorContext
import org.taktik.icure.utils.injectReactorContext
import org.taktik.icure.utils.orThrow
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.*

@RestController("contactControllerV2")
@Profile("app")
@RequestMapping("/rest/v2/contact")
@Tag(name = "contact")
class ContactController(
	private val contactService: ContactService,
	private val sessionLogic: SessionInformationProvider,
	private val contactV2Mapper: ContactV2Mapper,
	private val serviceV2Mapper: ServiceV2Mapper,
	private val filterChainV2Mapper: FilterChainV2Mapper,
	private val filterV2Mapper: FilterV2Mapper,
	private val stubV2Mapper: StubV2Mapper,
	private val docIdentifierV2Mapper: DocIdentifierV2Mapper,
	private val bulkShareResultV2Mapper: ContactBulkShareResultV2Mapper,
	private val entityShareOrMetadataUpdateRequestV2Mapper: EntityShareOrMetadataUpdateRequestV2Mapper,
	private val reactorCacheInjector: ReactorCacheInjector,
	private val paginationConfig: SharedPaginationConfig,
	private val idWithRevV2Mapper: IdWithRevV2Mapper,
	private val objectMapper: ObjectMapper,
	private val conflictResolutionV2Mapper: ConflictResolutionV2Mapper,
	private val mergeResultV2Mapper: MergeResultV2Mapper,
	private val conflictResolutionStrategyV2Mapper: ConflictResolutionStrategyV2Mapper,
	private val cardinalVersionConfig: CardinalVersionConfig,
	private val customEntitiesConfigurationProvider: CachedCustomEntitiesConfigurationProvider,
	private val scopePathProvider: MapperScopePathProvider,
	private val builtinValidationConfigsProvider: ExtendableBuiltinEntityValidatorMapperConfigsProvider,
	private val contactCustomFilterV2Mapper: ContactCustomFilterV2Mapper,
	private val serviceCustomFilterV2Mapper: ServiceCustomFilterV2Mapper,
	private val idWithValueV2Mapper: IdWithValueV2Mapper
) {
	private suspend fun ContactDto.toDomain(): Contact {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		return mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::contact,
			{ dto, ctx -> contactV2Mapper.map(dto, versionCtx, ctx) },
			scopePathProvider.getScopePathFor("Contact"),
			builtinValidationConfigsProvider,
		)
	}

	private suspend fun List<ContactDto>.toDomain(): List<Contact> {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		return mapFromDtoWithExtension(
			this,
			{ customEntitiesConfigurationProvider.getConfigForCurrentUser() },
			StandardRootEntitiesExtensionConfig::contact,
			{ dto: ContactDto, ctx -> contactV2Mapper.map(dto, versionCtx, ctx) },
			scopePathProvider.getScopePathFor("Contact"),
			builtinValidationConfigsProvider,
		)
	}

	private suspend fun Contact.toDto(): ContactDto {
		return contactV2Mapper.map(this, cardinalVersionConfig.getMappingContextForCurrentUser())
	}

	private suspend fun toDtoLambda(): (Contact) -> ContactDto {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		return { contactV2Mapper.map(it, versionCtx) }
	}

	private suspend fun List<Contact>.toDto(): List<ContactDto> {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		return map { contactV2Mapper.map(it, versionCtx) }
	}

	private fun Flow<Contact>.toDto(): Flow<ContactDto> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(this@toDto.map { contactV2Mapper.map(it, versionCtx) })
	}

	@JvmName("toDtoPagintion")
	private fun Flow<PaginationElement>.toDto(): Flow<PaginationElement> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(this@toDto.mapElements<Contact, ContactDto> { contactV2Mapper.map(it, versionCtx) })
	}



	@Operation(summary = "Get an empty content")
	@GetMapping("/service/content/empty")
	fun getEmptyContent(): ContentDto = ContentDto()

	@Operation(summary = "Create a contact with the current user", description = "Returns an instance of created contact.")
	@PostMapping
	fun createContact(
		@RequestBody c: ContactDto,
	): Mono<ContactDto> = mono {
		val contact = contactService.createContact(c.toDomain())
		contact.toDto()
	}

	@Operation(summary = "Create a contact and notify the given data owners")
	@PostMapping("/withNotifications")
	fun createContactWithNotifications(
		@RequestBody contact: EntityWithNotificationsDto<ContactDto>,
	): Mono<ContactDto> = mono {
		contactService.createContact(
			contact.entity.toDomain(),
			contact.notify
		).toDto()
	}

	@Operation(summary = "Get a contact")
	@GetMapping("/{contactId}")
	fun getContact(
		@PathVariable contactId: String,
	): Mono<ContactDto> = mono {
		val contact =
			contactService.getContact(contactId)
				?: throw ResponseStatusException(
					HttpStatus.NOT_FOUND,
					"Getting Contact failed. Possible reasons: no such contact exists, or server error. Please try again or read the server logger.",
				)
		contact.toDto()
	}

	@Operation(summary = "Get contacts")
	@PostMapping("/byIds")
	fun getContacts(
		@RequestBody contactIds: ListOfIdsDto,
	): Flux<ContactDto> {
		require(contactIds.ids.isNotEmpty()) {
			"You must specify at least one id."
		}
		return contactService
			.getContacts(contactIds.ids)
			.toDto()
			.injectReactorContext()
	}

	@Operation(summary = "Get the list of all used codes frequencies in services")
	@GetMapping("/service/codes/{codeType}/{minOccurrences}")
	fun getServiceCodesOccurrences(
		@PathVariable codeType: String,
		@PathVariable minOccurrences: Long,
	): Mono<List<LabelledOccurenceDto>> = mono {
		contactService
			.getServiceCodesOccurences(
				// TODO might need to be handled at service level by permission
				sessionLogic.getCurrentSessionContext().getHealthcarePartyId()
					?: throw ForbiddenException("Current user is not a healthcare party"),
				codeType,
				minOccurrences,
			).map { LabelledOccurenceDto(it.label, it.occurence) }
	}

	@Operation(summary = "List contacts found By Healthcare Party and service Id.")
	@GetMapping("/byHcPartyServiceId")
	fun listContactByHCPartyServiceId(
		@RequestParam hcPartyId: String,
		@RequestParam serviceId: String,
	): Flux<ContactDto> = contactService
		.listContactsByHcPartyServiceId(hcPartyId, serviceId)
		.toDto()
		.injectReactorContext()

	@Operation(summary = "List contacts found By externalId.")
	@PostMapping("/byExternalId")
	fun listContactsByExternalId(
		@RequestParam externalId: String,
	): Flux<ContactDto> = contactService
		.listContactsByExternalId(externalId)
		.toDto()
		.injectReactorContext()

	@Operation(summary = "List contacts found By Healthcare Party and form Id.")
	@GetMapping("/byHcPartyFormId")
	fun listContactsByHCPartyAndFormId(
		@RequestParam hcPartyId: String,
		@RequestParam formId: String,
	): Flux<ContactDto> {
		val contactList = contactService.listContactsByHcPartyAndFormId(hcPartyId, formId)
		return contactList.toDto().injectReactorContext()
	}

	@Operation(summary = "List contacts found By Healthcare Party and form Id.")
	@PostMapping("/byHcPartyFormIds")
	fun listContactsByHCPartyAndFormIds(
		@RequestParam hcPartyId: String,
		@RequestBody formIds: ListOfIdsDto,
	): Flux<ContactDto> {
		if (formIds.ids.isEmpty()) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "A required query parameter was not specified for this request.")
		}
		val contactList = contactService.listContactsByHcPartyAndFormIds(hcPartyId, formIds.ids)

		return contactList.toDto().injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listContactIdsByDataOwnerPatientOpeningDate instead")
	@Operation(summary = "List contacts found By healthcare party and Patient foreign keys.")
	@PostMapping("/byHcPartyPatientForeignKeys")
	fun listContactsByHCPartyAndPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestBody patientForeignKeys: ListOfIdsDto,
	): Flux<ContactDto> {
		if (patientForeignKeys.ids.isEmpty()) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "A required query parameter was not specified for this request.")
		}
		val contactList = contactService.listContactsByHCPartyAndPatient(hcPartyId, patientForeignKeys.ids)

		return contactList.toDto().injectReactorContext()
	}

	@Operation(summary = "Find Contact ids by data owner id, patient secret keys and opening date.")
	@PostMapping("/byDataOwnerPatientOpeningDate", produces = [APPLICATION_JSON_VALUE])
	fun listContactIdsByDataOwnerPatientOpeningDate(
		@RequestParam dataOwnerId: String,
		@RequestParam(required = false) startDate: Long?,
		@RequestParam(required = false) endDate: Long?,
		@RequestParam(required = false) descending: Boolean?,
		@RequestBody secretPatientKeys: ListOfIdsDto,
	): Flux<String> {
		require(secretPatientKeys.ids.isNotEmpty()) {
			"You need to provide at least one secret patient key"
		}
		return contactService
			.listContactIdsByDataOwnerPatientOpeningDate(
				dataOwnerId = dataOwnerId,
				secretForeignKeys = secretPatientKeys.ids.toSet(),
				startDate = startDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				endDate = endDate?.let { FuzzyValues.getFuzzyDateTime(it) },
				descending = descending ?: false,
			).injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listContactIdsByDataOwnerPatientOpeningDate instead")
	@Operation(summary = "List contacts found By healthcare party and secret foreign keys.", description = "Keys must be delimited by comma.")
	@GetMapping("/byHcPartySecretForeignKeys")
	fun listContactsByHCPartyAndPatientSecretFKeys(
		@RequestParam hcPartyId: String,
		@RequestParam secretFKeys: String,
		@RequestParam(required = false) planOfActionsIds: String?,
		@RequestParam(required = false) skipClosedContacts: Boolean?,
	): Flux<ContactDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		val contactList = contactService.listContactsByHCPartyAndPatient(hcPartyId, secretPatientKeys)

		return if (planOfActionsIds != null) {
			val poaids = planOfActionsIds.split(',')
			contactList
				.filter { c ->
					(skipClosedContacts == null || !skipClosedContacts || c.closingDate == null) &&
						!Collections.disjoint(c.subContacts.map { it.planOfActionId }, poaids)
				}.toDto()
				.injectReactorContext()
		} else {
			contactList
				.filter { c ->
					skipClosedContacts == null || !skipClosedContacts || c.closingDate == null
				}.toDto()
				.injectReactorContext()
		}
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listContactIdsByDataOwnerPatientOpeningDate instead")
	@Operation(summary = "List contacts found by healthcare party and secret foreign keys.")
	@PostMapping("/byHcPartySecretForeignKeys")
	fun listContactsByHCPartyAndPatientSecretFKeys(
		@RequestParam hcPartyId: String,
		@RequestBody secretPatientKeys: List<String>,
		@RequestParam(required = false) planOfActionsIds: String?,
		@RequestParam(required = false) skipClosedContacts: Boolean?,
	): Flux<ContactDto> {
		val contactList = contactService.listContactsByHCPartyAndPatient(hcPartyId, secretPatientKeys)

		return if (planOfActionsIds != null) {
			val poaids = planOfActionsIds.split(',')
			contactList
				.filter { c ->
					(skipClosedContacts == null || !skipClosedContacts || c.closingDate == null) &&
						!Collections.disjoint(c.subContacts.map { it.planOfActionId }, poaids)
				}.toDto()
				.injectReactorContext()
		} else {
			contactList
				.filter { c ->
					skipClosedContacts == null || !skipClosedContacts || c.closingDate == null
				}.toDto()
				.injectReactorContext()
		}
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use findContactsDelegationsStubsByIds instead")
	@Operation(summary = "List contacts found By Healthcare Party and secret foreign keys.", description = "Keys must be delimited by comma.")
	@GetMapping("/byHcPartySecretForeignKeys/delegations")
	fun listContactsDelegationsStubsByHCPartyAndPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestParam secretFKeys: String,
	): Flux<IcureStubDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		return contactService
			.listContactsByHCPartyAndPatient(hcPartyId, secretPatientKeys)
			.map { contact ->
				stubV2Mapper.mapToStub(contact)
			}.injectReactorContext()
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use findContactsDelegationsStubsByIds instead")
	@Operation(summary = "List contacts found By Healthcare Party and secret foreign keys.")
	@PostMapping("/byHcPartySecretForeignKeys/delegations")
	fun findContactsDelegationsStubsByHCPartyPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestBody secretPatientKeys: List<String>,
	): Flux<IcureStubDto> = contactService
		.listContactsByHCPartyAndPatient(hcPartyId, secretPatientKeys)
		.map { contact ->
			stubV2Mapper.mapToStub(contact)
		}.injectReactorContext()

	@Operation(summary = "List contact stubs found by ids.")
	@PostMapping("/delegations")
	fun findContactsDelegationsStubsByIds(
		@RequestBody contactIds: ListOfIdsDto,
	): Flux<IcureStubDto> = contactService
		.getContacts(contactIds.ids)
		.map { contact -> stubV2Mapper.mapToStub(contact) }
		.injectReactorContext()

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listContactIdsByDataOwnerPatientOpeningDate instead")
	@Operation(summary = "Close contacts for healthcare party and secret foreign keys.", description = "Keys must be delimited by comma")
	@PutMapping("/byHcPartySecretForeignKeys/close")
	fun closeForHCPartyPatientForeignKeys(
		@RequestParam hcPartyId: String,
		@RequestParam secretFKeys: String,
	): Flux<ContactDto> {
		val secretPatientKeys = secretFKeys.split(',').map { it.trim() }
		val contactFlow = contactService.listContactsByHCPartyAndPatient(hcPartyId, secretPatientKeys)

		val savedOrFailed =
			contactFlow.mapNotNull { c ->
				if (c.closingDate == null) {
					contactService.modifyContact(c.copy(closingDate = FuzzyValues.getFuzzyDateTime(LocalDateTime.now(), ChronoUnit.SECONDS)))
				} else {
					null
				}
			}

		return savedOrFailed.toDto().injectCachedReactorContext(reactorCacheInjector, 100)
	}

	@Operation(summary = "Delete multiple Contacts")
	@PostMapping("/delete/batch")
	fun deleteContacts(
		@RequestBody contactIds: ListOfIdsDto,
	): Flux<DocIdentifierDto> = contactService
		.deleteContacts(
			contactIds.ids.map { IdAndRev(it, null) },
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Delete contacts in bulk and notify the given data owners")
	@PostMapping("/withNotifications/delete/batch")
	fun deleteContactsWithNotifications(
		@RequestBody contacts: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<DocIdentifierDto> = flow {
		emitAll(
			contactService.deleteContacts(
				contacts.map { idWithRevV2Mapper.map(it.entity) },
				contacts.associate { it.entity.id to it.notify },
			).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) },
		)
	}.injectReactorContext()

	@Operation(summary = "Delete multiple Contacts if they match the provided revs")
	@PostMapping("/delete/batch/withrev")
	fun deleteContactsWithRev(
		@RequestBody contactIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = contactService
		.deleteContacts(
			contactIds.ids.map(idWithRevV2Mapper::map),
		).map { docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev)) }
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Delete a Contact")
	@DeleteMapping("/{contactId}")
	fun deleteContact(
		@PathVariable contactId: String,
		@RequestParam(required = false) rev: String? = null,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		contactService.deleteContact(contactId, rev).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@Operation(summary = "Delete a contact and notify the given data owners")
	@PostMapping("/withNotifications/delete")
	fun deleteContactWithNotifications(
		@RequestBody contact: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<DocIdentifierDto> = mono {
		contactService.deleteContact(contact.entity.id, contact.entity.rev, contact.notify).let {
			docIdentifierV2Mapper.map(DocIdentifier(it.id, it.rev))
		}
	}

	@PostMapping("/undelete/{contactId}")
	fun undeleteContact(
		@PathVariable contactId: String,
		@RequestParam(required = true) rev: String,
	): Mono<ContactDto> = reactorCacheInjector.monoWithCachedContext(10) {
		contactService.undeleteContact(contactId, rev).toDto()
	}

	@Operation(summary = "Undelete a contact and notify the given data owners")
	@PostMapping("/withNotifications/undelete")
	fun undeleteContactWithNotifications(
		@RequestBody contact: EntityWithNotificationsDto<IdWithRevDto>,
	): Mono<ContactDto> = mono {
		contactService.undeleteContact(
			contact.entity.id,
			requireNotNull(contact.entity.rev) { "The rev of the contact to undelete is required" },
			contact.notify,
		).toDto()
	}

	@PostMapping("/undelete/batch")
	fun undeleteContacts(
		@RequestBody contactIds: ListOfIdsAndRevDto,
	): Flux<ContactDto> = contactService
		.undeleteContacts(
			contactIds.ids.map(idWithRevV2Mapper::map),
		).toDto()
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Undelete contacts in bulk and notify the given data owners")
	@PostMapping("/withNotifications/undelete/batch")
	fun undeleteContactsWithNotifications(
		@RequestBody contacts: List<EntityWithNotificationsDto<IdWithRevDto>>,
	): Flux<ContactDto> = flow {
		emitAll(
			contactService.undeleteContacts(
				contacts.map { idWithRevV2Mapper.map(it.entity) },
				contacts.associate { it.entity.id to it.notify },
			).map { it.toDto() },
		)
	}.injectReactorContext()


	@DeleteMapping("/purge/{contactId}")
	fun purgeContact(
		@PathVariable contactId: String,
		@RequestParam(required = true) rev: String,
	): Mono<DocIdentifierDto> = reactorCacheInjector.monoWithCachedContext(10) {
		contactService.purgeContact(contactId, rev).let(docIdentifierV2Mapper::map)
	}

	@PostMapping("/purge/batch")
	fun purgeContacts(
		@RequestBody contactIds: ListOfIdsAndRevDto,
	): Flux<DocIdentifierDto> = contactService
		.purgeContacts(
			contactIds.ids.map(idWithRevV2Mapper::map),
		).map(docIdentifierV2Mapper::map)
		.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Modify a contact", description = "Returns the modified contact.")
	@PutMapping
	fun modifyContact(
		@RequestBody contactDto: ContactDto,
	): Mono<ContactDto> = reactorCacheInjector.monoWithCachedContext(10) {
		contactService.modifyContact(contactDto.toDomain()).toDto()
	}

	@Operation(summary = "Modify a contact and notify the given data owners")
	@PutMapping("/withNotifications")
	fun modifyContactWithNotifications(
		@RequestBody contact: EntityWithNotificationsDto<ContactDto>,
	): Mono<ContactDto> = mono {
		contactService.modifyContact(contact.entity.toDomain(), contact.notify).toDto()
	}

	@Operation(summary = "Modify a batch of contacts", description = "Returns the modified contacts.")
	@PutMapping("/batch")
	fun modifyContacts(
		@RequestBody contactDtos: List<ContactDto>,
	): Flux<ContactDto> = flow {
		val contacts = contactService.modifyContacts(contactDtos.toDomain())
		emitAll(contacts.toDto())
	}.injectCachedReactorContext(reactorCacheInjector, 100)

	@Operation(summary = "Modify contacts in bulk and notify the given data owners")
	@PutMapping("/withNotifications/batch")
	fun modifyContactsWithNotifications(
		@RequestBody contacts: List<EntityWithNotificationsDto<ContactDto>>,
	): Flux<ContactDto> = flow {
		val modifiedContacts = contactService.modifyContacts(
			contacts.map { it.entity }.toDomain(),
			contacts.associate { it.entity.id to it.notify },
		)
		emitAll(modifiedContacts.map { it.toDto() })
	}.injectReactorContext()

	@Operation(summary = "Create a batch of contacts", description = "Returns the modified contacts.")
	@PostMapping("/batch")
	fun createContacts(
		@RequestBody contactDtos: List<ContactDto>,
	): Flux<ContactDto> = flow {
		val contacts = contactService.createContacts(contactDtos.toDomain())
		emitAll(contacts.toDto())
	}.injectReactorContext()

	@Operation(summary = "Create contacts in bulk and notify the given data owners")
	@PostMapping("/withNotifications/batch")
	fun createContactsWithNotifications(
		@RequestBody contacts: List<EntityWithNotificationsDto<ContactDto>>,
	): Flux<ContactDto> = flow {
		val createdContacts = contactService.createContacts(
			contacts.map { it.entity }.toDomain(),
			contacts.associate { it.entity.id to it.notify },
		)
		emitAll(createdContacts.map { it.toDto() })
	}.injectReactorContext()

	@Operation(
		summary = "List contacts for the current user (HcParty) or the given hcparty in the filter ",
		description = "Returns a list of contacts along with next start keys and Document ID. If the nextStartKey is Null it means that this is the last page.",
	)
	@PostMapping("/filter")
	fun filterContactsBy(
		@Parameter(description = "A Contact document ID") @RequestParam(required = false) startDocumentId: String?,
		@Parameter(description = "Number of rows") @RequestParam(required = false) limit: Int?,
		@RequestBody filterChain: FilterChain<ContactDto>,
	): Mono<PaginatedList<ContactDto>> = mono {
		val realLimit = limit ?: paginationConfig.defaultLimit

		val paginationOffset = PaginationOffset(null, startDocumentId, null, realLimit + 1)

		val contacts = contactService.filterEntitiesBy(paginationOffset, filterChainV2Mapper.tryMap(filterChain).orThrow())

		contacts.paginatedList<Contact, ContactDto>(toDtoLambda(), realLimit, objectMapper = objectMapper)
	}

	@Operation(summary = "Get the ids of the Contacts matching the provided filter.")
	@PostMapping("/match", produces = [APPLICATION_JSON_VALUE])
	fun matchContactsBy(
		@RequestBody filter: AbstractFilterDto<ContactDto>,
	): Flux<String> = contactService
		.matchEntitiesBy(
			filter = filterV2Mapper.tryMap(filter).orThrow(),
		).injectReactorContext()

	@Operation(summary = "Get a Service by id")
	@GetMapping("/service/{serviceId}")
	fun getService(
		@Parameter(description = "The id of the service to retrieve") @PathVariable serviceId: String,
	): Mono<ServiceDto> = mono {
		contactService.getService(serviceId)?.let { serviceV2Mapper.map(it) }
			?: throw DocumentNotFoundException("Service with id $serviceId not found.")
	}

	@Operation(
		summary = "List services for the current user (HcParty) or the given hcparty in the filter ",
		description = "Returns a list of contacts along with next start keys and Document ID. If the nextStartKey is Null it means that this is the last page.",
	)
	@PostMapping("/service/filter")
	fun filterServicesBy(
		@Parameter(description = "A Contact document ID") @RequestParam(required = false) startDocumentId: String?,
		@Parameter(description = "Number of rows") @RequestParam(required = false) limit: Int?,
		@RequestBody filterChain: FilterChain<ServiceDto>,
	): Mono<PaginatedList<ServiceDto>> = mono {
		val realLimit = limit ?: paginationConfig.defaultLimit

		val paginationOffset = PaginationOffset(null, startDocumentId, null, realLimit + 1)
		val mappedFilterChain = filterChainV2Mapper.tryMap(filterChain).orThrow()
		val services: List<ServiceDto> =
			mappedFilterChain
				.applyTo(
					contactService.filterServices(paginationOffset, mappedFilterChain),
					sessionLogic.getSearchKeyMatcher(),
				).map { serviceV2Mapper.map(it) }
				.toList()

		if (services.size <= realLimit) {
			PaginatedList(services, null)
		} else {
			val nextKeyPair = services.lastOrNull()?.let { PaginatedDocumentKeyIdPair(null, it.id) }
			val rows = services.subList(0, services.size - 1)
			PaginatedList(rows, nextKeyPair)
		}
	}

	@Operation(summary = "Get the ids of the Services matching the provided filter.")
	@PostMapping("/service/match", produces = [APPLICATION_JSON_VALUE])
	fun matchServicesBy(
		@RequestBody filter: AbstractFilterDto<ServiceDto>,
	): Flux<String> = contactService
		.matchServicesBy(
			filter = filterV2Mapper.tryMap(filter).orThrow(),
		).injectReactorContext()

	@Operation(summary = "List Services with provided ids", description = "Returns a list of services")
	@PostMapping("/service")
	fun getServices(
		@RequestBody ids: ListOfIdsDto,
	): Flux<ServiceDto> = contactService.getServices(ids.ids).map { svc -> serviceV2Mapper.map(svc) }.injectReactorContext()

	@Operation(summary = "List services linked to provided ids ", description = "Returns a list of services")
	@PostMapping("/service/linkedTo")
	fun getServicesLinkedTo(
		@Parameter(description = "The type of the link") @RequestParam(required = false) linkType: String?,
		@RequestBody ids: ListOfIdsDto,
	): Flux<ServiceDto> = contactService.getServicesLinkedTo(ids.ids, linkType).map { svc -> serviceV2Mapper.map(svc) }.injectReactorContext()

	@Operation(summary = "List services by related association id", description = "Returns a list of services")
	@GetMapping("/service/associationId")
	fun listServicesByAssociationId(
		@RequestParam associationId: String,
	): Flux<ServiceDto> = contactService.listServicesByAssociationId(associationId).map { svc -> serviceV2Mapper.map(svc) }.injectReactorContext()

	@Operation(
		summary = "List services linked to a health element",
		description = "Returns the list of services linked to the provided health element id",
	)
	@GetMapping("/service/healthElementId/{healthElementId}")
	fun listServicesByHealthElementId(
		@PathVariable healthElementId: String,
		@Parameter(description = "hcPartyId", required = true) @RequestParam hcPartyId: String,
	): Flux<ServiceDto> = contactService
		.listServicesByHcPartyAndHealthElementIds(hcPartyId, listOf(healthElementId))
		.map { svc -> serviceV2Mapper.map(svc) }
		.injectReactorContext()

	@Operation(summary = "List contacts by opening date parties with(out) pagination", description = "Returns a list of contacts.")
	@GetMapping("/byOpeningDate")
	fun findContactsByOpeningDate(
		@Parameter(description = "The contact openingDate", required = true) @RequestParam startDate: Long,
		@Parameter(description = "The contact max openingDate", required = true) @RequestParam endDate: Long,
		@Parameter(description = "hcPartyId", required = true) @RequestParam hcPartyId: String,
		@Parameter(description = "The start key for pagination") @RequestParam(required = false) startKey: JsonString?,
		@Parameter(description = "A contact party document ID") @RequestParam(required = false) startDocumentId: String?,
		@Parameter(description = "Number of rows") @RequestParam(required = false) limit: Int?,
	): PaginatedFlux<ContactDto> {
		val key = startKey?.let { objectMapper.readValue<ComplexKey>(it) }
		val paginationOffset = PaginationOffset(key, startDocumentId, null, limit ?: paginationConfig.defaultLimit)
		return contactService
			.listContactsByOpeningDate(hcPartyId, startDate, endDate, paginationOffset)
			.toDto()
			.asPaginatedFlux()
	}

	@Operation(description = "Shares one or more contacts with one or more data owners")
	@PutMapping("/bulkSharedMetadataUpdate")
	fun bulkShare(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<ContactDto>> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(
			contactService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it, versionCtx) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share contacts in bulk and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdate")
	fun bulkShareWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<ContactDto>> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(
			contactService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it, versionCtx) },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(description = "Shares one or more contacts with one or more data owners but does not return the updated entity.")
	@PutMapping("/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimal(
		@RequestBody request: BulkShareOrUpdateMetadataParamsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(
			contactService
				.bulkShareOrUpdateMetadata(
					entityShareOrMetadataUpdateRequestV2Mapper.map(request),
				).map { bulkShareResultV2Mapper.map(it, versionCtx).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@Operation(summary = "Share contacts in bulk without returning them and notify the given data owners")
	@PutMapping("/withNotifications/bulkSharedMetadataUpdateMinimal")
	fun bulkShareMinimalWithNotifications(
		@RequestBody bulkShare: BulkShareWithNotificationsDto,
	): Flux<EntityBulkShareResultDto<Nothing>> = flow {
		val versionCtx = cardinalVersionConfig.getMappingContextForCurrentUser()
		emitAll(
			contactService.bulkShareOrUpdateMetadata(
				entityShareOrMetadataUpdateRequestV2Mapper.map(bulkShare.request),
				bulkShare.notify,
			).map { bulkShareResultV2Mapper.map(it, versionCtx).minimal() },
		)
	}.injectCachedReactorContext(reactorCacheInjector, 50)

	@GetMapping("/conflicts", produces = [APPLICATION_JSON_VALUE])
	fun getConflictingEntitiesIds(): Flux<String> =
		contactService.getConflictingEntitiesIds().injectReactorContext()

	@GetMapping("/conflicts/of")
	fun getConflictsForEntity(
		@RequestParam entityId: String,
	): Flux<ContactDto> =
		contactService.getConflictsFor(entityId)
			.toDto()
			.injectReactorContext()

	@PostMapping("/conflicts/winner")
	fun declareConflictWinner(
		@RequestBody request: ConflictResolutionRequestDto<ContactDto>
	): Mono<ConflictResolutionResultDto<ContactDto>> = reactorCacheInjector.monoWithCachedContext(10) {
		val result = contactService.declareConflictWinner(
			entity = request.document.toDomain(),
			conflictsToPurge = request.conflictsToPurge
		)
		conflictResolutionV2Mapper.map(result) { it.toDto() }
	}

	@PostMapping("/conflicts/solve")
	fun autoSolveConflicts(
		@RequestBody entityIds: List<String>,
		@RequestParam strategy: ConflictResolutionStrategyDto?
	): Flux<MergeResultDto> = contactService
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
	fun matchContactsByCustomFilter(
		@RequestBody filter: CustomFilterDto,
	): PaginatedFlux<IdWithValueDto> = contactService.matchByCustomFilter(
		filter = contactCustomFilterV2Mapper.map(filter),
	).mapElements<IdWithValue, IdWithValueDto> {
		idWithValueV2Mapper.map(it)
	}.asPaginatedFlux()

	@PostMapping("/service/matchByCustom")
	fun matchServicesByCustomFilter(
		@RequestBody filter: CustomFilterDto,
	): PaginatedFlux<IdWithValueDto> = contactService.matchServicesByCustomFilter(
		filter = serviceCustomFilterV2Mapper.map(filter),
	).mapElements<IdWithValue, IdWithValueDto> {
		idWithValueV2Mapper.map(it)
	}.asPaginatedFlux()
}
