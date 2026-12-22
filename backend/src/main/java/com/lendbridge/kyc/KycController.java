package com.lendbridge.kyc;

import com.lendbridge.exception.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/kyc")
@Tag(name = "KYC (account holder)", description = "Manual KYC submission and private document access for the authenticated provider/recipient")
public class KycController {

    private final KycService kycService;

    public KycController(KycService kycService) {
        this.kycService = kycService;
    }

    @GetMapping("/me")
    @Operation(summary = "Get own KYC status and details")
    public KycDtos.KycResponse getMine() {
        return kycService.getMine();
    }

    @PostMapping(value = "/me", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Submit or resubmit KYC details with supporting documents",
            description = "Multipart form-data: form fields fullName, dateOfBirth (yyyy-MM-dd), phone, address, idDocumentType, idDocumentNumber "
                    + "and up to 5 'documents' parts (PDF/PNG/JPEG, max 5 MB each).")
    public KycDtos.KycResponse submit(
            @Valid @ModelAttribute KycDtos.SubmitKycRequest request,
            @RequestParam(value = "documents", required = false) List<MultipartFile> documents) {
        return kycService.submit(request, documents);
    }

    @GetMapping("/documents/{documentId}")
    @Operation(summary = "Download a KYC document (owner or ADMIN only)")
    public ResponseEntity<ByteArrayResource> downloadDocument(@PathVariable Long documentId) {
        KycDtos.DocumentDownload download = kycService.downloadDocument(documentId);
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(download.contentType());
        } catch (Exception ex) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(download.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(new ByteArrayResource(download.content()));
    }
}
