package com.lendbridge.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class ReportDtos {

    private ReportDtos() {
    }

    public enum ColumnType {
        TEXT,
        MONEY,
        RATE,
        INTEGER,
        DATE,
        DATETIME
    }

    public record ReportColumn(String key, String label, ColumnType type) {
        public static ReportColumn text(String key, String label) { return new ReportColumn(key, label, ColumnType.TEXT); }
        public static ReportColumn money(String key, String label) { return new ReportColumn(key, label, ColumnType.MONEY); }
        public static ReportColumn rate(String key, String label) { return new ReportColumn(key, label, ColumnType.RATE); }
        public static ReportColumn integer(String key, String label) { return new ReportColumn(key, label, ColumnType.INTEGER); }
        public static ReportColumn date(String key, String label) { return new ReportColumn(key, label, ColumnType.DATE); }
        public static ReportColumn dateTime(String key, String label) { return new ReportColumn(key, label, ColumnType.DATETIME); }
    }

    public record SummaryItem(String label, String value) {
    }

    public record ReportResponse(
            String reportType,
            String title,
            String subtitle,
            String organizationName,
            String currencyCode,
            String currencySymbol,
            LocalDateTime generatedAt,
            LocalDate from,
            LocalDate to,
            Map<String, Object> filters,
            List<SummaryItem> summary,
            List<ReportColumn> columns,
            List<Map<String, Object>> rows
    ) {
    }

    /** Rendered export payload. */
    public record ExportFile(byte[] content, String contentType, String fileName) {
    }

    public static String formatMoney(String currencySymbol, BigDecimal value) {
        if (value == null) {
            return "";
        }
        java.text.DecimalFormat df = new java.text.DecimalFormat("#,##0.00");
        df.setRoundingMode(java.math.RoundingMode.HALF_UP);
        String symbol = currencySymbol == null ? "" : currencySymbol.trim();
        String number = df.format(value.setScale(2, java.math.RoundingMode.HALF_UP));
        return symbol.isEmpty() ? number : symbol + " " + number;
    }

    public static String formatRate(BigDecimal value) {
        if (value == null) {
            return "";
        }
        return value.stripTrailingZeros().toPlainString() + "%";
    }
}
