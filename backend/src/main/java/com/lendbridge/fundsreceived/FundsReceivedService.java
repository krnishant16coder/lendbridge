package com.lendbridge.fundsreceived;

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
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.providerschedule.ProviderDueSchedule;
import com.lendbridge.providerschedule.ProviderDueScheduleRepository;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.lendbridge.fundsreceived.FundsReceivedDtos.FundsReceivedResponse;
import com.lendbridge.fundsreceived.FundsReceivedDtos.InstallmentResponse;
import com.lendbridge.fundsreceived.FundsReceivedDtos.SaveFundsReceivedRequest;

@Service
public class FundsReceivedService {

    private final FundsReceivedRepository repository;
    private final ProviderDueScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public FundsReceivedService(FundsReceivedRepository repository, ProviderDueScheduleRepository scheduleRepository,
                                UserRepository userRepository, AuditService auditService,
                                NotificationService notificationService) {
        this.repository = repository;
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public FundsReceivedResponse create(SaveFundsReceivedRequest request, AuthUser actor) {
        Validated validated = validate(request);
        FundsReceived record = new FundsReceived(validated.provider().getId(), Money.scale(request.amountProvided()),
                request.dateReceived(), request.annualRate().stripTrailingZeros().scale() < 0 ? request.annualRate().setScale(0) : request.annualRate(),
                request.tenureMonths(), request.firstDueDate(), request.calculationMethod(), trimToNull(request.remarks()), actor.id());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_RECEIVED_CREATED, "FUNDS_RECEIVED", record.getId(),
                "Created draft funds received " + References.fundsReceived(record.getId()) + " for " + validated.provider().getEmail(),
                Map.of("amount", record.getAmountProvided().toPlainString(), "annualRate", record.getAnnualRate().toPlainString(),
                        "tenureMonths", record.getTenureMonths(), "providerUserId", validated.provider().getId()));
        return toResponse(record, validated.provider(), actorName(actor.id()), List.of());
    }

