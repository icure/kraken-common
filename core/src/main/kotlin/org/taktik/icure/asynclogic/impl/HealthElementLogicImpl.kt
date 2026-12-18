/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */
package org.taktik.icure.asynclogic.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.toSet
import org.taktik.couchdb.TotalCount
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.icure.asyncdao.HealthElementDAO
import org.taktik.icure.asynclogic.ConflictResolutionLogic
import org.taktik.icure.asynclogic.ExchangeDataMapLogic
import org.taktik.icure.asynclogic.HealthElementLogic
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asynclogic.base.CustomFilteringLogic
import org.taktik.icure.asynclogic.base.LazySecurityAndValidationConfiguration
import org.taktik.icure.asynclogic.base.impl.EntityWithEncryptionMetadataLogic
import org.taktik.icure.asynclogic.impl.filter.Filters
import org.taktik.icure.config.SecurityAndValidationConfiguration
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.datastore.DatastoreInstanceProvider
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.domain.filter.chain.FilterChain
import org.taktik.icure.entities.HealthElement
import org.taktik.icure.entities.embed.Delegation
import org.taktik.icure.entities.embed.SecurityMetadata
import org.taktik.icure.mergers.Merger
import org.taktik.icure.utils.aggregateResults
import org.taktik.icure.validation.aspect.Fixer
import java.util.*

open class HealthElementLogicImpl(
	filters: Filters,
	private val healthElementDAO: HealthElementDAO,
	sessionLogic: SessionInformationProvider,
	exchangeDataMapLogic: ExchangeDataMapLogic,
	datastoreInstanceProvider: DatastoreInstanceProvider,
	fixer: Fixer,
	securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
	healthElementMerger: Merger<HealthElement>,
) : EntityWithEncryptionMetadataLogic<HealthElement, HealthElementDAO>(
	fixer,
	securityAndValidationConfigurationProvider,
	sessionLogic,
	datastoreInstanceProvider,
	exchangeDataMapLogic,
	filters,
),
	ConflictResolutionLogic<HealthElement> by ConflictResolutionLogicImpl(healthElementDAO, healthElementMerger, datastoreInstanceProvider),
	CustomFilteringLogic by CustomFilteringLogicImpl(dao = healthElementDAO, datastoreInstanceProvider = datastoreInstanceProvider),
	HealthElementLogic
{
	companion object {
		/**
		 * Gives a new random healthElementId to [healthElement] if it has none and the configuration of the group where
		 * it is created or modified requires it.
		 *
		 * @param getConfiguration gets the configuration of that group, only called if [healthElement] has no
		 * healthElementId.
		 */
		suspend fun fillHealthElementIdIfNecessary(
			healthElement: HealthElement,
			getConfiguration: suspend () -> SecurityAndValidationConfiguration,
		): HealthElement =
			if (healthElement.healthElementId == null && getConfiguration().fillMissingHealthElementId) {
				healthElement.copy(healthElementId = UUID.randomUUID().toString())
			} else {
				healthElement
			}
	}

	override suspend fun fix(
		doc: HealthElement,
		isCreate: Boolean,
		configuration: LazySecurityAndValidationConfiguration,
	): HealthElement = fillHealthElementIdIfNecessary(super.fix(doc, isCreate, configuration)) { configuration.get() }

	override fun entityWithUpdatedSecurityMetadata(
		entity: HealthElement,
		updatedMetadata: SecurityMetadata,
	): HealthElement = entity.copy(securityMetadata = updatedMetadata)

	override fun getGenericDAO(): HealthElementDAO = healthElementDAO

	override suspend fun getHealthElement(healthElementId: String): HealthElement? = getEntity(healthElementId)

	override fun getHealthElements(healthElementIds: Collection<String>): Flow<HealthElement> = getEntities(healthElementIds)

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementIdsByDataOwnerPatientOpeningDate instead")
	override fun listHealthElementsByHcPartyAndSecretPatientKeys(
		hcPartyId: String,
		secretPatientKeys: List<String>,
	) = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			healthElementDAO.listHealthElementsByHCPartyAndSecretPatientKeys(
				datastoreInformation,
				getAllSearchKeysIfCurrentDataOwner(hcPartyId),
				secretPatientKeys,
			),
		)
	}

	override fun listHealthElementIdsByDataOwnerPatientOpeningDate(
		dataOwnerId: String,
		secretForeignKeys: Set<String>,
		startDate: Long?,
		endDate: Long?,
		descending: Boolean,
	): Flow<String> = flow {
		val datastoreInformation = getInstanceAndGroup()
		emitAll(
			healthElementDAO.listHealthElementIdsByDataOwnerPatientOpeningDate(
				datastoreInformation,
				getAllSearchKeysIfCurrentDataOwner(dataOwnerId),
				secretForeignKeys,
				startDate,
				endDate,
				descending,
			),
		)
	}

	@Suppress("DEPRECATION")
	@Deprecated("This method is inefficient for high volumes of keys, use listHealthElementIdsByDataOwnerPatientOpeningDate instead")
	override suspend fun listLatestHealthElementsByHcPartyAndSecretPatientKeys(
		hcPartyId: String,
		secretPatientKeys: List<String>,
	): List<HealthElement> {
		val datastoreInformation = getInstanceAndGroup()
		return healthElementDAO
			.listHealthElementsByHCPartyAndSecretPatientKeys(
				datastoreInformation,
				getAllSearchKeysIfCurrentDataOwner(hcPartyId),
				secretPatientKeys,
			).toList()
			.groupBy { it.healthElementId }
			.values
			.mapNotNull { value ->
				value.maxByOrNull { it: HealthElement ->
					it.modified ?: it.created ?: 0L
				}
			}
	}

	override suspend fun modifyHealthElement(healthElement: HealthElement) = modifyEntity(healthElement)

	override suspend fun addDelegation(
		healthElementId: String,
		delegation: Delegation,
	): HealthElement? {
		val datastoreInformation = getInstanceAndGroup()
		val healthElement = getHealthElement(healthElementId)
		return delegation.delegatedTo?.let { healthcarePartyId ->
			healthElement?.let { c ->
				healthElementDAO.save(
					datastoreInformation,
					c.copy(
						delegations =
						c.delegations +
							mapOf(
								healthcarePartyId to setOf(delegation),
							),
					),
				)
			}
		} ?: healthElement
	}

	override suspend fun addDelegations(
		healthElementId: String,
		delegations: List<Delegation>,
	): HealthElement? {
		val datastoreInformation = getInstanceAndGroup()
		val healthElement = getHealthElement(healthElementId)
		return healthElement?.let {
			healthElementDAO.save(
				datastoreInformation,
				it.copy(
					delegations =
					it.delegations +
						delegations.mapNotNull { d -> d.delegatedTo?.let { delegateTo -> delegateTo to setOf(d) } },
				),
			)
		}
	}

	override fun filterEntitiesBy(
		paginationOffset: PaginationOffset<Nothing>,
		filter: FilterChain<HealthElement>,
	): Flow<ViewQueryResultEvent> = flow {
		val datastoreInformation = getInstanceAndGroup()
		val ids = filters.resolve(filter.filter, datastoreInformation).toSet(TreeSet())
		aggregateResults(
			ids = ids,
			limit = paginationOffset.limit,
			supplier = { healthElementIds: Collection<String> ->
				healthElementDAO.findHealthElementsByIds(datastoreInformation, healthElementIds.asFlow())
			},
			startDocumentId = paginationOffset.startDocumentId,
		).forEach { emit(it) }
		emit(TotalCount(ids.size))
	}
}
