package oms.urp3.service

class DashboardPdfExportService {
    data class Section(val title: String, val columns: List<String>, val rows: List<List<String>>)
    fun export(english: Boolean, tranche: Int?, sections: List<Section>): ByteArray {
        require(sections.isNotEmpty())
        val requests = sections.map { section -> LandscapeTablePdfExportService.Request(
            title = "OMS - " + section.title,
            totalLabel = if (english) "Records" else "Записів", filtersLabel = if (english) "Tranche" else "Транш",
            noRecordsLabel = if (english) "No data" else "Немає даних",
            exportDateLabel = if (english) "Export date" else "Дата експорту",
            pageLabel = { current, total -> if (english) "Page $current of $total" else "Сторінка $current з $total" },
            columns = section.columns.mapIndexed { index, label -> LandscapeTablePdfExportService.Column(label, if (index == 0) 2f else 1f) },
            rows = section.rows, filterSummary = if (!oms.urp3.config.Deployment.legacy) null else when (tranche) { 1 -> "A"; 2 -> "B"; else -> if (english) "All" else "Усі" }
        ) }
        return LandscapeTablePdfExportService().export(requests.first(), requests.drop(1))
    }
}
