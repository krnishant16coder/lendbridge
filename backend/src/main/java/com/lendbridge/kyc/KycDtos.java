package com.lendbridge.kyc;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class KycDtos {

    private KycDtos() {
    }

    public static class SubmitKycRequest {

        @NotBlank(message = "Full name is required")
        @Size(max = 150, message = "Full name must be at most 150 characters")
        private String fullName;

        @NotNull(message = "Date of birth is required")
        @Past(message = "Date of birth must be in the past")
        private LocalDate dateOfBirth;

        @NotBlank(message = "Phone is required")
        @Pattern(regexp = "^[0-9+()\\- ]{7,20}$", message = "Phone must contain 7-20 digits and may include +, -, spaces or parentheses")
        private String phone;

        @NotBlank(message = "Address is required")
        @Size(max = 500, message = "Address must be at most 500 characters")
        private String address;

        @NotNull(message = "Identity document type is required")
        private KycIdType idDocumentType;

        @NotBlank(message = "Identity document number is required")
        @Size(max = 60, message = "Identity document number must be at most 60 characters")
        private String idDocumentNumber;

        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public KycIdType getIdDocumentType() { return idDocumentType; }
        public void setIdDocumentType(KycIdType idDocumentType) { this.idDocumentType = idDocumentType; }
        public String getIdDocumentNumber() { return idDocumentNumber; }
        public void setIdDocumentNumber(String idDocumentNumber) { this.idDocumentNumber = idDocumentNumber; }
    }

    public record RejectKycRequest(
            @NotBlank(message = "A rejection reason is required")
            @Size(max = 500, message = "Reason must be at most 500 characters") String reason
    ) {
    }

    public record KycDocumentResponse(
            Long id,
            String originalFileName,
            String contentType,
            long fileSize,
            String documentType,
            LocalDateTime uploadedAt
    ) {
    }

    public record KycReviewResponse(
            Long id,
            String action,
            Long actorUserId,
            String actorName,
            String reason,
            LocalDateTime createdAt
    ) {
    }

    public record KycResponse(
            Long id,
            Long userId,
            String userName,
            String userEmail,
            String fullName,
            LocalDate dateOfBirth,
            String phone,
            String address,
            KycIdType idDocumentType,
            String idDocumentNumber,
            KycStatus status,
            String rejectionReason,
            LocalDateTime submittedAt,
            String reviewedByName,
            LocalDateTime reviewedAt,
            int documentCount,
            List<KycDocumentResponse> documents,
            List<KycReviewResponse> history
    ) {
    }

    public record DocumentDownload(byte[] content, String contentType, String fileName) {
    }
}
