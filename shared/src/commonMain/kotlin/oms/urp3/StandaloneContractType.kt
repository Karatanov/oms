package oms.urp3

/** TVET uses the Type cell rather than a tender ID suffix. */
enum class StandaloneContractType(val code: String, val key: String, val uk: String, val en: String) {
    DESIGN("C", "dashboard_contract_design", "Проєктування", "Design"),
    WORKS("W", "dashboard_contract_works", "Будівельні роботи", "Construction works"),
    EQUIPMENT("G", "dashboard_contract_equipment", "Обладнання", "Equipment"),
    IMPLEMENTATION_CONSULTANT("IC", "dashboard_contract_implementation_consultant", "Консультант з впровадження", "Implementation Consultant");

    fun label(english: Boolean) = if (english) en else uk

    companion object {
        fun resolve(raw: String?, description: String?): StandaloneContractType? {
            val value = raw?.trim() ?: return null
            // C includes both DED and implementation consulting in the July plan.
            if (value.equals(DESIGN.code, true) && description != null &&
                (description.contains(IMPLEMENTATION_CONSULTANT.en, true) || description.contains(IMPLEMENTATION_CONSULTANT.uk, true))
            ) return IMPLEMENTATION_CONSULTANT
            return entries.firstOrNull {
                value.equals(it.code, true) || value.equals(it.uk, true) || value.equals(it.en, true)
            }
        }
    }
}
