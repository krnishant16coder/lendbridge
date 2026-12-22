package com.lendbridge.kyc;

import com.lendbridge.audit.AuditAction;
import com.lendbridge.audit.AuditService;
import com.lendbridge.auth.AuthUser;
import com.lendbridge.common.ApiError;
import com.lendbridge.common.PageResponse;
import com.lendbridge.common.Times;
import com.lendbridge.exception.ApiException;
import com.lendbridge.notification.NotificationService;
import com.lendbridge.notification.NotificationType;
import com.lendbridge.role.RoleName;
import com.lendbridge.security.SecurityUtils;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class KycService {

    public static final int MAX_DOCUMENTS = 5;
    public static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    public static final int MIN_AGE_YEARS = 18;
    private static final String DOCUMENT_TYPE_SUPPORTING = "SUPPORTING";

    private final UserKycRepository kycRepository;
    private final KycDocumentRepository documentRepository;
    private final KycReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final DocumentStorageService storageService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public KycService(UserKycRepository kycRepository, KycDocumentRepository documentRepository,
                      KycReviewRepository reviewRepository, UserRepository userRepository,
                      DocumentStorageService storageService, AuditService auditService,
                      NotificationService notificationService) {
        this.kycRepository = kycRepository;
        this.documentRepository = documentRepository;
        this.reviewRepository = reviewRepository;
        this.userRepository = userRepository;
        this.storageService = storageService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    // ------------------------------------------------------------------ account holder

    @Transactional(readOnly = true)
    public KycDtos.KycResponse getMine() {
        AuthUser actor = SecurityUtils.currentUser();
        User user = requireUser(actor.id());
        UserKyc kyc = kycRepository.findByUserId(actor.id()).orElse(null);
        if (kyc == null) {
            return new KycDtos.KycResponse(null, user.getId(), user.getFullName(), user.getEmail(), null, null, null, null,
                    null, null, KycStatus.NOT_SUBMITTED, null, null, null, null, 0, List.of(), List.of());
        }
        return toResponse(kyc, user, true, true);
    }

    @Transactional
    public KycDtos.KycResponse submit(KycDtos.SubmitKycRequest request, List<MultipartFile> files) {
        AuthUser actor = SecurityUtils.currentUser();
        if (actor.role() != RoleName.FUNDS_PROVIDER && actor.role() != RoleName.FUNDS_RECIPIENT) {
            throw ApiException.forbidden("KYC_NOT_APPLICABLE", "KYC submission is only available to Funds Providers and Funds Recipients.");
        }
        LocalDate latestAllowedDob = Times.today().minusYears(MIN_AGE_YEARS);
        if (request.getDateOfBirth().isAfter(latestAllowedDob)) {
            throw ApiException.field("dateOfBirth", "You must be at least " + MIN_AGE_YEARS + " years old to complete KYC.");
        }

        UserKyc kyc = kycRepository.findByUserId(actor.id()).orElse(null);
        if (kyc != null && kyc.getStatus() == KycStatus.APPROVED) {
            throw ApiException.unprocessable("KYC_ALREADY_APPROVED", "Your KYC is already approved and cannot be resubmitted.");
        }
        boolean isNew = kyc == null;
        long existingDocs = isNew ? 0 : documentRepository.countByKycId(kyc.getId());
        List<MultipartFile> uploaded = files == null ? List.of() : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (isNew && uploaded.isEmpty()) {
            throw ApiException.field("documents", "At least one supporting document is required.");
        }
        if (uploaded.size() > MAX_DOCUMENTS || existingDocs + uploaded.size() > MAX_DOCUMENTS) {
            throw ApiException.field("documents", "A maximum of " + MAX_DOCUMENTS + " supporting documents is allowed per KYC record.");
        }
        List<ValidatedFile> validated = new ArrayList<>();
        for (MultipartFile file : uploaded) {
            validated.add(validateFile(file));
        }

        if (isNew) {
            kyc = new UserKyc(actor.id());
        }
        kyc.applySubmission(request.getFullName().trim(), request.getDateOfBirth(), request.getPhone().trim(),
                request.getAddress().trim(), request.getIdDocumentType(), request.getIdDocumentNumber().trim());
        kycRepository.save(kyc);

        for (ValidatedFile file : validated) {
            String storedName = storageService.store(file.content(), file.extension());
            documentRepository.save(new KycDocument(kyc.getId(), file.originalName(), storedName, file.contentType(),
                    file.content().length, DOCUMENT_TYPE_SUPPORTING));
        }
        reviewRepository.save(new KycReview(kyc.getId(), "SUBMITTED", actor.id(), null, Times.now()));

        auditService.log(actor, AuditAction.KYC_SUBMITTED, "USER_KYC", kyc.getId(),
                "KYC submitted by " + actor.email(), Map.of("documents", validated.size(), "resubmission", !isNew));
        notificationService.notifyAdmins(actor.id(), NotificationType.KYC_SUBMITTED, "KYC submitted for review",
                actor.fullName() + " (" + actor.email() + ") submitted KYC details for review.", "USER_KYC", kyc.getId());

        return toResponse(kyc, requireUser(actor.id()), true, true);
    }

    @Transactional
    public KycDtos.DocumentDownload downloadDocument(Long documentId) {
        AuthUser actor = SecurityUtils.currentUser();
        KycDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> ApiException.notFound("KYC_DOCUMENT_NOT_FOUND", "Document not found."));
        UserKyc kyc = kycRepository.findById(document.getKycId())
                .orElseThrow(() -> ApiException.notFound("KYC_DOCUMENT_NOT_FOUND", "Document not found."));
        boolean isAdmin = actor.role() == RoleName.ADMIN;
        boolean isOwner = Objects.equals(kyc.getUserId(), actor.id());
        if (!isAdmin && !isOwner) {
            // Do not reveal that the document exists.
            throw ApiException.notFound("KYC_DOCUMENT_NOT_FOUND", "Document not found.");
        }
        byte[] content;
        try {
            content = storageService.load(document.getStoredFileName());
        } catch (RuntimeException ex) {
            throw ApiException.notFound("KYC_DOCUMENT_UNAVAILABLE", "The document file is not available.");
        }
        if (isAdmin && !isOwner) {
            auditService.log(actor, AuditAction.KYC_DOCUMENT_ACCESSED, "KYC_DOCUMENT", document.getId(),
                    "Admin accessed KYC document " + document.getOriginalFileName() + " of KYC " + kyc.getId());
        }
        return new KycDtos.DocumentDownload(content, document.getContentType(), document.getOriginalFileName());
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public PageResponse<KycDtos.KycResponse> list(KycStatus status, Pageable pageable) {
        Page<UserKyc> page = status == null ? kycRepository.findAll(pageable) : kycRepository.findByStatus(status, pageable);
        Map<Long, User> users = new HashMap<>();
        Map<Long, Integer> docCounts = new HashMap<>();
        for (UserKyc kyc : page.getContent()) {
            docCounts.put(kyc.getId(), (int) documentRepository.countByKycId(kyc.getId()));
        }
        for (User user : userRepository.findAllById(page.getContent().stream().map(UserKyc::getUserId).toList())) {
            users.put(user.getId(), user);
        }
        return PageResponse.of(page, kyc -> toResponse(kyc, users.get(kyc.getUserId()), false, false, docCounts.getOrDefault(kyc.getId(), 0)));
    }

    @Transactional(readOnly = true)
    public KycDtos.KycResponse getDetail(Long id) {
        UserKyc kyc = requireKyc(id);
        return toResponse(kyc, requireUser(kyc.getUserId()), true, true);
    }

    @Transactional
    public KycDtos.KycResponse approve(Long id, AuthUser actor) {
        UserKyc kyc = requireKyc(id);
        if (kyc.getStatus() != KycStatus.PENDING) {
            throw ApiException.unprocessable("KYC_NOT_PENDING", "Only pending KYC submissions can be approved. Current status: " + kyc.getStatus() + ".");
        }
        kyc.approve(actor.id());
        kycRepository.save(kyc);
        reviewRepository.save(new KycReview(kyc.getId(), "APPROVED", actor.id(), null, Times.now()));
        auditService.log(actor, AuditAction.KYC_APPROVED, "USER_KYC", kyc.getId(), "Approved KYC for user " + kyc.getUserId());
        notificationService.notify(kyc.getUserId(), NotificationType.KYC_APPROVED, "KYC approved",
                "Your KYC has been reviewed and approved.", "USER_KYC", kyc.getId());
        return toResponse(kyc, requireUser(kyc.getUserId()), true, true);
    }

    @Transactional
    public KycDtos.KycResponse reject(Long id, String reason, AuthUser actor) {
        UserKyc kyc = requireKyc(id);
        if (kyc.getStatus() != KycStatus.PENDING) {
            throw ApiException.unprocessable("KYC_NOT_PENDING", "Only pending KYC submissions can be rejected. Current status: " + kyc.getStatus() + ".");
        }
        String trimmed = reason.trim();
        kyc.reject(actor.id(), trimmed);
        kycRepository.save(kyc);
        reviewRepository.save(new KycReview(kyc.getId(), "REJECTED", actor.id(), trimmed, Times.now()));
        auditService.log(actor, AuditAction.KYC_REJECTED, "USER_KYC", kyc.getId(),
                "Rejected KYC for user " + kyc.getUserId(), Map.of("reason", trimmed));
        notificationService.notify(kyc.getUserId(), NotificationType.KYC_REJECTED, "KYC rejected",
                "Your KYC submission was rejected. Reason: " + trimmed + ". You can correct the details and resubmit.", "USER_KYC", kyc.getId());
        return toResponse(kyc, requireUser(kyc.getUserId()), true, true);
    }

    // ------------------------------------------------------------------ helpers

    private UserKyc requireKyc(Long id) {
        return kycRepository.findById(id).orElseThrow(() -> ApiException.notFound("KYC_NOT_FOUND", "KYC record not found."));
    }

    private User requireUser(Long id) {
        return userRepository.findById(id).orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found."));
    }

    private KycDtos.KycResponse toResponse(UserKyc kyc, User user, boolean includeDocuments, boolean includeHistory) {
        long docCount = documentRepository.countByKycId(kyc.getId());
        return toResponse(kyc, user, includeDocuments, includeHistory, (int) docCount);
    }

    private KycDtos.KycResponse toResponse(UserKyc kyc, User user, boolean includeDocuments, boolean includeHistory, int documentCount) {
        List<KycDtos.KycDocumentResponse> documents = List.of();
        if (includeDocuments) {
            documents = documentRepository.findByKycIdOrderByUploadedAtAsc(kyc.getId()).stream()
                    .map(d -> new KycDtos.KycDocumentResponse(d.getId(), d.getOriginalFileName(), d.getContentType(),
                            d.getFileSize(), d.getDocumentType(), d.getUploadedAt()))
                    .toList();
        }
        List<KycDtos.KycReviewResponse> history = List.of();
        if (includeHistory) {
            List<KycReview> reviews = reviewRepository.findByKycIdOrderByCreatedAtDesc(kyc.getId());
            Map<Long, String> actorNames = new HashMap<>();
            for (User actor : userRepository.findAllById(reviews.stream().map(KycReview::getActorUserId).filter(Objects::nonNull).distinct().toList())) {
                actorNames.put(actor.getId(), actor.getFullName());
            }
            history = reviews.stream()
                    .map(r -> new KycDtos.KycReviewResponse(r.getId(), r.getAction(), r.getActorUserId(),
                            r.getActorUserId() == null ? null : actorNames.get(r.getActorUserId()), r.getReason(), r.getCreatedAt()))
                    .toList();
        }
        String reviewedByName = kyc.getReviewedBy() == null ? null : userRepository.findById(kyc.getReviewedBy()).map(User::getFullName).orElse(null);
        return new KycDtos.KycResponse(kyc.getId(), kyc.getUserId(), user.getFullName(), user.getEmail(), kyc.getFullName(),
                kyc.getDateOfBirth(), kyc.getPhone(), kyc.getAddress(), kyc.getIdDocumentType(), kyc.getIdDocumentNumber(),
                kyc.getStatus(), kyc.getRejectionReason(), kyc.getSubmittedAt(), reviewedByName, kyc.getReviewedAt(),
                documentCount, documents, history);
    }

    private record ValidatedFile(String originalName, String contentType, byte[] content, String extension) {
    }

    private ValidatedFile validateFile(MultipartFile file) {
        String originalName = sanitizeFileName(file.getOriginalFilename());
        if (file.getSize() > MAX_FILE_SIZE) {
            throw ApiException.field("documents", "File '" + originalName + "' exceeds the 5 MB size limit.");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        String extension;
        switch (contentType) {
            case "application/pdf" -> extension = ".pdf";
            case "image/png" -> extension = ".png";
            case "image/jpeg", "image/jpg" -> {
                extension = ".jpg";
                contentType = "image/jpeg";
            }
            default -> throw ApiException.field("documents", "File '" + originalName + "' has an unsupported type. Allowed types: PDF, PNG, JPEG.");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw ApiException.badRequest("INVALID_UPLOAD", "The uploaded file could not be read.");
        }
        if (content.length == 0) {
            throw ApiException.field("documents", "File '" + originalName + "' is empty.");
        }
        if (!matchesSignature(content, contentType)) {
            throw ApiException.field("documents", "File '" + originalName + "' content does not match its declared type.");
        }
        return new ValidatedFile(originalName, contentType, content, extension);
    }

    private static boolean matchesSignature(byte[] bytes, String contentType) {
        return switch (contentType) {
            case "application/pdf" -> bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
            case "image/png" -> bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                    && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A;
            case "image/jpeg" -> bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            default -> false;
        };
    }

    private static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "document";
        }
        String base = name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        base = base.replaceAll("[\\r\\n\\t\\\"<>|]", "_").trim();
        if (base.isEmpty()) {
            return "document";
        }
        return base.length() <= 200 ? base : base.substring(base.length() - 200);
    }
}
