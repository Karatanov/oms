package oms.data

import kotlinx.serialization.Serializable

@Serializable
data class ProjectAmountDto(
    val amount: String,
    val currency: String,
    val convertedAmount: String,
    val uahPerEur: String,
    val rateDate: String,
    val conversionEdited: Boolean = false
)

@Serializable
data class ProjectExchangeRate(val uahPerEur: String, val date: String)

internal fun ProjectAmountDto.euroAmount() = if (currency == "EUR") amount else convertedAmount

/** Keep source currency values available to older clients and choose the EUR projection here. */
internal fun Map<String, String>.displayRegistry(): Map<String, String> =
    if (WorkspaceBrand.legacySources) this else this + listOf(
        "fundingWorks", "contractedTotal", "constructionAmount", "paidConstruction"
    ).associateWith { this[it + "Eur"].orEmpty() }
