/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.asynclogic.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toSet
import org.taktik.couchdb.TotalCount
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.icure.asyncdao.MaintenanceTaskDAO
import org.taktik.icure.asynclogic.ExchangeDataMapLogic
import org.taktik.icure.asynclogic.MaintenanceTaskLogic
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asynclogic.base.CustomFilteringLogic
import org.taktik.icure.asynclogic.base.impl.EntityWithEncryptionMetadataLogic
import org.taktik.icure.asynclogic.impl.filter.Filters
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.datastore.DatastoreInstanceProvider
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.domain.filter.chain.FilterChain
import org.taktik.icure.entities.MaintenanceTask
import org.taktik.icure.entities.embed.SecurityMetadata
import org.taktik.icure.utils.aggregateResults
import org.taktik.icure.validation.aspect.Fixer
import java.util.*

open class MaintenanceTaskLogicImpl(
	private val maintenanceTaskDAO: MaintenanceTaskDAO,
	filters: Filters,
	sessionLogic: SessionInformationProvider,
	exchangeDataMapLogic: ExchangeDataMapLogic,
	datastoreInstanceProvider: DatastoreInstanceProvider,
	fixer: Fixer,
	securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
) : EntityWithEncryptionMetadataLogic<MaintenanceTask, MaintenanceTaskDAO>(
	fixer = fixer,
	securityAndValidationConfigurationProvider = securityAndValidationConfigurationProvider,
	sessionLogic = sessionLogic,
	datastoreInstanceProvider = datastoreInstanceProvider,
	exchangeDataMapLogic = exchangeDataMapLogic,
	filters = filters,
),
	CustomFilteringLogic by CustomFilteringLogicImpl(dao = maintenanceTaskDAO, datastoreInstanceProvider = datastoreInstanceProvider),
	MaintenanceTaskLogic
{
	override fun filterEntitiesBy(
		paginationOffset: PaginationOffset<Nothing>,
		filter: FilterChain<MaintenanceTask>,
	): Flow<ViewQueryResultEvent> = flow {
		val datastoreInformation = getInstanceAndGroup()
		val ids = filters.resolve(filter.filter, datastoreInformation).toSet(TreeSet())
		aggregateResults(
			ids = ids,
			limit = paginationOffset.limit,
			supplier = { mtIds: Collection<String> ->
				maintenanceTaskDAO.findMaintenanceTasksByIds(datastoreInformation, mtIds.asFlow())
			},
			startDocumentId = paginationOffset.startDocumentId,
		).forEach { emit(it) }
		emit(TotalCount(ids.size))
	}

	override fun entityWithUpdatedSecurityMetadata(
		entity: MaintenanceTask,
		updatedMetadata: SecurityMetadata,
	): MaintenanceTask = entity.copy(securityMetadata = updatedMetadata)

	override fun getGenericDAO(): MaintenanceTaskDAO = maintenanceTaskDAO

	override suspend fun createMaintenanceTask(maintenanceTask: MaintenanceTask) = fix(maintenanceTask, isCreate = true) {
		if (it.rev != null) throw IllegalArgumentException("A new entity should not have a rev")
		createEntity(it)
	}

	override fun createEntities(entities: Collection<MaintenanceTask>) = flow {
		emitAll(
			super.createEntities(entities.map { fix(it, isCreate = true) }),
		)
	}
}
