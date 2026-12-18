/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.asynclogic.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import org.taktik.icure.asyncdao.CalendarItemDAO
import org.taktik.icure.asyncdao.UserDAO
import org.taktik.icure.asyncdao.results.filterSuccessfulUpdates
import org.taktik.icure.asynclogic.AgendaLogic
import org.taktik.icure.asynclogic.CalendarItemLogic
import org.taktik.icure.asynclogic.ConflictResolutionLogic
import org.taktik.icure.asynclogic.ExchangeDataMapLogic
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asynclogic.base.CustomFilteringLogic
import org.taktik.icure.asynclogic.base.LazySecurityAndValidationConfiguration
import org.taktik.icure.asynclogic.base.impl.EntityWithEncryptionMetadataLogic
import org.taktik.icure.asynclogic.impl.filter.Filters
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.datastore.DatastoreInstanceProvider
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.Agenda
import org.taktik.icure.entities.CalendarItem
import org.taktik.icure.entities.embed.SecurityMetadata
import org.taktik.icure.mergers.Merger
import org.taktik.icure.pagination.PaginationElement
import org.taktik.icure.pagination.limitIncludingKey
import org.taktik.icure.pagination.toPaginatedFlow
import org.taktik.icure.utils.mergeUniqueValuesForSearchKeys
import org.taktik.icure.utils.toComplexKeyPaginationOffset
import org.taktik.icure.validation.aspect.Fixer

