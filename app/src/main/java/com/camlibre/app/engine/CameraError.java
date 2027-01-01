package com.camlibre.app.engine;

import com.camlibre.app.security.UrlSanitizer;

/**
 * Structured, user-friendly error classification for onboarding, live streaming,
 * and diagnostics. Always sanitizes technical details so secrets never leak.
 */
public final class CameraError {

    public enum Code {
        NOT_FOUND("Cámara no encontrada en la red local.", false),
        OFFLINE("La cámara parece desconectada o apagada.", true),
        AUTH_FAILED("Credenciales incorrectas. Verificá usuario y contraseña del dispositivo.", false),
        RTSP_DISABLED("RTSP está deshabilitado o la ruta del stream no existe en esta cámara.", false),
        ONVIF_UNAVAILABLE("ONVIF no está disponible o está desactivado en este dispositivo.", false),
        STREAM_INCOMPATIBLE("El formato de video del stream no es compatible.", false),
        FIRMWARE_UNSUPPORTED("Este firmware usa un formato propietario cifrado no soportado por CamLibre.", false),
        CERTIFICATE_ERROR("Error de certificado TLS/HTTPS. Conexión bloqueada por seguridad.", false),
        CLOUD_DEPENDENT("Este dispositivo depende de la nube del fabricante y no expone stream local.", false),
        TIMEOUT("Tiempo de espera agotado al conectar con la cámara.", true),
        UNAUTHORIZED_ENDPOINT("Endpoint rechazado por seguridad (host fuera de la red local autorizada).", false),
        NETWORK_ERROR("Error de red al comunicarse con la cámara.", true),
        UNKNOWN("No se pudo completar la conexión con la cámara.", true);

        public final String defaultUserMessage;
        public final boolean recoverable;

        Code(String defaultUserMessage, boolean recoverable) {
            this.defaultUserMessage = defaultUserMessage;
            this.recoverable = recoverable;
        }
    }

    public final Code code;
    public final String userMessage;
    public final String technicalDetail;
    public final boolean recoverable;

    public CameraError(Code code, String customUserMessage, String technicalDetail) {
        this.code = code != null ? code : Code.UNKNOWN;
        this.userMessage = (customUserMessage != null && !customUserMessage.isEmpty())
                ? UrlSanitizer.sanitizeText(customUserMessage)
                : this.code.defaultUserMessage;
        this.technicalDetail = UrlSanitizer.sanitizeText(technicalDetail != null ? technicalDetail : "");
        this.recoverable = this.code.recoverable;
    }

    public static CameraError of(Code code, String technicalDetail) {
        return new CameraError(code, code.defaultUserMessage, technicalDetail);
    }

    public boolean isAuthFailure() {
        return code == Code.AUTH_FAILED;
    }
}
