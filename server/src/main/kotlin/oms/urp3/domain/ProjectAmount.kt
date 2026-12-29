package oms.urp3.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

data class ProjectAmount(
    val amount: BigDecimal,
    val currency: String,
    val convertedAmount: BigDecimal,
    val uahPerEur: BigDecimal,
    val rateDate: LocalDate,
    val conversionEdited: Boolean
) {
    val eur: BigDecimal get() = if (currency == "EUR") amount else convertedAmount
    val uah: BigDecimal get() = if (currency == "UAH") amount else convertedAmount
    fun legacyUah(): Long = uah.setScale(0, RoundingMode.HALF_UP).longValueExact()
}
