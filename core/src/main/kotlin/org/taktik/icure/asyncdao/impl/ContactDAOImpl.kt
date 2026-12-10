/*
 * Copyright (c) 2020. Taktik SA, All rights reserved.
 */

package org.taktik.icure.asyncdao.impl

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.node.ArrayNode
import com.google.common.annotations.VisibleForTesting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.flattenConcat
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import org.taktik.couchdb.Client
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.couchdb.ViewRowNoDoc
import org.taktik.couchdb.ViewRowWithDoc
import org.taktik.couchdb.annotation.View
import org.taktik.couchdb.annotation.Views
import org.taktik.couchdb.dao.DesignDocumentProvider
import org.taktik.couchdb.dao.annotations.SystemView
import org.taktik.couchdb.entity.ComplexKey
import org.taktik.couchdb.id.IDGenerator
import org.taktik.couchdb.queryView
import org.taktik.couchdb.queryViewIncludeDocs
import org.taktik.icure.asyncdao.BEPPE_PARTITION
import org.taktik.icure.asyncdao.ContactDAO
import org.taktik.icure.asyncdao.CouchDbDispatcher
import org.taktik.icure.asyncdao.DATA_OWNER_PARTITION
import org.taktik.icure.asyncdao.MAURICE_PARTITION
import org.taktik.icure.asyncdao.Partitions
import org.taktik.icure.cache.ConfiguredCacheProvider
import org.taktik.icure.cache.getConfiguredCache
import org.taktik.icure.config.DaoConfig
import org.taktik.icure.dao.QueryProvider
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.domain.ContactIdServiceId
import org.taktik.icure.domain.filter.VersionFiltering
import org.taktik.icure.entities.Contact
import org.taktik.icure.entities.embed.Identifier
import org.taktik.icure.entities.embed.Service
import org.taktik.icure.utils.DeduplicationMode
import org.taktik.icure.utils.FuzzyDates
import org.taktik.icure.utils.NoDocViewQueries
import org.taktik.icure.utils.buildComparator
import org.taktik.icure.utils.distinct
import org.taktik.icure.utils.distinctById
import org.taktik.icure.utils.distinctByIdIf
import org.taktik.icure.utils.distinctIf
import org.taktik.icure.utils.interleave
import org.taktik.icure.utils.main
import java.util.*