open class CalendarItemLogicImpl(
	private val calendarItemDAO: CalendarItemDAO,
	private val agendaLogic: AgendaLogic,
	protected val userDAO: UserDAO,
	exchangeDataMapLogic: ExchangeDataMapLogic,
	sessionLogic: SessionInformationProvider,
	datastoreInstanceProvider: DatastoreInstanceProvider,
	fixer: Fixer,
	securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
	filters: Filters,
	merger: Merger<CalendarItem>
) : EntityWithEncryptionMetadataLogic<CalendarItem, CalendarItemDAO>(
		fixer,
		securityAndValidationConfigurationProvider,
		sessionLogic,
		datastoreInstanceProvider,
		exchangeDataMapLogic,
		filters,
	), CalendarItemLogic,
	CustomFilteringLogic by CustomFilteringLogicImpl(dao = calendarItemDAO, datastoreInstanceProvider = datastoreInstanceProvider),
	ConflictResolutionLogic<CalendarItem> by ConflictResolutionLogicImpl(calendarItemDAO, merger, datastoreInstanceProvider)
{

	override suspend fun fix(
		doc: CalendarItem,
		isCreate: Boolean,
		configuration: LazySecurityAndValidationConfiguration,
	): CalendarItem = fillHcpIdFromAgendaIfNecessary(
		fixedCalendarItem = super.fix(doc, isCreate, configuration),
		isCreate = isCreate,
		agendaId = doc.agendaId,
		configuration = configuration,
		userDAO = userDAO,
		getDatastoreInformation = { getInstanceAndGroup() },
		getAgenda = { _, id -> agendaLogic.getAgenda(id) },
	)

	override suspend fun createCalendarItem(calendarItem: CalendarItem): CalendarItem = createEntity(calendarItem)

	override fun createCalendarItems(calendarItems: List<CalendarItem>) = flow {
		val datastoreInformation = getInstanceAndGroup()
		val configuration = securityAndValidationConfigurationProvider.getCurrentConfiguration()
		val fixConfiguration = LazySecurityAndValidationConfiguration.loaded(configuration)
		emitAll(
			calendarItemDAO.saveBulk(
				datastoreInformation,
				// Checked before the fixes, which may need to read the agenda and its user
				calendarItems.onEach { checkValidityForCreation(it, configuration) }.map { calendarItem ->
					fix(calendarItem, isCreate = true, fixConfiguration)
				}
			).filterSuccessfulUpdates()
		)
	}

	override fun getAllCalendarItems(offset: PaginationOffset<Nothing>): Flow<PaginationElement> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			calendarItemDAO
				.getAllPaginated(datastoreInformation, offset.limitIncludingKey(), Nothing::class.java)
				.toPaginatedFlow<CalendarItem>(offset.limit),
		)
	}

	override suspend fun getCalendarItem(calendarItemId: String) = getEntity(calendarItemId)

	override fun getCalendarItemByPeriodAndHcPartyId(
		startDate: Long,
		endDate: Long,
		hcPartyId: String,
	): Flow<CalendarItem> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			mergeUniqueValuesForSearchKeys(getAllSearchKeysIfCurrentDataOwner(hcPartyId)) { key ->
				calendarItemDAO.listCalendarItemByPeriodAndHcPartyId(datastoreInformation, startDate, endDate, key)
			},
		)
	}

	override fun getCalendarItemByPeriodAndAgendaId(
		startDate: Long,
		endDate: Long,
		agendaId: String,
		descending: Boolean,
	): Flow<CalendarItem> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(calendarItemDAO.listCalendarItemByPeriodAndAgendaId(datastoreInformation, startDate, endDate, agendaId, descending))
	}

	override fun collectFrequenciesByPeriodAndHcPartyId(
		startDate: Long,
		endDate: Long,
		hcPartyId: String,
		extensionInDays: Int?,
	): Flow<Pair<Long, Long>> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(calendarItemDAO.collectFrequenciesByPeriodAndHcPartyId(datastoreInformation, startDate, endDate, hcPartyId, extensionInDays))
	}

	override fun collectFrequenciesByPeriodAndAgendaId(
		startDate: Long,
		endDate: Long,
		agendaId: String,
		extensionInDays: Int?,
	): Flow<Pair<Long, Long>> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(calendarItemDAO.collectFrequenciesByPeriodAndAgendaId(datastoreInformation, startDate, endDate, agendaId, extensionInDays))
	}

	override fun getCalendarItemsByRecurrenceId(
		recurrenceId: String,
		paginationOffset: PaginationOffset<String>,
	): Flow<PaginationElement> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			calendarItemDAO
				.listCalendarItemsByRecurrenceId(datastoreInformation, recurrenceId, paginationOffset.limitIncludingKey())
				.toPaginatedFlow<CalendarItem>(paginationOffset.limit),
		)
	}

	override fun getCalendarItemsByRecurrenceId(recurrenceId: String) = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(calendarItemDAO.listCalendarItemsByRecurrenceId(datastoreInformation, recurrenceId))
	}

	override fun listCalendarItemsByHCPartyAndSecretPatientKeys(
		hcPartyId: String,
		secretPatientKeys: List<String>,
	) = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			calendarItemDAO.listCalendarItemsByHcPartyAndPatient(
				datastoreInformation,
				getAllSearchKeysIfCurrentDataOwner(hcPartyId),
				secretPatientKeys,
			),
		)
	}

	override fun findCalendarItemsByHCPartyAndSecretPatientKeys(
		hcPartyId: String,
		secretPatientKeys: List<String>,
		paginationOffset: PaginationOffset<List<Any>>,
	) = flow {
		val datastoreInformation = getInstanceAndGroup()
		if (secretPatientKeys.size == 1) {
			emitAll(
				calendarItemDAO.findCalendarItemsByHcPartyAndPatient(
					datastoreInformation,
					hcPartyId,
					secretPatientKeys.first(),
					paginationOffset.toComplexKeyPaginationOffset(),
				),
			)
		} else {
			emitAll(
				calendarItemDAO.findCalendarItemsByHcPartyAndPatient(
					datastoreInformation,
					hcPartyId,
					secretPatientKeys.sorted(),
					paginationOffset.toComplexKeyPaginationOffset(),
				),
			)
		}
	}

	override fun getCalendarItems(ids: List<String>): Flow<CalendarItem> = getEntities(ids)

	override fun entityWithUpdatedSecurityMetadata(
		entity: CalendarItem,
		updatedMetadata: SecurityMetadata,
	): CalendarItem = entity.copy(securityMetadata = updatedMetadata)

	override fun findCalendarItemIdsByDataOwnerPatientStartTime(
		dataOwnerId: String,
		secretForeignKeys: Set<String>,
		startDate: Long?,
		endDate: Long?,
		descending: Boolean,
	): Flow<String> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			calendarItemDAO.listCalendarItemIdsByDataOwnerPatientStartTime(
				datastoreInformation,
				getAllSearchKeysIfCurrentDataOwner(dataOwnerId),
				secretForeignKeys,
				startDate,
				endDate,
				descending,
			),
		)
	}

	override fun getGenericDAO(): CalendarItemDAO = calendarItemDAO
	companion object {
		// TODO seems obsolete behaviour, will not work with scoped data owner
		/**
		 * On creation, fills the missing hcpId of a calendar item with the healthcare party of the user of its agenda,
		 * if the [configuration] requires it. The configuration is loaded only if the hcpId is missing.
		 * Public only to be shared with the logic that creates calendar items in other groups.
		 *
		 * @param fixedCalendarItem the calendar item after the generic fixes.
		 * @param agendaId the id of the agenda of the calendar item before the fixes.
		 * @param getDatastoreInformation gives the datastore of the group where the calendar item is created.
		 * @param getAgenda gets an agenda by id from the datastore of the group where the calendar item is created.
		 */
		suspend fun fillHcpIdFromAgendaIfNecessary(
			fixedCalendarItem: CalendarItem,
			isCreate: Boolean,
			agendaId: String?,
			configuration: LazySecurityAndValidationConfiguration,
			userDAO: UserDAO,
			getDatastoreInformation: suspend () -> IDatastoreInformation,
			getAgenda: suspend (datastoreInformation: IDatastoreInformation, agendaId: String) -> Agenda?,
		): CalendarItem = if (
			isCreate && fixedCalendarItem.hcpId == null && configuration.get().fillMissingCalendarItemHcpIdFromAgenda
		) {
			fixedCalendarItem.copy(
				hcpId =
					agendaId?.let {
						val datastoreInformation = getDatastoreInformation()
						getAgenda(datastoreInformation, it)?.userId?.let { uId ->
							userDAO.getUserOnUserDb(datastoreInformation, uId, false).healthcarePartyId
						}
					},
			)
		} else {
			fixedCalendarItem
		}
	}
}
