package org.taktik.icure.asyncdao.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository
import org.taktik.couchdb.Client
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.couchdb.ViewRow
import org.taktik.couchdb.annotation.View
import org.taktik.couchdb.dao.DesignDocumentProvider
import org.taktik.couchdb.dao.annotations.SystemView
import org.taktik.couchdb.entity.ComplexKey
import org.taktik.couchdb.entity.DesignDocument
import org.taktik.couchdb.entity.ViewQuery
import org.taktik.couchdb.id.IDGenerator
import org.taktik.couchdb.queryViewIncludeDocsNoValue
import org.taktik.icure.asyncdao.CouchDbDispatcher
import org.taktik.icure.asyncdao.ExchangeDataDAO
import org.taktik.icure.cache.ConfiguredCacheProvider
import org.taktik.icure.cache.getConfiguredCache
import org.taktik.icure.config.DaoConfig
import org.taktik.icure.dao.QueryProvider
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.ExchangeData
import org.taktik.icure.exceptions.MissingViewException

@Repository("ExchangeDataDAO")
@Profile("app")
@SystemView
@View(
	name = "all",
	map = "function(doc) { if (doc.java_type == 'org.taktik.icure.entities.ExchangeData' && !doc.deleted) emit( null, doc._id )}",
)
class ExchangeDataDAOImpl(
	@Qualifier("baseCouchDbDispatcher") couchDbDispatcher: CouchDbDispatcher,
	idGenerator: IDGenerator,
	entityCacheFactory: ConfiguredCacheProvider,
	designDocumentProvider: DesignDocumentProvider,
	daoConfig: DaoConfig,
	queryProvider: QueryProvider,
) : GenericDAOImpl<ExchangeData>(
	entityClass = ExchangeData::class.java,
	couchDbDispatcher = couchDbDispatcher,
	idGenerator = idGenerator,
	cacheChain = entityCacheFactory.getConfiguredCache(),
	designDocumentProvider = designDocumentProvider,
	daoConfig = daoConfig,
	queryProvider = queryProvider,
	allIsSystemView = true
), ExchangeDataDAO {
	/*
	 * The created and modified timestamps are server-managed, and set here so that no write path can forget them: any
	 * value provided by the client is overwritten.
	 * Every write counts as a modification, including deletion and undeletion: any change could make the exchange
	 * data usable (or visible in the views) to a data owner that could not use it before, and clients rely on the
	 * modified timestamp to find these changes.
	 * On update, the created timestamp is kept as provided: the logic layer is responsible for preserving the stored
	 * value.
	 */
	override suspend fun beforeSave(datastoreInformation: IDatastoreInformation, entity: ExchangeData): ExchangeData =
		super.beforeSave(datastoreInformation, entity).let { e ->
			val now = System.currentTimeMillis()
			if (e.rev == null) e.copy(created = now, modified = now) else e.copy(modified = now)
		}

	override suspend fun beforeDelete(datastoreInformation: IDatastoreInformation, entity: ExchangeData): ExchangeData =
		super.beforeDelete(datastoreInformation, entity).copy(modified = System.currentTimeMillis())

	override suspend fun beforeUnDelete(datastoreInformation: IDatastoreInformation, entity: ExchangeData): ExchangeData =
		super.beforeUnDelete(datastoreInformation, entity).copy(modified = System.currentTimeMillis())

	@SystemView
	@View(name = "by_participant", map = "classpath:js/exchangedata/By_participant_map.js")
	override fun findExchangeDataByParticipant(
		datastoreInformation: IDatastoreInformation,
		dataOwnerId: String,
		paginationOffset: PaginationOffset<String>,
	): Flow<ViewQueryResultEvent> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		require(paginationOffset.startKey == null || paginationOffset.startKey == dataOwnerId) {
			"Pagination key should be the same as the data owner id if present."
		}
		val viewQuery =
			createQuery(datastoreInformation, "by_participant")
				.key(dataOwnerId)
				.includeDocs(true)
				.reduce(false)
				.startDocId(paginationOffset.startDocumentId)
				.limit(paginationOffset.limit)
				.descending(false)
		emitAll(client.queryView(viewQuery, String::class.java, Nothing::class.java, ExchangeData::class.java))
	}

	@SystemView
	@View(name = "by_delegator_delegate", map = "classpath:js/exchangedata/By_delegator_delegate_map.js")
	override fun findExchangeDataByDelegatorDelegatePair(
		datastoreInformation: IDatastoreInformation,
		delegatorId: String,
		delegateId: String,
	): Flow<ExchangeData> = flow {
		val client = couchDbDispatcher.getClient(datastoreInformation)
		val viewQuery =
			createQuery(datastoreInformation, "by_delegator_delegate")
				.key(ComplexKey.of(delegatorId, delegateId))
				.includeDocs(true)
				.reduce(false)
				.descending(false)
		client.queryViewIncludeDocsNoValue<ComplexKey, ExchangeData>(viewQuery).collect {
			emit(it.doc)
		}
	}

	/**
	 * Queries one key range per recipient, since CouchDB can't combine ranges in a single query: the first range starts
	 * from the start key of [paginationOffset] if present, and each following range gets the limit left by the previous
	 * ones. The rows are returned in the order of [filterRecipients], so that the key of the first row not returned
	 * (the start key of the next page) is enough to know where the next page resumes.
	 * The view was introduced after the others, so it may not be indexed yet in the database of a group: in that case
	 * this throws a [MissingViewException] that explains how to fix it.
	 */
	@SystemView
	@View(name = "by_participant_recipient_modified", map = "classpath:js/exchangedata/By_participant_recipient_modified_map.js")
	override fun findExchangeDataByParticipantModifiedAfter(
		datastoreInformation: IDatastoreInformation,
		dataOwnerId: String,
		filterRecipients: List<String?>,
		since: Long,
		paginationOffset: PaginationOffset<ComplexKey>,
	): Flow<ViewQueryResultEvent> = flow {
		require(filterRecipients.isNotEmpty()) {
			"At least one recipient should be provided."
		}
		require(filterRecipients.distinct().size == filterRecipients.size) {
			"The recipients should not contain duplicates."
		}
		val startKey = paginationOffset.startKey
		val firstRecipientIndex = if (startKey == null) 0 else {
			require(startKey.components.size == 3 && startKey.components[0] == dataOwnerId) {
				"Pagination key should be a key for the same data owner if present."
			}
			filterRecipients.indexOfFirst { it == startKey.components[1] }.also {
				require(it >= 0) { "Pagination key should be a key for one of the recipients if present." }
			}
		}
		val client = couchDbDispatcher.getClient(datastoreInformation)
		var remainingLimit = paginationOffset.limit
		for (recipientIndex in firstRecipientIndex until filterRecipients.size) {
			val recipient = filterRecipients[recipientIndex]
			val resumesPage = startKey != null && recipientIndex == firstRecipientIndex
			val viewQuery =
				createQuery(datastoreInformation, "by_participant_recipient_modified")
					.startKey(if (resumesPage) startKey else ComplexKey.of(dataOwnerId, recipient, since))
					.endKey(ComplexKey.of(dataOwnerId, recipient, ComplexKey.emptyObject()))
					.includeDocs(true)
					.reduce(false)
					.let { if (resumesPage) it.startDocId(paginationOffset.startDocumentId) else it }
					.limit(remainingLimit)
					.descending(false)
			val returnedRows = client
				.queryView(viewQuery, ComplexKey::class.java, Nothing::class.java, ExchangeData::class.java)
				.catch { e ->
					// TODO: this check is only needed because krouch masks the cause of a failed view query. It reports a 404
					//  as an IllegalArgumentException whose message should be CouchDB's response, but is always empty, since
					//  async-jackson-http-client evaluates the status handlers eagerly (the switchIfEmpty fallback in
					//  NettyWebClient, before the body is read). With skipIfViewDoesNotExist it returns no rows instead, which
					//  would look like no new exchange data. Once krouch throws a dedicated exception for missing views, map it
					//  directly (ideally in GlobalErrorHandler, for all views) and remove this check.
					// Within a view query only a 404 is reported as an IllegalArgumentException, so the design document is read
					// only when the view is most likely missing.
					throw if (e is IllegalArgumentException && !client.hasView(viewQuery)) {
						MissingViewException.notIndexed(viewQuery.viewName.orEmpty(), ExchangeData::class.java.simpleName)
					} else {
						e
					}
				}
				.onEach { emit(it) }
				.count { it is ViewRow<*, *, *> }
			remainingLimit -= returnedRows
			if (remainingLimit <= 0) break
		}
	}

	private suspend fun Client.hasView(viewQuery: ViewQuery): Boolean =
		viewQuery.designDocId?.let { get(it, DesignDocument::class.java) }?.views?.containsKey(viewQuery.viewName) == true
}
