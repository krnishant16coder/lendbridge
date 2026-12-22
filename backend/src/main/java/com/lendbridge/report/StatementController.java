package com.lendbridge.report;

import com.lendbridge.exception.ApiException;
import com.lendbridge.report.StatementDtos.StatementResponse;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@Tag(name = "Statements", description = "Own account statement for the authenticated Funds Provider or Funds Recipient (JSON, CSV, PDF)")
public class StatementController {

    private final StatementService statementService;

    public StatementController(StatementService statementService) {
        this.statementService = statementService;
    }

    @GetMapping("/api/v1/provider/statements")
    @Operation(summary = "Provider account statement for a period (defaults: current month up to today)")
    public ResponseEntity<?> providerStatement(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "json") String format) {
        return respond(true, from, to, format);
    }

    @GetMapping("/api/v1/recipient/statements")
    @Operation(summary = "Recipient account statement for a period (defaults: current month up to today)")
    public ResponseEntity<?> recipientStatement(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "json") String format) {
        return respond(false, from, to, format);
    }

    private ResponseEntity<?> respond(boolean provider, LocalDate from, LocalDate to, String formatValue) {
        ReportFormat format = ReportFormat.from(formatValue);
        if (format == ReportFormat.JSON) {
            StatementResponse statement = statementService.statement(SecurityUtils.currentUser(), provider, from, to);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(statement);
        }
        ReportDtos.ExportFile file = statementService.export(SecurityUtils.currentUser(), provider, from, to, formatValue);
        if (file == null) {
            throw ApiException.badRequest("UNSUPPORTED_FORMAT", "Unsupported export format.");
        }
        return fileResponse(file);
    }

    private static ResponseEntity<?> fileResponse(ReportDtos.ExportFile file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.fileName()).build());
        headers.setCacheControl(CacheControl.noStore());
        return ResponseEntity.ok().headers(headers).body(file.content());
    }
}
