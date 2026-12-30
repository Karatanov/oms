package oms.urp3.service

import oms.urp3.config.Deployment

/** Server-owned approved sources; a Picker selection cannot become an arbitrary import URL. */
internal enum class GoogleDriveImportTarget(val code: String, private val productionFileId: String) {
    PROCUREMENT("procurement", "1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j"),
    PAYMENTS("payments", "1DDhqbcsF57uwQYwVAgG5kGZUvIr5_9yyCu2eFsvc5UI");

    val fileId: String get() = Deployment.googleReview?.let {
        when (this) { PROCUREMENT -> it.procurementId; PAYMENTS -> it.paymentsId }
    } ?: productionFileId

    fun requireSelection(fileId: String?) {
        require(fileId == this.fileId) { "Select the approved workbook for this update." }
    }

    companion object {
        fun fromCode(code: String): GoogleDriveImportTarget =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown Google import source.")
    }
}
