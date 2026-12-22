package com.lendbridge.report;

import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.fundsdisbursed.FundsDisbursedStatus;
import com.lendbridge.fundsreceived.FundsReceivedStatus;
import com.lendbridge.kyc.KycStatus;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.role.RoleName;
import com.lendbridge.user.UserStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/admin/reports")
@Tag(name = "Admin - Reports", description = "Financial and administrative reports in JSON, CSV or PDF (ADMIN only)")
public class AdminReportController {

    private final ReportingService reportingService;
    private final ReportExporter exporter;

    public AdminReportController(ReportingService reportingService, ReportExporter exporter) {
        this.reportingService = reportingService;
        this.exporter = exporter;
    }

    @GetMapping("/overview")
    @Operation(summary = "Financial overview of both independent ledgers for a period")
    public ResponseEntity<?> overview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.overview(from, to), format);
    }

    @GetMapping("/collections")
    @Operation(summary = "Collections report: payments recorded in both ledgers during a period")
    public ResponseEntity<?> collections(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.collections(from, to, status), format);
    }

    @GetMapping("/outstanding")
    @Operation(summary = "Outstanding balances per posted record (current)")
    public ResponseEntity<?> outstanding(
            @RequestParam(required = false) String ledger,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.outstanding(ledger), format);
    }

    @GetMapping("/overdue")
    @Operation(summary = "Overdue installments (unpaid and past due date)")
    public ResponseEntity<?> overdue(
            @RequestParam(required = false) String ledger,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.overdue(ledger), format);
    }

    @GetMapping("/funds-received")
    @Operation(summary = "Funds received register for a period")
    public ResponseEntity<?> fundsReceived(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) FundsReceivedStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.fundsReceived(from, to, status), format);
    }

    @GetMapping("/funds-disbursed")
    @Operation(summary = "Funds disbursed register for a period")
    public ResponseEntity<?> fundsDisbursed(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) FundsDisbursedStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.fundsDisbursed(from, to, status), format);
    }

    @GetMapping("/provider-payments")
    @Operation(summary = "Payments returned to providers for a period")
    public ResponseEntity<?> providerPayments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.providerPayments(from, to, status), format);
    }

    @GetMapping("/recipient-payments")
    @Operation(summary = "Payments received from recipients for a period")
    public ResponseEntity<?> recipientPayments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.recipientPayments(from, to, status), format);
    }

    @GetMapping("/due-schedules")
    @Operation(summary = "Schedule installments with derived payment status")
    public ResponseEntity<?> dueSchedules(
            @RequestParam(required = false) String ledger,
            @RequestParam(required = false) SchedulePaymentStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.dueSchedules(ledger, status, from, to), format);
    }

    @GetMapping("/users")
    @Operation(summary = "Registered users with role, status and KYC state")
    public ResponseEntity<?> users(
            @RequestParam(required = false) RoleName role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.users(role, status), format);
    }

    @GetMapping("/kyc")
    @Operation(summary = "KYC submissions with masked identity numbers")
    public ResponseEntity<?> kyc(
            @RequestParam(required = false) KycStatus status,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.kyc(status), format);
    }

    @GetMapping("/audit")
    @Operation(summary = "Audit log extract (most recent 5,000 matching entries)")
    public ResponseEntity<?> audit(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String actor,
            @RequestParam(defaultValue = "json") String format) {
        return respond(reportingService.audit(from, to, action, entityType, actor), format);
    }

    private ResponseEntity<?> respond(ReportDtos.ReportResponse report, String formatValue) {
        ReportFormat format = ReportFormat.from(formatValue);
        if (format == ReportFormat.JSON) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(report);
        }
        ReportDtos.ExportFile file = format == ReportFormat.CSV ? exporter.csv(report) : exporter.pdf(report);
        return fileResponse(file);
    }

    static ResponseEntity<?> fileResponse(ReportDtos.ExportFile file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.fileName()).build());
        headers.setCacheControl(CacheControl.noStore());
        return ResponseEntity.ok().headers(headers).body(file.content());
    }
}
