import java.nio.file.Files;
import java.nio.file.Path;
import kotlin.Unit;
import oms.urp3.service.ProcurementWorkbookSource;
import oms.urp3.service.PaymentMonitoringWorkbookSource;

/** Read-only check with the release's actual parsers. No database or network access. */
public class ValidateGoogleReviewWorkbooks {
    private static void equal(double actual, double expected, String label) {
        if (Math.abs(actual - expected) > 0.001) throw new AssertionError(label + ": " + actual + " != " + expected);
    }
    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]);
        var contracts = ProcurementWorkbookSource.INSTANCE.parseApprovedWorkbook(
            Files.readAllBytes(root.resolve("OMS Review Procurement.xlsx")), (percent, phase) -> Unit.INSTANCE);
        if (contracts.size() != 3) throw new AssertionError("Expected three demo contracts");
        if (contracts.stream().anyMatch(row -> !row.getSubprojectCode().equals("DM08_01") || row.getContractLink() == null)) {
            throw new AssertionError("Missing demo project/contract link");
        }
        equal(contracts.stream().mapToDouble(row -> row.getContractAmountUah()).sum(), 105000, "Contracts UAH");
        equal(contracts.get(0).getApprovedEibInvestmentUah(), 84000, "Approved EIB UAH");
        var data = PaymentMonitoringWorkbookSource.INSTANCE.parseWorkbookData(
            Files.readAllBytes(root.resolve("OMS Review Payments.xlsx")));
        if (data.getItems().size() != 4 || data.getTransactions().size() != 4) throw new AssertionError("Wrong demo row count");
        equal(data.getDashboardAmountPaidTotalUah(), 21000, "Dashboard E4");
        equal(data.getTransactions().stream().mapToDouble(row -> row.getAmountUah()).sum(), 21000, "Payments UAH");
        equal(data.getTransactions().stream().mapToDouble(row -> row.getAmountEur()).sum(), 420, "Payments EUR");
        if (data.getTransactions().stream().anyMatch(row -> row.getPaymentDate().getYear() != 2026)) {
            throw new AssertionError("Invalid typed payment date");
        }
        equal(data.getItems().get(0).getPaidUah(), 21000, "Parent is already aggregated");
        System.out.println("PASS release parsers: 3 contracts 105000 UAH; 4 payments 21000 UAH / 420 EUR; E4 21000 UAH");
    }
}
