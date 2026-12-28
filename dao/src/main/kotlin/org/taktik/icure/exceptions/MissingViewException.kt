package org.taktik.icure.exceptions

class MissingViewException(message: String) : Exception(message) {
	constructor(
		viewName: String,
		entity: String,
		designDocConfigId: String,
	) : this("View $viewName not found for $entity in designDocConfigId: $designDocConfigId")

	companion object {
		const val EXCEPTION_DETAIL = "MissingViewException"

		/**
		 * For views that may not be indexed yet in the database of a group, for example views introduced by a new version
		 * of the server.
		 */
		fun notIndexed(viewName: String, entity: String) = MissingViewException(
			"The view $viewName of $entity, required by this request, is not indexed in the database of this group. " +
				"Index it through the Cockpit, or contact support.",
		)
	}
}
