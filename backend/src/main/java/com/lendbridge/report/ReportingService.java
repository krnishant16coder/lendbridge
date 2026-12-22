package com.lendbridge.report;

import com.lendbridge.audit.AuditLog;
import com.lendbridge.audit.AuditLogRepository;
import com.lendbridge.common.Money;
import com.lendbridge.common.References;
import com.lendbridge.common.Times;
import com.lendbridge.dashboard.LedgerQueryRepository;
import com.lendbridge.dashboard.LedgerQueryRepository.LedgerTotals;
import com.lendbridge.dashboard.LedgerQueryRepository.RecordSummaryRow;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.fundsdisbursed.FundsDisbursed;
import com.lendbridge.fundsdisbursed.FundsDisbursedRepository;
import com.lendbridge.fundsdisbursed.FundsDisbursedStatus;
import com.lendbridge.fundsreceived.FundsReceived;
import com.lendbridge.fundsreceived.FundsReceivedRepository;
import com.lendbridge.fundsreceived.FundsReceivedStatus;
import com.lendbridge.kyc.KycStatus;
import com.lendbridge.kyc.UserKyc;
import com.lendbridge.kyc.UserKycRepository;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.providerpayment.ProviderPayment;
import com.lendbridge.providerpayment.ProviderPaymentRepository;
import com.lendbridge.recipientpayment.RecipientPayment;
import com.lendbridge.recipientpayment.RecipientPaymentRepository;
import com.lendbridge.report.ReportDtos.ReportColumn;
import com.lendbridge.report.ReportDtos.ReportResponse;
import com.lendbridge.report.ReportDtos.SummaryItem;
import com.lendbridge.role.RoleName;
import com.lendbridge.schedule.ScheduleQueryRepository;
import com.lendbridge.schedule.ScheduleQueryRepository.ScheduleFilter;
import com.lendbridge.schedule.ScheduleQueryRepository.ScheduleRow;
import com.lendbridge.settings.SettingsService;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class ReportingService {

    private static final int AUDIT_ROW_LIMIT = 5000;

    private final SettingsService settingsService;
    private final LedgerQueryRepository ledgerQuery;
    private final ScheduleQueryRepository scheduleQuery;
    private final FundsReceivedRepository fundsReceivedRepository;
    private final FundsDisbursedRepository fundsDisbursedRepository;
    private final ProviderPaymentRepository providerPaymentRepository;
    private final RecipientPaymentRepository recipientPaymentRepository;
    private final UserRepository userRepository;
    private final UserKycRepository kycRepository;
    private final AuditLogRepository auditLogRepository;

    public ReportingService(SettingsService settingsService, LedgerQueryRepository ledgerQuery,
                            ScheduleQueryRepository scheduleQuery, FundsReceivedRepository fundsReceivedRepository,
                            FundsDisbursedRepository fundsDisbursedRepository, ProviderPaymentRepository providerPaymentRepository,
                            RecipientPaymentRepository recipientPaymentRepository, UserRepository userRepository,
                            UserKycRepository kycRepository, AuditLogRepository auditLogRepository) {
        this.settingsService = settingsService;
        this.ledgerQuery = ledgerQuery;
        this.scheduleQuery = scheduleQuery;
        this.fundsReceivedRepository = fundsReceivedRepository;
        this.fundsDisbursedRepository = fundsDisbursedRepository;
        this.providerPaymentRepository = providerPaymentRepository;
        this.recipientPaymentRepository = recipientPaymentRepository;
        this.userRepository = userRepository;
        this.kycRepository = kycRepository;
        this.auditLogRepository = auditLogRepository;
    }

    // ------------------------------------------------------------------ period helpers

    /** Period defaulting to the current calendar month (UTC). */
    public LocalDate[] monthPeriod(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : Times.today();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        validateRange(start, end);
        return new LocalDate[]{start, end};
    }

    public void validateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.field("from", "The start date must not be after the end date.");
        }
    }

    // ------------------------------------------------------------------ overview

    @Transactional(readOnly = true)
    public ReportResponse overview(LocalDate fromInput, LocalDate toInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0];
        LocalDate to = period[1];
        LocalDate today = Times.today();
        int dueSoonDays = settingsService.dueSoonDays();

        BigDecimal fundsReceived = Money.nz(ledgerQuery.sumFundsReceived(null, from, to));
        BigDecimal fundsDisbursed = Money.nz(ledgerQuery.sumFundsDisbursed(null, from, to));
        BigDecimal paidProviders = Money.nz(ledgerQuery.sumPostedPayments(true, null, from, to));
        BigDecimal collectedRecipients = Money.nz(ledgerQuery.sumPostedPayments(false, null, from, to));
        LedgerTotals providerTotals = ledgerQuery.providerTotals(null, today, dueSoonDays);
        LedgerTotals recipientTotals = ledgerQuery.recipientTotals(null, today, dueSoonDays);

        long activeProviderRecords = ledgerQuery.countRecords(true, "ACTIVE");
        long completedProviderRecords = ledgerQuery.countRecords(true, "COMPLETED");
        long activeRecipientRecords = ledgerQuery.countRecords(false, "ACTIVE");
        long completedRecipientRecords = ledgerQuery.countRecords(false, "COMPLETED");

        List<SummaryItem> summary = List.of(
                new SummaryItem("Funds received (principal) in period", money(fundsReceived)),
                new SummaryItem("Funds disbursed (principal) in period", money(fundsDisbursed)),
                new SummaryItem("Returned to providers in period", money(paidProviders)),
                new SummaryItem("Collected from recipients in period", money(collectedRecipients)),
                new SummaryItem("Outstanding to providers (current)", money(providerTotals.totalOutstanding())),
                new SummaryItem("Outstanding from recipients (current)", money(recipientTotals.totalOutstanding())),
                new SummaryItem("Overdue to providers (current)", money(providerTotals.overdueAmount())),
                new SummaryItem("Overdue from recipients (current)", money(recipientTotals.overdueAmount())),
                new SummaryItem("Pending KYC reviews", String.valueOf(kycRepository.countByStatus(KycStatus.PENDING)))
        );

        List<ReportColumn> columns = List.of(
                ReportColumn.text("section", "Section"),
                ReportColumn.text("metric", "Metric"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.integer("count", "Count"));
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("section", "Funds Providers", "metric", "Funds received (principal) in period", "amount", fundsReceived));
        rows.add(row("section", "Funds Providers", "metric", "Amounts returned to providers in period", "amount", paidProviders));
        rows.add(row("section", "Funds Providers", "metric", "Total outstanding to providers (current)", "amount", providerTotals.totalOutstanding()));
        rows.add(row("section", "Funds Providers", "metric", "Overdue to providers (current)", "amount", providerTotals.overdueAmount(), "count", providerTotals.overdueCount()));
        rows.add(row("section", "Funds Providers", "metric", "Active funds received records", "count", activeProviderRecords));
        rows.add(row("section", "Funds Providers", "metric", "Completed funds received records", "count", completedProviderRecords));
        rows.add(row("section", "Funds Recipients", "metric", "Funds disbursed (principal) in period", "amount", fundsDisbursed));
        rows.add(row("section", "Funds Recipients", "metric", "Amounts collected from recipients in period", "amount", collectedRecipients));
        rows.add(row("section", "Funds Recipients", "metric", "Total outstanding from recipients (current)", "amount", recipientTotals.totalOutstanding()));
        rows.add(row("section", "Funds Recipients", "metric", "Overdue from recipients (current)", "amount", recipientTotals.overdueAmount(), "count", recipientTotals.overdueCount()));
        rows.add(row("section", "Funds Recipients", "metric", "Active funds disbursed records", "count", activeRecipientRecords));
        rows.add(row("section", "Funds Recipients", "metric", "Completed funds disbursed records", "count", completedRecipientRecords));

        return new ReportResponse("overview", "Financial Overview", "Period " + from + " to " + to
                + ". The provider ledger and the recipient ledger are reported separately and never netted.",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters("from", from, "to", to), summary, columns, rows);
    }

    // ------------------------------------------------------------------ collections

    @Transactional(readOnly = true)
    public ReportResponse collections(LocalDate fromInput, LocalDate toInput, PaymentStatus statusInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0];
        LocalDate to = period[1];
        PaymentStatus status = statusInput == null ? PaymentStatus.POSTED : statusInput;
        Sort sort = Sort.by(Sort.Direction.ASC, "paymentDate", "id");
        List<ProviderPayment> providerPayments = status == null
                ? providerPaymentRepository.findByPaymentDateBetween(from, to, sort)
                : providerPaymentRepository.findByStatusAndPaymentDateBetween(status, from, to, sort);
        List<RecipientPayment> recipientPayments = status == null
                ? recipientPaymentRepository.findByPaymentDateBetween(from, to, sort)
                : recipientPaymentRepository.findByStatusAndPaymentDateBetween(status, from, to, sort);
        Map<Long, User> users = usersById(concatIds(
                providerPayments.stream().map(ProviderPayment::getProviderUserId).toList(),
                recipientPayments.stream().map(RecipientPayment::getRecipientUserId).toList()));

        List<ReportColumn> columns = List.of(
                ReportColumn.text("ledger", "Ledger"),
                ReportColumn.text("paymentReference", "Payment Ref"),
                ReportColumn.date("paymentDate", "Payment Date"),
                ReportColumn.text("accountName", "Account"),
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.text("method", "Method"),
                ReportColumn.text("externalReference", "External Ref"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.text("status", "Status"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal providerTotal = BigDecimal.ZERO;
        BigDecimal recipientTotal = BigDecimal.ZERO;
        for (ProviderPayment p : providerPayments) {
            User provider = users.get(p.getProviderUserId());
            if (p.getStatus() == PaymentStatus.POSTED) providerTotal = providerTotal.add(p.getAmount());
            rows.add(row("ledger", "PROVIDER", "paymentReference", References.providerPayment(p.getId()),
                    "paymentDate", p.getPaymentDate(), "accountName", provider == null ? null : provider.getFullName(),
                    "recordReference", References.fundsReceived(p.getFundsReceivedId()), "method", p.getMethod().name(),
                    "externalReference", p.getReference(), "amount", p.getAmount(), "status", p.getStatus().name()));
        }
        for (RecipientPayment p : recipientPayments) {
            User recipient = users.get(p.getRecipientUserId());
            if (p.getStatus() == PaymentStatus.POSTED) recipientTotal = recipientTotal.add(p.getAmount());
            rows.add(row("ledger", "RECIPIENT", "paymentReference", References.recipientPayment(p.getId()),
                    "paymentDate", p.getPaymentDate(), "accountName", recipient == null ? null : recipient.getFullName(),
                    "recordReference", References.fundsDisbursed(p.getFundsDisbursedId()), "method", p.getMethod().name(),
                    "externalReference", p.getReference(), "amount", p.getAmount(), "status", p.getStatus().name()));
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (LocalDate) r.get("paymentDate"))
                .thenComparing(r -> String.valueOf(r.get("ledger"))));
        long providerCount = providerPayments.stream().filter(p -> p.getStatus() == PaymentStatus.POSTED).count();
        long recipientCount = recipientPayments.stream().filter(p -> p.getStatus() == PaymentStatus.POSTED).count();
        List<SummaryItem> summary = List.of(
                new SummaryItem("Payments to providers - posted count", String.valueOf(providerCount)),
                new SummaryItem("Payments to providers - posted amount", money(providerTotal)),
                new SummaryItem("Payments from recipients - posted count", String.valueOf(recipientCount)),
                new SummaryItem("Payments from recipients - posted amount", money(recipientTotal)));
        Map<String, Object> filters = filters("from", from, "to", to, "status", status == null ? "ALL" : status.name());
        return new ReportResponse("collections", "Collections Report", "Payments recorded in the period, both ledgers listed separately",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    // ------------------------------------------------------------------ outstanding

    @Transactional(readOnly = true)
    public ReportResponse outstanding(String ledgerInput) {
        String ledger = normalizeLedger(ledgerInput);
        List<RecordSummaryRow> providerRows = "RECIPIENT".equals(ledger) ? List.of() : ledgerQuery.providerRecords(null, null);
        List<RecordSummaryRow> recipientRows = "PROVIDER".equals(ledger) ? List.of() : ledgerQuery.recipientRecords(null, null);
        Map<Long, Long> providerOwners = ledgerQuery.recordOwners(true);
        Map<Long, Long> recipientOwners = ledgerQuery.recordOwners(false);

        List<ReportColumn> columns = List.of(
                ReportColumn.text("ledger", "Ledger"),
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.text("accountName", "Account"),
                ReportColumn.text("accountEmail", "Email"),
                ReportColumn.date("startDate", "Start Date"),
                ReportColumn.money("principal", "Principal"),
                ReportColumn.rate("annualRate", "Rate"),
                ReportColumn.integer("tenureMonths", "Months"),
                ReportColumn.money("totalScheduled", "Total Scheduled"),
                ReportColumn.money("totalPaid", "Total Paid"),
                ReportColumn.money("outstanding", "Outstanding"),
                ReportColumn.money("overdue", "Overdue"),
                ReportColumn.date("nextDueDate", "Next Due"),
                ReportColumn.text("status", "Status"));

        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal providerOutstanding = BigDecimal.ZERO;
        BigDecimal providerOverdue = BigDecimal.ZERO;
        BigDecimal recipientOutstanding = BigDecimal.ZERO;
        BigDecimal recipientOverdue = BigDecimal.ZERO;
        long providerOpen = 0;
        long recipientOpen = 0;

        List<RecordSummaryRow> openProvider = providerRows.stream()
                .filter(r -> r.outstandingAmount().signum() > 0)
                .sorted(Comparator.comparing(RecordSummaryRow::outstandingAmount).reversed())
                .toList();
        List<RecordSummaryRow> openRecipient = recipientRows.stream()
                .filter(r -> r.outstandingAmount().signum() > 0)
                .sorted(Comparator.comparing(RecordSummaryRow::outstandingAmount).reversed())
                .toList();
        Map<Long, User> users = usersById(concatIds(
                openProvider.stream().map(r -> providerOwners.get(r.id())).toList(),
                openRecipient.stream().map(r -> recipientOwners.get(r.id())).toList()));

        for (RecordSummaryRow r : openProvider) {
            User user = users.get(providerOwners.get(r.id()));
            providerOutstanding = providerOutstanding.add(r.outstandingAmount());
            providerOverdue = providerOverdue.add(r.overdueAmount());
            providerOpen++;
            rows.add(outstandingRow("PROVIDER", References.fundsReceived(r.id()), user, r));
        }
        for (RecordSummaryRow r : openRecipient) {
            User user = users.get(recipientOwners.get(r.id()));
            recipientOutstanding = recipientOutstanding.add(r.outstandingAmount());
            recipientOverdue = recipientOverdue.add(r.overdueAmount());
            recipientOpen++;
            rows.add(outstandingRow("RECIPIENT", References.fundsDisbursed(r.id()), user, r));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Open records - funds received", String.valueOf(providerOpen)),
                new SummaryItem("Outstanding to providers", money(providerOutstanding)),
                new SummaryItem("Overdue to providers", money(providerOverdue)),
                new SummaryItem("Open records - funds disbursed", String.valueOf(recipientOpen)),
                new SummaryItem("Outstanding from recipients", money(recipientOutstanding)),
                new SummaryItem("Overdue from recipients", money(recipientOverdue)));
        Map<String, Object> filters = filters("ledger", ledger == null ? "ALL" : ledger);
        return new ReportResponse("outstanding", "Outstanding Balances Report",
                "Per-record outstanding amounts as of " + Times.today() + ", both ledgers listed separately",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), null, Times.today(), filters, summary, columns, rows);
    }

    private Map<String, Object> outstandingRow(String ledger, String reference, User user, RecordSummaryRow r) {
        return row("ledger", ledger, "recordReference", reference,
                "accountName", user == null ? null : user.getFullName(), "accountEmail", user == null ? null : user.getEmail(),
                "startDate", r.startDate(), "principal", r.principalAmount(), "annualRate", r.annualRate(),
                "tenureMonths", r.tenureMonths(), "totalScheduled", r.totalScheduledAmount(), "totalPaid", r.totalPaidAmount(),
                "outstanding", r.outstandingAmount(), "overdue", r.overdueAmount(), "nextDueDate", r.nextDueDate(), "status", r.status());
    }

    // ------------------------------------------------------------------ overdue

    @Transactional(readOnly = true)
    public ReportResponse overdue(String ledgerInput) {
        String ledger = normalizeLedger(ledgerInput);
        LocalDate today = Times.today();
        List<ScheduleRow> rowsData = scheduleQuery.list(new ScheduleFilter(ledger, null, null, null, null, null, null), "dueDate", true)
                .stream().filter(r -> r.remainingAmount().signum() > 0 && r.dueDate().isBefore(today)).toList();
        List<ReportColumn> columns = List.of(
                ReportColumn.text("ledger", "Ledger"),
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.text("accountName", "Account"),
                ReportColumn.text("accountEmail", "Email"),
                ReportColumn.integer("installmentNumber", "Installment"),
                ReportColumn.date("dueDate", "Due Date"),
                ReportColumn.money("scheduledAmount", "Scheduled"),
                ReportColumn.money("paidAmount", "Paid"),
                ReportColumn.money("remainingAmount", "Remaining"),
                ReportColumn.integer("daysOverdue", "Days Overdue"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal providerRemaining = BigDecimal.ZERO, recipientRemaining = BigDecimal.ZERO;
        long providerCount = 0, recipientCount = 0;
        for (ScheduleRow r : rowsData) {
            boolean provider = "PROVIDER".equals(r.ledger());
            if (provider) { providerRemaining = providerRemaining.add(r.remainingAmount()); providerCount++; }
            else { recipientRemaining = recipientRemaining.add(r.remainingAmount()); recipientCount++; }
            rows.add(row("ledger", r.ledger(), "recordReference", r.recordReference(), "accountName", r.accountName(),
                    "accountEmail", r.accountEmail(), "installmentNumber", r.installmentNumber(), "dueDate", r.dueDate(),
                    "scheduledAmount", r.scheduledAmount(), "paidAmount", r.paidAmount(), "remainingAmount", r.remainingAmount(),
                    "daysOverdue", r.daysOverdue()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Overdue installments - funds received", String.valueOf(providerCount)),
                new SummaryItem("Overdue to providers", money(providerRemaining)),
                new SummaryItem("Overdue installments - funds disbursed", String.valueOf(recipientCount)),
                new SummaryItem("Overdue from recipients", money(recipientRemaining)));
        return new ReportResponse("overdue", "Overdue Installments Report",
                "Unpaid installments past their due date as of " + today + ", both ledgers listed separately",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), null, today, filters("ledger", ledger == null ? "ALL" : ledger), summary, columns, rows);
    }

    // ------------------------------------------------------------------ funds received / disbursed registers

    @Transactional(readOnly = true)
    public ReportResponse fundsReceived(LocalDate fromInput, LocalDate toInput, FundsReceivedStatus statusInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0], to = period[1];
        Specification<FundsReceived> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.between(root.get("dateReceived"), from, to));
            if (statusInput != null) predicates.add(cb.equal(root.get("status"), statusInput));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        List<FundsReceived> records = fundsReceivedRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "dateReceived", "id"));
        Map<Long, User> users = usersById(concatIds(
                records.stream().map(FundsReceived::getProviderUserId).toList(),
                records.stream().map(FundsReceived::getCreatedBy).toList()));
        List<ReportColumn> columns = List.of(
                ReportColumn.text("reference", "Record Ref"),
                ReportColumn.text("providerName", "Provider"),
                ReportColumn.text("providerEmail", "Provider Email"),
                ReportColumn.money("amountProvided", "Amount Provided"),
                ReportColumn.date("dateReceived", "Date Received"),
                ReportColumn.rate("annualRate", "Annual Rate"),
                ReportColumn.integer("tenureMonths", "Tenure (Months)"),
                ReportColumn.date("firstDueDate", "First Due Date"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("remarks", "Remarks"),
                ReportColumn.dateTime("createdAt", "Created At"),
                ReportColumn.dateTime("postedAt", "Posted At"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal postedPrincipal = BigDecimal.ZERO, draftPrincipal = BigDecimal.ZERO, cancelledPrincipal = BigDecimal.ZERO;
        for (FundsReceived r : records) {
            User provider = users.get(r.getProviderUserId());
            if (r.getStatus() == FundsReceivedStatus.ACTIVE || r.getStatus() == FundsReceivedStatus.COMPLETED) {
                postedPrincipal = postedPrincipal.add(r.getAmountProvided());
            } else if (r.getStatus() == FundsReceivedStatus.DRAFT) {
                draftPrincipal = draftPrincipal.add(r.getAmountProvided());
            } else {
                cancelledPrincipal = cancelledPrincipal.add(r.getAmountProvided());
            }
            rows.add(row("reference", References.fundsReceived(r.getId()),
                    "providerName", provider == null ? null : provider.getFullName(),
                    "providerEmail", provider == null ? null : provider.getEmail(),
                    "amountProvided", r.getAmountProvided(), "dateReceived", r.getDateReceived(), "annualRate", r.getAnnualRate(),
                    "tenureMonths", r.getTenureMonths(), "firstDueDate", r.getFirstDueDate(), "status", r.getStatus().name(),
                    "remarks", r.getRemarks(), "createdAt", r.getCreatedAt(), "postedAt", r.getPostedAt()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Records listed", String.valueOf(records.size())),
                new SummaryItem("Posted principal (ACTIVE / COMPLETED)", money(postedPrincipal)),
                new SummaryItem("Draft principal (not yet posted)", money(draftPrincipal)),
                new SummaryItem("Cancelled principal", money(cancelledPrincipal)));
        Map<String, Object> filters = filters("from", from, "to", to, "status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("funds-received", "Funds Received Register",
                "Funds received from Funds Providers with date received in the period",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    @Transactional(readOnly = true)
    public ReportResponse fundsDisbursed(LocalDate fromInput, LocalDate toInput, FundsDisbursedStatus statusInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0], to = period[1];
        Specification<FundsDisbursed> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.between(root.get("disbursementDate"), from, to));
            if (statusInput != null) predicates.add(cb.equal(root.get("status"), statusInput));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        List<FundsDisbursed> records = fundsDisbursedRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "disbursementDate", "id"));
        Map<Long, User> users = usersById(concatIds(
                records.stream().map(FundsDisbursed::getRecipientUserId).toList(),
                records.stream().map(FundsDisbursed::getCreatedBy).toList()));
        List<ReportColumn> columns = List.of(
                ReportColumn.text("reference", "Record Ref"),
                ReportColumn.text("recipientName", "Recipient"),
                ReportColumn.text("recipientEmail", "Recipient Email"),
                ReportColumn.money("amountDisbursed", "Amount Disbursed"),
                ReportColumn.date("disbursementDate", "Disbursement Date"),
                ReportColumn.rate("annualRate", "Annual Rate"),
                ReportColumn.integer("tenureMonths", "Tenure (Months)"),
                ReportColumn.date("firstDueDate", "First Due Date"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("remarks", "Remarks"),
                ReportColumn.dateTime("createdAt", "Created At"),
                ReportColumn.dateTime("postedAt", "Posted At"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal postedPrincipal = BigDecimal.ZERO, draftPrincipal = BigDecimal.ZERO, cancelledPrincipal = BigDecimal.ZERO;
        for (FundsDisbursed r : records) {
            User recipient = users.get(r.getRecipientUserId());
            if (r.getStatus() == FundsDisbursedStatus.ACTIVE || r.getStatus() == FundsDisbursedStatus.COMPLETED) {
                postedPrincipal = postedPrincipal.add(r.getAmountDisbursed());
            } else if (r.getStatus() == FundsDisbursedStatus.DRAFT) {
                draftPrincipal = draftPrincipal.add(r.getAmountDisbursed());
            } else {
                cancelledPrincipal = cancelledPrincipal.add(r.getAmountDisbursed());
            }
            rows.add(row("reference", References.fundsDisbursed(r.getId()),
                    "recipientName", recipient == null ? null : recipient.getFullName(),
                    "recipientEmail", recipient == null ? null : recipient.getEmail(),
                    "amountDisbursed", r.getAmountDisbursed(), "disbursementDate", r.getDisbursementDate(), "annualRate", r.getAnnualRate(),
                    "tenureMonths", r.getTenureMonths(), "firstDueDate", r.getFirstDueDate(), "status", r.getStatus().name(),
                    "remarks", r.getRemarks(), "createdAt", r.getCreatedAt(), "postedAt", r.getPostedAt()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Records listed", String.valueOf(records.size())),
                new SummaryItem("Posted principal (ACTIVE / COMPLETED)", money(postedPrincipal)),
                new SummaryItem("Draft principal (not yet posted)", money(draftPrincipal)),
                new SummaryItem("Cancelled principal", money(cancelledPrincipal)));
        Map<String, Object> filters = filters("from", from, "to", to, "status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("funds-disbursed", "Funds Disbursed Register",
                "Funds disbursed to Funds Recipients with disbursement date in the period",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    // ------------------------------------------------------------------ payment registers

    @Transactional(readOnly = true)
    public ReportResponse providerPayments(LocalDate fromInput, LocalDate toInput, PaymentStatus statusInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0], to = period[1];
        Sort sort = Sort.by(Sort.Direction.ASC, "paymentDate", "id");
        List<ProviderPayment> payments = statusInput == null
                ? providerPaymentRepository.findByPaymentDateBetween(from, to, sort)
                : providerPaymentRepository.findByStatusAndPaymentDateBetween(statusInput, from, to, sort);
        Map<Long, User> users = usersById(concatIds(
                payments.stream().map(ProviderPayment::getProviderUserId).toList(),
                payments.stream().map(ProviderPayment::getCreatedBy).toList(),
                payments.stream().map(ProviderPayment::getReversedBy).toList()));
        List<ReportColumn> columns = List.of(
                ReportColumn.text("reference", "Payment Ref"),
                ReportColumn.date("paymentDate", "Payment Date"),
                ReportColumn.text("providerName", "Provider"),
                ReportColumn.text("recordReference", "Funds Received Ref"),
                ReportColumn.text("method", "Method"),
                ReportColumn.text("externalReference", "External Ref"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("reversedBy", "Reversed By"),
                ReportColumn.dateTime("reversedAt", "Reversed At"),
                ReportColumn.text("reversalReason", "Reversal Reason"),
                ReportColumn.text("remarks", "Remarks"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal posted = BigDecimal.ZERO, reversed = BigDecimal.ZERO;
        for (ProviderPayment p : payments) {
            if (p.getStatus() == PaymentStatus.POSTED) posted = posted.add(p.getAmount()); else reversed = reversed.add(p.getAmount());
            rows.add(row("reference", References.providerPayment(p.getId()), "paymentDate", p.getPaymentDate(),
                    "providerName", name(users, p.getProviderUserId()), "recordReference", References.fundsReceived(p.getFundsReceivedId()),
                    "method", p.getMethod().name(), "externalReference", p.getReference(), "amount", p.getAmount(),
                    "status", p.getStatus().name(), "reversedBy", name(users, p.getReversedBy()), "reversedAt", p.getReversedAt(),
                    "reversalReason", p.getReversalReason(), "remarks", p.getRemarks()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Payments listed", String.valueOf(payments.size())),
                new SummaryItem("Posted amount", money(posted)),
                new SummaryItem("Reversed amount", money(reversed)));
        Map<String, Object> filters = filters("from", from, "to", to, "status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("provider-payments", "Provider Payments Report",
                "Amounts returned to Funds Providers with payment date in the period",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    @Transactional(readOnly = true)
    public ReportResponse recipientPayments(LocalDate fromInput, LocalDate toInput, PaymentStatus statusInput) {
        LocalDate[] period = monthPeriod(fromInput, toInput);
        LocalDate from = period[0], to = period[1];
        Sort sort = Sort.by(Sort.Direction.ASC, "paymentDate", "id");
        List<RecipientPayment> payments = statusInput == null
                ? recipientPaymentRepository.findByPaymentDateBetween(from, to, sort)
                : recipientPaymentRepository.findByStatusAndPaymentDateBetween(statusInput, from, to, sort);
        Map<Long, User> users = usersById(concatIds(
                payments.stream().map(RecipientPayment::getRecipientUserId).toList(),
                payments.stream().map(RecipientPayment::getCreatedBy).toList(),
                payments.stream().map(RecipientPayment::getReversedBy).toList()));
        List<ReportColumn> columns = List.of(
                ReportColumn.text("reference", "Payment Ref"),
                ReportColumn.date("paymentDate", "Payment Date"),
                ReportColumn.text("recipientName", "Recipient"),
                ReportColumn.text("recordReference", "Funds Disbursed Ref"),
                ReportColumn.text("method", "Method"),
                ReportColumn.text("externalReference", "External Ref"),
                ReportColumn.money("amount", "Amount"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("reversedBy", "Reversed By"),
                ReportColumn.dateTime("reversedAt", "Reversed At"),
                ReportColumn.text("reversalReason", "Reversal Reason"),
                ReportColumn.text("remarks", "Remarks"));
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal posted = BigDecimal.ZERO, reversed = BigDecimal.ZERO;
        for (RecipientPayment p : payments) {
            if (p.getStatus() == PaymentStatus.POSTED) posted = posted.add(p.getAmount()); else reversed = reversed.add(p.getAmount());
            rows.add(row("reference", References.recipientPayment(p.getId()), "paymentDate", p.getPaymentDate(),
                    "recipientName", name(users, p.getRecipientUserId()), "recordReference", References.fundsDisbursed(p.getFundsDisbursedId()),
                    "method", p.getMethod().name(), "externalReference", p.getReference(), "amount", p.getAmount(),
                    "status", p.getStatus().name(), "reversedBy", name(users, p.getReversedBy()), "reversedAt", p.getReversedAt(),
                    "reversalReason", p.getReversalReason(), "remarks", p.getRemarks()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Payments listed", String.valueOf(payments.size())),
                new SummaryItem("Posted amount", money(posted)),
                new SummaryItem("Reversed amount", money(reversed)));
        Map<String, Object> filters = filters("from", from, "to", to, "status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("recipient-payments", "Recipient Payments Report",
                "Amounts received from Funds Recipients with payment date in the period",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    // ------------------------------------------------------------------ due schedules

    @Transactional(readOnly = true)
    public ReportResponse dueSchedules(String ledgerInput, SchedulePaymentStatus status, LocalDate from, LocalDate to) {
        String ledger = normalizeLedger(ledgerInput);
        validateRange(from, to);
        List<ScheduleRow> data = scheduleQuery.list(new ScheduleFilter(ledger, null, null, status, from, to, null), "dueDate", true);
        List<ReportColumn> columns = List.of(
                ReportColumn.text("ledger", "Ledger"),
                ReportColumn.text("recordReference", "Record Ref"),
                ReportColumn.text("accountName", "Account"),
                ReportColumn.text("accountEmail", "Email"),
                ReportColumn.integer("installmentNumber", "Installment"),
                ReportColumn.date("dueDate", "Due Date"),
                ReportColumn.money("scheduledAmount", "Scheduled"),
                ReportColumn.money("paidAmount", "Paid"),
                ReportColumn.money("remainingAmount", "Remaining"),
                ReportColumn.text("paymentStatus", "Status"),
                ReportColumn.integer("daysOverdue", "Days Overdue"));
        BigDecimal providerScheduled = BigDecimal.ZERO, providerPaid = BigDecimal.ZERO, providerRemaining = BigDecimal.ZERO;
        BigDecimal recipientScheduled = BigDecimal.ZERO, recipientPaid = BigDecimal.ZERO, recipientRemaining = BigDecimal.ZERO;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScheduleRow r : data) {
            boolean provider = "PROVIDER".equals(r.ledger());
            if (provider) {
                providerScheduled = providerScheduled.add(r.scheduledAmount());
                providerPaid = providerPaid.add(r.paidAmount());
                providerRemaining = providerRemaining.add(r.remainingAmount());
            } else {
                recipientScheduled = recipientScheduled.add(r.scheduledAmount());
                recipientPaid = recipientPaid.add(r.paidAmount());
                recipientRemaining = recipientRemaining.add(r.remainingAmount());
            }
            rows.add(row("ledger", r.ledger(), "recordReference", r.recordReference(), "accountName", r.accountName(),
                    "accountEmail", r.accountEmail(), "installmentNumber", r.installmentNumber(), "dueDate", r.dueDate(),
                    "scheduledAmount", r.scheduledAmount(), "paidAmount", r.paidAmount(), "remainingAmount", r.remainingAmount(),
                    "paymentStatus", r.paymentStatus().name(), "daysOverdue", r.daysOverdue()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Installments listed", String.valueOf(data.size())),
                new SummaryItem("Provider ledger - scheduled", money(providerScheduled)),
                new SummaryItem("Provider ledger - paid", money(providerPaid)),
                new SummaryItem("Provider ledger - remaining", money(providerRemaining)),
                new SummaryItem("Recipient ledger - scheduled", money(recipientScheduled)),
                new SummaryItem("Recipient ledger - paid", money(recipientPaid)),
                new SummaryItem("Recipient ledger - remaining", money(recipientRemaining)));
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("ledger", ledger == null ? "ALL" : ledger);
        if (status != null) filters.put("status", status.name());
        if (from != null) filters.put("from", from.toString());
        if (to != null) filters.put("to", to.toString());
        return new ReportResponse("due-schedules", "Due Schedules Report",
                "Repayment schedule installments with derived payment status (as of " + Times.today() + ")",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    // ------------------------------------------------------------------ users / kyc / audit

    @Transactional(readOnly = true)
    public ReportResponse users(RoleName roleInput, UserStatus statusInput) {
        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (roleInput != null) predicates.add(cb.equal(root.get("role").get("name"), roleInput));
            if (statusInput != null) predicates.add(cb.equal(root.get("status"), statusInput));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        List<User> users = userRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "fullName", "id"));
        Map<Long, KycStatus> kyc = new HashMap<>();
        if (!users.isEmpty()) {
            for (UserKyc k : kycRepository.findByUserIdIn(users.stream().map(User::getId).toList())) {
                kyc.put(k.getUserId(), k.getStatus());
            }
        }
        List<ReportColumn> columns = List.of(
                ReportColumn.text("fullName", "Full Name"),
                ReportColumn.text("email", "Email"),
                ReportColumn.text("phone", "Phone"),
                ReportColumn.text("role", "Role"),
                ReportColumn.text("status", "Status"),
                ReportColumn.text("kycStatus", "KYC Status"),
                ReportColumn.dateTime("lastLoginAt", "Last Login"),
                ReportColumn.dateTime("createdAt", "Created At"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : users) {
            rows.add(row("fullName", u.getFullName(), "email", u.getEmail(), "phone", u.getPhone(),
                    "role", u.getRole().getName().name(), "status", u.getStatus().name(),
                    "kycStatus", kyc.getOrDefault(u.getId(), KycStatus.NOT_SUBMITTED).name(),
                    "lastLoginAt", u.getLastLoginAt(), "createdAt", u.getCreatedAt()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Users listed", String.valueOf(users.size())),
                new SummaryItem("Active", String.valueOf(users.stream().filter(u -> u.getStatus() == UserStatus.ACTIVE).count())),
                new SummaryItem("Inactive", String.valueOf(users.stream().filter(u -> u.getStatus() == UserStatus.INACTIVE).count())),
                new SummaryItem("Admins", String.valueOf(users.stream().filter(u -> u.getRole().getName() == RoleName.ADMIN).count())),
                new SummaryItem("Funds Providers", String.valueOf(users.stream().filter(u -> u.getRole().getName() == RoleName.FUNDS_PROVIDER).count())),
                new SummaryItem("Funds Recipients", String.valueOf(users.stream().filter(u -> u.getRole().getName() == RoleName.FUNDS_RECIPIENT).count())));
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("role", roleInput == null ? "ALL" : roleInput.name());
        filters.put("status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("users", "Users Report", "Registered users with role, status and KYC state",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), null, null, filters, summary, columns, rows);
    }

    @Transactional(readOnly = true)
    public ReportResponse kyc(KycStatus statusInput) {
        List<UserKyc> records = statusInput == null
                ? kycRepository.findAll(Sort.by(Sort.Direction.DESC, "submittedAt", "id"))
                : kycRepository.findByStatus(statusInput, org.springframework.data.domain.Pageable.unpaged(Sort.by(Sort.Direction.DESC, "submittedAt", "id"))).getContent();
        Map<Long, User> users = usersById(concatIds(
                records.stream().map(UserKyc::getUserId).toList(),
                records.stream().map(UserKyc::getReviewedBy).toList()));
        List<ReportColumn> columns = List.of(
                ReportColumn.text("userName", "Account Name"),
                ReportColumn.text("userEmail", "Account Email"),
                ReportColumn.text("fullName", "KYC Full Name"),
                ReportColumn.text("idDocumentType", "ID Type"),
                ReportColumn.text("idDocumentNumber", "ID Number (masked)"),
                ReportColumn.text("status", "Status"),
                ReportColumn.dateTime("submittedAt", "Submitted At"),
                ReportColumn.dateTime("reviewedAt", "Reviewed At"),
                ReportColumn.text("reviewedBy", "Reviewed By"),
                ReportColumn.text("rejectionReason", "Rejection Reason"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (UserKyc k : records) {
            User user = users.get(k.getUserId());
            rows.add(row("userName", user == null ? null : user.getFullName(), "userEmail", user == null ? null : user.getEmail(),
                    "fullName", k.getFullName(), "idDocumentType", k.getIdDocumentType() == null ? null : k.getIdDocumentType().name(),
                    "idDocumentNumber", maskId(k.getIdDocumentNumber()), "status", k.getStatus().name(),
                    "submittedAt", k.getSubmittedAt(), "reviewedAt", k.getReviewedAt(),
                    "reviewedBy", name(users, k.getReviewedBy()), "rejectionReason", k.getRejectionReason()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Submissions listed", String.valueOf(records.size())),
                new SummaryItem("Pending", String.valueOf(records.stream().filter(k -> k.getStatus() == KycStatus.PENDING).count())),
                new SummaryItem("Approved", String.valueOf(records.stream().filter(k -> k.getStatus() == KycStatus.APPROVED).count())),
                new SummaryItem("Rejected", String.valueOf(records.stream().filter(k -> k.getStatus() == KycStatus.REJECTED).count())));
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("status", statusInput == null ? "ALL" : statusInput.name());
        return new ReportResponse("kyc", "KYC Submissions Report", "Manual KYC submissions and review outcomes. ID numbers are masked.",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), null, null, filters, summary, columns, rows);
    }

    @Transactional(readOnly = true)
    public ReportResponse audit(LocalDate from, LocalDate to, String action, String entityType, String actor) {
        validateRange(from, to);
        String actionFilter = action == null || action.isBlank() ? null : action.trim().toUpperCase(Locale.ROOT);
        String entityFilter = entityType == null || entityType.isBlank() ? null : entityType.trim().toUpperCase(Locale.ROOT);
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (actionFilter != null) predicates.add(cb.equal(root.get("action"), actionFilter));
            if (entityFilter != null) predicates.add(cb.equal(root.get("entityType"), entityFilter));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay()));
            if (to != null) predicates.add(cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay()));
            if (actor != null && !actor.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("actorEmail")), "%" + actor.trim().toLowerCase(Locale.ROOT) + "%"));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        List<AuditLog> logs = auditLogRepository.findAll(spec,
                PageRequest.of(0, AUDIT_ROW_LIMIT, Sort.by(Sort.Direction.DESC, "createdAt", "id"))).getContent();
        List<ReportColumn> columns = List.of(
                ReportColumn.dateTime("createdAt", "Timestamp"),
                ReportColumn.text("actorEmail", "Actor"),
                ReportColumn.text("action", "Action"),
                ReportColumn.text("entityType", "Entity Type"),
                ReportColumn.integer("entityId", "Entity Id"),
                ReportColumn.text("summary", "Summary"),
                ReportColumn.text("ipAddress", "IP Address"),
                ReportColumn.text("requestId", "Request Id"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AuditLog log : logs) {
            rows.add(row("createdAt", log.getCreatedAt(), "actorEmail", log.getActorEmail(), "action", log.getAction(),
                    "entityType", log.getEntityType(), "entityId", log.getEntityId(), "summary", log.getSummary(),
                    "ipAddress", log.getIpAddress(), "requestId", log.getRequestId()));
        }
        List<SummaryItem> summary = List.of(
                new SummaryItem("Entries listed", String.valueOf(logs.size())),
                new SummaryItem("Row limit", "Most recent " + AUDIT_ROW_LIMIT + " matching entries"),
                new SummaryItem("Action filter", actionFilter == null ? "ALL" : actionFilter));
        Map<String, Object> filters = new LinkedHashMap<>();
        if (from != null) filters.put("from", from.toString());
        if (to != null) filters.put("to", to.toString());
        filters.put("action", actionFilter == null ? "ALL" : actionFilter);
        filters.put("entityType", entityFilter == null ? "ALL" : entityFilter);
        return new ReportResponse("audit", "Audit Log Report", "Security and financial actions recorded by LendBridge",
                settingsService.organizationName(), settingsService.currencyCode(), settingsService.currencySymbol(),
                Times.now(), from, to, filters, summary, columns, rows);
    }

    // ------------------------------------------------------------------ helpers

    private String money(BigDecimal value) {
        return ReportDtos.formatMoney(settingsService.currencySymbol(), Money.nz(value));
    }

    private static String normalizeLedger(String ledger) {
        if (ledger == null || ledger.isBlank()) {
            return null;
        }
        String normalized = ledger.trim().toUpperCase(Locale.ROOT);
        if (!normalized.equals("PROVIDER") && !normalized.equals("RECIPIENT")) {
            throw ApiException.field("ledger", "ledger must be PROVIDER or RECIPIENT");
        }
        return normalized;
    }

    private static String maskId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 4) {
            return "XXXX";
        }
        return "X".repeat(Math.min(8, trimmed.length() - 4)) + trimmed.substring(trimmed.length() - 4);
    }

    private static String name(Map<Long, User> users, Long id) {
        if (id == null) return null;
        User user = users.get(id);
        return user == null ? null : user.getFullName();
    }

    private Map<Long, User> usersById(Collection<Long> ids) {
        List<Long> unique = ids.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, User> map = new HashMap<>();
        if (unique.isEmpty()) {
            return map;
        }
        for (User user : userRepository.findAllById(unique)) {
            map.put(user.getId(), user);
        }
        return map;
    }

    @SafeVarargs
    private static <T> List<T> concatIds(Collection<T>... collections) {
        List<T> all = new ArrayList<>();
        for (Collection<T> c : collections) {
            if (c != null) all.addAll(c);
        }
        return all;
    }

    private static Map<String, Object> row(Object... keyValues) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            row.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        return row;
    }

    private static Map<String, Object> filters(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
            }
        }
        return map;
    }
}