@Repository("contactDAO")
@Profile("app")
@Views(
	View(name = "all", map = "function(doc) { if (doc.java_type == 'org.taktik.icure.entities.Contact' && !doc.deleted) emit( null, doc._id )}"),
	View(name = "by_service", map = "classpath:js/contact/By_service.js"), // Legacy
)
class ContactDAOImpl(
	@Qualifier("healthdataCouchDbDispatcher") couchDbDispatcher: CouchDbDispatcher,
	idGenerator: IDGenerator,
	entityCacheFactory: ConfiguredCacheProvider,
	designDocumentProvider: DesignDocumentProvider,
	daoConfig: DaoConfig,
	queryProvider: QueryProvider
) : ConflictDAOImpl<Contact>(
	entityClass = Contact::class.java,
	couchDbDispatcher = couchDbDispatcher,
	idGenerator = idGenerator,
	cacheChain = entityCacheFactory.getConfiguredCache(),
	designDocumentProvider = designDocumentProvider,
	daoConfig = daoConfig,
	queryProvider = queryProvider
), ContactDAO {

	override suspend fun getContact(datastoreInformation: IDatastoreInformation, id: String): Contact? = get(datastoreInformation, id)

	override fun getContacts(datastoreInformation: IDatastoreInformation, contactIds: Flow<String>): Flow<Contact> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		emitAll(client.get(contactIds, Contact::class.java))
	}

	override fun getContacts(datastoreInformation: IDatastoreInformation, contactIds: Collection<String>): Flow<Contact> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		emitAll(client.get(contactIds, Contact::class.java))
	}

	@Views(
		View(name = "by_hcparty_openingdate", map = "classpath:js/contact/By_hcparty_openingdate.js"),
		View(name = "by_data_owner_openingdate", map = "classpath:js/contact/By_data_owner_openingdate.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactsByOpeningDate(datastoreInformation: IDatastoreInformation, hcPartyId: String, startOpeningDate: Long?, endOpeningDate: Long?, pagination: PaginationOffset<ComplexKey>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val startKey = ComplexKey.of(hcPartyId, startOpeningDate)
		val endKey = ComplexKey.of(hcPartyId, endOpeningDate ?: ComplexKey.emptyObject())

		val viewQueries = createPagedQueries(
			datastoreInformation = datastoreInformation,
			legacyViewQueries = listOf(
				"by_hcparty_openingdate".main(),
				"by_data_owner_openingdate" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_openingdate",
			startKey = startKey,
			endKey = endKey,
			pagination = pagination,
			descending = false,
		)
		emitAll(client.interleave<ComplexKey, String, Contact>(viewQueries, compareBy({ it.components[0] as String }, { (it.components[1] as? Number)?.toLong() })))
	}

	override fun listContactIdsByOpeningDate(datastoreInformation: IDatastoreInformation, hcPartyId: String, startOpeningDate: Long?, endOpeningDate: Long?, descending: Boolean): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val startKey =
			if (descending) {
				ComplexKey.of(hcPartyId, endOpeningDate ?: ComplexKey.emptyObject())
			} else {
				ComplexKey.of(hcPartyId, startOpeningDate)
			}
		val endKey =
			if (descending) {
				ComplexKey.of(hcPartyId, startOpeningDate)
			} else {
				ComplexKey.of(hcPartyId, endOpeningDate ?: ComplexKey.emptyObject())
			}

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_openingdate".main(),
				"by_data_owner_openingdate" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_openingdate",
		)
			.startKey(startKey)
			.endKey(endKey)
			.descending(descending)
			.doNotIncludeDocs()
		emitAll(
			client
				.interleave<ComplexKey, String>(
					viewQueries,
					buildComparator(descending, { it.components[0] as String }, { (it.components[1] as? Number)?.toLong() })
				)
				.filterIsInstance<ViewRowNoDoc<ComplexKey, String>>()
				.map { it.id },
		)
	}

	@Views(
		View(name = "by_hcparty", map = "classpath:js/contact/By_hcparty.js"),
		View(name = "by_data_owner", map = "classpath:js/contact/By_data_owner.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun findContactsByHcParty(datastoreInformation: IDatastoreInformation, hcPartyId: String, pagination: PaginationOffset<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQueries = createPagedQueries(
			datastoreInformation = datastoreInformation,
			legacyViewQueries = listOf(
				"by_hcparty".main(),
				"by_data_owner" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates",
			startKey = hcPartyId,
			endKey = hcPartyId,
			pagination = pagination,
			descending = false,
		)
		emitAll(client.interleave<String, String, Contact>(viewQueries, compareBy { it }))
	}

	@Views(
		View(name = "by_hcparty_identifier", map = "classpath:js/contact/By_hcparty_identifier.js"),
		View(name = "by_data_owner_identifier", map = "classpath:js/contact/By_data_owner_identifier.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactIdsByHcPartyAndIdentifiers(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, identifiers: List<Identifier>): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val keys = identifiers.flatMap { identifier ->
			searchKeys.map { key -> arrayOf(key, identifier.system, identifier.value) }
		}

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_identifier".main(),
				"by_data_owner_identifier" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_identifier",
		).keys(keys).doNotIncludeDocs()
		emitAll(
			client.interleave<Array<String>, String>(
				viewQueries,
				compareBy({ it[0] }, { it[1] }, { it[2] })
			).filterIsInstance<ViewRowNoDoc<Array<String>, String>>().map { it.id }
		)
	}.distinct()

	override fun findContactsByIds(datastoreInformation: IDatastoreInformation, contactIds: Flow<String>): Flow<ViewQueryResultEvent> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		emitAll(client.getForPagination(contactIds, Contact::class.java))
	}

	override fun findContactsByIds(datastoreInformation: IDatastoreInformation, contactIds: Collection<String>): Flow<ViewQueryResultEvent> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		emitAll(client.getForPagination(contactIds, Contact::class.java))
	}

	override fun listContactIdsByHealthcareParty(datastoreInformation: IDatastoreInformation, hcPartyId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty".main(),
				"by_data_owner" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates",
		).startKey(hcPartyId).endKey(hcPartyId).doNotIncludeDocs()
		emitAll(
			client.interleave<String, String>(viewQueries, compareBy { it })
				.filterIsInstance<ViewRowNoDoc<Array<String>, String>>()
				.map { it.id }
				.distinctUntilChanged()
		)
	}

	@Deprecated("This method is inefficient for high volumes of keys, use listContactIdsByDataOwnerPatientOpeningDate instead")
	@Views(
		View(name = "by_hcparty_patientfk", map = "classpath:js/contact/By_hcparty_patientfk_map.js"),
		View(name = "by_data_owner_patientfk", map = "classpath:js/contact/By_data_owner_patientfk_map.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactsByHcPartyAndPatient(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, secretPatientKeys: List<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val keys = secretPatientKeys.flatMap { fk ->
			searchKeys.map { key -> arrayOf(key, fk) }
		}

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_patientfk".main(),
				"by_data_owner_patientfk" to DATA_OWNER_PARTITION,
			),
			configurationView = "by_all_delegates_patientfk",
		).keys(keys).includeDocs()
		emitAll(
			relink(
				client.interleave<Array<String>, String, Contact>(viewQueries, compareBy({ it[0] }, { it[1] }))
					.filterIsInstance<ViewRowWithDoc<Array<String>, String, Contact>>().map { it.doc },
			),
		)
	}.distinctById()

	@View(name = "by_hcparty_patientfk_openingdate", map = "classpath:js/contact/By_hcparty_patientfk_openingdate_map.js", secondaryPartition = MAURICE_PARTITION)
	override fun listContactIdsByDataOwnerPatientOpeningDate(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		secretForeignKeys: Set<String>,
		startDate: Long?,
		endDate: Long?,
		descending: Boolean,
	): Flow<String> = getEntityIdsByDataOwnerPatientDate(
		legacyViews = listOf("by_hcparty_patientfk_openingdate" to MAURICE_PARTITION, "by_data_owner_patientfk" to DATA_OWNER_PARTITION),
		configurationView = "by_all_delegates_patientfk",
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		secretForeignKeys = secretForeignKeys,
		startDate = startDate,
		endDate = endDate,
		descending = descending,
	)

	@Views(
		View(name = "by_hcparty_patientfk", map = "classpath:js/contact/By_hcparty_patientfk_map.js"),
		View(name = "by_data_owner_patientfk", map = "classpath:js/contact/By_data_owner_patientfk_map.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactIdsByHcPartyAndPatient(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, secretPatientKeys: List<String>): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val keys = secretPatientKeys.flatMap { fk ->
			searchKeys.map { key -> arrayOf(key, fk) }
		}

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_patientfk".main(),
				"by_data_owner_patientfk" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_patientfk",
		).keys(keys).doNotIncludeDocs()
		emitAll(
			client.interleave<Array<String>, String>(viewQueries, compareBy({ it[0] }, { it[1] }))
				.filterIsInstance<ViewRowNoDoc<Array<String>, String>>()
				.map { it.id },
		)
	}.distinct()

	private suspend fun createQueriesForSearchKeysAndFormIds(
		datastoreInformation: IDatastoreInformation,
		formIds: List<String>,
		searchKeys: Set<String>,
	) = createQueries(
		datastoreInformation = datastoreInformation,
		legacyViews = listOf(
			"by_hcparty_formid".main(),
			"by_data_owner_formid" to DATA_OWNER_PARTITION
		),
		configurationView = "by_all_delegates_formid",
	).keys(
		formIds.flatMap { k ->
			searchKeys.map { arrayOf(it, k) }
		},
	)

	@Views(
		View(name = "by_hcparty_formid", map = "classpath:js/contact/By_hcparty_formid_map.js"),
		View(name = "by_data_owner_formid", map = "classpath:js/contact/By_data_owner_formid_map.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactsByHcPartyAndFormId(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, formId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueriesForSearchKeysAndFormIds(datastoreInformation, listOf(formId), searchKeys).includeDocs()
		emitAll(
			relink(
				client.interleave<Array<String>, String, Contact>(viewQueries, compareBy({ it[0] }, { it[1] }))
					.filterIsInstance<ViewRowWithDoc<Array<String>, String, Contact>>().map { it.doc },
			),
		)
	}.distinctByIdIf(searchKeys.size > 1)

	override fun listContactsByHcPartyAndFormIds(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, ids: List<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueriesForSearchKeysAndFormIds(datastoreInformation, ids, searchKeys).doNotIncludeDocs()
		val result = client.interleave<Array<String>, String>(viewQueries, compareBy({ it[0] }, { it[1] }))
			.filterIsInstance<ViewRowNoDoc<Array<String>, String>>().map { it.id }.distinct()

		emitAll(relink(getContacts(datastoreInformation, result)))
	}

	override fun listContactIdsByDataOwnerAndFormIds(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		formIds: List<String>,
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueriesForSearchKeysAndFormIds(datastoreInformation, formIds, searchKeys).doNotIncludeDocs()
		client.interleave<Array<String>, String>(viewQueries, compareBy({ it[0] }, { it[1] }))
			.filterIsInstance<ViewRowNoDoc<Array<String>, String>>()
			.map { it.id }
			.distinct().also {
				emitAll(it)
			}
	}

	@Views(
		View(name = "by_hcparty_serviceid", map = "classpath:js/contact/By_hcparty_serviceid_map.js"),
		View(name = "by_data_owner_serviceid", map = "classpath:js/contact/By_data_owner_serviceid_map.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactsByHcPartyAndServiceId(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, serviceId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_serviceid".main(),
				"by_data_owner_serviceid" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_serviceid",
		).keys(searchKeys.map { arrayOf(it, serviceId) }).includeDocs()
		emitAll(
			relink(
				client.interleave<Array<String>, String, Contact>(viewQueries, compareBy({ it[0] }, { it[1] }))
					.filterIsInstance<ViewRowWithDoc<Array<String>, String, Contact>>()
					.map { it.doc },
			),
		)
	}.distinctByIdIf(searchKeys.size > 1)

	override fun findContactsByHcPartyServiceId(datastoreInformation: IDatastoreInformation, hcPartyId: String, serviceId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_serviceid".main(),
				"by_data_owner_serviceid" to DATA_OWNER_PARTITION,
			),
			configurationView = "by_all_delegates_serviceid",
		).key(ComplexKey.of(hcPartyId, serviceId)).includeDocs()
		emitAll(
			relink(
				client.interleave<ComplexKey, String, Contact>(viewQueries, compareBy({ it.components[0] as? String }, { it.components[1] as? String }))
					.filterIsInstance<ViewRowWithDoc<Array<String>, String, Contact>>()
					.map { it.doc },
			),
		)
	}

	@View(name = "service_by_linked_id", map = "classpath:js/contact/Service_by_linked_id.js", secondaryPartition = MAURICE_PARTITION)
	override fun findServiceIdsByIdQualifiedLink(datastoreInformation: IDatastoreInformation, linkValues: List<String>, linkQualification: String?) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "service_by_linked_id" to MAURICE_PARTITION,
			configurationView = "service_by_linked_id"
		)
			.keys(linkValues)
			.includeDocs(false)
		val res = client.queryView<String, Array<String>>(viewQuery)
		emitAll(
			(linkQualification?.let { lt -> res.filter { it.value!![0] == lt } } ?: res)
				.map { it.value!![1] },
		)
	}

	@View(name = "service_by_association_id", map = "classpath:js/contact/Service_by_association_id.js")
	override fun listServiceIdsByAssociationId(datastoreInformation: IDatastoreInformation, associationId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "service_by_association_id".main(),
			configurationView = "service_by_association_id"
		)
			.key(associationId)
			.includeDocs(false)
		emitAll(
			client.queryView<String, String>(viewQuery).map {
				checkNotNull(it.value) { "A Service cannot have a null id" }
			},
		)
	}

	@Views(
		View(name = "service_by_hcparty", map = "classpath:js/contact/Service_by_hcparty_map.js"),
		View(name = "service_by_data_owner", map = "classpath:js/contact/Service_by_data_owner_map.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByHcParty(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty".main(),
				"service_by_data_owner" to DATA_OWNER_PARTITION,
			),
			configurationView = "service_by_all_delegates",
		).keys(searchKeys).doNotIncludeDocs()
		emitAll(
			client
				.interleave<String, String>(viewQueries, compareBy { it }, DeduplicationMode.ID_AND_VALUE)
				.filterIsInstance<ViewRowNoDoc<String, String>>()
				.mapNotNull { it.value }
		)
	}.distinctIf(searchKeys.size > 1)

	@OptIn(ExperimentalCoroutinesApi::class)
	@View(name = "service_by_association_id", map = "classpath:js/contact/Service_by_association_id.js")
	override fun listServicesByAssociationId(datastoreInformation: IDatastoreInformation, associationId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "service_by_association_id".main(),
			configurationView = "service_by_association_id"
		)
			.key(associationId)
			.includeDocs(true)

		val res = client.queryViewIncludeDocs<String, String, Contact>(viewQuery)
		emitAll(
			res.map { it.doc }
				.flatMapConcat { contact ->
					contact.services.filter { service ->
						service.qualifiedLinks.values.flatMap { it.keys }.contains(associationId)
					}.asFlow()
				},
		)
	}

	private suspend fun createByHcPartyTagDateQueries(
		datastoreInformation: IDatastoreInformation,
		legacyViews: List<Pair<String, String?>>,
		configurationView: String,
		hcPartyId: String,
		type: String?,
		code: String?,
		startDate: Long? = null,
		endDate: Long? = null,
		descending: Boolean = false,
	): NoDocViewQueries = createByHcPartyTagNormalisedDateQueries(
		datastoreInformation = datastoreInformation,
		legacyViews = legacyViews,
		configurationView = configurationView,
		hcPartyId = hcPartyId,
		type = type,
		code = code,
		normalisedStartDate = startDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: startDate,
		normalisedEndDate = endDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: endDate,
		descending = descending,
	)

	/**
	 * Same as [createByHcPartyTagDateQueries], but the date bounds are used as they are: they must already be in the
	 * form the views index dates with (`d < 99999999 ? d * 1000000 : d`).
	 */
	private suspend fun createByHcPartyTagNormalisedDateQueries(
		datastoreInformation: IDatastoreInformation,
		legacyViews: List<Pair<String, String?>>,
		configurationView: String,
		hcPartyId: String,
		type: String?,
		code: String?,
		normalisedStartDate: Long?,
		normalisedEndDate: Long?,
		descending: Boolean,
	): NoDocViewQueries {
		val from = ComplexKey.of(
			hcPartyId,
			type,
			code,
			normalisedStartDate,
		)
		val to = ComplexKey.of(
			hcPartyId,
			type ?: ComplexKey.emptyObject(),
			code ?: ComplexKey.emptyObject(),
			normalisedEndDate ?: ComplexKey.emptyObject(),
		)

		return createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = legacyViews,
			configurationView = configurationView,
		)
			.startKey(if (descending) to else from)
			.endKey(if (descending) from else to)
			.descending(descending)
			.reduce(false)
			.doNotIncludeDocs()
	}

	@Views(
		View(name = "service_by_hcparty_tag", map = "classpath:js/contact/Service_by_hcparty_tag.js"),
		View(name = "service_by_data_owner_tag", map = "classpath:js/contact/Service_by_data_owner_tag.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByTag(datastoreInformation: IDatastoreInformation, hcPartyId: String, tagType: String?, tagCode: String?, startValueDate: Long?, endValueDate: Long?, descending: Boolean) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createByHcPartyTagDateQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_tag".main(),
				"service_by_data_owner_tag" to DATA_OWNER_PARTITION
			),
			configurationView = "service_by_all_delegates_tag",
			hcPartyId = hcPartyId,
			type = tagType,
			code = tagCode,
			startDate = startValueDate,
			endDate = endValueDate,
			descending = descending,
		)

		emitAll(
			client.interleave<ComplexKey, String>(
				viewQueries,
				buildComparator(
					descending,
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID_AND_VALUE,
			).filterIsInstance<ViewRowNoDoc<String, String>>().mapNotNull { it.value }.distinct(),
		)
	}

	override fun listContactIdsByServiceTag(datastoreInformation: IDatastoreInformation, hcPartyId: String, tagType: String?, tagCode: String?): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createByHcPartyTagDateQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_tag".main(),
				"service_by_data_owner_tag" to DATA_OWNER_PARTITION
			),
			configurationView = "service_by_all_delegates_tag",
			hcPartyId = hcPartyId,
			type = tagType,
			code = tagCode,
		)

		emitAll(
			client.interleave<ComplexKey, String>(
				viewQueries,
				compareBy(
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID,
			).filterIsInstance<ViewRowNoDoc<String, String>>().map { it.id }.distinct(),
		)
	}

	@OptIn(ExperimentalCoroutinesApi::class)
	@Views(
		View(name = "service_by_hcparty_patient_tag", map = "classpath:js/contact/Service_by_hcparty_patient_tag.js"),
		View(name = "service_by_data_owner_patient_tag", map = "classpath:js/contact/Service_by_data_owner_patient_tag.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByPatientAndTag(datastoreInformation: IDatastoreInformation, hcPartyId: String, patientSecretForeignKeys: List<String>, tagType: String?, tagCode: String?, startValueDate: Long?, endValueDate: Long?, descending: Boolean) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val canonicalStartValueDate = startValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: startValueDate
		val canonicalEndValueDate = endValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: endValueDate

		val idFlows = mutableListOf<Flow<String>>()
		for (patientSecretForeignKey in patientSecretForeignKeys) {
			val from = ComplexKey.of(
				hcPartyId,
				patientSecretForeignKey,
				tagType,
				tagCode,
				canonicalStartValueDate,
			)
			val to = ComplexKey.of(
				hcPartyId,
				patientSecretForeignKey,
				tagType ?: ComplexKey.emptyObject(),
				tagCode ?: ComplexKey.emptyObject(),
				canonicalEndValueDate ?: ComplexKey.emptyObject(),
			)

			val viewQueries = createQueries(
				datastoreInformation = datastoreInformation,
				legacyViews = listOf(
					"service_by_hcparty_patient_tag".main(),
					"service_by_data_owner_patient_tag" to DATA_OWNER_PARTITION,
				),
				configurationView = "service_by_all_delegates_patient_tag",
			)
				.startKey(if (descending) to else from)
				.endKey(if (descending) from else to)
				.descending(descending)
				.doNotIncludeDocs()

			idFlows.add(
				client.interleave<ComplexKey, String>(
					viewQueries,
					buildComparator(
						descending,
						{ it.components[0] as? String },
						{ it.components[1] as? String },
						{ it.components[2] as? String },
						{ it.components[3] as? String },
						{ (it.components[4] as? Number)?.toLong() },
					),
					DeduplicationMode.ID_AND_VALUE,
				).filterIsInstance<ViewRowNoDoc<ComplexKey, String>>().mapNotNull { it.value },
			)
		}
		emitAll(idFlows.asFlow().flattenConcat().distinct())
	}

	@Views(
		View(name = "service_by_hcparty_code", map = "classpath:js/contact/Service_by_hcparty_code.js", reduce = "_count"),
		View(name = "service_by_data_owner_code", map = "classpath:js/contact/Service_by_data_owner_code.js", reduce = "_count", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByCode(datastoreInformation: IDatastoreInformation, hcPartyId: String, codeType: String?, codeCode: String?, startValueDate: Long?, endValueDate: Long?, descending: Boolean) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createByHcPartyTagDateQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_code".main(),
				"service_by_data_owner_code" to DATA_OWNER_PARTITION
			),
			configurationView = "service_by_all_delegates_code",
			hcPartyId = hcPartyId,
			type = codeType,
			code = codeCode,
			startDate = startValueDate,
			endDate = endValueDate,
			descending = descending,
		)

		emitAll(
			client.interleave<ComplexKey, String>(
				viewQueries,
				buildComparator(
					descending,
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID_AND_VALUE,
			).filterIsInstance<ViewRowNoDoc<String, String>>().mapNotNull { it.value }.distinct(),
		)
	}

	override fun listContactIdsByServiceCode(datastoreInformation: IDatastoreInformation, hcPartyId: String, codeType: String, codeCode: String?): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createByHcPartyTagDateQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_code".main(),
				"service_by_data_owner_code" to DATA_OWNER_PARTITION
			),
			configurationView = "service_by_all_delegates_code",
			hcPartyId = hcPartyId,
			type = codeType,
			code = codeCode,
		)

		emitAll(
			client.interleave<ComplexKey, String>(
				viewQueries,
				compareBy(
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID,
			).filterIsInstance<ViewRowNoDoc<String, String>>().map { it.id }.distinct(),
		)
	}

	@Views(
		View(name = "by_hcparty_tag", map = "classpath:js/contact/By_hcparty_tag.js", reduce = "_count"),
		View(name = "by_data_owner_tag", map = "classpath:js/contact/By_data_owner_tag.js", reduce = "_count", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactIdsByTag(datastoreInformation: IDatastoreInformation, hcPartyId: String, tagType: String?, tagCode: String?, startValueDate: Long?, endValueDate: Long?) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val normalizedStartValueDate = if (startValueDate != null && startValueDate < 99999999) {
			startValueDate * 1000000
		} else {
			startValueDate
		}
		val normalizedEndValueDate = if (endValueDate != null && endValueDate < 99999999) {
			endValueDate * 1000000
		} else {
			endValueDate
		}
		val from = ComplexKey.of(
			hcPartyId,
			tagType,
			tagCode,
			normalizedStartValueDate,
		)
		val to = ComplexKey.of(
			hcPartyId,
			tagType ?: ComplexKey.emptyObject(),
			tagCode ?: ComplexKey.emptyObject(),
			normalizedEndValueDate ?: ComplexKey.emptyObject(),
		)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_tag".main(),
				"by_data_owner_tag" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_tag",
		)
			.startKey(from)
			.endKey(to)
			.reduce(false)
			.doNotIncludeDocs()

		emitAll(
			client.interleave<ComplexKey, String>(
				viewQueries,
				compareBy(
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID_AND_VALUE,
			).filterIsInstance<ViewRowNoDoc<ComplexKey, String>>().map { it.id }.distinct(),
		)
	}

	@Views(
		View(name = "service_id_by_hcparty_helements", map = "classpath:js/contact/Service_id_by_hcparty_helement_ids.js"),
		View(name = "service_id_by_data_owner_helements", map = "classpath:js/contact/Service_id_by_data_owner_helement_ids.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByHcPartyHealthElementIds(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, healthElementIds: List<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_id_by_hcparty_helements".main(),
				"service_id_by_data_owner_helements" to DATA_OWNER_PARTITION,
			),
			configurationView = "service_id_by_all_delegates_helement_ids",
		).keys(
			healthElementIds.flatMap {
				searchKeys.map { key ->
					ComplexKey.of(key, it)
				}
			},
		).doNotIncludeDocs()

		emitAll(
			client
				.interleave<ComplexKey, String>(
					viewQueries,
					compareBy({ it.components[0] as? String }, { it.components[1] as? String }),
					DeduplicationMode.ID_AND_VALUE
				).filterIsInstance<ViewRowNoDoc<ComplexKey, String>>().mapNotNull { it.value },
		)
	}.distinct()

	@Views(
		View(name = "service_by_hcparty_identifier", map = "classpath:js/contact/Service_by_hcparty_identifier.js"),
		View(name = "service_by_data_owner_identifier", map = "classpath:js/contact/Service_by_data_owner_identifier.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServiceIdsByHcPartyAndIdentifiers(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, identifiers: List<Identifier>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_identifier".main(),
				"service_by_data_owner_identifier" to DATA_OWNER_PARTITION,
			),
			configurationView = "service_by_all_delegates_identifier"
		).keys(
			identifiers.flatMap {
				searchKeys.map { key ->
					ComplexKey.of(key, it.system, it.value)
				}
			},
		).doNotIncludeDocs()

		emitAll(
			client.interleave<ComplexKey, String>(viewQueries, compareBy({ it.components[0] as? String }, { it.components[1] as? String }), DeduplicationMode.ID_AND_VALUE)
				.filterIsInstance<ViewRowNoDoc<ComplexKey, String>>()
				.mapNotNull { it.value },
		)
	}.distinct()

	@Views(
		View(name = "by_hcparty_code", map = "classpath:js/contact/By_hcparty_code.js", reduce = "_count"),
		View(name = "by_data_owner_code", map = "classpath:js/contact/By_data_owner_code.js", reduce = "_count", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listContactIdsByCode(datastoreInformation: IDatastoreInformation, hcPartyId: String, codeType: String?, codeCode: String?, startValueDate: Long?, endValueDate: Long?) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val normalizedStartValueDate = if (startValueDate != null && startValueDate < 99999999) {
			startValueDate * 1000000
		} else {
			startValueDate
		}
		val normalizedEndValueDate = if (endValueDate != null && endValueDate < 99999999) {
			endValueDate * 1000000
		} else {
			endValueDate
		}
		val from = ComplexKey.of(
			hcPartyId,
			codeType,
			codeCode,
			normalizedStartValueDate,
		)
		val to = ComplexKey.of(
			hcPartyId,
			codeType ?: ComplexKey.emptyObject(),
			codeCode ?: ComplexKey.emptyObject(),
			normalizedEndValueDate ?: ComplexKey.emptyObject(),
		)

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_code".main(),
				"by_data_owner_code" to DATA_OWNER_PARTITION
			),
			configurationView = "by_all_delegates_code",
		)
			.startKey(from)
			.endKey(to)
			.reduce(false)
			.doNotIncludeDocs()

		emitAll(
			client.interleave<ComplexKey, String>(viewQueries, compareBy({ it.components[0] as? String }, { it.components[1] as? String }), DeduplicationMode.ID_AND_VALUE)
				.filterIsInstance<ViewRowNoDoc<Array<String>, String>>()
				.map { it.id },
		)
	}

	override fun listCodesFrequencies(datastoreInformation: IDatastoreInformation, hcPartyId: String, codeType: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val from = ComplexKey.of(
			hcPartyId,
			codeType,
			null,
		)
		val to = ComplexKey.of(
			hcPartyId,
			codeType,
			ComplexKey.emptyObject(),
		)

		// The data owner view and the configuration view emit for both legacy delegations and secure delegations, once per
		// data owner and document, so they must be queried alone: counts reduced from several views cannot be deduplicated.
		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = if (daoConfig.useDataOwnerPartition) "service_by_data_owner_code" to DATA_OWNER_PARTITION else "service_by_hcparty_code".main(),
			configurationView = "service_by_all_delegates_code",
		).startKey(from).endKey(to).includeDocs(false).reduce(true).group(true).groupLevel(3)

		emitAll(client.queryView<Array<String>, Long>(viewQuery).map { Pair(ComplexKey.of(*(it.key as Array<String>)), it.value) })
	}

	@OptIn(ExperimentalCoroutinesApi::class)
	@Views(
		View(name = "service_by_hcparty_patient_code", map = "classpath:js/contact/Service_by_hcparty_patient_code.js"),
		View(name = "service_by_data_owner_patient_code", map = "classpath:js/contact/Service_by_data_owner_patient_code.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	override fun listServicesIdsByPatientAndCode(datastoreInformation: IDatastoreInformation, hcPartyId: String, patientSecretForeignKeys: List<String>, codeType: String?, codeCode: String?, startValueDate: Long?, endValueDate: Long?, descending: Boolean) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val canonicalStartValueDate = startValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: startValueDate
		val canonicalEndValueDate = endValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: endValueDate

		val idFlows = mutableListOf<Flow<String>>()
		for (patientSecretForeignKey in patientSecretForeignKeys) {
			val from = ComplexKey.of(
				hcPartyId,
				patientSecretForeignKey,
				codeType,
				codeCode,
				canonicalStartValueDate,
			)
			val to = ComplexKey.of(
				hcPartyId,
				patientSecretForeignKey,
				codeType ?: ComplexKey.emptyObject(),
				codeCode ?: ComplexKey.emptyObject(),
				canonicalEndValueDate ?: ComplexKey.emptyObject(),
			)

			val viewQueries = createQueries(
				datastoreInformation = datastoreInformation,
				legacyViews = listOf(
					"service_by_hcparty_patient_code".main(),
					"service_by_data_owner_patient_code" to DATA_OWNER_PARTITION,
				),
				configurationView = "service_by_all_delegates_patient_code",
			)
				.startKey(if (descending) to else from)
				.endKey(if (descending) from else to)
				.descending(descending)
				.doNotIncludeDocs()

			idFlows.add(
				client.interleave<ComplexKey, String>(
					viewQueries,
					buildComparator(
						descending,
						{ it.components[0] as? String },
						{ it.components[1] as? String },
						{ it.components[2] as? String },
						{ it.components[3] as? String },
						{ (it.components[4] as? Number)?.toLong() },
					),
					DeduplicationMode.ID_AND_VALUE,
				).filterIsInstance<ViewRowNoDoc<ComplexKey, String>>().mapNotNull { it.value },
			)
		}
		emitAll(idFlows.asFlow().flattenConcat().distinct())
	}

	override fun listServiceIdsByDataOwnerPatientDate(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: List<String>,
		startDate: Long?,
		endDate: Long?,
		descending: Boolean,
	) = flow {
		fun listContactsByDataOwnerPatient() = flow {
			val client = couchDbDispatcher.getClient(datastoreInformation)

			val keys = patientSecretForeignKeys.flatMap { fk ->
				searchKeys.map { key -> arrayOf(key, fk) }
			}

			val viewQueries = createQueries(
				datastoreInformation = datastoreInformation,
				legacyViews = listOf(
					"by_hcparty_patientfk_openingdate" to MAURICE_PARTITION,
					"by_data_owner_patientfk" to DATA_OWNER_PARTITION,
				),
				configurationView = "by_all_delegates_patientfk",
			).keys(keys).includeDocs()
			emitAll(
				relink(
					client.interleave<Array<String>, Long, Contact>(viewQueries, compareBy({ it[0] }, { it[1] }))
						.filterIsInstance<ViewRowWithDoc<Array<String>, Long, Contact>>().map { it.doc },
				),
			)
		}.distinctById()

		val serviceIdToDate = mutableMapOf<String, Long>()

		listContactsByDataOwnerPatient().collect { contact ->
			contact.services.mapNotNull { service ->
				val date = service.valueDate ?: service.openingDate
				if ((date == null && startDate == null && endDate == null) || date !== null && (startDate == null || date >= startDate) && (endDate == null || date <= endDate)) {
					service.id to (date ?: 0)
				} else {
					null
				}
			}.forEach { (serviceId, date) ->
				val currentDate = serviceIdToDate[serviceId]
				if (currentDate == null || currentDate < date) {
					serviceIdToDate[serviceId] = date
				}
			}
		}

		serviceIdToDate.entries.sortedWith(
			if (descending) {
				Comparator { o1, o2 ->
					o2.value.compareTo(o1.value).let {
						if (it == 0) o2.key.compareTo(o1.key) else it
					}
				}
			} else {
				compareBy({ it.value }, { it.key })
			},
		).forEach { emit(it.key) }
	}

	@OptIn(ExperimentalCoroutinesApi::class)
	override fun listServicesIdsByPatientForeignKeys(datastoreInformation: IDatastoreInformation, searchKeys: Set<String>, patientSecretForeignKeys: Set<String>): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val keys = patientSecretForeignKeys.flatMap { fk ->
			searchKeys.map { key -> arrayOf(key, fk) }
		}

		val viewQueries = createQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"by_hcparty_patientfk".main(),
				"by_data_owner_patientfk" to DATA_OWNER_PARTITION,
			),
			configurationView = "by_all_delegates_patientfk",
		).keys(keys).includeDocs()
		emitAll(
			relink(
				client
					.interleave<Array<String>, String, Contact>(viewQueries, compareBy({ it[0] }, { it[1] }))
					.filterIsInstance<ViewRowWithDoc<Array<String>, String, Contact>>().map { it.doc },
			).map { c ->
				c.services.map { it.id }.asFlow()
			}.flattenConcat(),
		)
	}

	@View(name = "by_service_emit_modified", map = "classpath:js/contact/By_service_emit_modified.js")
	override fun listIdsByServices(datastoreInformation: IDatastoreInformation, services: Collection<String>) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "by_service_emit_modified".main(),
			configurationView = "by_service_emit_modified"
		).keys(services).includeDocs(false)
		emitAll(client.queryView<String, ContactIdServiceId>(viewQuery).mapNotNull { it.value })
	}

	override fun listContactsByServices(
		datastoreInformation: IDatastoreInformation,
		services: Collection<String>
	): Flow<Contact> = getContacts(
		datastoreInformation,
		this.listIdsByServices(datastoreInformation, services).map { it.contactId }
	)

	override fun relink(cs: Flow<Contact>): Flow<Contact> = cs.map { c ->
		val services = mutableMapOf<String, Service?>()
		c.services.forEach { s -> s.id.let { services[it] = s } }
		c.subContacts.forEach { ss ->
			ss.services.forEach { s ->
				val ssvc = services[s.serviceId]
				// If it is null, leave it null...
				s.service = ssvc
			}
		}
		c
	}

	@View(name = "by_externalid", map = "classpath:js/contact/By_externalid.js")
	override fun findContactsByExternalId(datastoreInformation: IDatastoreInformation, externalId: String) = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "by_externalid".main(),
			configurationView = "by_externalid"
		).key(externalId).includeDocs(true)

		emitAll(client.queryViewIncludeDocs<String, String, Contact>(viewQuery).map { it.doc })
	}

	override fun listContactIdsByExternalId(
		datastoreInformation: IDatastoreInformation,
		externalId: String,
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)

		val viewQuery = createQuery(
			datastoreInformation = datastoreInformation,
			legacyView = "by_externalid".main(),
			configurationView = "by_externalid"
		).key(externalId).includeDocs(false)

		emitAll(client.queryView<String, String>(viewQuery).map { it.id })
	}

	@SystemView
	@View(
		name = "conflicts",
		map = "function(doc) { if (doc.java_type == 'org.taktik.icure.entities.Contact' && !doc.deleted && doc._conflicts) emit(doc._id) }",
	)
	override fun listConflicts(datastoreInformation: IDatastoreInformation) =
		doListConflicts<Contact>(datastoreInformation, "conflicts", null)

	override fun listIdsOfEntitiesWithConflicts(datastoreInformation: IDatastoreInformation): Flow<String> =
		doListIdsOfEntitiesWithConflicts<Contact>(datastoreInformation, "conflicts", null)

	@View(name = "service_by_data_owner_patient_tag_prefix", map = "classpath:js/contact/Service_by_data_owner_patient_tag_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerPatientTagCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		tagType: String,
		tagCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?
	): Flow<String> =
		listServiceIdsByDataOwnerPatientTagOrCodeCodePrefix(
			datastoreInformation = datastoreInformation,
			searchKeys = searchKeys,
			patientSecretForeignKeys = patientSecretForeignKeys,
			type = tagType,
			codePrefix = tagCodePrefix,
			startValueDate = startValueDate,
			endValueDate = endValueDate,
			legacyView = "service_by_data_owner_patient_tag_prefix",
			configurationView = "service_by_all_delegates_patient_tag_prefix",
		)

	@View(name = "service_by_data_owner_patient_code_prefix", map = "classpath:js/contact/Service_by_data_owner_patient_code_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerPatientCodeCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		codeType: String,
		codeCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?
	): Flow<String> =
		listServiceIdsByDataOwnerPatientTagOrCodeCodePrefix(
			datastoreInformation = datastoreInformation,
			searchKeys = searchKeys,
			patientSecretForeignKeys = patientSecretForeignKeys,
			type = codeType,
			codePrefix = codeCodePrefix,
			startValueDate = startValueDate,
			endValueDate = endValueDate,
			legacyView = "service_by_data_owner_patient_code_prefix",
			configurationView = "service_by_all_delegates_patient_code_prefix",
		)

	private fun listServiceIdsByDataOwnerPatientTagOrCodeCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		type: String,
		codePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val allQueries = searchKeys.flatMap { dataOwnerSearchKey ->
			patientSecretForeignKeys.map { patientSecretForeignKey ->
				val from = ComplexKey.of(
					dataOwnerSearchKey,
					patientSecretForeignKey,
					type,
					codePrefix
				)
				val to = ComplexKey.of(
					dataOwnerSearchKey,
					patientSecretForeignKey,
					type,
					codePrefix + "\ufff0"
				)
				val query = createQuery(
					datastoreInformation = datastoreInformation,
					legacyView = legacyView to BEPPE_PARTITION,
					configurationView = configurationView
				)
					.startKey(from)
					.endKey(to)
					.includeDocs(false)
				client.queryView<ComplexKey, ServiceIdAndDateValue>(query).let { f ->
					if (startValueDate != null) {
						f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateAfterOrEqual(it, startValueDate) } == true }
					} else {
						f
					}
				}.let { f ->
					if (endValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateBeforeOrEqual(it, endValueDate) } == true } else f
				}.map {
					ContactIdMandatoryServiceId(it.id, it.value!!.serviceId)
				}
			}
		}
		emitAll(filterLatestServices(
			datastoreInformation,
			client,
			allQueries.flatMapTo(mutableSetOf()) { it.toList() }
		))
	}

	override fun listServiceIdsByDataOwnerPatientTagCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		tagTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerPatientTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		patientSecretForeignKeys = patientSecretForeignKeys,
		typesAndCodes = tagTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_patient_tag_prefix",
		configurationView = "service_by_all_delegates_patient_tag_prefix",
		filterVersion = filterVersion,
	)

	override fun listServiceIdsByDataOwnerPatientCodeCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		codeTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerPatientTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		patientSecretForeignKeys = patientSecretForeignKeys,
		typesAndCodes = codeTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_patient_code_prefix",
		configurationView = "service_by_all_delegates_patient_code_prefix",
		filterVersion = filterVersion,
	)

	private fun listServiceIdsByDataOwnerPatientTagOrCodeExact(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		patientSecretForeignKeys: Set<String>,
		typesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String,
		filterVersion: VersionFiltering,
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val keys = searchKeys.asSequence().flatMap { dataOwnerSearchKey ->
			patientSecretForeignKeys.asSequence().flatMap { patientSecretForeignKey ->
				typesAndCodes.asSequence().flatMap { (type, codes) ->
					codes.asSequence().map { code ->
						ComplexKey.of(dataOwnerSearchKey, patientSecretForeignKey, type, code)
					}
				}
			}
		}
		val results = queryViewByKeysInChunks(
			datastoreInformation = datastoreInformation,
			client = client,
			legacyView = legacyView to BEPPE_PARTITION,
			configurationView = configurationView,
			keys = keys,
			startValueDate = startValueDate,
			endValueDate = endValueDate
		)
		emitAll(filterServicesByVersion(datastoreInformation, client, results, filterVersion))
	}

	@View(name = "service_by_data_owner_tag_prefix", map = "classpath:js/contact/Service_by_data_owner_tag_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerTagCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagType: String,
		tagCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?,
	): Flow<String> = listServiceIdsByDataOwnerTagOrCodePrefix(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		type = tagType,
		codePrefix = tagCodePrefix,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_tag_prefix",
		configurationView = "service_by_all_delegates_tag_prefix",
	)

	@View(name = "service_by_data_owner_code_prefix", map = "classpath:js/contact/Service_by_data_owner_code_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerCodeCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		codeType: String,
		codeCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?,
	): Flow<String> = listServiceIdsByDataOwnerTagOrCodePrefix(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		type = codeType,
		codePrefix = codeCodePrefix,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_code_prefix",
		configurationView = "service_by_all_delegates_code_prefix",
	)

	private fun listServiceIdsByDataOwnerTagOrCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		type: String,
		codePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String,
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val allQueries = searchKeys.map { dataOwnerSearchKey ->
			val from = ComplexKey.of(
				dataOwnerSearchKey,
				type,
				codePrefix
			)
			val to = ComplexKey.of(
				dataOwnerSearchKey,
				type,
				codePrefix + "\ufff0"
			)
			val query = createQuery(datastoreInformation = datastoreInformation, legacyView = legacyView to BEPPE_PARTITION, configurationView = configurationView)
				.startKey(from)
				.endKey(to)
				.includeDocs(false)
			client.queryView<ComplexKey, ServiceIdAndDateValue>(query).let { f ->
				if (startValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateAfterOrEqual(it, startValueDate) } == true } else f
			}.let { f ->
				if (endValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateBeforeOrEqual(it, endValueDate) } == true } else f
			}.map {
				ContactIdMandatoryServiceId(it.id, it.value!!.serviceId)
			}
		}
		emitAll(
			filterLatestServices(
				datastoreInformation,
				client,
				allQueries.flatMapTo(mutableSetOf()) { it.toList() }
			)
		)
	}

	override fun listServiceIdsByDataOwnerTagDate(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagType: String,
		tagCode: String,
		startValueDate: Long?,
		endValueDate: Long?,
		descending: Boolean,
		filterVersion: VersionFiltering,
	): Flow<String> = when (filterVersion) {
		VersionFiltering.ANY -> listAnyServiceIdsByDataOwnerTagDate(
			datastoreInformation = datastoreInformation,
			searchKeys = searchKeys,
			tagType = tagType,
			tagCode = tagCode,
			startValueDate = startValueDate,
			endValueDate = endValueDate,
			descending = descending,
		)
		VersionFiltering.LATEST -> listLatestServiceIdsByDataOwnerTagDate(
			datastoreInformation = datastoreInformation,
			searchKeys = searchKeys,
			tagType = tagType,
			tagCode = tagCode,
			startValueDate = startValueDate,
			endValueDate = endValueDate,
			descending = descending,
		)
	}

	/**
	 * [VersionFiltering.ANY] branch of [listServiceIdsByDataOwnerTagDate], running at most [maxConcurrency] view queries
	 * at a time. Public only so that tests can force a small [maxConcurrency]: not part of [ContactDAO].
	 */
	@VisibleForTesting
	fun listAnyServiceIdsByDataOwnerTagDate(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagType: String,
		tagCode: String,
		startValueDate: Long?,
		endValueDate: Long?,
		descending: Boolean,
		maxConcurrency: Int = daoConfig.viewQueryMaxConcurrency,
	): Flow<String> = tagDateRows(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		tagType = tagType,
		tagCode = tagCode,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		descending = descending,
		maxConcurrency = maxConcurrency,
	).map { it.serviceId }.distinct()

	/**
	 * [VersionFiltering.LATEST] branch of [listServiceIdsByDataOwnerTagDate], processing the rows in chunks of [chunkSize]
	 * and running at most [maxConcurrency] view queries at a time.
	 * Public only so that tests can force a small [chunkSize] or [maxConcurrency]: not part of [ContactDAO].
	 */
	@VisibleForTesting
	fun listLatestServiceIdsByDataOwnerTagDate(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagType: String,
		tagCode: String,
		startValueDate: Long?,
		endValueDate: Long?,
		descending: Boolean,
		chunkSize: Int = daoConfig.viewQueryChunkSize,
		maxConcurrency: Int = daoConfig.viewQueryMaxConcurrency,
	): Flow<String> = flow {
		emitAll(
			filterLatestServicesInOrder(
				datastoreInformation = datastoreInformation,
				client = couchDbDispatcher.getClient(datastoreInformation),
				rows = tagDateRows(
					datastoreInformation = datastoreInformation,
					searchKeys = searchKeys,
					tagType = tagType,
					tagCode = tagCode,
					startValueDate = startValueDate,
					endValueDate = endValueDate,
					descending = descending,
					maxConcurrency = maxConcurrency,
				),
				chunkSize = chunkSize,
			),
		)
	}

	/**
	 * Emits a (contact id, service id) pair for every row of the service by tag and value date views matching the
	 * [searchKeys], [tagType], [tagCode] and the value date bounds, in index order (by normalised value date, ascending
	 * unless [descending]). A day-precision [endValueDate] (less than 99999999) is extended to the last second of that day.
	 *
	 * Every search key needs one query per view. As long as there are at most [maxConcurrency] queries, they run together
	 * and their rows are merged while streaming. With more queries, at most [maxConcurrency] of them run at a time: their
	 * rows are all loaded in memory, then merged, so the first row is emitted only once every query has completed.
	 */
	@Views(
		View(name = "service_by_hcparty_tag", map = "classpath:js/contact/Service_by_hcparty_tag.js"),
		View(name = "service_by_data_owner_tag", map = "classpath:js/contact/Service_by_data_owner_tag.js", secondaryPartition = DATA_OWNER_PARTITION),
	)
	private fun tagDateRows(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagType: String,
		tagCode: String,
		startValueDate: Long?,
		endValueDate: Long?,
		descending: Boolean,
		maxConcurrency: Int = daoConfig.viewQueryMaxConcurrency,
	): Flow<ContactIdMandatoryServiceId> = flow {
		require(maxConcurrency > 0) { "maxConcurrency must be positive" }
		if (searchKeys.isEmpty()) return@flow
		// Bounds normalised once, here, as the views index dates: the queries use them as they are.
		// CouchDB rejects a reversed key range, which can match nothing anyway.
		val normalisedStart = startValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 } ?: startValueDate
		val normalisedEnd = endValueDate?.takeIf { it < 99999999 }?.let { it * 1000000 + 235959 } ?: endValueDate
		if (normalisedStart != null && normalisedEnd != null && normalisedStart > normalisedEnd) return@flow
		val client = couchDbDispatcher.getClient(datastoreInformation)

		suspend fun queriesFor(searchKey: String) = createByHcPartyTagNormalisedDateQueries(
			datastoreInformation = datastoreInformation,
			legacyViews = listOf(
				"service_by_hcparty_tag".main(),
				"service_by_data_owner_tag" to DATA_OWNER_PARTITION,
			),
			configurationView = "service_by_all_delegates_tag",
			hcPartyId = searchKey,
			type = tagType,
			code = tagCode,
			normalisedStartDate = normalisedStart,
			normalisedEndDate = normalisedEnd,
			descending = descending,
		)

		val queries = searchKeys.map { queriesFor(it) }.reduce(NoDocViewQueries::plus)
		if (queries.size > maxConcurrency) {
			// Too many queries to keep them all open for a streaming merge: runs them a few at a time, then merges in memory.
			data class Row(val date: Long?, val contactId: String, val serviceId: String)
			val rowsOfQueries = coroutineScope {
				val semaphore = Semaphore(maxConcurrency)
				queries.map { query ->
					async {
						// The permit is held until the response of the query has been read completely
						semaphore.withPermit {
							client.queryView<ComplexKey, String>(query).mapNotNull { row ->
								row.value?.let { Row((row.key?.components?.get(3) as? Number)?.toLong(), row.id, it) }
							}.toList()
						}
					}
				}.awaitAll()
			}
			// Same order as the streaming merge: by date in the requested direction (a missing date being the lowest),
			// then by contact id. The same row comes once per view and search key giving access to its contact.
			val sortedRows = rowsOfQueries.flatten().sortedWith(
				buildComparator<Row>(descending, { it.date }).thenBy { it.contactId }.thenBy { it.serviceId },
			)
			var previous: Row? = null
			sortedRows.forEach { row ->
				if (row != previous) emit(ContactIdMandatoryServiceId(row.contactId, row.serviceId))
				previous = row
			}
			return@flow
		}

		val rows = if (searchKeys.size == 1) {
			client.interleave<ComplexKey, String>(
				queries,
				buildComparator(
					descending,
					{ it.components[0] as? String },
					{ it.components[1] as? String },
					{ it.components[2] as? String },
					{ (it.components[3] as? Number)?.toLong() },
				),
				DeduplicationMode.ID_AND_VALUE,
			)
		} else {
			// Each key's rows share the owner key, type and code, so they are sorted by date alone. Comparing on the date only
			// merges the keys into one date-sorted flow (comparing on the owner key first would group the rows by key instead).
			client.interleave<ComplexKey, String>(
				queries,
				buildComparator(descending, { (it.components[3] as? Number)?.toLong() }),
				DeduplicationMode.ID_AND_VALUE,
			)
		}

		emitAll(
			rows.filterIsInstance<ViewRowNoDoc<ComplexKey, String>>().mapNotNull { row ->
				row.value?.let { ContactIdMandatoryServiceId(row.id, it) }
			},
		)
	}

	override fun listServiceIdsByDataOwnerTagCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		tagTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		typesAndCodes = tagTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_tag_prefix",
		configurationView = "service_by_all_delegates_tag_prefix",
		filterVersion = filterVersion,
	)

	override fun listServiceIdsByDataOwnerCodeCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		codeTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		typesAndCodes = codeTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_code_prefix",
		configurationView = "service_by_all_delegates_code_prefix",
		filterVersion = filterVersion,
	)

	private fun listServiceIdsByDataOwnerTagOrCodeExact(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		typesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String,
		filterVersion: VersionFiltering,
	): Flow<String> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val keys = searchKeys.asSequence().flatMap { dataOwnerSearchKey ->
			typesAndCodes.asSequence().flatMap { (type, codes) ->
				codes.asSequence().map { code ->
					ComplexKey.of(dataOwnerSearchKey, type, code)
				}
			}
		}
		val results = queryViewByKeysInChunks(
			datastoreInformation = datastoreInformation,
			client = client,
			legacyView = legacyView to BEPPE_PARTITION,
			configurationView = configurationView,
			keys = keys,
			startValueDate = startValueDate,
			endValueDate = endValueDate
		)
		emitAll(filterServicesByVersion(datastoreInformation, client, results, filterVersion))
	}

	@View(name = "service_by_data_owner_month_tag_prefix", map = "classpath:js/contact/Service_by_data_owner_month_tag_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerValueDateMonthTagCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		tagType: String,
		tagCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?
	): Flow<String> = listServiceIdsByDataOwnerValueDateMonthTagOrCodePrefix(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		year = year,
		month = month,
		type = tagType,
		codePrefix = tagCodePrefix,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_month_tag_prefix",
		configurationView = "service_by_all_delegates_month_tag_prefix",
	)

	@View(name = "service_by_data_owner_month_code_prefix", map = "classpath:js/contact/Service_by_data_owner_month_code_prefix.js", secondaryPartition = BEPPE_PARTITION)
	override fun listServiceIdsByDataOwnerValueDateMonthCodeCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		codeType: String,
		codeCodePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?
	): Flow<String> = listServiceIdsByDataOwnerValueDateMonthTagOrCodePrefix(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		year = year,
		month = month,
		type = codeType,
		codePrefix = codeCodePrefix,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_month_code_prefix",
		configurationView = "service_by_all_delegates_month_code_prefix",
	)

	override fun listServiceIdsByDataOwnerValueDateMonthTagCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		tagTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerValueDateMonthTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		year = year,
		month = month,
		typesAndCodes = tagTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_month_tag_prefix",
		configurationView = "service_by_all_delegates_month_tag_prefix",
		filterVersion = filterVersion,
	)

	override fun listServiceIdsByDataOwnerValueDateMonthCodeCodes(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		codeTypesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		filterVersion: VersionFiltering,
	): Flow<String> = listServiceIdsByDataOwnerValueDateMonthTagOrCodeExact(
		datastoreInformation = datastoreInformation,
		searchKeys = searchKeys,
		year = year,
		month = month,
		typesAndCodes = codeTypesAndCodes,
		startValueDate = startValueDate,
		endValueDate = endValueDate,
		legacyView = "service_by_data_owner_month_code_prefix",
		configurationView = "service_by_all_delegates_month_code_prefix",
		filterVersion = filterVersion,
	)

	private fun listServiceIdsByDataOwnerValueDateMonthTagOrCodeExact(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		typesAndCodes: Map<String, Collection<String>>,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String,
		filterVersion: VersionFiltering,
	): Flow<String> = flow {
		require((year == null) == (month == null)) { "Year and month must both be non-null or both null" }
		if (startValueDate != null) {
			val parsed = FuzzyDates.getLocalDateTimeWithPrecision(startValueDate, false)?.first
			require(parsed != null) { "startValueDate must be a valid fuzzy date time if provided" }
		}
		if (endValueDate != null) {
			val parsed = FuzzyDates.getLocalDateTimeWithPrecision(endValueDate, false)?.first
			require(parsed != null) { "endValueDate must be a valid fuzzy date time if provided" }
		}
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val keys = searchKeys.asSequence().flatMap { dataOwnerSearchKey ->
			typesAndCodes.asSequence().flatMap { (type, codes) ->
				codes.asSequence().map { code ->
					ComplexKey.of(year, month, dataOwnerSearchKey, type, code)
				}
			}
		}
		val results = queryViewByKeysInChunks(
			datastoreInformation = datastoreInformation,
			client = client,
			legacyView = legacyView to BEPPE_PARTITION,
			configurationView = configurationView,
			keys = keys,
			startValueDate = startValueDate,
			endValueDate = endValueDate
		)
		emitAll(filterServicesByVersion(datastoreInformation, client, results, filterVersion))
	}

	private fun listServiceIdsByDataOwnerValueDateMonthTagOrCodePrefix(
		datastoreInformation: IDatastoreInformation,
		searchKeys: Set<String>,
		year: Int?,
		month: Int?,
		type: String,
		codePrefix: String,
		startValueDate: Long?,
		endValueDate: Long?,
		legacyView: String,
		configurationView: String
	): Flow<String> = flow {
		require((year == null) == (month == null)) { "Year and month must both be non-null or both null" }
		if (startValueDate != null) {
			val parsed = FuzzyDates.getLocalDateTimeWithPrecision(startValueDate, false)?.first
			require(parsed != null) { "startValueDate must be a valid fuzzy date time if provided" }
		}
		if (endValueDate != null) {
			val parsed = FuzzyDates.getLocalDateTimeWithPrecision(endValueDate, false)?.first
			require(parsed != null) { "startValueDate must be a valid fuzzy date time if provided" }
		}
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val allQueries = searchKeys.map { dataOwnerSearchKey ->
			val from = ComplexKey.of(
				year,
				month,
				dataOwnerSearchKey,
				type,
				codePrefix
			)
			val to = ComplexKey.of(
				year,
				month,
				dataOwnerSearchKey,
				type,
				codePrefix + "\ufff0"
			)
			val query = createQuery(datastoreInformation = datastoreInformation, legacyView = legacyView to BEPPE_PARTITION, configurationView = configurationView)
				.startKey(from)
				.endKey(to)
				.includeDocs(false)
			client.queryView<ComplexKey, ServiceIdAndDateValue>(query).let { f ->
				if (startValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateAfterOrEqual(it, startValueDate) } == true } else f
			}.let { f ->
				if (endValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateBeforeOrEqual(it, endValueDate) } == true } else f
			}.map {
				ContactIdMandatoryServiceId(it.id, it.value!!.serviceId)
			}
		}
		emitAll(filterLatestServices(
			datastoreInformation,
			client,
			allQueries.flatMapTo(mutableSetOf()) { it.toList() }
		))
	}

	private suspend fun queryViewByKeysInChunks(
		datastoreInformation: IDatastoreInformation,
		client: Client,
		legacyView: Pair<String, String>,
		configurationView: String,
		keys: Sequence<ComplexKey>,
		startValueDate: Long?,
		endValueDate: Long?,
	): List<ContactIdMandatoryServiceId> = coroutineScope {
		val semaphore = Semaphore(daoConfig.viewQueryMaxConcurrency)
		keys.chunked(daoConfig.viewQueryChunkSize).map { chunkKeys ->
			async {
				semaphore.withPermit {
					val query = createQuery(datastoreInformation = datastoreInformation, legacyView = legacyView, configurationView = configurationView)
						.keys(chunkKeys)
						.includeDocs(false)
					client.queryView<ComplexKey, ServiceIdAndDateValue>(query).let { f ->
						if (startValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateAfterOrEqual(it, startValueDate) } == true } else f
					}.let { f ->
						if (endValueDate != null) f.filter { row -> row.value!!.date?.let { FuzzyDates.isFuzzyDateBeforeOrEqual(it, endValueDate) } == true } else f
					}.map {
						ContactIdMandatoryServiceId(it.id, it.value!!.serviceId)
					}.toList()
				}
			}
		}.toList().awaitAll().flatten()
	}

	/**
	 * Converts view rows into service ids according to [filterVersion]:
	 * - [VersionFiltering.LATEST]: keeps only the services whose matching row comes from their latest contact.
	 * - [VersionFiltering.ANY]: keeps every matching service id (deduplicated), without querying `by_service_latest`.
	 */
	private fun filterServicesByVersion(
		datastoreInformation: IDatastoreInformation,
		client: Client,
		services: Collection<ContactIdMandatoryServiceId>,
		filterVersion: VersionFiltering,
	): Flow<String> = when (filterVersion) {
		VersionFiltering.LATEST -> filterLatestServices(datastoreInformation, client, services)
		VersionFiltering.ANY -> services.mapTo(LinkedHashSet()) { it.serviceId }.asFlow()
	}

	private fun filterLatestServices(
		datastoreInformation: IDatastoreInformation,
		client: Client,
		services: Collection<ContactIdMandatoryServiceId>
	): Flow<String> = flow {
		val latestContactForServices = latestContactIdByServiceId(datastoreInformation, client, services.map { it.serviceId })
		services.forEach {
			if (latestContactForServices[it.serviceId] == it.contactId) emit(it.serviceId)
		}
	}

	/**
	 * Emits, in the order of [rows], the service id of each row coming from the latest contact of its service. Each
	 * service id is emitted at most once. The rows are buffered in chunks of [chunkSize], and the latest contact of the
	 * services of each chunk is looked up before emitting the chunk.
	 */
	private fun filterLatestServicesInOrder(
		datastoreInformation: IDatastoreInformation,
		client: Client,
		rows: Flow<ContactIdMandatoryServiceId>,
		chunkSize: Int = daoConfig.viewQueryChunkSize,
	): Flow<String> = flow {
		require(chunkSize > 0) { "chunkSize must be positive" }
		val emitted = HashSet<String>()
		val chunk = ArrayList<ContactIdMandatoryServiceId>(chunkSize)
		suspend fun flushChunk() {
			val latestContactForServices = latestContactIdByServiceId(datastoreInformation, client, chunk.map { it.serviceId })
			chunk.forEach {
				if (latestContactForServices[it.serviceId] == it.contactId && emitted.add(it.serviceId)) emit(it.serviceId)
			}
			chunk.clear()
		}
		rows.collect { row ->
			if (row.serviceId !in emitted) {
				chunk.add(row)
				if (chunk.size >= chunkSize) flushChunk()
			}
		}
		if (chunk.isNotEmpty()) flushChunk()
	}

	/**
	 * Returns the id of the latest contact of each of the [serviceIds] according to the `by_service_latest` view. Services
	 * unknown to the view are absent from the result.
	 */
	@View(name = "by_service_latest", map = "classpath:js/contact/By_service_latest.js", reduce = "classpath:js/contact/By_service_latest_reduce.js", secondaryPartition = BEPPE_PARTITION)
	private suspend fun latestContactIdByServiceId(
		datastoreInformation: IDatastoreInformation,
		client: Client,
		serviceIds: Collection<String>,
	): Map<String, String> = coroutineScope {
		val semaphore = Semaphore(daoConfig.viewQueryMaxConcurrency)
		serviceIds.toCollection(TreeSet()).chunked(daoConfig.viewQueryChunkSize).map { chunk ->
			async {
				semaphore.withPermit {
					val query = createQuery(
						datastoreInformation = datastoreInformation,
						legacyView = "by_service_latest" to  BEPPE_PARTITION,
						configurationView = "by_service_latest"
					)
						.reduce(true)
						.group(true)
						.keys(chunk)
					client.queryView<String, LatestServiceVersionValue>(query).map {
						it.key!! to it.value!!.contactId
					}.toList()
				}
			}
		}.awaitAll().flatten().toMap()
	}

	override suspend fun warmupPartition(datastoreInformation: IDatastoreInformation, partition: Partitions) {
		when (partition) {
			Partitions.DataOwner -> warmup(datastoreInformation, "by_data_owner_serviceid" to DATA_OWNER_PARTITION)
			Partitions.Maurice -> warmup(datastoreInformation, "service_by_linked_id" to MAURICE_PARTITION)
			Partitions.Beppe -> warmup(datastoreInformation, "service_by_data_owner_patient_tag_prefix" to BEPPE_PARTITION)
			else -> super.warmupPartition(datastoreInformation, partition)
		}
	}

	@JsonDeserialize(using = ServiceIdAndDateValue.Deserializer::class)
	private data class ServiceIdAndDateValue(
		val serviceId: String,
		val date: Long? // value date with fallback to opening date
	) {
		object Deserializer : JsonDeserializer<ServiceIdAndDateValue>() {
			override fun isCachable(): Boolean = true

			override fun deserialize(
				p: JsonParser,
				ctxt: DeserializationContext
			): ServiceIdAndDateValue {
				val jsonList = p.readValueAsTree<ArrayNode>()
				check(jsonList.size() == 2) { "Expected exactly 2 items" }
				check(jsonList[0].isTextual) { "Expected first item to be a string" }

				val isValueDateNull = jsonList[1].isNull
				check(isValueDateNull || (jsonList[1].canConvertToLong() && !jsonList[1].isFloatingPointNumber)) { "Expected second item to be a long or null" }
				return ServiceIdAndDateValue(jsonList[0].textValue(), if (isValueDateNull) null else jsonList[1].longValue())
			}
		}
	}

	private data class ContactIdMandatoryServiceId(val contactId: String, val serviceId: String)
}
