package com.lendbridge.schedule;

import com.lendbridge.common.PageResponse;
import com.lendbridge.common.References;
import com.lendbridge.finance.SchedulePaymentStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only, cross-ledger listing of schedule installments with server-side filtering, sorting and paging.
 * The two ledgers are combined with UNION ALL purely for presentation; they remain independent tables.
 */
@Repository
public class ScheduleQueryRepository {

    public record ScheduleFilter(String ledger, Long accountUserId, Long recordId, SchedulePaymentStatus status,
                                 LocalDate from, LocalDate to, String q) {
    }

    public record ScheduleRow(String ledger, Long scheduleId, Long recordId, String recordReference,
                              Long accountUserId, String accountName, String accountEmail, String recordStatus,
                              int scheduleVersion, int installmentNumber, LocalDate dueDate,
                              BigDecimal openingPrincipal, BigDecimal scheduledAmount, BigDecimal principalComponent,
                              BigDecimal accruedAmountComponent, BigDecimal closingPrincipal, BigDecimal paidAmount,
                              BigDecimal remainingAmount, SchedulePaymentStatus paymentStatus, long daysOverdue) {
    }

    private static final String UNION = """
            SELECT 'PROVIDER' AS ledger, s.id AS schedule_id, s.funds_received_id AS record_id, f.provider_user_id AS account_user_id,
                   f.status AS record_status, s.schedule_version AS schedule_version, s.installment_number AS installment_number,
                   s.due_date AS due_date, s.opening_principal AS opening_principal, s.scheduled_amount AS scheduled_amount,
                   s.principal_component AS principal_component, s.accrued_amount_component AS accrued_amount_component,
                   s.closing_principal AS closing_principal, s.paid_amount AS paid_amount, s.remaining_amount AS remaining_amount,
                   CASE WHEN s.remaining_amount <= 0 THEN 'PAID'
                        WHEN s.due_date < :today THEN 'OVERDUE'
                        WHEN s.paid_amount > 0 THEN 'PARTIALLY_PAID'
                        WHEN s.due_date = :today THEN 'DUE'
                        ELSE 'UPCOMING' END AS payment_status
            FROM provider_due_schedules s
            JOIN funds_received f ON f.id = s.funds_received_id
            WHERE s.schedule_version = f.schedule_version AND f.status IN ('ACTIVE', 'COMPLETED')
            UNION ALL
            SELECT 'RECIPIENT' AS ledger, s.id AS schedule_id, s.funds_disbursed_id AS record_id, f.recipient_user_id AS account_user_id,
                   f.status AS record_status, s.schedule_version AS schedule_version, s.installment_number AS installment_number,
                   s.due_date AS due_date, s.opening_principal AS opening_principal, s.scheduled_amount AS scheduled_amount,
                   s.principal_component AS principal_component, s.accrued_amount_component AS accrued_amount_component,
                   s.closing_principal AS closing_principal, s.paid_amount AS paid_amount, s.remaining_amount AS remaining_amount,
                   CASE WHEN s.remaining_amount <= 0 THEN 'PAID'
                        WHEN s.due_date < :today THEN 'OVERDUE'
                        WHEN s.paid_amount > 0 THEN 'PARTIALLY_PAID'
                        WHEN s.due_date = :today THEN 'DUE'
                        ELSE 'UPCOMING' END AS payment_status
            FROM recipient_due_schedules s
            JOIN funds_disbursed f ON f.id = s.funds_disbursed_id
            WHERE s.schedule_version = f.schedule_version AND f.status IN ('ACTIVE', 'COMPLETED')
            """;

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "dueDate", "t.due_date",
            "scheduledAmount", "t.scheduled_amount",
            "remainingAmount", "t.remaining_amount",
            "paidAmount", "t.paid_amount",
            "installmentNumber", "t.installment_number",
            "accountName", "u.full_name",
            "ledger", "t.ledger",
            "recordId", "t.record_id"
    );

    private final NamedParameterJdbcTemplate jdbc;

    public ScheduleQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResponse<ScheduleRow> search(ScheduleFilter filter, int page, int size, String sortProperty, boolean ascending) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        appendFilters(where, params, filter);

        String base = " FROM (" + UNION + ") t JOIN users u ON u.id = t.account_user_id " + where;
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + base, params, Long.class);
        long totalElements = total == null ? 0L : total;

        String column = SORT_COLUMNS.getOrDefault(sortProperty, "t.due_date");
        String direction = ascending ? "ASC" : "DESC";
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email" + base
                + " ORDER BY " + column + " " + direction + ", t.ledger ASC, t.schedule_id ASC LIMIT :limit OFFSET :offset";
        params.addValue("limit", size);
        params.addValue("offset", (long) page * size);
        List<ScheduleRow> rows = jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
        int totalPages = size <= 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        return new PageResponse<>(rows, page, size, totalElements, totalPages);
    }

    /** Unpaged variant used by exports and reports. */
    public List<ScheduleRow> list(ScheduleFilter filter, String sortProperty, boolean ascending) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        appendFilters(where, params, filter);
        String column = SORT_COLUMNS.getOrDefault(sortProperty, "t.due_date");
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email FROM (" + UNION + ") t "
                + "JOIN users u ON u.id = t.account_user_id" + where
                + " ORDER BY " + column + (ascending ? " ASC" : " DESC") + ", t.ledger ASC, t.schedule_id ASC";
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
    }

    private static void appendFilters(StringBuilder where, MapSqlParameterSource params, ScheduleFilter filter) {
        if (filter.ledger() != null && !filter.ledger().isBlank()) {
            where.append(" AND t.ledger = :ledger");
            params.addValue("ledger", filter.ledger().trim().toUpperCase());
        }
        if (filter.accountUserId() != null) {
            where.append(" AND t.account_user_id = :accountUserId");
            params.addValue("accountUserId", filter.accountUserId());
        }
        if (filter.recordId() != null) {
            where.append(" AND t.record_id = :recordId");
            params.addValue("recordId", filter.recordId());
        }
        if (filter.status() != null) {
            where.append(" AND t.payment_status = :status");
            params.addValue("status", filter.status().name());
        }
        if (filter.from() != null) {
            where.append(" AND t.due_date >= :fromDate");
            params.addValue("fromDate", filter.from());
        }
        if (filter.to() != null) {
            where.append(" AND t.due_date <= :toDate");
            params.addValue("toDate", filter.to());
        }
        if (filter.q() != null && !filter.q().isBlank()) {
            String q = filter.q().trim();
            String like = "%" + q.toLowerCase() + "%";
            where.append(" AND (LOWER(u.full_name) LIKE :qLike OR LOWER(u.email) LIKE :qLike OR LOWER(u.full_name) LIKE :qLikeRaw")
                    .append(" OR UPPER(CONCAT(CASE WHEN t.ledger = 'PROVIDER' THEN 'FR-' ELSE 'FD-' END, LPAD(t.record_id, 6, '0'))) LIKE :qRef")
                    .append(" OR CAST(t.record_id AS CHAR) = :qExact)");
            params.addValue("qLike", like);
            params.addValue("qLikeRaw", "%" + q + "%");
            params.addValue("qRef", "%" + q.toUpperCase() + "%");
            params.addValue("qExact", q);
        }
    }

    private static ScheduleRow mapRow(ResultSet rs, LocalDate today) throws SQLException {
        String ledger = rs.getString("ledger");
        long recordId = rs.getLong("record_id");
        String reference = "PROVIDER".equals(ledger) ? References.fundsReceived(recordId) : References.fundsDisbursed(recordId);
        SchedulePaymentStatus status = SchedulePaymentStatus.valueOf(rs.getString("payment_status"));
        LocalDate dueDate = rs.getObject("due_date", LocalDate.class);
        BigDecimal remaining = rs.getBigDecimal("remaining_amount");
        long daysOverdue = 0;
        if (remaining != null && remaining.signum() > 0 && dueDate.isBefore(today)) {
            daysOverdue = ChronoUnit.DAYS.between(dueDate, today);
        }
        return new ScheduleRow(ledger, rs.getLong("schedule_id"), recordId, reference,
                rs.getLong("account_user_id"), rs.getString("account_name"), rs.getString("account_email"),
                rs.getString("record_status"), rs.getInt("schedule_version"), rs.getInt("installment_number"), dueDate,
                rs.getBigDecimal("opening_principal"), rs.getBigDecimal("scheduled_amount"),
                rs.getBigDecimal("principal_component"), rs.getBigDecimal("accrued_amount_component"),
                rs.getBigDecimal("closing_principal"), rs.getBigDecimal("paid_amount"), remaining,
                status, daysOverdue);
    }

    /** Unpaid installments of one ledger due within [from, to] across all accounts; used by the due-reminder job. */
    public List<ScheduleRow> dueForReminder(String ledger, LocalDate from, LocalDate to) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        params.addValue("ledger", ledger);
        params.addValue("fromDate", from);
        params.addValue("toDate", to);
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email FROM (" + UNION + ") t "
                + "JOIN users u ON u.id = t.account_user_id "
                + "WHERE t.ledger = :ledger AND t.remaining_amount > 0 "
                + "AND t.record_status = 'ACTIVE' AND t.due_date BETWEEN :fromDate AND :toDate "
                + "ORDER BY t.due_date ASC, t.installment_number ASC";
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
    }

    /** Convenience for portal dashboards: earliest unpaid installments of one account. */
    public List<ScheduleRow> upcomingForAccount(String ledger, Long accountUserId, int limit) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        params.addValue("ledger", ledger);
        params.addValue("accountUserId", accountUserId);
        params.addValue("limit", limit);
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email FROM (" + UNION + ") t "
                + "JOIN users u ON u.id = t.account_user_id "
                + "WHERE t.ledger = :ledger AND t.account_user_id = :accountUserId AND t.remaining_amount > 0 "
                + "ORDER BY t.due_date ASC, t.installment_number ASC, t.schedule_id ASC LIMIT :limit";
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
    }

    /** Convenience for the admin dashboard: earliest unpaid installments across both ledgers. */
    public List<ScheduleRow> upcomingAcrossLedgers(int limit) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        params.addValue("limit", limit);
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email FROM (" + UNION + ") t "
                + "JOIN users u ON u.id = t.account_user_id "
                + "WHERE t.remaining_amount > 0 "
                + "ORDER BY t.due_date ASC, t.installment_number ASC, t.ledger ASC, t.schedule_id ASC LIMIT :limit";
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
    }

    public List<ScheduleRow> overdueAcrossLedgers(int limit) {
        LocalDate today = com.lendbridge.common.Times.today();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("today", today);
        params.addValue("limit", limit);
        String sql = "SELECT t.*, u.full_name AS account_name, u.email AS account_email FROM (" + UNION + ") t "
                + "JOIN users u ON u.id = t.account_user_id "
                + "WHERE t.remaining_amount > 0 AND t.due_date < :today "
                + "ORDER BY t.due_date ASC, t.ledger ASC, t.schedule_id ASC LIMIT :limit";
        return jdbc.query(sql, params, (rs, rowNum) -> mapRow(rs, today));
    }

    /** Sortable columns exposed by the schedule listing endpoints. */
    public static Map<String, String> sortableColumns() {
        return new LinkedHashMap<>(SORT_COLUMNS);
    }
}
