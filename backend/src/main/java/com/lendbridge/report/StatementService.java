package com.lendbridge.report;

import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Money;
import com.lendbridge.common.References;
import com.lendbridge.common.Times;
import com.lendbridge.dashboard.DashboardDtos.PortalRecord;
import com.lendbridge.dashboard.LedgerQueryRepository;
import com.lendbridge.dashboard.LedgerQueryRepository.LedgerTotals;
import com.lendbridge.exception.ApiException;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.providerpayment.ProviderPayment;
import com.lendbridge.providerpayment.ProviderPaymentRepository;
import com.lendbridge.recipientpayment.RecipientPayment;
import com.lendbridge.recipientpayment.RecipientPaymentRepository;
import com.lendbridge.report.ReportDtos.ColumnType;
import com.lendbridge.report.ReportDtos.ExportFile;
import com.lendbridge.report.ReportDtos.ReportColumn;
import com.lendbridge.report.ReportDtos.ReportResponse;
import com.lendbridge.report.ReportDtos.SummaryItem;
import com.lendbridge.report.ReportExporter.PdfSection;
import com.lendbridge.report.StatementDtos.StatementAccount;
import com.lendbridge.report.StatementDtos.StatementInstallment;
import com.lendbridge.report.StatementDtos.StatementPayment;
import com.lendbridge.report.StatementDtos.StatementResponse;
import com.lendbridge.report.StatementDtos.StatementSummary;
import com.lendbridge.schedule.ScheduleQueryRepository;
import com.lendbridge.schedule.ScheduleQueryRepository.ScheduleFilter;
import com.lendbridge.settings.SettingsService;
import com.lendbridge.user.UserDtos.UserResponse;
import com.lendbridge.user.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Account statements for Funds Providers (provider ledger) and Funds Recipients (recipient ledger).
 * A statement only ever covers the authenticated account's own ledger; the two are never combined.
 */
@Service
public class StatementService {

    private final SettingsService settingsService;
    private final LedgerQueryRepository ledgerQuery;
    private final ScheduleQueryRepository scheduleQuery;
    private final ProviderPaymentRepository providerPaymentRepository;
    private final RecipientPaymentRepository recipientPaymentRepository;
    private final UserService userService;
    private final ReportExporter exporter;

    public StatementService(SettingsService settingsService, LedgerQueryRepository ledgerQuery,
                            ScheduleQueryRepository scheduleQuery, ProviderPaymentRepository providerPaymentRepository,
                            RecipientPaymentRepository recipientPaymentRepository, UserService userService,
                            ReportExporter exporter) {
        this.settingsService = settingsService;
        this.ledgerQuery = ledgerQuery;
        this.scheduleQuery = scheduleQuery;
        this.providerPaymentRepository = providerPaymentRepository;
        this.recipientPaymentRepository = recipientPaymentRepository;
        this.userService = userService;
        this.exporter = exporter;
    }

