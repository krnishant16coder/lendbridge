package com.lendbridge.dashboard;

import com.lendbridge.common.PageResponse;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.recipientpayment.RecipientPaymentDtos;
import com.lendbridge.recipientpayment.RecipientPaymentService;
import com.lendbridge.schedule.ScheduleDtos;
import com.lendbridge.schedule.ScheduleQueryRepository;
import com.lendbridge.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/recipient")
@Tag(name = "Recipient Portal", description = "Read-only portal for the authenticated Funds Recipient (own recipient-ledger data only)")
public class RecipientPortalController {

    private static final Set<String> SCHEDULE_SORTABLE = Set.of("dueDate", "scheduledAmount", "remainingAmount", "paidAmount", "installmentNumber");
    private static final Set<String> PAYMENT_SORTABLE = Set.of("paymentDate", "createdAt", "amount", "status");

    private final DashboardService dashboardService;
    private final ScheduleQueryRepository scheduleQueryRepository;
    private final RecipientPaymentService recipientPaymentService;

    public RecipientPortalController(DashboardService dashboardService, ScheduleQueryRepository scheduleQueryRepository,
                                     RecipientPaymentService recipientPaymentService) {
        this.dashboardService = dashboardService;
        this.scheduleQueryRepository = scheduleQueryRepository;
        this.recipientPaymentService = recipientPaymentService;
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Recipient dashboard: funds disbursed totals, outstanding balance, overdue and due-soon amounts, next due date")
    public DashboardDtos.PortalDashboardResponse dashboard() {
        return dashboardService.portalDashboard(SecurityUtils.currentUser(), false);
    }

    @GetMapping("/account")
    @Operation(summary = "Recipient account profile and organisation display settings")
    public DashboardDtos.AccountResponse account() {
        return dashboardService.account(SecurityUtils.currentUser(), false);
    }

    @GetMapping("/disbursements")
    @Operation(summary = "List own posted funds disbursed records with per-record totals")
    public List<DashboardDtos.PortalRecord> disbursements(@RequestParam(required = false) String status) {
        return dashboardService.recipientRecords(SecurityUtils.currentUser(), status);
    }

    @GetMapping("/disbursements/{id}")
    @Operation(summary = "Get one of own funds disbursed records with its full due schedule")
    public com.lendbridge.fundsdisbursed.FundsDisbursedDtos.FundsDisbursedResponse disbursement(@PathVariable Long id) {
        return dashboardService.recipientRecordDetail(SecurityUtils.currentUser(), id);
    }

    @GetMapping("/schedule")
    @Operation(summary = "Own due schedule installments with optional status and due date filters")
    public PageResponse<ScheduleDtos.ScheduleItemResponse> schedule(
            @RequestParam(required = false) SchedulePaymentStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        Pageable pageable = ApiException.pageable(page, size, sort, SCHEDULE_SORTABLE, "dueDate,asc");
        Sort.Order order = pageable.getSort().iterator().next();
        var filter = new ScheduleQueryRepository.ScheduleFilter("RECIPIENT", SecurityUtils.currentUser().id(), null, status, from, to, null);
        return scheduleQueryRepository.search(filter, pageable.getPageNumber(), pageable.getPageSize(), order.getProperty(), order.isAscending())
                .map(ScheduleDtos.ScheduleItemResponse::from);
    }

    @GetMapping("/payments")
    @Operation(summary = "Payments recorded as received from the authenticated recipient")
    public PageResponse<RecipientPaymentDtos.RecipientPaymentResponse> payments(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) Long fundsDisbursedId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        Pageable pageable = ApiException.pageable(page, size, sort, PAYMENT_SORTABLE, "paymentDate,desc");
        return recipientPaymentService.list(status, SecurityUtils.currentUser().id(), fundsDisbursedId, from, to, pageable);
    }
}
