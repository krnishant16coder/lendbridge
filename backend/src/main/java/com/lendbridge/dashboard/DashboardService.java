package com.lendbridge.dashboard;

import com.lendbridge.audit.AuditLog;
import com.lendbridge.audit.AuditLogRepository;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Money;
import com.lendbridge.common.Times;
import com.lendbridge.dashboard.DashboardDtos.AccountResponse;
import com.lendbridge.dashboard.DashboardDtos.ActivityItem;
import com.lendbridge.dashboard.DashboardDtos.AdminDashboardResponse;
import com.lendbridge.dashboard.DashboardDtos.AdminMonthlyPoint;
import com.lendbridge.dashboard.DashboardDtos.LedgerStats;
import com.lendbridge.dashboard.DashboardDtos.MonthlyPoint;
import com.lendbridge.dashboard.DashboardDtos.PortalDashboardResponse;
import com.lendbridge.dashboard.DashboardDtos.PortalRecord;
import com.lendbridge.dashboard.DashboardDtos.RecentPayment;
import com.lendbridge.dashboard.DashboardDtos.UpcomingDue;
import com.lendbridge.dashboard.DashboardDtos.UserStats;
import com.lendbridge.dashboard.LedgerQueryRepository.LedgerTotals;
import com.lendbridge.exception.ApiException;
import com.lendbridge.fundsdisbursed.FundsDisbursedService;
import com.lendbridge.fundsdisbursed.FundsDisbursedStatus;
import com.lendbridge.fundsreceived.FundsReceivedService;
import com.lendbridge.fundsreceived.FundsReceivedStatus;
import com.lendbridge.kyc.KycStatus;
import com.lendbridge.kyc.UserKycRepository;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.role.RoleName;
import com.lendbridge.schedule.ScheduleQueryRepository;
import com.lendbridge.settings.SettingsService;
import com.lendbridge.user.UserDtos;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserService;
import com.lendbridge.user.UserStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    private final LedgerQueryRepository ledgerQuery;
    private final ScheduleQueryRepository scheduleQuery;
    private final SettingsService settingsService;
    private final UserRepository userRepository;
    private final UserService userService;
    private final UserKycRepository kycRepository;
    private final AuditLogRepository auditLogRepository;
    private final FundsReceivedService fundsReceivedService;
    private final FundsDisbursedService fundsDisbursedService;

    public DashboardService(LedgerQueryRepository ledgerQuery, ScheduleQueryRepository scheduleQuery,
                            SettingsService settingsService, UserRepository userRepository, UserService userService,
                            UserKycRepository kycRepository, AuditLogRepository auditLogRepository,
                            FundsReceivedService fundsReceivedService, FundsDisbursedService fundsDisbursedService) {
        this.ledgerQuery = ledgerQuery;
        this.scheduleQuery = scheduleQuery;
        this.settingsService = settingsService;
        this.userRepository = userRepository;
        this.userService = userService;
        this.kycRepository = kycRepository;
        this.auditLogRepository = auditLogRepository;
        this.fundsReceivedService = fundsReceivedService;
        this.fundsDisbursedService = fundsDisbursedService;
    }

    // ------------------------------------------------------------------ admin dashboard

    @Transactional(readOnly = true)
    public AdminDashboardResponse adminDashboard() {
        LocalDate today = Times.today();
        int dueSoonDays = settingsService.dueSoonDays();

        UserStats users = new UserStats(
                userRepository.count(),
                userRepository.countByStatus(UserStatus.ACTIVE),
                userRepository.countByRoleName(RoleName.ADMIN),
                userRepository.countByRoleName(RoleName.FUNDS_PROVIDER),
                userRepository.countByRoleName(RoleName.FUNDS_RECIPIENT),
                kycRepository.countByStatus(KycStatus.PENDING));

        LedgerStats providerLedger = ledgerStats(true, today, dueSoonDays);
        LedgerStats recipientLedger = ledgerStats(false, today, dueSoonDays);

        List<AdminMonthlyPoint> monthly = monthlyFlows(today);

        List<UpcomingDue> upcoming = scheduleQuery.upcomingAcrossLedgers(8).stream().map(UpcomingDue::from).toList();
        List<UpcomingDue> overdue = scheduleQuery.overdueAcrossLedgers(8).stream().map(UpcomingDue::from).toList();
        List<RecentPayment> recentPayments = ledgerQuery.recentPaymentsAcrossLedgers(8).stream().map(RecentPayment::from).toList();

        List<ActivityItem> activity = auditLogRepository
                .findAll(PageRequest.of(0, 8, Sort.by(Sort.Direction.DESC, "createdAt", "id")))
                .getContent().stream()
                .map(this::toActivity)
                .toList();

        return new AdminDashboardResponse(today, settingsService.organizationName(), settingsService.currencyCode(),
                settingsService.currencySymbol(), dueSoonDays, settingsService.dueReminderDays(), users, providerLedger,
                recipientLedger, monthly, upcoming, overdue, recentPayments, activity);
    }

    private LedgerStats ledgerStats(boolean provider, LocalDate today, int dueSoonDays) {
        LedgerTotals totals = provider ? ledgerQuery.providerTotals(null, today, dueSoonDays) : ledgerQuery.recipientTotals(null, today, dueSoonDays);
        BigDecimal principalPosted = provider ? ledgerQuery.sumFundsReceived(null, null, null) : ledgerQuery.sumFundsDisbursed(null, null, null);
        BigDecimal totalPaid = ledgerQuery.sumPostedPayments(provider, null, null, null);
        long active = ledgerQuery.countRecords(provider, "ACTIVE");
        long completed = ledgerQuery.countRecords(provider, "COMPLETED");
        return new LedgerStats(Money.nz(principalPosted), active, completed, Money.nz(totalPaid),
                Money.nz(totals.totalOutstanding()), Money.nz(totals.principalOutstanding()), Money.nz(totals.accruedOutstanding()),
                Money.nz(totals.overdueAmount()), totals.overdueCount(), Money.nz(totals.dueSoonAmount()), totals.dueSoonCount(),
                totals.nextDueDate(), Money.nz(totals.nextDueAmount()));
    }

    private List<AdminMonthlyPoint> monthlyFlows(LocalDate today) {
        YearMonth current = YearMonth.from(today);
        LocalDate from = current.minusMonths(11).atDay(1);
        Map<String, BigDecimal> received = ledgerQuery.monthlyFundsReceived(null, from, today);
        Map<String, BigDecimal> disbursed = ledgerQuery.monthlyFundsDisbursed(null, from, today);
        Map<String, BigDecimal> providerPaid = ledgerQuery.monthlyPayments(true, null, from, today);
        Map<String, BigDecimal> recipientPaid = ledgerQuery.monthlyPayments(false, null, from, today);
        List<AdminMonthlyPoint> points = new ArrayList<>(12);
        for (int i = 11; i >= 0; i--) {
            String key = current.minusMonths(i).format(YM);
            points.add(new AdminMonthlyPoint(key, Money.nz(received.get(key)), Money.nz(disbursed.get(key)),
                    Money.nz(providerPaid.get(key)), Money.nz(recipientPaid.get(key))));
        }
        return points;
    }

    private ActivityItem toActivity(AuditLog log) {
        return new ActivityItem(log.getId(), log.getActorEmail(), log.getAction(), log.getEntityType(), log.getEntityId(),
                log.getSummary(), log.getCreatedAt());
    }

    // ------------------------------------------------------------------ portal (provider / recipient)

    @Transactional(readOnly = true)
    public PortalDashboardResponse portalDashboard(AuthUser actor, boolean provider) {
        LocalDate today = Times.today();
        int dueSoonDays = settingsService.dueSoonDays();
        Long accountId = actor.id();
        String ledger = provider ? "PROVIDER" : "RECIPIENT";

        List<LedgerQueryRepository.RecordSummaryRow> records = provider
                ? ledgerQuery.providerRecords(accountId, null)
                : ledgerQuery.recipientRecords(accountId, null);
        long active = records.stream().filter(r -> "ACTIVE".equals(r.status())).count();
        long completed = records.stream().filter(r -> "COMPLETED".equals(r.status())).count();

        LedgerTotals totals = provider ? ledgerQuery.providerTotals(accountId, today, dueSoonDays)
                : ledgerQuery.recipientTotals(accountId, today, dueSoonDays);
        BigDecimal principalPosted = provider ? ledgerQuery.sumFundsReceived(accountId, null, null)
                : ledgerQuery.sumFundsDisbursed(accountId, null, null);
        BigDecimal totalPaid = ledgerQuery.sumPostedPayments(provider, accountId, null, null);
        BigDecimal paidLast30Days = ledgerQuery.sumPostedPayments(provider, accountId, today.minusDays(29), today);

        YearMonth current = YearMonth.from(today);
        LocalDate from = current.minusMonths(5).atDay(1);
        Map<String, BigDecimal> monthly = ledgerQuery.monthlyPayments(provider, accountId, from, today);
        List<MonthlyPoint> monthlyPaid = new ArrayList<>(6);
        for (int i = 5; i >= 0; i--) {
            String key = current.minusMonths(i).format(YM);
            monthlyPaid.add(new MonthlyPoint(key, Money.nz(monthly.get(key))));
        }

        List<UpcomingDue> upcoming = scheduleQuery.upcomingForAccount(ledger, accountId, 6).stream().map(UpcomingDue::from).toList();
        List<RecentPayment> recentPayments = ledgerQuery.recentPayments(provider, accountId, 5).stream().map(RecentPayment::from).toList();

        return new PortalDashboardResponse(today, ledger, settingsService.currencyCode(), settingsService.currencySymbol(),
                dueSoonDays, settingsService.dueReminderDays(), active, completed, records.size(),
                Money.nz(principalPosted), Money.nz(totalPaid), Money.nz(totals.totalOutstanding()),
                Money.nz(totals.principalOutstanding()), Money.nz(totals.accruedOutstanding()),
                Money.nz(totals.overdueAmount()), totals.overdueCount(), Money.nz(totals.dueSoonAmount()), totals.dueSoonCount(),
                totals.nextDueDate(), Money.nz(totals.nextDueAmount()), Money.nz(paidLast30Days), monthlyPaid, upcoming, recentPayments);
    }

    @Transactional(readOnly = true)
    public AccountResponse account(AuthUser actor, boolean provider) {
        UserDtos.UserResponse profile = userService.getProfile(actor.id());
        return new AccountResponse(profile, provider ? "PROVIDER" : "RECIPIENT", settingsService.organizationName(),
                settingsService.currencyCode(), settingsService.currencySymbol(), settingsService.dueSoonDays(),
                settingsService.dueReminderDays(), settingsService.supportEmail());
    }

    @Transactional(readOnly = true)
    public List<PortalRecord> providerRecords(AuthUser actor, String status) {
        return ledgerQuery.providerRecords(actor.id(), normalizeStatus(status))
                .stream().map(r -> PortalRecord.from("PROVIDER", r)).toList();
    }

    @Transactional(readOnly = true)
    public List<PortalRecord> recipientRecords(AuthUser actor, String status) {
        return ledgerQuery.recipientRecords(actor.id(), normalizeStatus(status))
                .stream().map(r -> PortalRecord.from("RECIPIENT", r)).toList();
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase();
        if (!normalized.equals("ACTIVE") && !normalized.equals("COMPLETED")) {
            throw ApiException.field("status", "status must be ACTIVE or COMPLETED");
        }
        return normalized;
    }

    @Transactional(readOnly = true)
    public com.lendbridge.fundsreceived.FundsReceivedDtos.FundsReceivedResponse providerRecordDetail(AuthUser actor, Long id) {
        var record = fundsReceivedService.get(id);
        if (!actor.id().equals(record.providerUserId())
                || (record.status() != FundsReceivedStatus.ACTIVE && record.status() != FundsReceivedStatus.COMPLETED)) {
            throw ApiException.notFound("FUNDS_RECEIVED_NOT_FOUND", "Funds received record not found.");
        }
        return record;
    }

    @Transactional(readOnly = true)
    public com.lendbridge.fundsdisbursed.FundsDisbursedDtos.FundsDisbursedResponse recipientRecordDetail(AuthUser actor, Long id) {
        var record = fundsDisbursedService.get(id);
        if (!actor.id().equals(record.recipientUserId())
                || (record.status() != FundsDisbursedStatus.ACTIVE && record.status() != FundsDisbursedStatus.COMPLETED)) {
            throw ApiException.notFound("FUNDS_DISBURSED_NOT_FOUND", "Funds disbursed record not found.");
        }
        return record;
    }
}
