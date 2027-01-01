package com.camlibre.app.compatibility;

/**
 * Strict compatibility verification classification.
 * Never promotes a device to VERIFIED_HARDWARE without physical testing.
 */
public enum CompatibilityStatus {
    VERIFIED_HARDWARE("Verificado en hardware físico"),
    VERIFIED_SIMULATION("Verificado en simulación local"),
    DOCUMENTED_COMPATIBILITY("Compatibilidad documentada (sin prueba física)"),
    EXPERIMENTAL("Experimental"),
    UNSUPPORTED("No soportado"),
    UNKNOWN("Desconocido");

    public final String label;

    CompatibilityStatus(String label) {
        this.label = label;
    }
}
