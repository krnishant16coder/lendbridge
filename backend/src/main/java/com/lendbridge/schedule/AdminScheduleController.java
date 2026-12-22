package com.lendbridge.schedule;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/schedules")
@Tag(name = "Admin - Due Schedules", description = "Cross-ledger listing of repayment schedule installments (ADMIN only)")
public class AdminScheduleController {

    static final Set<String> SORTABLE = Set.of("dueDate", "scheduledAmount", "remainingAmount", "paidAmount",
            "installmentNumber", "accountName", "ledger", "recordId");

    private final ScheduleQueryRepository repository;

    public AdminScheduleController(ScheduleQueryRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    @Operation(summary = "List schedule installments across both ledgers",
            description = "Filters: ledger (PROVIDER|RECIPIENT), status (derived payment status), due date range, text search. "
                    + "Sortable: dueDate, scheduledAmount, remainingAmount, paidAmount, installmentNumber, accountName, ledger, recordId.")
    public PageResponse<ScheduleDtos.ScheduleItemResponse> list(
            @RequestParam(required = false) String ledger,
            @RequestParam(required = false) SchedulePaymentStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        Pageable pageable = ApiException.pageable(page, size, sort, SORTABLE, "dueDate,asc");
        Sort.Order order = pageable.getSort().iterator().next();
        String ledgerValue = ledger == null || ledger.isBlank() ? null : ledger.trim().toUpperCase();
        if (ledgerValue != null && !ledgerValue.equals("PROVIDER") && !ledgerValue.equals("RECIPIENT")) {
            throw ApiException.field("ledger", "ledger must be PROVIDER or RECIPIENT");
        }
        var filter = new ScheduleQueryRepository.ScheduleFilter(ledgerValue, null, null, status, from, to, q);
        return repository.search(filter, pageable.getPageNumber(), pageable.getPageSize(), order.getProperty(), order.isAscending())
                .map(ScheduleDtos.ScheduleItemResponse::from);
    }
}
