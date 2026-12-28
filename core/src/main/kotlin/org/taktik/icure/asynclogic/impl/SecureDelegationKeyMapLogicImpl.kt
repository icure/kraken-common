package org.taktik.icure.asynclogic.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.taktik.icure.asyncdao.SecureDelegationKeyMapDAO
import org.taktik.icure.asynclogic.ExchangeDataMapLogic
import org.taktik.icure.asynclogic.SecureDelegationKeyMapLogic
import org.taktik.icure.asynclogic.SessionInformationProvider
import org.taktik.icure.asynclogic.base.impl.EntityWithEncryptionMetadataLogic
import org.taktik.icure.asynclogic.impl.filter.Filters
import org.taktik.icure.config.SecurityAndValidationConfigurationProvider
import org.taktik.icure.datastore.DatastoreInstanceProvider
import org.taktik.icure.entities.SecureDelegationKeyMap
import org.taktik.icure.entities.embed.SecurityMetadata
import org.taktik.icure.validation.aspect.Fixer

open class SecureDelegationKeyMapLogicImpl(
	sessionLogic: SessionInformationProvider,
	exchangeDataMapLogic: ExchangeDataMapLogic,
	private val datastoreInstanceProvider: DatastoreInstanceProvider,
	private val secureDelegationKeyMapDAO: SecureDelegationKeyMapDAO,
	fixer: Fixer,
	securityAndValidationConfigurationProvider: SecurityAndValidationConfigurationProvider,
	filters: Filters,
) : EntityWithEncryptionMetadataLogic<SecureDelegationKeyMap, SecureDelegationKeyMapDAO>(
	fixer,
	securityAndValidationConfigurationProvider,
	sessionLogic,
	datastoreInstanceProvider,
	exchangeDataMapLogic,
	filters,
),
	SecureDelegationKeyMapLogic {
	override fun entityWithUpdatedSecurityMetadata(
		entity: SecureDelegationKeyMap,
		updatedMetadata: SecurityMetadata,
	): SecureDelegationKeyMap = entity.copy(securityMetadata = updatedMetadata).also { it.validateForStore() }

	override suspend fun createSecureDelegationKeyMap(map: SecureDelegationKeyMap): SecureDelegationKeyMap = checkNotNull(
		secureDelegationKeyMapDAO.create(datastoreInstanceProvider.getInstanceAndGroup(), map.also { it.validateForStore() }),
	) {
		"DAO returned null on entity creation"
	}

	override fun findByDelegationKeys(delegationKeys: List<String>): Flow<SecureDelegationKeyMap> = flow {
		emitAll(secureDelegationKeyMapDAO.findByDelegationKeys(datastoreInstanceProvider.getInstanceAndGroup(), delegationKeys))
	}

	override fun getGenericDAO(): SecureDelegationKeyMapDAO = secureDelegationKeyMapDAO
}
