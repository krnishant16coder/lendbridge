package com.lendbridge.report;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.lendbridge.report.ReportDtos.ColumnType;
import com.lendbridge.report.ReportDtos.ExportFile;
import com.lendbridge.report.ReportDtos.ReportColumn;
import com.lendbridge.report.ReportDtos.ReportResponse;
import com.lendbridge.report.ReportDtos.SummaryItem;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Renders a ReportResponse as CSV (RFC 4180, UTF-8 with BOM) or as a typeset PDF using OpenPDF.
 * PDF output can carry additional titled tables (used by account statements).
 */
@Component
public class ReportExporter {

    /** An extra titled table rendered after the main table in PDF output. */
    public record PdfSection(String title, List<ReportColumn> columns, List<Map<String, Object>> rows) {
    }

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Pattern PLAIN_NUMBER = Pattern.compile("^-?\\d+(\\.\\d+)?$");

    private static final Color NAVY = new Color(15, 23, 42);
    private static final Color ACCENT = new Color(30, 64, 175);
    private static final Color HEADER_BG = new Color(30, 58, 138);
    private static final Color ROW_ALT = new Color(241, 245, 249);
    private static final Color BORDER = new Color(203, 213, 225);
    private static final Color MUTED = new Color(71, 85, 105);

    // ------------------------------------------------------------------ CSV

    public ExportFile csv(ReportResponse report) {
        return csv(report.title(), report, report.columns(), report.rows(), "csv");
    }

