package oms.screens

/** Use the inspection date and a full year/month key, never just a month name. */
internal fun inspectionMatchesPeriod(date: String, year: String?, month: String?): Boolean =
    (year == null || date.take(4) == year) && (month == null || date.take(7) == month)