    @Transactional(readOnly = true)
    public StatementResponse statement(AuthUser actor, boolean provider, LocalDate fromInput, LocalDate toInput) {
        LocalDate today = Times.today();
        LocalDate to = toInput != null ? toInput : today;
        LocalDate from = fromInput != null ? fromInput : to.withDayOfMonth(1);
        if (from.isAfter(to)) {
            throw ApiException.field("from", "The start date must not be after the end date.");
        }
        String ledger = provider ? "PROVIDER" : "RECIPIENT";
        UserResponse profile = userService.getProfile(actor.id());
        int dueSoonDays = settingsService.dueSoonDays();

        List<LedgerQueryRepository.RecordSummaryRow> rows = provider
                ? ledgerQuery.providerRecords(actor.id(), null)
                : ledgerQuery.recipientRecords(actor.id(), null);
        List<PortalRecord> records = rows.stream().map(r -> PortalRecord.from(ledger, r)).toList();

        BigDecimal principalInception = BigDecimal.ZERO;
        BigDecimal principalInPeriod = BigDecimal.ZERO;
        BigDecimal openingScheduled = BigDecimal.ZERO;
        BigDecimal closingScheduled = BigDecimal.ZERO;
        long active = 0;
        long completed = 0;
        LocalDate openingCutoff = from.minusDays(1);
        for (PortalRecord r : records) {
            BigDecimal principal = Money.nz(r.principalAmount());
            BigDecimal scheduled = Money.nz(r.totalScheduledAmount());
            principalInception = principalInception.add(principal);
            if (!r.startDate().isBefore(from) && !r.startDate().isAfter(to)) {
                principalInPeriod = principalInPeriod.add(principal);
            }
            if (!r.startDate().isAfter(openingCutoff)) {
                openingScheduled = openingScheduled.add(scheduled);
            }
            if (!r.startDate().isAfter(to)) {
                closingScheduled = closingScheduled.add(scheduled);
            }
            if ("ACTIVE".equals(r.status())) {
                active++;
            } else if ("COMPLETED".equals(r.status())) {
                completed++;
            }
        }

        BigDecimal paidBefore = provider
                ? Money.nz(providerPaymentRepository.sumByStatusAndProviderUpTo(PaymentStatus.POSTED, actor.id(), openingCutoff))
                : Money.nz(recipientPaymentRepository.sumByStatusAndRecipientUpTo(PaymentStatus.POSTED, actor.id(), openingCutoff));
        BigDecimal paidUpToTo = provider
                ? Money.nz(providerPaymentRepository.sumByStatusAndProviderUpTo(PaymentStatus.POSTED, actor.id(), to))
                : Money.nz(recipientPaymentRepository.sumByStatusAndRecipientUpTo(PaymentStatus.POSTED, actor.id(), to));
        BigDecimal openingOutstanding = openingScheduled.subtract(paidBefore).max(BigDecimal.ZERO);
        BigDecimal closingOutstanding = closingScheduled.subtract(paidUpToTo).max(BigDecimal.ZERO);

        List<StatementPayment> payments = provider
                ? providerPayments(actor.id(), from, to)
                : recipientPayments(actor.id(), from, to);
        BigDecimal paymentsInPeriod = BigDecimal.ZERO;
        long paymentsCount = 0;
        for (StatementPayment p : payments) {
            if (p.status() == PaymentStatus.POSTED) {
                paymentsInPeriod = paymentsInPeriod.add(Money.nz(p.amount()));
                paymentsCount++;
            }
        }

        LedgerTotals totals = provider
                ? ledgerQuery.providerTotals(actor.id(), today, dueSoonDays)
                : ledgerQuery.recipientTotals(actor.id(), today, dueSoonDays);

        List<StatementInstallment> openInstallments = scheduleQuery
                .list(new ScheduleFilter(ledger, actor.id(), null, null, null, null, null), "dueDate", true)
                .stream().filter(r -> r.remainingAmount() != null && r.remainingAmount().signum() > 0)
                .map(StatementInstallment::from).toList();

        StatementAccount account = new StatementAccount(profile.id(), profile.fullName(), profile.email(), profile.phone(),
                profile.kycStatus(), profile.createdAt());
        StatementSummary summary = new StatementSummary(
                Money.nz(openingOutstanding), Money.nz(principalInception), Money.nz(principalInPeriod),
                Money.nz(paymentsInPeriod), paymentsCount, Money.nz(closingOutstanding),
                Money.nz(totals.overdueAmount()), totals.overdueCount(), Money.nz(totals.dueSoonAmount()), totals.dueSoonCount(),
                totals.nextDueDate(), Money.nz(totals.nextDueAmount()), active, completed, settingsService.statementFooter());
        String title = provider ? "Funds Provider Account Statement" : "Funds Recipient Account Statement";
        return new StatementResponse(ledger, title, settingsService.organizationName(), settingsService.currencyCode(),
                settingsService.currencySymbol(), Times.now(), from, to, account, summary, records, payments, openInstallments);
    }

    private List<StatementPayment> providerPayments(Long providerId, LocalDate from, LocalDate to) {
        List<StatementPayment> result = new ArrayList<>();
        for (ProviderPayment p : providerPaymentRepository.findByProviderAndPaymentDateBetween(providerId, from, to)) {
            result.add(new StatementPayment(p.getId(), References.providerPayment(p.getId()), p.getFundsReceivedId(),
                    References.fundsReceived(p.getFundsReceivedId()), p.getPaymentDate(), Money.nz(p.getAmount()), p.getMethod(),
                    p.getStatus(), p.getReference(), p.getRemarks(), p.getCreatedAt(), p.getReversedAt(), p.getReversalReason()));
        }
        return result;
    }

