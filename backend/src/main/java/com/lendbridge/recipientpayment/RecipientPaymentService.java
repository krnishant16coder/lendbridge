package com.lendbridge.recipientpayment;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.Money;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.References;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.finance.AllocationEngine;
import com.lendbridge.fundsdisbursed.FundsDisbursed;
import com.lendbridge.fundsdisbursed.FundsDisbursedRepository;
import com.lendbridge.fundsdisbursed.FundsDisbursedStatus;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.payment.PaymentStatus;
import com.lendbridge.recipientpayment.RecipientPaymentDtos.AllocationResponse;
import com.lendbridge.recipientpayment.RecipientPaymentDtos.RecordRecipientPaymentRequest;
import com.lendbridge.recipientpayment.RecipientPaymentDtos.RecipientPaymentResponse;
import com.lendbridge.recipientschedule.RecipientDueSchedule;
import com.lendbridge.recipientschedule.RecipientDueScheduleRepository;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
public class RecipientPaymentService {

    private final RecipientPaymentRepository paymentRepository;
    private final RecipientPaymentAllocationRepository allocationRepository;
    private final FundsDisbursedRepository fundsDisbursedRepository;
    private final RecipientDueScheduleRepository scheduleRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public RecipientPaymentService(RecipientPaymentRepository paymentRepository,
                                   RecipientPaymentAllocationRepository allocationRepository,
                                   FundsDisbursedRepository fundsDisbursedRepository,
                                   RecipientDueScheduleRepository scheduleRepository,
                                   UserRepository userRepository, AuditService auditService,
                                   NotificationService notificationService) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.fundsDisbursedRepository = fundsDisbursedRepository;
        this.scheduleRepository = scheduleRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public RecipientPaymentResponse record(RecordRecipientPaymentRequest request, AuthUser actor) {
        if (!Money.hasAtMostTwoDecimals(request.amount())) {
            throw ApiException.field("amount", "Amount must have at most 2 decimal places.");
        }
        LocalDate today = Times.today();
        // Lock the record first: all payment postings for a record are serialized.
        FundsDisbursed record = fundsDisbursedRepository.findByIdForUpdate(request.fundsDisbursedId())
                .orElseThrow(() -> ApiException.notFound("FUNDS_DISBURSED_NOT_FOUND", "Funds disbursed record not found."));
        if (record.getStatus() == FundsDisbursedStatus.DRAFT || record.getStatus() == FundsDisbursedStatus.CANCELLED) {
            throw ApiException.unprocessable("RECORD_NOT_ACTIVE", "Payments can only be recorded against posted records. Current status: " + record.getStatus() + ".");
        }
        if (record.getStatus() == FundsDisbursedStatus.COMPLETED) {
            throw ApiException.unprocessable("RECORD_COMPLETED", "This record is fully settled; no further payments can be recorded.");
        }
        if (request.paymentDate().isBefore(record.getDisbursementDate())) {
            throw ApiException.field("paymentDate", "Payment date cannot be before the disbursement date (" + record.getDisbursementDate() + ").");
        }

        List<RecipientDueSchedule> schedule = scheduleRepository.findForUpdate(record.getId(), record.getScheduleVersion());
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
        RecipientPayment payment = new RecipientPayment(record.getRecipientUserId(), record.getId(), request.paymentDate(),
                Money.scale(request.amount()), trimToNull(request.reference()), request.method(), trimToNull(request.remarks()), actor.id(), now);
        paymentRepository.save(payment);

        Map<Long, RecipientDueSchedule> byId = schedule.stream().collect(Collectors.toMap(RecipientDueSchedule::getId, Function.identity()));
        List<RecipientPaymentAllocation> savedAllocations = new ArrayList<>();
        for (AllocationEngine.Allocation allocation : allocations) {
            RecipientDueSchedule line = byId.get(allocation.scheduleId());
            line.applyPayment(allocation.amount(), today);
            savedAllocations.add(allocationRepository.save(new RecipientPaymentAllocation(payment.getId(), line.getId(),
                    line.getInstallmentNumber(), allocation.amount(), now)));
        }
        scheduleRepository.saveAll(schedule);
        if (schedule.stream().allMatch(s -> s.getRemainingAmount().signum() == 0)) {
            record.markCompleted();
            fundsDisbursedRepository.save(record);
        }

        String systemRef = References.recipientPayment(payment.getId());
        auditService.log(actor, AuditAction.RECIPIENT_PAYMENT_RECORDED, "RECIPIENT_PAYMENT", payment.getId(),
                "Recorded recipient payment " + systemRef + " of " + payment.getAmount().toPlainString() + " for funds disbursed " + References.fundsDisbursed(record.getId()),
                Map.of("amount", payment.getAmount().toPlainString(), "fundsDisbursedId", record.getId(),
                        "paymentDate", payment.getPaymentDate().toString(), "method", payment.getMethod().name(),
                        "allocations", savedAllocations.size()));
        notificationService.notify(record.getRecipientUserId(), NotificationType.PAYMENT_RECORDED, "Payment recorded",
                "A payment of " + payment.getAmount().toPlainString() + " was recorded on " + payment.getPaymentDate()
                        + " against funds disbursed " + References.fundsDisbursed(record.getId()) + ".",
                "RECIPIENT_PAYMENT", payment.getId());
        return toResponse(payment, savedAllocations, names(List.of(payment.getRecipientUserId(), payment.getCreatedBy())));
    }

