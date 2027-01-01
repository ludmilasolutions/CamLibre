package com.camlibre.app.discovery;

/**
 * Explicit 5-level discovery confidence classification so open ports are never
 * mistaken for verified cameras.
 */
public enum DiscoveryConfidence {
    DEVICE_DETECTED(1, "Dispositivo detectado"),
    POSSIBLE_CAMERA(2, "Posible cámara"),
    IDENTIFIED_CAMERA(3, "Cámara identificada"),
    AUTHENTICATED_CAMERA(4, "Cámara autenticada"),
    STREAM_VERIFIED(5, "Stream verificado");

    public final int rank;
    public final String label;

    DiscoveryConfidence(int rank, String label) {
        this.rank = rank;
        this.label = label;
    }
}
