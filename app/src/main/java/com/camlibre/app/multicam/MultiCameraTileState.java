package com.camlibre.app.multicam;

/**
 * Explicit real tile states for the Multi-Camera Command Center (Fase D2).
 * LIVE is strictly reserved for tiles that have rendered a genuine active frame.
 */
public enum MultiCameraTileState {
    LIVE,
    CONNECTING,
    BUFFERING,
    RECONNECTING,
    OFFLINE,
    PAUSED,
    PREVIEW,
    RESOURCE_LIMITED,
    AUTH_ERROR,
    INCOMPATIBLE
}
