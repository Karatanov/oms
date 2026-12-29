package oms.urp3

/** Registry-only inputs. Core attributes and the construction contract keep their project fields. */
object RegistryEdit {
    val amounts = setOf("fundingWorks", "contractedTotal", "fundingWorksEur", "contractedTotalEur")
    val percentages = setOf("approvedFundingPct", "completedWorkPct")
    val calculated = setOf("contractDuration", "approvedFundingPct", "contractedTotal")
    val references = listOf("dedUrl", "estimateUrl", "expertiseUrl", "permitUrl")
    val fields = amounts + percentages + references + setOf(
        "community", "communityEn", "contractDuration", "contractorEn", "nameEn", "workStatus", "workComments"
    )

    fun normalize(key: String, input: String): String? {
        if (key !in fields) return null
        val raw = input.trim()
        if (raw.isEmpty()) return ""
        if (key in amounts || key in percentages || key == "contractDuration") {
            val value = raw.filterNot(Char::isWhitespace).replace(',', '.')
            if (!Regex("[0-9]{1,13}([.][0-9]{1,2})?").matches(value)) return null
            if (key == "completedWorkPct" && value.toDouble() > 100) return null
            return value
        }
        val limit = when (key) {
            "workComments", "nameEn" -> 8000
            "workStatus" -> 255
            in references -> 1000
            else -> 500
        }
        if (raw.length > limit) return null
        if (key in references && (raw.any(Char::isISOControl) ||
            ("://" in raw && !raw.startsWith("https://", true) && !raw.startsWith("http://", true)) ||
            raw.startsWith("javascript:", true) || raw.startsWith("data:", true))) return null
        return raw
    }
}
