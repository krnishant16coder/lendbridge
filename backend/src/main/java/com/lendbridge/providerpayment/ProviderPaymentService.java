package com.lendbridge.providerpayment;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Money;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.References;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.AllocationEngine;
import com.lendbridge.fundsreceived.FundsReceived;
import com.lendbridge.fundsreceived.FundsReceivedRepository;
import com.lendbridge.fundsreceived.FundsReceivedStatus;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.providerpayment.ProviderPaymentDtos.AllocationResponse;
import com.lendbridge.providerpayment.ProviderPaymentDtos.ProviderPaymentResponse;
import com.lendbridge.providerpayment.ProviderPaymentDtos.RecordProviderPaymentRequest;
import com.lendbridge.providerschedule.ProviderDueSchedule;
import com.lendbridge.providerschedule.ProviderDueScheduleRepository;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ProviderPaymentService {

    private final ProviderPaymentRepository paymentRepository;
    private final ProviderPaymentAllocationRepository allocationRepository;
    private final FundsReceivedRepository fundsReceivedRepository;
    private final ProviderDueScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public ProviderPaymentService(ProviderPaymentRepository paymentRepository,
                                  ProviderPaymentAllocationRepository allocationRepository,
                                  FundsReceivedRepository fundsReceivedRepository,
                                  ProviderDueScheduleRepository scheduleRepository,
                                  UserRepository userRepository, AuditService auditService,
                                  NotificationService notificationService) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.fundsReceivedRepository = fundsReceivedRepository;
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public ProviderPaymentResponse record(RecordProviderPaymentRequest request, AuthUser actor) {
        if (!Money.hasAtMostTwoDecimals(request.amount())) {
            throw ApiException.field("amount", "Amount must have at most 2 decimal places.");
        }
        LocalDate today = Times.today();
        // Lock the record first: all payment postings for a record are serialized.
        FundsReceived record = fundsReceivedRepository.findByIdForUpdate(request.fundsReceivedId())
                .orElseThrow(() -> ApiException.notFound("FUNDS_RECEIVED_NOT_FOUND", "Funds received record not found."));
        if (record.getStatus() == FundsReceivedStatus.DRAFT || record.getStatus() == FundsReceivedStatus.CANCELLED) {
            throw ApiException.unprocessable("RECORD_NOT_ACTIVE", "Payments can only be recorded against posted records. Current status: " + record.getStatus() + ".");
        }
        if (record.getStatus() == FundsReceivedStatus.COMPLETED) {
            throw ApiException.unprocessable("RECORD_COMPLETED", "This record is fully settled; no further payments can be recorded.");
        }
        if (request.paymentDate().isBefore(record.getDateReceived())) {
            throw ApiException.field("paymentDate", "Payment date cannot be before the funds were received (" + record.getDateReceived() + ").");
        }

        List<ProviderDueSchedule> schedule = scheduleRepository.findForUpdate(record.getId(), record.getScheduleVersion());
        List<AllocationEngine.Target> targets = schedule.stream()
                .map(s -> new AllocationEngine.Target(s.getId(), s.getInstallmentNumber(), s.getRemainingAmount()))
                .toList();
        List<AllocationEngine.Allocation> allocations;
        try {
            allocations = AllocationEngine.allocate(Money.scale(request.amount()), targets);
        } catch (AllocationEngine.ExceedsOutstandingException ex) {
            throw ApiException.unprocessable("PAYMENT_EXCEEDS_OUTSTANDING",
                    "Payment amount exceeds the outstanding scheduled amount of " + Money.scale(ex.getOutstanding()).toPlainString() + " for this record.");
        }

        LocalDateTime now = Times.now();
        ProviderPayment payment = new ProviderPayment(record.getProviderUserId(), record.getId(), request.paymentDate(),
                Money.scale(request.amount()), trimToNull(request.reference()), request.method(), trimToNull(request.remarks()), actor.id(), now);
        paymentRepository.save(payment);

        Map<Long, ProviderDueSchedule> byId = schedule.stream().collect(Collectors.toMap(ProviderDueSchedule::getId, Function.identity()));
        List<ProviderPaymentAllocation> savedAllocations = new ArrayList<>();
        for (AllocationEngine.Allocation allocation : allocations) {
            ProviderDueSchedule line = byId.get(allocation.scheduleId());
            line.applyPayment(allocation.amount(), today);
            savedAllocations.add(allocationRepository.save(new ProviderPaymentAllocation(payment.getId(), line.getId(),
                    line.getInstallmentNumber(), allocation.amount(), now)));
        }
        scheduleRepository.saveAll(schedule);
        if (schedule.stream().allMatch(s -> s.getRemainingAmount().signum() == 0)) {
            record.markCompleted();
            fundsReceivedRepository.save(record);
        }

        String systemRef = References.providerPayment(payment.getId());
        auditService.log(actor, AuditAction.PROVIDER_PAYMENT_RECORDED, "PROVIDER_PAYMENT", payment.getId(),
                "Recorded provider payment " + systemRef + " of " + payment.getAmount().toPlainString() + " for funds received " + References.fundsReceived(record.getId()),
                Map.of("amount", payment.getAmount().toPlainString(), "fundsReceivedId", record.getId(),
                        "paymentDate", payment.getPaymentDate().toString(), "method", payment.getMethod().name(),
                        "allocations", savedAllocations.size()));
        notificationService.notify(record.getProviderUserId(), NotificationType.PAYMENT_RECORDED, "Payment recorded",
                "An amount returned to you of " + payment.getAmount().toPlainString() + " was recorded on " + payment.getPaymentDate()
                        + " against funds received " + References.fundsReceived(record.getId()) + ".",
                "PROVIDER_PAYMENT", payment.getId());
        return toResponse(payment, savedAllocations, names(List.of(payment.getProviderUserId(), payment.getCreatedBy())));
    }

    @Transactional
    public ProviderPaymentResponse reverse(Long paymentId, String reason, AuthUser actor) {
        String trimmedReason = reason == null ? "" : reason.trim();
        if (trimmedReason.isEmpty()) {
            throw ApiException.field("reason", "A reversal reason is required.");
        }
        if (trimmedReason.length() > 500) {
            throw ApiException.field("reason", "Reversal reason must be at most 500 characters.");
        }
        // Lock ordering: payment row first, then the record row.
        ProviderPayment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> ApiException.notFound("PROVIDER_PAYMENT_NOT_FOUND", "Provider payment not found."));
        if (payment.getStatus() == PaymentStatus.REVERSED) {
            throw ApiException.unprocessable("PAYMENT_ALREADY_REVERSED", "This payment has already been reversed.");
        }
        FundsReceived record = fundsReceivedRepository.findByIdForUpdate(payment.getFundsReceivedId())
                .orElseThrow(() -> ApiException.notFound("FUNDS_RECEIVED_NOT_FOUND", "Funds received record not found."));
        List<ProviderPaymentAllocation> allocations = allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(paymentId);
        List<ProviderDueSchedule> schedule = scheduleRepository.findForUpdate(record.getId(), record.getScheduleVersion());
        Map<Long, ProviderDueSchedule> byId = schedule.stream().collect(Collectors.toMap(ProviderDueSchedule::getId, Function.identity()));
        LocalDateTime now = Times.now();
        LocalDate today = Times.today();
        for (ProviderPaymentAllocation allocation : allocations) {
            if (allocation.isReversed()) {
                continue;
            }
            ProviderDueSchedule line = byId.get(allocation.getScheduleId());
            if (line == null) {
                throw new IllegalStateException("Allocation references a schedule row outside the current schedule version");
            }
            line.applyReversal(allocation.getAmountAllocated(), today);
            allocation.markReversed(now);
            allocationRepository.save(allocation);
        }
        scheduleRepository.saveAll(schedule);
        payment.markReversed(actor.id(), trimmedReason, now);
        paymentRepository.save(payment);
        if (record.getStatus() == FundsReceivedStatus.COMPLETED) {
            record.reopen();
            fundsReceivedRepository.save(record);
        }

        String systemRef = References.providerPayment(payment.getId());
        auditService.log(actor, AuditAction.PAYMENT_REVERSED, "PROVIDER_PAYMENT", payment.getId(),
                "Reversed provider payment " + systemRef + " of " + payment.getAmount().toPlainString() + " - reason: " + trimmedReason,
                Map.of("amount", payment.getAmount().toPlainString(), "fundsReceivedId", record.getId(),
                        "paymentDate", payment.getPaymentDate().toString(), "reason", trimmedReason));
        notificationService.notify(payment.getProviderUserId(), NotificationType.PAYMENT_REVERSED, "Payment reversed",
                "A previously recorded payment of " + payment.getAmount().toPlainString() + " against funds received "
                        + References.fundsReceived(record.getId()) + " was reversed. Reason: " + trimmedReason,
                "PROVIDER_PAYMENT", payment.getId());
        return toResponse(payment, allocations, names(List.of(payment.getProviderUserId(), payment.getCreatedBy(), actor.id())));
    }

    @Transactional(readOnly = true)
    public ProviderPaymentResponse get(Long id) {
        ProviderPayment payment = paymentRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("PROVIDER_PAYMENT_NOT_FOUND", "Provider payment not found."));
        return toResponse(payment, allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(id), null);
    }

    @Transactional(readOnly = true)
    public PageResponse<ProviderPaymentResponse> list(PaymentStatus status, Long providerUserId, Long fundsReceivedId,
                                                     LocalDate from, LocalDate to, Pageable pageable) {
        Specification<ProviderPayment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (providerUserId != null) predicates.add(cb.equal(root.get("providerUserId"), providerUserId));
            if (fundsReceivedId != null) predicates.add(cb.equal(root.get("fundsReceivedId"), fundsReceivedId));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("paymentDate"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("paymentDate"), to));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<ProviderPayment> page = paymentRepository.findAll(spec, pageable);
        Map<Long, String> names = namesFor(page.getContent());
        return PageResponse.of(page, payment -> toResponse(payment, allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(payment.getId()), names));
    }

    @Transactional(readOnly = true)
    public List<ProviderPayment> findPostedForProvider(Long providerId) {
        return paymentRepository.findByProvider(providerId);
    }

    private Map<Long, String> namesFor(List<ProviderPayment> payments) {
        Set<Long> ids = new HashSet<>();
        for (ProviderPayment p : payments) {
            ids.add(p.getProviderUserId());
            ids.add(p.getCreatedBy());
            if (p.getReversedBy() != null) ids.add(p.getReversedBy());
        }
        return names(ids.stream().toList());
    }

    private Map<Long, String> names(List<Long> ids) {
        List<Long> unique = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (unique.isEmpty()) return Map.of();
        Map<Long, String> result = new HashMap<>();
        for (User user : userRepository.findAllById(unique)) {
            result.put(user.getId(), user.getFullName());
        }
        return result;
    }

    private ProviderPaymentResponse toResponse(ProviderPayment payment, List<ProviderPaymentAllocation> allocations, Map<Long, String> knownNames) {
        Map<Long, String> names = knownNames;
        if (names == null || names.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            ids.add(payment.getProviderUserId());
            ids.add(payment.getCreatedBy());
            if (payment.getReversedBy() != null) ids.add(payment.getReversedBy());
            names = names(ids);
        }
        List<AllocationResponse> allocationResponses = allocations.stream()
                .map(a -> new AllocationResponse(a.getScheduleId(), a.getInstallmentNumber(), a.getAmountAllocated(), a.isReversed()))
                .toList();
        return new ProviderPaymentResponse(payment.getId(), References.providerPayment(payment.getId()), payment.getProviderUserId(),
                names.get(payment.getProviderUserId()), payment.getFundsReceivedId(), References.fundsReceived(payment.getFundsReceivedId()),
                payment.getPaymentDate(), Money.nz(payment.getAmount()), payment.getReference(), payment.getMethod(), payment.getRemarks(),
                payment.getStatus(), names.get(payment.getCreatedBy()), payment.getCreatedAt(),
                payment.getReversedBy() == null ? null : names.get(payment.getReversedBy()), payment.getReversedAt(),
                payment.getReversalReason(), allocationResponses);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

}
