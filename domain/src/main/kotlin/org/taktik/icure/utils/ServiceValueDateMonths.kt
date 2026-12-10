package org.taktik.icure.utils

/**
 * Month-by-month resolution of the service filters with a value date range.
 *
 * A filter with a start value date and a range of at most [MAX_MONTHS] months is resolved one month at a time, using
 * views that require strict fuzzy date times (YYYYMMDDHHmmss) as bounds. The bounds are checked here, so that an
 * invalid filter is refused when it is created, before any id is returned to the caller: failing later, while
 * resolving the month of the invalid bound, would happen after the ids of the previous months were already sent.
 */
object ServiceValueDateMonths {
	const val MAX_MONTHS = 24

	/**
	 * @return the (year, month) pairs from [startValueDate] to [endValueDate] (now if null), or null if the filter is
	 * not resolved month by month (no start value date, or range not within [MAX_MONTHS] months).
	 * @throws IllegalArgumentException if the filter is resolved month by month and one of the bounds is not a valid
	 * fuzzy date time.
	 */
	fun monthRange(startValueDate: Long?, endValueDate: Long?): List<Pair<Int, Int>>? {
		if (startValueDate == null) return null
		val range = FuzzyDates.getMonthRange(
			startValueDate,
			endValueDate ?: FuzzyDates.maxPossibleFuzzyNowInAllTimeZones(),
			MAX_MONTHS,
		) ?: return null
		requireFuzzyDateTimes(startValueDate, endValueDate)
		return range
	}

	/**
	 * Check for the filters that are always resolved on the views of a single month.
	 * @throws IllegalArgumentException if one of the bounds is provided and is not a valid fuzzy date time.
	 */
	fun requireFuzzyDateTimes(startValueDate: Long?, endValueDate: Long?) {
		require(startValueDate == null || isFuzzyDateTime(startValueDate)) { "startValueDate must be a valid fuzzy date time if provided" }
		require(endValueDate == null || isFuzzyDateTime(endValueDate)) { "endValueDate must be a valid fuzzy date time if provided" }
	}

	private fun isFuzzyDateTime(value: Long) = FuzzyDates.getLocalDateTimeWithPrecision(value, false) != null
}
