package com.lendbridge.report;

import com.lendbridge.exception.ApiException;
import com.lendbridge.report.ReportDtos.ColumnType;
import com.lendbridge.report.ReportDtos.ExportFile;
import com.lendbridge.report.ReportDtos.ReportColumn;
import com.lendbridge.report.ReportDtos.ReportResponse;
import com.lendbridge.report.ReportDtos.SummaryItem;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportExporterTest {

    private final ReportExporter exporter = new ReportExporter();

    private static ReportResponse sampleReport(List<Map<String, Object>> rows) {
        List<ReportColumn> columns = List.of(
                ReportColumn.text("name", "Name"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.rate("rate", "Rate"),
                ReportColumn.integer("count", "Count"),
                ReportColumn.date("date", "Date"),
                ReportColumn.dateTime("createdAt", "Created At"));
        return new ReportResponse(
                "provider-payments",
                "Provider Payments",
                "Payments returned to providers",
                "LendBridge Finance",
                "INR",
                "₹",
                LocalDateTime.of(2026, 6, 15, 10, 30),
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 30),
                Map.of("ledger", "PROVIDER"),
                List.of(new SummaryItem("Total posted", "₹ 2,000.00"), new SummaryItem("Count", "2")),
                columns,
                rows);
    }

    private static Map<String, Object> row(String name, String amount, String rate, Object count, Object date, Object createdAt) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("amount", amount == null ? null : new BigDecimal(amount));
        row.put("rate", rate == null ? null : new BigDecimal(rate));
        row.put("count", count);
        row.put("date", date);
        row.put("createdAt", createdAt);
        return row;
    }

    @Test
    void csvStartsWithUtf8BomAndFormatsEveryColumnType() {
        ExportFile file = exporter.csv(sampleReport(List.of(
                row("Asha Rao", "1234.5", "12.50", 3, LocalDate.of(2026, 6, 1), LocalDateTime.of(2026, 6, 1, 9, 5)))));

        assertThat(file.contentType()).isEqualTo("text/csv; charset=UTF-8");
        assertThat(file.fileName()).startsWith("provider-payments-").endsWith(".csv");
        byte[] bytes = file.content();
        assertThat(bytes[0] & 0xFF).isEqualTo(0xEF);
        assertThat(bytes[1] & 0xFF).isEqualTo(0xBB);
        assertThat(bytes[2] & 0xFF).isEqualTo(0xBF);

        String csv = new String(bytes, StandardCharsets.UTF_8);
        String[] lines = csv.substring(1).split("\r\n");
        assertThat(lines).hasSize(2);
        assertThat(lines[0]).isEqualTo("Name,Amount,Rate,Count,Date,Created At");
        assertThat(lines[1]).isEqualTo("Asha Rao,1234.50,12.5,3,2026-06-01,2026-06-01 09:05");
    }

    @Test
    void csvWritesZeroRateAsZeroAndNullsAsEmpty() {
        ExportFile file = exporter.csv(sampleReport(List.of(row(null, null, "0.00", null, null, null))));
        String csv = new String(file.content(), StandardCharsets.UTF_8).substring(1);
        String[] lines = csv.split("\r\n");
        assertThat(lines[1]).isEqualTo(",,0,,,");
    }

    @Test
    void csvHandlesEmptyRows() {
        ExportFile file = exporter.csv(sampleReport(List.of()));
        String csv = new String(file.content(), StandardCharsets.UTF_8).substring(1);
        assertThat(csv).isEqualTo("Name,Amount,Rate,Count,Date,Created At\r\n");
    }

    @Test
    void csvEscapingFollowsRfc4180AndBlocksFormulaInjection() {
        assertThat(ReportExporter.csvEscape("plain")).isEqualTo("plain");
        assertThat(ReportExporter.csvEscape("a,b")).isEqualTo("\"a,b\"");
        assertThat(ReportExporter.csvEscape("he said \"hi\"")).isEqualTo("\"he said \"\"hi\"\"\"");
        assertThat(ReportExporter.csvEscape("line1\nline2")).isEqualTo("\"line1\nline2\"");
        assertThat(ReportExporter.csvEscape(null)).isEmpty();
        // Formula-injection vectors are neutralised with a leading apostrophe.
        assertThat(ReportExporter.csvEscape("=SUM(A1:A2)")).isEqualTo("'=SUM(A1:A2)");
        assertThat(ReportExporter.csvEscape("+cmd|' /C calc'!A0")).isEqualTo("'+cmd|' /C calc'!A0");
        assertThat(ReportExporter.csvEscape("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(ReportExporter.csvEscape("\t=1+1")).isEqualTo("'\t=1+1");
        // Plain numbers (including negative numbers) are not prefixed.
        assertThat(ReportExporter.csvEscape("-123.45")).isEqualTo("-123.45");
        assertThat(ReportExporter.csvEscape("-1+1")).isEqualTo("'-1+1");
        // Combined: formula prefix with comma gets quoted as well.
        assertThat(ReportExporter.csvEscape("=1,2")).isEqualTo("\"'=1,2\"");
    }

    @Test
    void pdfProducesValidDocumentWithOrWithoutRows() {
        ExportFile withRows = exporter.pdf(sampleReport(List.of(
                row("Asha Rao", "1234.5", "12.5", 3, LocalDate.of(2026, 6, 1), LocalDateTime.of(2026, 6, 1, 9, 5)))));
        assertThat(withRows.contentType()).isEqualTo("application/pdf");
        assertThat(withRows.fileName()).startsWith("provider-payments-").endsWith(".pdf");
        assertThat(new String(withRows.content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(withRows.content().length).isGreaterThan(800);

        ExportFile empty = exporter.pdf(sampleReport(List.of()));
        assertThat(new String(empty.content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void pdfSupportsExtraSections() {
        ReportResponse report = sampleReport(List.of(row("Asha Rao", "100.00", "0", 1, LocalDate.of(2026, 6, 1), null)));
        ExportFile file = exporter.pdf(report, List.of(new ReportExporter.PdfSection(
                "Open installments",
                List.of(ReportColumn.text("ref", "Reference"), ReportColumn.money("remaining", "Remaining")),
                List.of(Map.of("ref", "FR-0001", "remaining", new BigDecimal("50.00"))))));
        assertThat(new String(file.content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    void pdfValueFormatsMoneyAndRates() {
        assertThat(ReportExporter.pdfValue(new BigDecimal("1234.5"), ColumnType.MONEY)).isEqualTo("1,234.50");
        assertThat(ReportExporter.pdfValue(new BigDecimal("1234.5"), ColumnType.RATE)).isEqualTo("1234.5%");
        assertThat(ReportExporter.pdfValue(new BigDecimal("0.00"), ColumnType.RATE)).isEqualTo("0%");
        assertThat(ReportExporter.pdfValue(new BigDecimal("10.5000"), ColumnType.RATE)).isEqualTo("10.5%");
        assertThat(ReportExporter.pdfValue(LocalDate.of(2026, 6, 1), ColumnType.DATE)).isEqualTo("2026-06-01");
        assertThat(ReportExporter.pdfValue(LocalDateTime.of(2026, 6, 1, 14, 7), ColumnType.DATETIME)).isEqualTo("2026-06-01 14:07");
        assertThat(ReportExporter.pdfValue(new BigDecimal("7"), ColumnType.INTEGER)).isEqualTo("7");
        assertThat(ReportExporter.pdfValue(null, ColumnType.MONEY)).isEmpty();
    }

    @Test
    void sanitizeConvertsRupeeSymbolAndNonWinAnsiCharacters() {
        assertThat(ReportExporter.sanitize("₹ 1,234.50")).isEqualTo("Rs. 1,234.50");
        assertThat(ReportExporter.sanitize("A\u20B9B\u20B9")).isEqualTo("ARs.BRs.");
        assertThat(ReportExporter.sanitize("Café")).isEqualTo("Café");
        assertThat(ReportExporter.sanitize("中文")).isEqualTo("??");
        assertThat(ReportExporter.sanitize("line1\r\nline2\tend")).isEqualTo("line1  line2 end");
        assertThat(ReportExporter.sanitize(null)).isEmpty();
    }

    @Test
    void reportFormatParsingIsCaseInsensitiveAndRejectsUnknownValues() {
        assertThat(ReportFormat.from(null)).isEqualTo(ReportFormat.JSON);
        assertThat(ReportFormat.from("  ")).isEqualTo(ReportFormat.JSON);
        assertThat(ReportFormat.from("json")).isEqualTo(ReportFormat.JSON);
        assertThat(ReportFormat.from("CSV")).isEqualTo(ReportFormat.CSV);
        assertThat(ReportFormat.from("Pdf")).isEqualTo(ReportFormat.PDF);
        assertThatThrownBy(() -> ReportFormat.from("xml"))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getFieldErrors()).extracting(e -> e.field()).containsExactly("format");
                });
    }

    @Test
    void formatMoneyUsesHalfUpAndOptionalSymbol() {
        assertThat(ReportDtos.formatMoney("₹", new BigDecimal("1234.565"))).isEqualTo("₹ 1,234.57");
        assertThat(ReportDtos.formatMoney(null, new BigDecimal("1000"))).isEqualTo("1,000.00");
        assertThat(ReportDtos.formatMoney("", new BigDecimal("0.5"))).isEqualTo("0.50");
        assertThat(ReportDtos.formatRate(new BigDecimal("12.5000"))).isEqualTo("12.5%");
        assertThat(ReportDtos.formatRate(BigDecimal.ZERO)).isEqualTo("0%");
    }
}
