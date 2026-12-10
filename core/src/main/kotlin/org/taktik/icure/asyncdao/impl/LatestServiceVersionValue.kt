package org.taktik.icure.asyncdao.impl

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.node.ArrayNode

/**
 * The reduced value of `by_service_latest` for a service, queried with `group=true`.
 *
 * The view may be defined in a database with either of two reduce functions, which give the same latest version but
 * in different shapes:
 * - the custom reduce `By_service_latest_reduce.js`: `[serviceTime, contactModified, contactId]`;
 * - the built-in `_top_1` reducer (CouchDB 3.5+): `[[serviceTime, contactModified, contactId]]`.
 *
 * Both shapes are accepted, so that a backend works with databases where the view has been migrated to `_top_1` and
 * with databases where it has not.
 */
@JsonDeserialize(using = LatestServiceVersionValue.Deserializer::class)
internal data class LatestServiceVersionValue(
	val contactId: String
) {
	object Deserializer : JsonDeserializer<LatestServiceVersionValue>() {
		override fun isCachable(): Boolean = true

		override fun deserialize(
			p: JsonParser,
			ctxt: DeserializationContext
		): LatestServiceVersionValue {
			val jsonList = p.readValueAsTree<ArrayNode>()
			val version = (jsonList[0] as? ArrayNode)?.also {
				check(jsonList.size() == 1) { "Expected exactly 1 item in a _top_1 value" }
			} ?: jsonList
			check(version.size() == 3) { "Expected exactly 3 items in the latest version" }
			check(version[2].isTextual) { "Expected the third item of the latest version to be a contact id" }
			return LatestServiceVersionValue(version[2].textValue())
		}
	}
}
