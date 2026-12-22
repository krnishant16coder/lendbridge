package com.lendbridge.kyc;

import com.lendbridge.config.AppProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

@Service
public class LocalDocumentStorageService implements DocumentStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalDocumentStorageService.class);

    private final Path root;

    public LocalDocumentStorageService(AppProperties properties) {
        this.root = Paths.get(properties.getStorage().getLocalPath()).toAbsolutePath().normalize().resolve("kyc");
    }

    @PostConstruct
    void init() {
        try {
            Files.createDirectories(root);
            log.info("KYC document storage directory: {}", root);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to create KYC document storage directory " + root, ex);
        }
    }

    @Override
    public String store(byte[] content, String extension) {
        String safeExtension = sanitizeExtension(extension);
        String storedName = UUID.randomUUID() + safeExtension;
        Path target = resolveSafely(storedName);
        try {
            Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return storedName;
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to store document", ex);
        }
    }

    @Override
    public byte[] load(String storedFileName) {
        Path target = resolveSafely(storedFileName);
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read stored document", ex);
        }
    }

    public Path getRoot() {
        return root;
    }

    private Path resolveSafely(String storedFileName) {
        Path resolved = root.resolve(storedFileName).normalize();
        if (!resolved.startsWith(root) || storedFileName.contains("..") || storedFileName.contains("/") || storedFileName.contains("\\")) {
            throw new IllegalArgumentException("Invalid stored file name");
        }
        return resolved;
    }

    private String sanitizeExtension(String extension) {
        if (extension == null) {
            return "";
        }
        String cleaned = extension.trim().toLowerCase();
        if (!cleaned.matches("^\\.[a-z0-9]{1,5}$")) {
            return "";
        }
        return cleaned;
    }
}