    private List<StatementPayment> recipientPayments(Long recipientId, LocalDate from, LocalDate to) {
        List<StatementPayment> result = new ArrayList<>();
        for (RecipientPayment p : recipientPaymentRepository.findByRecipientAndPaymentDateBetween(recipientId, from, to)) {
            result.add(new StatementPayment(p.getId(), References.recipientPayment(p.getId()), p.getFundsDisbursedId(),
                    References.fundsDisbursed(p.getFundsDisbursedId()), p.getPaymentDate(), Money.nz(p.getAmount()), p.getMethod(),
                    p.getStatus(), p.getReference(), p.getRemarks(), p.getCreatedAt(), p.getReversedAt(), p.getReversalReason()));
        }
        return result;
    }

    // ------------------------------------------------------------------ exports

    @Transactional(readOnly = true)
    public ExportFile export(AuthUser actor, boolean provider, LocalDate from, LocalDate to, String formatValue) {
        ReportFormat format = ReportFormat.from(formatValue);
        if (format == ReportFormat.JSON) {
            throw ApiException.badRequest("UNSUPPORTED_FORMAT", "Use the JSON representation for format=json.");
        }
        StatementResponse s = statement(actor, provider, from, to);
        ReportResponse report = toReport(s);
        List<ReportColumn> paymentColumns = paymentColumns();
        List<Map<String, Object>> paymentRows = paymentRows(s, paymentColumns);
        if (format == ReportFormat.CSV) {
            return exporter.csv("account-statement", report, paymentColumns, paymentRows, "csv");
        }
        List<Map<String, Object>> installmentRows = installmentRows(s);
        List<Map<String, Object>> recordRows = recordRows(s);
        return exporter.pdf(report, List.of(
                new PdfSection("Open installments (remaining unpaid as of statement generation)", installmentColumns(), installmentRows),
                new PdfSection("Posted records and balances", recordColumns(), recordRows)));
    }

    private ReportResponse toReport(StatementResponse s) {
        String currency = settingsService.currencySymbol();
        StatementSummary sum = s.summary();
        List<SummaryItem> items = new ArrayList<>();
        items.add(new SummaryItem("Opening outstanding (as of " + s.from().minusDays(1) + ")", formatMoney(currency, sum.openingOutstanding())));
        items.add(new SummaryItem("Principal posted in period", formatMoney(currency, sum.principalPostedInPeriod())));
        items.add(new SummaryItem("Payments in period (" + sum.paymentsInPeriodCount() + ")", formatMoney(currency, sum.paymentsInPeriod())));
        items.add(new SummaryItem("Closing outstanding (as of " + s.to() + ")", formatMoney(currency, sum.closingOutstanding())));
        items.add(new SummaryItem("Principal posted (inception)", formatMoney(currency, sum.principalPostedInception())));
        items.add(new SummaryItem("Overdue (current)", formatMoney(currency, sum.overdueAmount()) + " (" + sum.overdueCount() + " installments)"));
        items.add(new SummaryItem("Due soon (current)", formatMoney(currency, sum.dueSoonAmount()) + " (" + sum.dueSoonCount() + " installments)"));
        items.add(new SummaryItem("Next due", sum.nextDueDate() == null ? "None"
                : sum.nextDueDate() + " - " + formatMoney(currency, sum.nextDueAmount())));
        items.add(new SummaryItem("Active / completed records", sum.activeRecords() + " / " + sum.completedRecords()));
        if (sum.statementFooter() != null && !sum.statementFooter().isBlank()) {
            items.add(new SummaryItem("Note", sum.statementFooter()));
        }

        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("account", s.account().email());
        filters.put("ledger", s.ledger());
        filters.put("from", s.from().toString());
        filters.put("to", s.to().toString());
        String subtitle = "Account: " + s.account().fullName() + " <" + s.account().email() + ">   |   Statement period "
                + s.from() + " to " + s.to() + "   |   The " + ("PROVIDER".equals(s.ledger()) ? "provider" : "recipient")
                + " ledger is reported independently and is never combined with the other ledger.";
        return new ReportResponse("account-statement", s.title(), subtitle, s.organizationName(), s.currencyCode(),
                s.currencySymbol(), s.generatedAt(), s.from(), s.to(), filters, items, paymentColumns(),
                paymentRows(s, paymentColumns()));
    }