    /** CSV renderer for an arbitrary single table (used for statements). */
    public ExportFile csv(String reportType, ReportResponse meta, List<ReportColumn> columns, List<Map<String, Object>> rows, String extension) {
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(csvEscape(columns.get(i).label()));
        }
        sb.append("\r\n");
        for (Map<String, Object> row : rows) {
            for (int i = 0; i < columns.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(csvEscape(csvValue(row.get(columns.get(i).key()), columns.get(i).type())));
            }
            sb.append("\r\n");
        }
        return new ExportFile(sb.toString().getBytes(StandardCharsets.UTF_8), "text/csv; charset=UTF-8",
                fileName(reportType, extension));
    }

    // ------------------------------------------------------------------ PDF

    public ExportFile pdf(ReportResponse report) {
        return pdf(report, List.of());
    }

    public ExportFile pdf(ReportResponse report, List<PdfSection> extraSections) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate(), 28f, 28f, 30f, 38f);
        try {
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new FooterEvent(report.organizationName(), report.title()));
            document.addTitle(report.title());
            document.addAuthor(report.organizationName());
            document.addCreator("LendBridge");
            document.open();

            Font orgFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, NAVY);
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11.5f, ACCENT);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, MUTED);
            Font smallFont = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, MUTED);

            Paragraph org = new Paragraph(sanitize(report.organizationName()), orgFont);
            org.setSpacingAfter(1f);
            document.add(org);
            Paragraph title = new Paragraph(sanitize(report.title()), titleFont);
            title.setSpacingAfter(1f);
            document.add(title);
            if (report.subtitle() != null && !report.subtitle().isBlank()) {
                Paragraph subtitle = new Paragraph(sanitize(report.subtitle()), subFont);
                subtitle.setSpacingAfter(1f);
                document.add(subtitle);
            }
            String generated = "Generated " + DATE_TIME.format(report.generatedAt()) + " UTC"
                    + (report.from() != null || report.to() != null ? "   |   Period: "
                    + (report.from() != null ? report.from().toString() : "beginning") + " to "
                    + (report.to() != null ? report.to().toString() : "today") : "");
            Paragraph meta = new Paragraph(sanitize(generated), smallFont);
            meta.setSpacingAfter(6f);
            document.add(meta);

            if (report.summary() != null && !report.summary().isEmpty()) {
                document.add(summaryTable(report.summary()));
            }

            document.add(dataTable(report.columns(), report.rows()));

            if (extraSections != null) {
                for (PdfSection section : extraSections) {
                    Paragraph heading = new Paragraph(sanitize(section.title()),
                            FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, ACCENT));
                    heading.setSpacingBefore(12f);
                    heading.setSpacingAfter(4f);
                    document.add(heading);
                    document.add(dataTable(section.columns(), section.rows()));
                }
            }
            document.close();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate PDF report: " + ex.getMessage(), ex);
        }
        return new ExportFile(out.toByteArray(), "application/pdf", fileName(report.reportType(), "pdf"));
    }

    private PdfPTable summaryTable(List<SummaryItem> items) {
        int pairsPerRow = items.size() <= 1 ? 1 : 2;
        int columns = pairsPerRow * 2;
        PdfPTable table = new PdfPTable(columns);
        table.setWidthPercentage(100);
        table.setSpacingAfter(8f);
        Font labelFont = FontFactory.getFont(FontFactory.HELVETICA, 8f, MUTED);
        Font valueFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9f, NAVY);
        for (SummaryItem item : items) {
            PdfPCell labelCell = new PdfPCell(new Phrase(sanitize(item.label()), labelFont));
            labelCell.setBackgroundColor(ROW_ALT);
            labelCell.setBorderColor(BORDER);
            labelCell.setPadding(4f);
            PdfPCell valueCell = new PdfPCell(new Phrase(sanitize(item.value()), valueFont));
            valueCell.setBorderColor(BORDER);
            valueCell.setPadding(4f);
            valueCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
            table.addCell(labelCell);
            table.addCell(valueCell);
        }
        int remainderPairs = (pairsPerRow - (items.size() % pairsPerRow)) % pairsPerRow;
        for (int i = 0; i < remainderPairs * 2; i++) {
            PdfPCell empty = new PdfPCell(new Phrase(" "));
            empty.setBorderColor(BORDER);
            empty.setBackgroundColor(ROW_ALT);
            empty.setPadding(4f);
            table.addCell(empty);
        }
        return table;
    }

    private PdfPTable dataTable(List<ReportColumn> columns, List<Map<String, Object>> rows) throws Exception {
        PdfPTable table = new PdfPTable(columns.size());
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        float[] widths = new float[columns.size()];
        float total = 0f;
        for (int i = 0; i < columns.size(); i++) {
            widths[i] = weight(columns.get(i).type());
            total += widths[i];
        }
        for (int i = 0; i < widths.length; i++) {
            widths[i] = widths[i] / total;
        }
        table.setWidths(widths);

        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 7.8f, Color.WHITE);
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 7.6f, NAVY);
        Font cellBoldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 7.6f, NAVY);

        for (ReportColumn column : columns) {
            PdfPCell cell = new PdfPCell(new Phrase(sanitize(column.label()), headerFont));
            cell.setBackgroundColor(HEADER_BG);
            cell.setBorderColor(HEADER_BG);
            cell.setPadding(4.5f);
            cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
            cell.setHorizontalAlignment(isNumeric(column.type()) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
            table.addCell(cell);
        }

        if (rows.isEmpty()) {
            PdfPCell empty = new PdfPCell(new Phrase("No records found for the selected filters.", cellFont));
            empty.setColspan(columns.size());
            empty.setPadding(10f);
            empty.setHorizontalAlignment(Element.ALIGN_CENTER);
            empty.setBorderColor(BORDER);
            table.addCell(empty);
            return table;
        }

        int index = 0;
        for (Map<String, Object> row : rows) {
            boolean alt = index % 2 == 1;
            for (ReportColumn column : columns) {
                Object value = row.get(column.key());
                String text = pdfValue(value, column.type());
                boolean numeric = isNumeric(column.type());
                Font font = column.type() == ColumnType.MONEY ? cellBoldFont : cellFont;
                PdfPCell cell = new PdfPCell(new Phrase(sanitize(text), font));
                cell.setPadding(3.6f);
                cell.setBorderColor(BORDER);
                cell.setBorderWidth(0.4f);
                if (alt) {
                    cell.setBackgroundColor(ROW_ALT);
                }
                cell.setHorizontalAlignment(numeric ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
                cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                table.addCell(cell);
            }
            index++;
        }
        return table;
    }

    private static boolean isNumeric(ColumnType type) {
        return type == ColumnType.MONEY || type == ColumnType.RATE || type == ColumnType.INTEGER;
    }

    private static float weight(ColumnType type) {
        return switch (type) {
            case TEXT -> 2.1f;
            case MONEY -> 1.45f;
            case RATE -> 0.8f;
            case INTEGER -> 0.75f;
            case DATE -> 1.05f;
            case DATETIME -> 1.5f;
        };
    }

    private static String fileName(String reportType, String extension) {
        String base = reportType == null ? "report" : reportType.toLowerCase().replaceAll("[^a-z0-9]+", "-");
        return base + "-" + FILE_STAMP.format(LocalDateTime.now(ZoneOffset.UTC)) + "." + extension;
    }

    public static String csvValue(Object value, ColumnType type) {
        if (value == null) {
            return "";
        }
        return switch (type) {
            case MONEY -> value instanceof BigDecimal bd ? bd.setScale(2, RoundingMode.HALF_UP).toPlainString() : value.toString();
            case RATE -> value instanceof BigDecimal bd ? formatRateValue(bd) : value.toString();
            case DATE -> value instanceof LocalDate d ? d.toString() : value.toString();
            case DATETIME -> value instanceof LocalDateTime dt ? dt.format(DATE_TIME) : value.toString();
            default -> value.toString();
        };
    }

    private static String formatRateValue(BigDecimal value) {
        if (value.signum() == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    public static String pdfValue(Object value, ColumnType type) {
        if (value == null) {
            return "";
        }
        return switch (type) {
            case MONEY -> value instanceof BigDecimal bd ? ReportDtos.formatMoney(null, bd) : value.toString();
            case RATE -> value instanceof BigDecimal bd ? (bd.signum() == 0 ? "0%" : bd.stripTrailingZeros().toPlainString() + "%") : value.toString();
            case DATE -> value instanceof LocalDate d ? d.toString() : value.toString();
            case DATETIME -> value instanceof LocalDateTime dt ? dt.format(DATE_TIME) : value.toString();
            case INTEGER -> value instanceof BigDecimal bd ? bd.toPlainString() : value.toString();
            default -> value.toString();
        };
    }

    /** RFC 4180 quoting plus spreadsheet formula-injection protection for non-numeric text. */
    public static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        String safe = value;
        if (!safe.isEmpty() && !PLAIN_NUMBER.matcher(safe).matches()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        boolean needsQuotes = safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r");
        String escaped = safe.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
    }

    /** Keeps text encodable with the built-in WinAnsi PDF fonts and normalises the currency symbol. */
    public static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else if (c == '\u20B9') {
                sb.append("Rs.");
            } else if (c >= 0x20 && c <= 0xFF) {
                sb.append(c);
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private static final class FooterEvent extends PdfPageEventHelper {
        private final String organization;
        private final String title;

        private FooterEvent(String organization, String title) {
            this.organization = organization;
            this.title = title;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            try {
                Font font = FontFactory.getFont(FontFactory.HELVETICA, 7.2f, MUTED);
                float y = document.bottom() - 16f;
                com.lowagie.text.pdf.PdfContentByte cb = writer.getDirectContent();
                Phrase left = new Phrase(sanitize(organization + "  |  " + title), font);
                com.lowagie.text.pdf.ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, left,
                        document.left(), y, 0);
                Phrase right = new Phrase("Page " + writer.getPageNumber(), font);
                com.lowagie.text.pdf.ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, right,
                        document.right(), y, 0);
                cb.setColorStroke(BORDER);
                cb.setLineWidth(0.5f);
                cb.moveTo(document.left(), y + 11f);
                cb.lineTo(document.right(), y + 11f);
                cb.stroke();
            } catch (Exception ignored) {
                // Footer decoration must never break report generation.
            }
        }
    }
}
