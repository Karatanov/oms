package oms.urp3.service

/** Server-owned approved sources; a Picker selection cannot become an arbitrary import URL. */
internal enum class GoogleDriveImportTarget(val code: String, val fileId: String) {
    PROCUREMENT("procurement", "1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j"),
    PAYMENTS("payments", "1DDhqbcsF57uwQYwVAgG5kGZUvIr5_9yyCu2eFsvc5UI");

    fun requireSelection(fileId: String?) {
        require(fileId == this.fileId) { "Select the approved workbook for this update." }
    }

    companion object {
        fun fromCode(code: String): GoogleDriveImportTarget =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown Google import source.")
    }
}