    @Transactional
    public RecipientPaymentResponse reverse(Long paymentId, String reason, AuthUser actor) {
        String trimmedReason = reason == null ? "" : reason.trim();
        if (trimmedReason.isEmpty()) {
            throw ApiException.field("reason", "A reversal reason is required.");
        }
        if (trimmedReason.length() > 500) {
            throw ApiException.field("reason", "Reversal reason must be at most 500 characters.");
        }
        // Lock ordering: payment row first, then the record row.
        RecipientPayment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> ApiException.notFound("RECIPIENT_PAYMENT_NOT_FOUND", "Recipient payment not found."));
        if (payment.getStatus() == PaymentStatus.REVERSED) {
            throw ApiException.unprocessable("PAYMENT_ALREADY_REVERSED", "This payment has already been reversed.");
        }
        FundsDisbursed record = fundsDisbursedRepository.findByIdForUpdate(payment.getFundsDisbursedId())
                .orElseThrow(() -> ApiException.notFound("FUNDS_DISBURSED_NOT_FOUND", "Funds disbursed record not found."));
        List<RecipientPaymentAllocation> allocations = allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(paymentId);
        List<RecipientDueSchedule> schedule = scheduleRepository.findForUpdate(record.getId(), record.getScheduleVersion());
        Map<Long, RecipientDueSchedule> byId = schedule.stream().collect(Collectors.toMap(RecipientDueSchedule::getId, Function.identity()));
        LocalDateTime now = Times.now();
        LocalDate today = Times.today();
        for (RecipientPaymentAllocation allocation : allocations) {
            if (allocation.isReversed()) {
                continue;
            }
            RecipientDueSchedule line = byId.get(allocation.getScheduleId());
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
        if (record.getStatus() == FundsDisbursedStatus.COMPLETED) {
            record.reopen();
            fundsDisbursedRepository.save(record);
        }

        String systemRef = References.recipientPayment(payment.getId());
        auditService.log(actor, AuditAction.PAYMENT_REVERSED, "RECIPIENT_PAYMENT", payment.getId(),
                "Reversed recipient payment " + systemRef + " of " + payment.getAmount().toPlainString() + " - reason: " + trimmedReason,
                Map.of("amount", payment.getAmount().toPlainString(), "fundsDisbursedId", record.getId(),
                        "paymentDate", payment.getPaymentDate().toString(), "reason", trimmedReason));
        notificationService.notify(payment.getRecipientUserId(), NotificationType.PAYMENT_REVERSED, "Payment reversed",
                "A previously recorded payment of " + payment.getAmount().toPlainString() + " against funds disbursed "
                        + References.fundsDisbursed(record.getId()) + " was reversed. Reason: " + trimmedReason,
                "RECIPIENT_PAYMENT", payment.getId());
        return toResponse(payment, allocations, names(List.of(payment.getRecipientUserId(), payment.getCreatedBy(), actor.id())));
    }

    @Transactional(readOnly = true)
    public RecipientPaymentResponse get(Long id) {
        RecipientPayment payment = paymentRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("RECIPIENT_PAYMENT_NOT_FOUND", "Recipient payment not found."));
        return toResponse(payment, allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(id), null);
    }

    @Transactional(readOnly = true)
    public PageResponse<RecipientPaymentResponse> list(PaymentStatus status, Long recipientUserId, Long fundsDisbursedId,
                                                       LocalDate from, LocalDate to, Pageable pageable) {
        Specification<RecipientPayment> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (recipientUserId != null) predicates.add(cb.equal(root.get("recipientUserId"), recipientUserId));
            if (fundsDisbursedId != null) predicates.add(cb.equal(root.get("fundsDisbursedId"), fundsDisbursedId));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("paymentDate"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("paymentDate"), to));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<RecipientPayment> page = paymentRepository.findAll(spec, pageable);
        Map<Long, String> names = namesFor(page.getContent());
        return PageResponse.of(page, payment -> toResponse(payment, allocationRepository.findByPaymentIdOrderByInstallmentNumberAsc(payment.getId()), names));
    }

    private Map<Long, String> namesFor(List<RecipientPayment> payments) {
        Set<Long> ids = new HashSet<>();
        for (RecipientPayment p : payments) {
            ids.add(p.getRecipientUserId());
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

    private RecipientPaymentResponse toResponse(RecipientPayment payment, List<RecipientPaymentAllocation> allocations, Map<Long, String> knownNames) {
        Map<Long, String> names = knownNames;
        if (names == null || names.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            ids.add(payment.getRecipientUserId());
            ids.add(payment.getCreatedBy());
            if (payment.getReversedBy() != null) ids.add(payment.getReversedBy());
            names = names(ids);
        }
        List<AllocationResponse> allocationResponses = allocations.stream()
                .map(a -> new AllocationResponse(a.getScheduleId(), a.getInstallmentNumber(), a.getAmountAllocated(), a.isReversed()))
                .toList();
        return new RecipientPaymentResponse(payment.getId(), References.recipientPayment(payment.getId()), payment.getRecipientUserId(),
                names.get(payment.getRecipientUserId()), payment.getFundsDisbursedId(), References.fundsDisbursed(payment.getFundsDisbursedId()),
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