    @Transactional
    public FundsReceivedResponse updateDraft(Long id, SaveFundsReceivedRequest request, AuthUser actor) {
        FundsReceived record = lockRecord(id);
        requireDraft(record, "edited");
        Validated validated = validate(request);
        record.applyDraftChanges(validated.provider().getId(), Money.scale(request.amountProvided()), request.dateReceived(),
                request.annualRate(), request.tenureMonths(), request.firstDueDate(), request.calculationMethod(), trimToNull(request.remarks()));
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_RECEIVED_CREATED, "FUNDS_RECEIVED", record.getId(),
                "Updated draft funds received " + References.fundsReceived(record.getId()),
                Map.of("amount", record.getAmountProvided().toPlainString(), "providerUserId", validated.provider().getId()));
        return toResponse(record, validated.provider(), actorName(actor.id()), List.of());
    }

    @Transactional
    public FundsReceivedResponse post(Long id, AuthUser actor) {
        FundsReceived record = lockRecord(id);
        requireDraft(record, "posted");
        User provider = userRepository.findById(record.getProviderUserId())
                .orElseThrow(() -> ApiException.unprocessable("PROVIDER_NOT_FOUND", "The provider of this record no longer exists."));
        if (provider.getRole().getName() != RoleName.FUNDS_PROVIDER) {
            throw ApiException.unprocessable("PROVIDER_INVALID", "The selected user is not a Funds Provider.");
        }
        if (provider.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.unprocessable("PROVIDER_INACTIVE", "Records cannot be posted for an inactive provider.");
        }
        List<GeneratedInstallment> generated;
        try {
            generated = FinancialCalculator.generateSchedule(record.getAmountProvided(), record.getAnnualRate(),
                    record.getTenureMonths(), record.getFirstDueDate());
        } catch (RuntimeException ex) {
            throw ApiException.unprocessable("SCHEDULE_GENERATION_FAILED", "The repayment schedule could not be generated: " + ex.getMessage());
        }
        LocalDate today = Times.today();
        List<ProviderDueSchedule> schedule = new ArrayList<>(generated.size());
        for (GeneratedInstallment g : generated) {
            SchedulePaymentStatus status = SchedulePaymentStatus.derive(g.scheduledAmount(), BigDecimal.ZERO, g.dueDate(), today);
            schedule.add(new ProviderDueSchedule(record.getId(), record.getScheduleVersion(), g.installmentNumber(), g.dueDate(),
                    g.openingPrincipal(), g.scheduledAmount(), g.principalComponent(), g.accruedAmountComponent(),
                    g.closingPrincipal(), status));
        }
        scheduleRepository.saveAll(schedule);
        record.markActive(actor.id(), Times.now());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_RECEIVED_POSTED, "FUNDS_RECEIVED", record.getId(),
                "Posted funds received " + References.fundsReceived(record.getId()) + " and generated " + schedule.size() + " installments",
                Map.of("amount", record.getAmountProvided().toPlainString(), "installments", schedule.size(),
                        "firstDueDate", record.getFirstDueDate().toString()));
        notificationService.notify(provider.getId(), NotificationType.FINANCIAL_RECORD_ACTIVATED, "Funds received record activated",
                "A funds received record (" + References.fundsReceived(record.getId()) + ") for " + record.getAmountProvided().toPlainString()
                        + " has been activated. First due date: " + record.getFirstDueDate() + ".",
                "FUNDS_RECEIVED", record.getId());
        return toResponse(record, provider, actorName(actor.id()), schedule);
    }

    @Transactional
    public FundsReceivedResponse cancel(Long id, AuthUser actor) {
        FundsReceived record = lockRecord(id);
        if (record.getStatus() != FundsReceivedStatus.DRAFT) {
            throw ApiException.unprocessable("RECORD_NOT_CANCELLABLE",
                    "Only draft records can be cancelled. Posted records are immutable; current status: " + record.getStatus() + ".");
        }
        record.markCancelled(actor.id(), Times.now());
        repository.save(record);
        auditService.log(actor, AuditAction.FUNDS_RECEIVED_CANCELLED, "FUNDS_RECEIVED", record.getId(),
                "Cancelled draft funds received " + References.fundsReceived(record.getId()));
        return toResponse(record, userRepository.findById(record.getProviderUserId()).orElse(null), actorName(actor.id()), List.of());
    }

    @Transactional(readOnly = true)
    public FundsReceivedResponse get(Long id) {
        FundsReceived record = repository.findById(id)
                .orElseThrow(() -> ApiException.notFound("FUNDS_RECEIVED_NOT_FOUND", "Funds received record not found."));
        return loadResponse(record);
    }

    @Transactional(readOnly = true)
    public PageResponse<FundsReceivedResponse> list(FundsReceivedStatus status, Long providerUserId, LocalDate from, LocalDate to, Pageable pageable) {
        Specification<FundsReceived> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (providerUserId != null) predicates.add(cb.equal(root.get("providerUserId"), providerUserId));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("dateReceived"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("dateReceived"), to));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<FundsReceived> page = repository.findAll(spec, pageable);
        return PageResponse.of(page, this::loadResponseForList);
    }

    @Transactional(readOnly = true)
    public PageResponse<FundsReceivedResponse> listForProvider(Long providerId, FundsReceivedStatus status, Pageable pageable) {
        return list(status, providerId, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public List<FundsReceived> findActiveOrCompletedForProvider(Long providerId) {
        return repository.findByProviderAndStatuses(providerId, List.of(FundsReceivedStatus.ACTIVE, FundsReceivedStatus.COMPLETED));
    }

    @Transactional(readOnly = true)
    public List<ProviderDueSchedule> scheduleOf(FundsReceived record) {
        return scheduleRepository.findByFundsReceivedIdAndScheduleVersionOrderByInstallmentNumberAsc(record.getId(), record.getScheduleVersion());
    }

    // ------------------------------------------------------------------ helpers

    private FundsReceived lockRecord(Long id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> ApiException.notFound("FUNDS_RECEIVED_NOT_FOUND", "Funds received record not found."));
    }

    private void requireDraft(FundsReceived record, String action) {
        if (record.getStatus() != FundsReceivedStatus.DRAFT) {
            throw ApiException.unprocessable("RECORD_NOT_EDITABLE",
                    "The record cannot be " + action + " because it is " + record.getStatus() + ". Only DRAFT records may be "
                            + action + "; posted financial terms are immutable.");
        }
    }

    private record Validated(User provider) {
    }

    private Validated validate(SaveFundsReceivedRequest request) {
        User provider = userRepository.findById(request.providerUserId())
                .orElseThrow(() -> ApiException.field("providerUserId", "Selected provider was not found."));
        if (provider.getRole().getName() != RoleName.FUNDS_PROVIDER) {
            throw ApiException.field("providerUserId", "Selected user is not a Funds Provider.");
        }
        if (provider.getStatus() != UserStatus.ACTIVE) {
            throw ApiException.field("providerUserId", "Selected provider is inactive.");
        }
        if (request.calculationMethod() != CalculationMethod.REDUCING_BALANCE) {
            throw ApiException.field("calculationMethod", "Only REDUCING_BALANCE is supported.");
        }
        if (!Money.hasAtMostTwoDecimals(request.amountProvided())) {
            throw ApiException.field("amountProvided", "Amount provided must have at most 2 decimal places.");
        }
        if (!request.firstDueDate().isAfter(request.dateReceived())) {
            throw ApiException.field("firstDueDate", "First due date must be after the date received.");
        }
        if (request.annualRate().stripTrailingZeros().scale() > 4) {
            throw ApiException.field("annualRate", "Annual rate must have at most 4 decimal places.");
        }
        return new Validated(provider);
    }

    private FundsReceivedResponse loadResponse(FundsReceived record) {
        User provider = userRepository.findById(record.getProviderUserId()).orElse(null);
        List<ProviderDueSchedule> schedule = isPosted(record) ? scheduleOf(record) : List.of();
        return toResponse(record, provider, actorName(record.getCreatedBy()), schedule);
    }

    private FundsReceivedResponse loadResponseForList(FundsReceived record) {
        return loadResponse(record);
    }

    private static boolean isPosted(FundsReceived record) {
        return record.getStatus() == FundsReceivedStatus.ACTIVE || record.getStatus() == FundsReceivedStatus.COMPLETED;
    }

    public static InstallmentResponse toInstallment(ProviderDueSchedule s, LocalDate today) {
        SchedulePaymentStatus derived = SchedulePaymentStatus.derive(s.getScheduledAmount(), s.getPaidAmount(), s.getDueDate(), today);
        return new InstallmentResponse(s.getInstallmentNumber(), s.getDueDate(), s.getOpeningPrincipal(), s.getScheduledAmount(),
                s.getPrincipalComponent(), s.getAccruedAmountComponent(), s.getClosingPrincipal(), s.getPaidAmount(),
                s.getRemainingAmount(), derived);
    }

    private FundsReceivedResponse toResponse(FundsReceived record, User provider, String createdByName, List<ProviderDueSchedule> schedule) {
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
        return new FundsReceivedResponse(record.getId(), References.fundsReceived(record.getId()), record.getProviderUserId(),
                provider != null ? provider.getFullName() : null, provider != null ? provider.getEmail() : null,
                Money.nz(record.getAmountProvided()), record.getDateReceived(), record.getAnnualRate(), record.getTenureMonths(),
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

    @SuppressWarnings("unused")
    private Map<Long, String> names(Collection<Long> ids) {
        Map<Long, String> map = new HashMap<>();
        userRepository.findAllById(ids.stream().filter(Objects::nonNull).distinct().toList())
                .forEach(u -> map.put(u.getId(), u.getFullName()));
        return map;
    }
}