    private List<ReportColumn> paymentColumns() {
        return List.of(
                ReportColumn.date("paymentDate", "Date"),
                ReportColumn.text("systemReference", "Payment Ref"),
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.text("method", "Method"),
                ReportColumn.text("reference", "External Ref"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("reversalReason", "Reversal Reason"),
                ReportColumn.text("remarks", "Remarks"));
    }

    private List<Map<String, Object>> paymentRows(StatementResponse s, List<ReportColumn> columns) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StatementPayment p : s.payments()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("paymentDate", p.paymentDate());
            row.put("systemReference", p.systemReference());
            row.put("recordReference", p.recordReference());
            row.put("method", p.method().name());
            row.put("reference", p.reference());
            row.put("amount", p.status() == PaymentStatus.POSTED ? p.amount() : p.amount());
            row.put("status", p.status().name());
            row.put("reversalReason", p.reversalReason());
            row.put("remarks", p.remarks());
            rows.add(row);
        }
        return rows;
    }

    private List<ReportColumn> installmentColumns() {
        return List.of(
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.integer("installmentNumber", "Installment"),
                ReportColumn.date("dueDate", "Due Date"),
                ReportColumn.money("scheduledAmount", "Scheduled"),
                ReportColumn.money("paidAmount", "Paid"),
                ReportColumn.money("remainingAmount", "Remaining"),
                ReportColumn.text("paymentStatus", "Status"),
                ReportColumn.integer("daysOverdue", "Days Overdue"));
    }

    private List<Map<String, Object>> installmentRows(StatementResponse s) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StatementInstallment i : s.openInstallments()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("recordReference", i.recordReference());
            row.put("installmentNumber", i.installmentNumber());
            row.put("dueDate", i.dueDate());
            row.put("scheduledAmount", i.scheduledAmount());
            row.put("paidAmount", i.paidAmount());
            row.put("remainingAmount", i.remainingAmount());
            row.put("paymentStatus", i.paymentStatus().name());
            row.put("daysOverdue", i.daysOverdue());
            rows.add(row);
        }
        return rows;
    }

    private List<ReportColumn> recordColumns() {
        return List.of(
                ReportColumn.text("reference", "Record Ref"),
                ReportColumn.date("startDate", "Start Date"),
                ReportColumn.money("principalAmount", "Principal"),
                ReportColumn.rate("annualRate", "Annual Rate"),
                ReportColumn.integer("tenureMonths", "Tenure (Months)"),
                ReportColumn.money("totalScheduledAmount", "Total Scheduled"),
                ReportColumn.money("totalPaidAmount", "Total Paid"),
                ReportColumn.money("outstandingAmount", "Outstanding"),
                ReportColumn.money("overdueAmount", "Overdue"),
                ReportColumn.date("nextDueDate", "Next Due"),
                ReportColumn.text("status", "Status"));
    }

    private List<Map<String, Object>> recordRows(StatementResponse s) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PortalRecord r : s.records()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reference", r.reference());
            row.put("startDate", r.startDate());
            row.put("principalAmount", r.principalAmount());
            row.put("annualRate", r.annualRate());
            row.put("tenureMonths", r.tenureMonths());
            row.put("totalScheduledAmount", r.totalScheduledAmount());
            row.put("totalPaidAmount", r.totalPaidAmount());
            row.put("outstandingAmount", r.outstandingAmount());
            row.put("overdueAmount", r.overdueAmount());
            row.put("nextDueDate", r.nextDueDate());
            row.put("status", r.status());
            rows.add(row);
        }
        return rows;
    }

    private static String formatMoney(String currencySymbol, BigDecimal value) {
        return ReportDtos.formatMoney(currencySymbol == null ? null : currencySymbol.replace("\u20B9", "Rs."), Money.nz(value));
    }
}
