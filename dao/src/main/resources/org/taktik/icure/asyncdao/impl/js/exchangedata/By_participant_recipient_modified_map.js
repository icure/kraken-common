map = function(doc) {
	if (doc.java_type === 'org.taktik.icure.entities.ExchangeData' && !doc.deleted && (doc.delegator && doc.delegate)) {
		var participants = doc.delegate !== doc.delegator ? [doc.delegator, doc.delegate] : [doc.delegator]
		// The recipient component keeps this view identical across backend versions: exchange data that has no
		// recipient (all exchange data in versions that don't support simple-type groups) is normalised to null.
		var recipient = doc.recipient == null ? null : doc.recipient
		// Exchange data created before the introduction of the timestamps sorts before any timestamped exchange data.
		var modified = doc.modified != null ? doc.modified : (doc.created != null ? doc.created : 0)
		for (var i = 0; i < participants.length; i++) {
			emit([participants[i], recipient, modified], null)
		}
	}
}
