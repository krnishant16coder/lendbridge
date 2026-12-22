package com.lendbridge.fundsdisbursed;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Money;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.References;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.CalculationMethod;
import com.lendbridge.finance.FinancialCalculator;
import com.lendbridge.finance.GeneratedInstallment;
import com.lendbridge.finance.SchedulePaymentStatus;
import com.lendbridge.fundsdisbursed.FundsDisbursedDtos.FundsDisbursedResponse;
import com.lendbridge.fundsdisbursed.FundsDisbursedDtos.InstallmentResponse;
import com.lendbridge.fundsdisbursed.FundsDisbursedDtos.SaveFundsDisbursedRequest;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.recipientschedule.RecipientDueSchedule;
import com.lendbridge.recipientschedule.RecipientDueScheduleRepository;
import com.lendbridge.role.RoleName;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class FundsDisbursedService {

    private final FundsDisbursedRepository repository;
    private final RecipientDueScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public FundsDisbursedService(FundsDisbursedRepository repository, RecipientDueScheduleRepository scheduleRepository,
                                 UserRepository userRepository, AuditService auditService,
                                 NotificationService notificationService) {
        this.repository = repository;
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public FundsDisbursedResponse create(SaveFundsDisbursedRequest request, AuthUser actor) {
        Validated validated = validate(request);
        FundsDisbursed record = new FundsDisbursed(validated.recipient().getId(), Money.scale(request.amountDisbursed()),
                request.disbursementDate(), request.annualRate(), request.tenureMonths(), request.firstDueDate(),
                request.calculationMethod(), trimToNull(request.remarks()), actor.id());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_DISBURSED_CREATED, "FUNDS_DISBURSED", record.getId(),
                "Created draft funds disbursed " + References.fundsDisbursed(record.getId()) + " for " + validated.recipient().getEmail(),
                Map.of("amount", record.getAmountDisbursed().toPlainString(), "annualRate", record.getAnnualRate().toPlainString(),
                        "tenureMonths", record.getTenureMonths(), "recipientUserId", validated.recipient().getId()));
        return toResponse(record, validated.recipient(), actorName(actor.id()), List.of());
    }

    @Transactional
    public FundsDisbursedResponse updateDraft(Long id, SaveFundsDisbursedRequest request, AuthUser actor) {
        FundsDisbursed record = lockRecord(id);
        requireDraft(record, "edited");
        Validated validated = validate(request);
        record.applyDraftChanges(validated.recipient().getId(), Money.scale(request.amountDisbursed()), request.disbursementDate(),
                request.annualRate(), request.tenureMonths(), request.firstDueDate(), request.calculationMethod(), trimToNull(request.remarks()));
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_DISBURSED_CREATED, "FUNDS_DISBURSED", record.getId(),
                "Updated draft funds disbursed " + References.fundsDisbursed(record.getId()),
                Map.of("amount", record.getAmountDisbursed().toPlainString(), "recipientUserId", validated.recipient().getId()));
        return toResponse(record, validated.recipient(), actorName(actor.id()), List.of());
    }

    @Transactional
    public FundsDisbursedResponse post(Long id, AuthUser actor) {
        FundsDisbursed record = lockRecord(id);
        requireDraft(record, "posted");
        User recipient = userRepository.findById(record.getRecipientUserId())
                .orElseThrow(() -> ApiException.unprocessable("RECIPIENT_NOT_FOUND", "The recipient of this record no longer exists."));
        if (recipient.getRole().getName() != RoleName.FUNDS_RECIPIENT) {
            throw ApiException.unprocessable("RECIPIENT_INVALID", "The selected user is not a Funds Recipient.");
        }
        if (recipient.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.unprocessable("RECIPIENT_INACTIVE", "Records cannot be posted for an inactive recipient.");
        }
        List<GeneratedInstallment> generated;
        try {
            generated = FinancialCalculator.generateSchedule(record.getAmountDisbursed(), record.getAnnualRate(),
                    record.getTenureMonths(), record.getFirstDueDate());
        } catch (RuntimeException ex) {
            throw ApiException.unprocessable("SCHEDULE_GENERATION_FAILED", "The repayment schedule could not be generated: " + ex.getMessage());
        }
        LocalDate today = Times.today();
        List<RecipientDueSchedule> schedule = new ArrayList<>(generated.size());
        for (GeneratedInstallment g : generated) {
            SchedulePaymentStatus status = SchedulePaymentStatus.derive(g.scheduledAmount(), BigDecimal.ZERO, g.dueDate(), today);
            schedule.add(new RecipientDueSchedule(record.getId(), record.getScheduleVersion(), g.installmentNumber(), g.dueDate(),
                    g.openingPrincipal(), g.scheduledAmount(), g.principalComponent(), g.accruedAmountComponent(),
                    g.closingPrincipal(), status));
        }
        scheduleRepository.saveAll(schedule);
        record.markActive(actor.id(), Times.now());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_DISBURSED_POSTED, "FUNDS_DISBURSED", record.getId(),
                "Posted funds disbursed " + References.fundsDisbursed(record.getId()) + " and generated " + schedule.size() + " installments",
                Map.of("amount", record.getAmountDisbursed().toPlainString(), "installments", schedule.size(),
                        "firstDueDate", record.getFirstDueDate().toString()));
        notificationService.notify(recipient.getId(), NotificationType.FINANCIAL_RECORD_ACTIVATED, "Funds disbursed record activated",
                "A funds disbursed record (" + References.fundsDisbursed(record.getId()) + ") for " + record.getAmountDisbursed().toPlainString()
                        + " has been activated. First due date: " + record.getFirstDueDate() + ".",
                "FUNDS_DISBURSED", record.getId());
        return toResponse(record, recipient, actorName(actor.id()), schedule);
    }

    @Transactional
    public FundsDisbursedResponse cancel(Long id, AuthUser actor) {
        FundsDisbursed record = lockRecord(id);
        if (record.getStatus() != FundsDisbursedStatus.DRAFT) {
            throw ApiException.unprocessable("RECORD_NOT_CANCELLABLE",
                    "Only draft records can be cancelled. Posted records are immutable; current status: " + record.getStatus() + ".");
        }
        record.markCancelled(actor.id(), Times.now());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_DISBURSED_CANCELLED, "FUNDS_DISBURSED", record.getId(),
                "Cancelled draft funds disbursed " + References.fundsDisbursed(record.getId()));
        return toResponse(record, userRepository.findById(record.getRecipientUserId()).orElse(null), actorName(actor.id()), List.of());
    }

    @Transactional(readOnly = true)
    public FundsDisbursedResponse get(Long id) {
        FundsDisbursed record = repository.findById(id)
                .orElseThrow(() -> ApiException.notFound("FUNDS_DISBURSED_NOT_FOUND", "Funds disbursed record not found."));
        return loadResponse(record);
    }

    @Transactional(readOnly = true)
    public PageResponse<FundsDisbursedResponse> list(FundsDisbursedStatus status, Long recipientUserId, LocalDate from, LocalDate to, Pageable pageable) {
        Specification<FundsDisbursed> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (recipientUserId != null) predicates.add(cb.equal(root.get("recipientUserId"), recipientUserId));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("disbursementDate"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("disbursementDate"), to));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<FundsDisbursed> page = repository.findAll(spec, pageable);
        return PageResponse.of(page, this::loadResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<FundsDisbursedResponse> listForRecipient(Long recipientId, FundsDisbursedStatus status, Pageable pageable) {
        return list(status, recipientId, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public List<RecipientDueSchedule> scheduleOf(FundsDisbursed record) {
        return scheduleRepository.findByFundsDisbursedIdAndScheduleVersionOrderByInstallmentNumberAsc(record.getId(), record.getScheduleVersion());
    }

    // ------------------------------------------------------------------ helpers

    private FundsDisbursed lockRecord(Long id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> ApiException.notFound("FUNDS_DISBURSED_NOT_FOUND", "Funds disbursed record not found."));
    }

    private void requireDraft(FundsDisbursed record, String action) {
        if (record.getStatus() != FundsDisbursedStatus.DRAFT) {
            throw ApiException.unprocessable("RECORD_NOT_EDITABLE",
                    "The record cannot be " + action + " because it is " + record.getStatus() + ". Only DRAFT records may be "
                            + action + "; posted financial terms are immutable.");
        }
    }

    private record Validated(User recipient) {
    }

    private Validated validate(SaveFundsDisbursedRequest request) {
        User recipient = userRepository.findById(request.recipientUserId())
                .orElseThrow(() -> ApiException.field("recipientUserId", "Selected recipient was not found."));
        if (recipient.getRole().getName() != RoleName.FUNDS_RECIPIENT) {
            throw ApiException.field("recipientUserId", "Selected user is not a Funds Recipient.");
        }
        if (recipient.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.field("recipientUserId", "Selected recipient is inactive.");
        }
        if (request.calculationMethod() != CalculationMethod.REDUCING_BALANCE) {
            throw ApiException.field("calculationMethod", "Only REDUCING_BALANCE is supported.");
        }
        if (!Money.hasAtMostTwoDecimals(request.amountDisbursed())) {
            throw ApiException.field("amountDisbursed", "Amount disbursed must have at most 2 decimal places.");
        }
        if (!request.firstDueDate().isAfter(request.disbursementDate())) {
            throw ApiException.field("firstDueDate", "First due date must be after the disbursement date.");
        }
        if (request.annualRate().stripTrailingZeros().scale() > 4) {
            throw ApiException.field("annualRate", "Annual rate must have at most 4 decimal places.");
        }
        return new Validated(recipient);
    }

    private FundsDisbursedResponse loadResponse(FundsDisbursed record) {
        User recipient = userRepository.findById(record.getRecipientUserId()).orElse(null);
        boolean posted = record.getStatus() == FundsDisbursedStatus.ACTIVE || record.getStatus() == FundsDisbursedStatus.COMPLETED;
        List<RecipientDueSchedule> schedule = posted ? scheduleOf(record) : List.of();
        return toResponse(record, recipient, actorName(record.getCreatedBy()), schedule);
    }

    public static InstallmentResponse toInstallment(RecipientDueSchedule s, LocalDate today) {
        SchedulePaymentStatus derived = SchedulePaymentStatus.derive(s.getScheduledAmount(), s.getPaidAmount(), s.getDueDate(), today);
        return new InstallmentResponse(s.getInstallmentNumber(), s.getDueDate(), s.getOpeningPrincipal(), s.getScheduledAmount(),
                s.getPrincipalComponent(), s.getAccruedAmountComponent(), s.getClosingPrincipal(), s.getPaidAmount(),
                s.getRemainingAmount(), derived);
    }

    private FundsDisbursedResponse toResponse(FundsDisbursed record, User recipient, String createdByName, List<RecipientDueSchedule> schedule) {
        LocalDate today = Times.today();
        List<InstallmentResponse> installments = schedule.stream().map(s -> toInstallment(s, today)).toList();
        BigDecimal totalScheduled = null;
        BigDecimal totalPaid = null;
        BigDecimal outstanding = null;
        if (!installments.isEmpty()) {
            totalScheduled = installments.stream().map(InstallmentResponse::scheduledAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            totalPaid = installments.stream().map(InstallmentResponse::paidAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            outstanding = installments.stream().map(InstallmentResponse::remainingAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        return new FundsDisbursedResponse(record.getId(), References.fundsDisbursed(record.getId()), record.getRecipientUserId(),
                recipient != null ? recipient.getFullName() : null, recipient != null ? recipient.getEmail() : null,
                Money.nz(record.getAmountDisbursed()), record.getDisbursementDate(), record.getAnnualRate(), record.getTenureMonths(),
                record.getFirstDueDate(), record.getCalculationMethod(), record.getStatus(), record.getRemarks(),
                record.getScheduleVersion(), createdByName, record.getCreatedAt(), record.getPostedAt(), record.getCancelledAt(),
                totalScheduled, totalPaid, outstanding, installments);
    }

    private String actorName(Long userId) {
        if (userId == null) return null;
        return userRepository.findById(userId).map(User::getFullName).orElse(null);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
