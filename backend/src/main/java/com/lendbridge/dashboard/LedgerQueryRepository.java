package com.lendbridge.dashboard;

import com.lendbridge.common.Times;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only aggregate queries for dashboards and portal summaries. The provider ledger and the
 * recipient ledger are always queried separately: no query ever joins or nets the two.
 */
@Repository
public class LedgerQueryRepository {

    public record LedgerTotals(BigDecimal totalOutstanding, BigDecimal principalOutstanding, BigDecimal accruedOutstanding,
                               BigDecimal overdueAmount, long overdueCount, BigDecimal dueSoonAmount, long dueSoonCount,
                               LocalDate nextDueDate, BigDecimal nextDueAmount) {
    }

    public record PaymentRow(String ledger, Long paymentId, Long recordId, Long accountUserId, String accountName,
                             String paymentDate, BigDecimal amount, String method, String status, String reference,
                             java.time.LocalDateTime createdAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public LedgerQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ outstanding totals

    public LedgerTotals providerTotals(Long providerUserId, LocalDate today, int dueSoonDays) {
        return totals(true, providerUserId, today, dueSoonDays);
    }

    public LedgerTotals recipientTotals(Long recipientUserId, LocalDate today, int dueSoonDays) {
        return totals(false, recipientUserId, today, dueSoonDays);
    }

    private LedgerTotals totals(boolean provider, Long accountId, LocalDate today, int dueSoonDays) {
        String scheduleTable = provider ? "provider_due_schedules" : "recipient_due_schedules";
        String recordTable = provider ? "funds_received" : "funds_disbursed";
        String fkColumn = provider ? "funds_received_id" : "funds_disbursed_id";
        String ownerColumn = provider ? "provider_user_id" : "recipient_user_id";
        LocalDate soonEnd = today.plusDays(Math.max(dueSoonDays, 0));
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("today", today)
                .addValue("soonEnd", soonEnd);
        String ownerFilter = "";
        if (accountId != null) {
            ownerFilter = " AND f." + ownerColumn + " = :accountId";
            params.addValue("accountId", accountId);
        }
        String from = " FROM " + scheduleTable + " s JOIN " + recordTable + " f ON f.id = s." + fkColumn
                + " WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version" + ownerFilter;
        String accruedExpr = "CASE WHEN s.accrued_amount_component > s.paid_amount THEN LEAST(s.remaining_amount, s.accrued_amount_component - s.paid_amount) ELSE 0 END";
        String sql = "SELECT COALESCE(SUM(s.remaining_amount), 0) AS total_outstanding,"
                + " COALESCE(SUM(" + accruedExpr + "), 0) AS accrued_outstanding,"
                + " COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date < :today THEN s.remaining_amount ELSE 0 END), 0) AS overdue_amount,"
                + " COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date < :today THEN 1 ELSE 0 END), 0) AS overdue_count,"
                + " COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date >= :today AND s.due_date <= :soonEnd THEN s.remaining_amount ELSE 0 END), 0) AS due_soon_amount,"
                + " COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date >= :today AND s.due_date <= :soonEnd THEN 1 ELSE 0 END), 0) AS due_soon_count,"
                + " MIN(CASE WHEN s.remaining_amount > 0 THEN s.due_date END) AS next_due_date"
                + from;
        TotalsRow row = jdbc.queryForObject(sql, params, (rs, rowNum) -> {
            BigDecimal total = rs.getBigDecimal("total_outstanding");
            BigDecimal accrued = rs.getBigDecimal("accrued_outstanding");
            BigDecimal principal = total.subtract(accrued);
            if (principal.signum() < 0) {
                principal = BigDecimal.ZERO;
            }
            return new TotalsRow(total, principal, accrued, rs.getBigDecimal("overdue_amount"), rs.getLong("overdue_count"),
                    rs.getBigDecimal("due_soon_amount"), rs.getLong("due_soon_count"),
                    rs.getObject("next_due_date", LocalDate.class));
        });
        if (row == null) {
            return new LedgerTotals(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO, 0, null, BigDecimal.ZERO);
        }
        BigDecimal nextDueAmount = BigDecimal.ZERO;
        if (row.nextDueDate != null) {
            params.addValue("nextDueDate", row.nextDueDate);
            BigDecimal value = jdbc.queryForObject("SELECT COALESCE(SUM(s.remaining_amount), 0)" + from
                    + " AND s.remaining_amount > 0 AND s.due_date = :nextDueDate", params, BigDecimal.class);
            nextDueAmount = value == null ? BigDecimal.ZERO : value;
        }
        return new LedgerTotals(row.total, row.principal, row.accrued, row.overdueAmount, row.overdueCount,
                row.dueSoonAmount, row.dueSoonCount, row.nextDueDate, nextDueAmount);
    }

    private record TotalsRow(BigDecimal total, BigDecimal principal, BigDecimal accrued, BigDecimal overdueAmount,
                             long overdueCount, BigDecimal dueSoonAmount, long dueSoonCount, LocalDate nextDueDate) {
    }

    // ------------------------------------------------------------------ principal / payment totals

    public BigDecimal sumFundsReceived(Long providerUserId, LocalDate from, LocalDate to) {
        return sumPosted(true, providerUserId, from, to);
    }

    public BigDecimal sumFundsDisbursed(Long recipientUserId, LocalDate from, LocalDate to) {
        return sumPosted(false, recipientUserId, from, to);
    }

    private BigDecimal sumPosted(boolean provider, Long accountId, LocalDate from, LocalDate to) {
        String table = provider ? "funds_received" : "funds_disbursed";
        String amountColumn = provider ? "amount_provided" : "amount_disbursed";
        String dateColumn = provider ? "date_received" : "disbursement_date";
        String ownerColumn = provider ? "provider_user_id" : "recipient_user_id";
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("SELECT COALESCE(SUM(" + amountColumn + "), 0) FROM " + table
                + " WHERE status IN ('ACTIVE', 'COMPLETED')");
        if (accountId != null) {
            sql.append(" AND ").append(ownerColumn).append(" = :accountId");
            params.addValue("accountId", accountId);
        }
        if (from != null) {
            sql.append(" AND ").append(dateColumn).append(" >= :fromDate");
            params.addValue("fromDate", from);
        }
        if (to != null) {
            sql.append(" AND ").append(dateColumn).append(" <= :toDate");
            params.addValue("toDate", to);
        }
        BigDecimal value = jdbc.queryForObject(sql.toString(), params, BigDecimal.class);
        return value == null ? BigDecimal.ZERO : value;
    }

    public BigDecimal sumPostedPayments(boolean provider, Long accountId, LocalDate from, LocalDate to) {
        String table = provider ? "provider_payments" : "recipient_payments";
        String ownerColumn = provider ? "provider_user_id" : "recipient_user_id";
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("SELECT COALESCE(SUM(amount), 0) FROM " + table + " WHERE status = 'POSTED'");
        if (accountId != null) {
            sql.append(" AND ").append(ownerColumn).append(" = :accountId");
            params.addValue("accountId", accountId);
        }
        if (from != null) {
            sql.append(" AND payment_date >= :fromDate");
            params.addValue("fromDate", from);
        }
        if (to != null) {
            sql.append(" AND payment_date <= :toDate");
            params.addValue("toDate", to);
        }
        BigDecimal value = jdbc.queryForObject(sql.toString(), params, BigDecimal.class);
        return value == null ? BigDecimal.ZERO : value;
    }

    // ------------------------------------------------------------------ monthly series (keyed YYYY-MM)

    public Map<String, BigDecimal> monthlyFundsReceived(Long providerUserId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("fromDate", from).addValue("toDate", to);
        String sql = "SELECT DATE_FORMAT(date_received, '%Y-%m') AS ym, COALESCE(SUM(amount_provided), 0) AS total FROM funds_received"
                + " WHERE status IN ('ACTIVE', 'COMPLETED') AND date_received BETWEEN :fromDate AND :toDate"
                + (providerUserId != null ? " AND provider_user_id = :accountId" : "")
                + " GROUP BY ym";
        if (providerUserId != null) params.addValue("accountId", providerUserId);
        return monthMap(sql, params);
    }

    public Map<String, BigDecimal> monthlyFundsDisbursed(Long recipientUserId, LocalDate from, LocalDate to) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("fromDate", from).addValue("toDate", to);
        String sql = "SELECT DATE_FORMAT(disbursement_date, '%Y-%m') AS ym, COALESCE(SUM(amount_disbursed), 0) AS total FROM funds_disbursed"
                + " WHERE status IN ('ACTIVE', 'COMPLETED') AND disbursement_date BETWEEN :fromDate AND :toDate"
                + (recipientUserId != null ? " AND recipient_user_id = :accountId" : "")
                + " GROUP BY ym";
        if (recipientUserId != null) params.addValue("accountId", recipientUserId);
        return monthMap(sql, params);
    }

