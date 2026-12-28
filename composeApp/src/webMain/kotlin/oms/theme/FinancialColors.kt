package oms.theme

/** Same semantic series colors as procurement/payment chips, independent of sort order. */
fun paymentPurposeColor(purpose: String) = when (purpose) {
    "works", "W", "dashboard_contract_works" -> OmsColors.Information
    "C", "dashboard_contract_design", "technical_supervision", "TS", "dashboard_contract_technical_supervision" -> OmsColors.Purple
    "IC", "dashboard_contract_implementation_consultant", "engineer_consultant", "CSC", "dashboard_contract_engineer_consultant" -> OmsColors.Success
    "equipment", "E", "G", "dashboard_contract_equipment" -> OmsColors.Warning
    else -> OmsColors.Neutral
}

object InvestmentColors {
    val Total = OmsColors.Information
    val Eib = OmsColors.Success
    val Local = OmsColors.Purple
}

fun procurementStatusColor(status: String) = when {
    status.contains("договір укладено", true) || status.contains("contract signed", true) -> OmsColors.Success
    status.contains("закупівля триває", true) || status.contains("tender ongoing", true) -> OmsColors.Information
    status.contains("повідомлення про намір", true) || status.contains("contract award notice", true) -> OmsColors.Warning
    status.contains("відмінено", true) || status.contains("розірвано", true) || status.contains("cancelled", true) || status.contains("terminated", true) -> OmsColors.Danger
    else -> OmsColors.Neutral
}
