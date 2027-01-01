package com.camlibre.app.engine;

/**
 * Unified connection lifecycle states managed by ConnectionStateMachine.
 */
public enum ConnectionState {
    IDLE("Inactivo"),
    DISCOVERING("Descubriendo"),
    CONNECTING("Conectando"),
    AUTHENTICATING("Autenticando"),
    NEGOTIATING("Negociando stream"),
    BUFFERING("Esperando video"),
    STREAMING("En vivo"),
    RECONNECTING("Reconectando"),
    DISCONNECTED("Desconectado"),
    AUTH_FAILED("Error de autenticación"),
    UNSUPPORTED("No soportado"),
    ERROR("Error");

    public final String label;

    ConnectionState(String label) {
        this.label = label;
    }
}
