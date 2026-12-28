package org.taktik.icure.services.external.rest.v2.dto.filter

/**
 * Options for filtering versioned entities, like services or health elements.
 */
enum class VersionFilteringDto {
	/**
	 * The filter will return a matching entity only if it is the latest version.
	 *
	 * The indexes behind the filters do not look at the end of life of a service. For a deleted service not to be
	 * returned, its latest version must be a stub with only the id of the service and its endOfLife, without any tag or
	 * code that a filter could match: the stub matches nothing, and being the latest version it hides the older ones.
	 */
	LATEST,

	/**
	 * The filter will return the matching entity even if it is not the latest version.
	 * The filter may return multiple versions of the same entity if they all match the filter criteria.
	 */
	ANY

	// Potential future option: latest for a certain delegation (explicit delegate or delegation key)
}