    public Map<String, BigDecimal> monthlyPayments(boolean provider, Long accountId, LocalDate from, LocalDate to) {
        String table = provider ? "provider_payments" : "recipient_payments";
        String ownerColumn = provider ? "provider_user_id" : "recipient_user_id";
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("fromDate", from).addValue("toDate", to);
        String sql = "SELECT DATE_FORMAT(payment_date, '%Y-%m') AS ym, COALESCE(SUM(amount), 0) AS total FROM " + table
                + " WHERE status = 'POSTED' AND payment_date BETWEEN :fromDate AND :toDate"
                + (accountId != null ? " AND " + ownerColumn + " = :accountId" : "")
                + " GROUP BY ym";
        if (accountId != null) params.addValue("accountId", accountId);
        return monthMap(sql, params);
    }

    private Map<String, BigDecimal> monthMap(String sql, MapSqlParameterSource params) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        jdbc.query(sql, params, rs -> {
            result.put(rs.getString("ym"), rs.getBigDecimal("total"));
        });
        return result;
    }

    // ------------------------------------------------------------------ recent payments

    public List<PaymentRow> recentPayments(boolean provider, Long accountId, int limit) {
        String table = provider ? "provider_payments" : "recipient_payments";
        String ownerColumn = provider ? "provider_user_id" : "recipient_user_id";
        String recordColumn = provider ? "funds_received_id" : "funds_disbursed_id";
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("limit", limit);
        String sql = "SELECT '" + (provider ? "PROVIDER" : "RECIPIENT") + "' AS ledger, p.id AS payment_id, p." + recordColumn + " AS record_id,"
                + " p." + ownerColumn + " AS account_user_id, u.full_name AS account_name, p.payment_date, p.amount, p.method, p.status,"
                + " p.reference, p.created_at"
                + " FROM " + table + " p JOIN users u ON u.id = p." + ownerColumn
                + (accountId != null ? " WHERE p." + ownerColumn + " = :accountId" : "")
                + " ORDER BY p.payment_date DESC, p.id DESC LIMIT :limit";
        if (accountId != null) params.addValue("accountId", accountId);
        return jdbc.query(sql, params, (rs, rowNum) -> new PaymentRow(
                rs.getString("ledger"), rs.getLong("payment_id"), rs.getLong("record_id"), rs.getLong("account_user_id"),
                rs.getString("account_name"), rs.getObject("payment_date", LocalDate.class).toString(),
                rs.getBigDecimal("amount"), rs.getString("method"), rs.getString("status"), rs.getString("reference"),
                rs.getObject("created_at", java.time.LocalDateTime.class)));
    }

    public List<PaymentRow> recentPaymentsAcrossLedgers(int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("limit", limit);
        String sql = "SELECT * FROM ("
                + " SELECT 'PROVIDER' AS ledger, p.id AS payment_id, p.funds_received_id AS record_id, p.provider_user_id AS account_user_id,"
                + " u.full_name AS account_name, p.payment_date AS payment_date, p.amount AS amount, p.method AS method, p.status AS status,"
                + " p.reference AS reference, p.created_at AS created_at"
                + " FROM provider_payments p JOIN users u ON u.id = p.provider_user_id"
                + " UNION ALL"
                + " SELECT 'RECIPIENT' AS ledger, p.id AS payment_id, p.funds_disbursed_id AS record_id, p.recipient_user_id AS account_user_id,"
                + " u.full_name AS account_name, p.payment_date AS payment_date, p.amount AS amount, p.method AS method, p.status AS status,"
                + " p.reference AS reference, p.created_at AS created_at"
                + " FROM recipient_payments p JOIN users u ON u.id = p.recipient_user_id"
                + ") t ORDER BY t.payment_date DESC, t.created_at DESC, t.payment_id DESC LIMIT :limit";
        return jdbc.query(sql, params, (rs, rowNum) -> new PaymentRow(
                rs.getString("ledger"), rs.getLong("payment_id"), rs.getLong("record_id"), rs.getLong("account_user_id"),
                rs.getString("account_name"), rs.getObject("payment_date", LocalDate.class).toString(),
                rs.getBigDecimal("amount"), rs.getString("method"), rs.getString("status"), rs.getString("reference"),
                rs.getObject("created_at", java.time.LocalDateTime.class)));
    }

    // ------------------------------------------------------------------ per-record portal summaries

    public record RecordSummaryRow(Long id, BigDecimal principalAmount, LocalDate startDate, BigDecimal annualRate,
                                   int tenureMonths, LocalDate firstDueDate, String calculationMethod, String status,
                                   String remarks, java.time.LocalDateTime postedAt, BigDecimal totalScheduledAmount,
                                   BigDecimal totalPaidAmount, BigDecimal outstandingAmount, BigDecimal overdueAmount,
                                   LocalDate nextDueDate, int installments, int paidInstallments) {
    }

    /** Posted records (ACTIVE / COMPLETED) of one provider (or all providers when accountId is null) with per-record totals. */
    public List<RecordSummaryRow> providerRecords(Long providerUserId, String status) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("today", Times.today());
        StringBuilder sql = new StringBuilder("""
                SELECT f.id, f.amount_provided AS principal, f.date_received AS start_date, f.annual_rate, f.tenure_months,
                       f.first_due_date, f.calculation_method, f.status, f.remarks, f.posted_at,
                       COALESCE(SUM(s.scheduled_amount), 0) AS total_scheduled,
                       COALESCE(SUM(s.paid_amount), 0) AS total_paid,
                       COALESCE(SUM(s.remaining_amount), 0) AS outstanding,
                       COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date < :today THEN s.remaining_amount ELSE 0 END), 0) AS overdue,
                       MIN(CASE WHEN s.remaining_amount > 0 THEN s.due_date END) AS next_due_date,
                       COUNT(s.id) AS installments,
                       COALESCE(SUM(CASE WHEN s.remaining_amount <= 0 THEN 1 ELSE 0 END), 0) AS paid_installments
                FROM funds_received f
                LEFT JOIN provider_due_schedules s ON s.funds_received_id = f.id AND s.schedule_version = f.schedule_version
                WHERE f.status IN ('ACTIVE', 'COMPLETED')
                """);
        if (providerUserId != null) {
            sql.append(" AND f.provider_user_id = :accountId");
            params.addValue("accountId", providerUserId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND f.status = :status");
            params.addValue("status", status);
        }
        sql.append(" GROUP BY f.id ORDER BY f.date_received DESC, f.id DESC");
        return jdbc.query(sql.toString(), params, (rs, rowNum) -> mapRecordRow(rs));
    }

    /** Posted records (ACTIVE / COMPLETED) of one recipient (or all recipients when accountId is null) with per-record totals. */
    public List<RecordSummaryRow> recipientRecords(Long recipientUserId, String status) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("today", Times.today());
        StringBuilder sql = new StringBuilder("""
                SELECT f.id, f.amount_disbursed AS principal, f.disbursement_date AS start_date, f.annual_rate, f.tenure_months,
                       f.first_due_date, f.calculation_method, f.status, f.remarks, f.posted_at,
                       COALESCE(SUM(s.scheduled_amount), 0) AS total_scheduled,
                       COALESCE(SUM(s.paid_amount), 0) AS total_paid,
                       COALESCE(SUM(s.remaining_amount), 0) AS outstanding,
                       COALESCE(SUM(CASE WHEN s.remaining_amount > 0 AND s.due_date < :today THEN s.remaining_amount ELSE 0 END), 0) AS overdue,
                       MIN(CASE WHEN s.remaining_amount > 0 THEN s.due_date END) AS next_due_date,
                       COUNT(s.id) AS installments,
                       COALESCE(SUM(CASE WHEN s.remaining_amount <= 0 THEN 1 ELSE 0 END), 0) AS paid_installments
                FROM funds_disbursed f
                LEFT JOIN recipient_due_schedules s ON s.funds_disbursed_id = f.id AND s.schedule_version = f.schedule_version
                WHERE f.status IN ('ACTIVE', 'COMPLETED')
                """);
        if (recipientUserId != null) {
            sql.append(" AND f.recipient_user_id = :accountId");
            params.addValue("accountId", recipientUserId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND f.status = :status");
            params.addValue("status", status);
        }
        sql.append(" GROUP BY f.id ORDER BY f.disbursement_date DESC, f.id DESC");
        return jdbc.query(sql.toString(), params, (rs, rowNum) -> mapRecordRow(rs));
    }

    /** Maps record id to owning account id for posted records of one ledger (used to enrich report rows). */
    public Map<Long, Long> recordOwners(boolean provider) {
        String sql = provider
                ? "SELECT id, provider_user_id AS owner_id FROM funds_received WHERE status IN ('ACTIVE', 'COMPLETED')"
                : "SELECT id, recipient_user_id AS owner_id FROM funds_disbursed WHERE status IN ('ACTIVE', 'COMPLETED')";
        Map<Long, Long> owners = new LinkedHashMap<>();
        jdbc.query(sql, new MapSqlParameterSource(), rs -> {
            owners.put(rs.getLong("id"), rs.getLong("owner_id"));
        });
        return owners;
    }

    private static RecordSummaryRow mapRecordRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new RecordSummaryRow(rs.getLong("id"), rs.getBigDecimal("principal"),
                rs.getObject("start_date", LocalDate.class), rs.getBigDecimal("annual_rate"), rs.getInt("tenure_months"),
                rs.getObject("first_due_date", LocalDate.class), rs.getString("calculation_method"), rs.getString("status"),
                rs.getString("remarks"), rs.getObject("posted_at", java.time.LocalDateTime.class),
                rs.getBigDecimal("total_scheduled"), rs.getBigDecimal("total_paid"), rs.getBigDecimal("outstanding"),
                rs.getBigDecimal("overdue"), rs.getObject("next_due_date", LocalDate.class),
                rs.getInt("installments"), rs.getInt("paid_installments"));
    }

    // ------------------------------------------------------------------ counts

    public long countRecords(boolean provider, String status) {
        String table = provider ? "funds_received" : "funds_disbursed";
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (status == null) {
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, params, Long.class);
            return value == null ? 0 : value;
        }
        params.addValue("status", status);
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE status = :status", params, Long.class);
        return value == null ? 0 : value;
    }

    public long countOverdueInstallments(boolean provider) {
        String table = provider ? "provider_due_schedules" : "recipient_due_schedules";
        String recordTable = provider ? "funds_received" : "funds_disbursed";
        String fk = provider ? "funds_received_id" : "funds_disbursed_id";
        LocalDate today = Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("today", today);
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " s JOIN " + recordTable + " f ON f.id = s." + fk
                + " WHERE f.status IN ('ACTIVE', 'COMPLETED') AND s.schedule_version = f.schedule_version"
                + " AND s.remaining_amount > 0 AND s.due_date < :today", params, Long.class);
        return value == null ? 0 : value;
    }
}
