package org.taktik.icure.asyncdao

import kotlinx.coroutines.flow.Flow
import org.taktik.couchdb.ViewQueryResultEvent
import org.taktik.couchdb.entity.ComplexKey
import org.taktik.icure.datastore.IDatastoreInformation
import org.taktik.icure.db.PaginationOffset
import org.taktik.icure.entities.ExchangeData

interface ExchangeDataDAO : GenericDAO<ExchangeData> {
	/**
	 * Get all exchange data where the provided data owner is the delegator and/or delegate for the exchange data.
	 */
	fun findExchangeDataByParticipant(
		datastoreInformation: IDatastoreInformation,
		dataOwnerId: String,
		paginationOffset: PaginationOffset<String>,
	): Flow<ViewQueryResultEvent>

	/**
	 * Get all exchange data where the provided data owners are delegator and delegate of the exchange data, with no
	 * requirement on which of the two should be delegate and which should be the delegator.
	 */
	fun findExchangeDataByDelegatorDelegatePair(
		datastoreInformation: IDatastoreInformation,
		delegatorId: String,
		delegateId: String,
	): Flow<ExchangeData>

	/**
	 * Get all exchange data where the provided data owner is the delegator and/or delegate, whose recipient is one of
	 * [filterRecipients], and whose [ExchangeData.modified] (or [ExchangeData.created] if not modified, or 0 if neither
	 * is set) is greater than or equal to [since].
	 * Exchange data that has no recipient is matched by a null entry in [filterRecipients]: in this version, this is all
	 * exchange data. Recipients are reserved for the pieces of exchange data for simple-type data owner groups.
	 * Results are grouped by recipient, in the order of [filterRecipients], and sorted by timestamp within each recipient.
	 * Exchange data is returned in pages: the start key of [paginationOffset], if present, must be a key returned by a
	 * previous query for the same data owner and the same [filterRecipients], in the same order.
	 * @throws IllegalArgumentException if [filterRecipients] is empty or has duplicates, or if the start key is not
	 * valid for the data owner and recipients.
	 */
	fun findExchangeDataByParticipantModifiedAfter(
		datastoreInformation: IDatastoreInformation,
		dataOwnerId: String,
		filterRecipients: List<String?>,
		since: Long,
		paginationOffset: PaginationOffset<ComplexKey>,
	): Flow<ViewQueryResultEvent>
}
