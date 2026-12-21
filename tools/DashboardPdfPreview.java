import java.nio.file.Files;
import java.nio.file.Path;
import oms.urp3.service.DashboardPdfExportServiceTest;

/** Optional visual QA after compiling the exporter tests. */
class DashboardPdfPreview {
    public static void main(String[] args) throws Exception {
        var directory = Path.of(args[0]);
        Files.createDirectories(directory);
        var fixture = new DashboardPdfExportServiceTest();
        Files.write(directory.resolve("dashboard-uk.pdf"), fixture.preview(false));
        Files.write(directory.resolve("dashboard-en.pdf"), fixture.preview(true));
    }
}
