package com.lendbridge.kyc;

/**
 * Storage abstraction for private KYC documents. The local implementation stores files on a
 * private Docker volume outside the web root; it can later be replaced by private object storage.
 */
public interface DocumentStorageService {

    /**
     * Stores the content and returns an opaque stored file name.
     */
    String store(byte[] content, String extension);

    byte[] load(String storedFileName);
}
