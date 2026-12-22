package com.lendbridge.job;

import com.lendbridge.common.Money;
import com.lendbridge.common.Times;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.invitation.InvitationService;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.providerschedule.ProviderDueScheduleRepository;
import com.lendbridge.recipientschedule.RecipientDueScheduleRepository;
import com.lendbridge.schedule.ScheduleQueryRepository;
import com.lendbridge.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Background maintenance jobs:
 *  - expiry of overdue invitations,
 *  - daily refresh of stored schedule payment statuses (UPCOMING / DUE / PARTIALLY_PAID / PAID / OVERDUE),
 *  - due-soon reminders (once per installment, deduplicated in the notifications table).
 *
 * Scheduling itself is enabled by SchedulingConfig and can be switched off in tests with
 * lendbridge.scheduling.enabled=false.
 */
@Component
public class ScheduledJobs {

    private static final Logger log = LoggerFactory.getLogger(ScheduledJobs.class);

    private final InvitationService invitationService;
    private final ProviderDueScheduleRepository providerScheduleRepository;
    private final RecipientDueScheduleRepository recipientScheduleRepository;
    private final ScheduleQueryRepository scheduleQueryRepository;
    private final NotificationService notificationService;
    private final SettingsService settingsService;

    public ScheduledJobs(InvitationService invitationService, ProviderDueScheduleRepository providerScheduleRepository,
                         RecipientDueScheduleRepository recipientScheduleRepository, ScheduleQueryRepository scheduleQueryRepository,
                         NotificationService notificationService, SettingsService settingsService) {
        this.invitationService = invitationService;
        this.providerScheduleRepository = providerScheduleRepository;
        this.recipientScheduleRepository = recipientScheduleRepository;
        this.scheduleQueryRepository = scheduleQueryRepository;
        this.notificationService = notificationService;
        this.settingsService = settingsService;
    }

    @Scheduled(cron = "${lendbridge.scheduling.status-refresh-cron:0 5 0 * * *}")
    @Transactional
    public void dailyMaintenance() {
        int expiredInvitations = invitationService.expireOverdue();
        int updated = refreshScheduleStatuses();
        log.info("Daily maintenance completed: {} invitations expired, {} schedule installments refreshed", expiredInvitations, updated);
    }

    @Scheduled(cron = "${lendbridge.scheduling.due-reminder-cron:0 0 8 * * *}")
    @Transactional
    public void dueReminders() {
        int created = sendDueReminders();
        log.info("Due reminder job completed: {} notifications created", created);
    }

    /** Refreshes stored payment_status on every installment of both ledgers. Returns number of rows updated. */
    @Transactional
    public int refreshScheduleStatuses() {
        LocalDate today = Times.today();
        LocalDateTime now = Times.now();
        int updated = 0;
        updated += providerScheduleRepository.markOverdue(SchedulePaymentStatus.OVERDUE, today, now);
        updated += recipientScheduleRepository.markOverdue(SchedulePaymentStatus.OVERDUE, today, now);
        updated += providerScheduleRepository.markPartiallyPaid(SchedulePaymentStatus.PARTIALLY_PAID, today, now);
        updated += recipientScheduleRepository.markPartiallyPaid(SchedulePaymentStatus.PARTIALLY_PAID, today, now);
        updated += providerScheduleRepository.markDue(SchedulePaymentStatus.DUE, today, now);
        updated += recipientScheduleRepository.markDue(SchedulePaymentStatus.DUE, today, now);
        updated += providerScheduleRepository.markUpcoming(SchedulePaymentStatus.UPCOMING, today, now);
        updated += recipientScheduleRepository.markUpcoming(SchedulePaymentStatus.UPCOMING, today, now);
        return updated;
    }

    /** Creates at most one reminder notification per user and installment. Returns number of notifications created. */
    @Transactional
    public int sendDueReminders() {
        LocalDate today = Times.today();
        LocalDate until = today.plusDays(Math.max(settingsService.dueReminderDays(), 0));
        int created = 0;
        for (String ledger : List.of("PROVIDER", "RECIPIENT")) {
            boolean provider = "PROVIDER".equals(ledger);
            for (ScheduleQueryRepository.ScheduleRow row : scheduleQueryRepository.dueForReminder(ledger, today, until)) {
                String dedupeKey = "due:" + ledger + ":" + row.scheduleId() + ":" + row.installmentNumber();
                boolean dueToday = row.dueDate().isEqual(today);
                String title = dueToday ? "Installment due today" : "Upcoming installment due";
                String amount = Money.nz(row.remainingAmount()).toPlainString();
                String message = provider
                        ? "Installment " + row.installmentNumber() + " of funds received " + row.recordReference()
                        + " (" + amount + ") is due on " + row.dueDate() + "."
                        : "Installment " + row.installmentNumber() + " of funds disbursed " + row.recordReference()
                        + " (" + amount + ") is due on " + row.dueDate() + ". Please ensure timely payment.";
                boolean inserted = notificationService.notify(row.accountUserId(), NotificationType.UPCOMING_DUE, title, message,
                        provider ? "FUNDS_RECEIVED" : "FUNDS_DISBURSED", row.recordId(), dedupeKey);
                if (inserted) {
                    created++;
                }
            }
        }
        return created;
    }
}
