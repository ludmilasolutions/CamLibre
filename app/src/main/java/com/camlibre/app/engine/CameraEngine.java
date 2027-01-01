package com.camlibre.app.engine;

import com.camlibre.app.compatibility.CameraCompatibilityRegistry;
import com.camlibre.app.protocol.MjpegAdapter;
import com.camlibre.app.protocol.RtspAdapter;
import com.camlibre.app.protocol.V380Adapter;
import com.camlibre.app.protocol.onvif.OnvifAdapter;

/**
 * Top-level facade for CamLibre Universal Camera Engine 2.0.
 * Wires all built-in protocol adapters (ONVIF, RTSPS, RTSP, V380, HTTP/MJPEG),
 * the ConnectionManager, and the CameraCompatibilityRegistry.
 */
public final class CameraEngine {

    private static volatile CameraEngine instance;

    private final CameraProfileRegistry profileRegistry;
    private final CameraConnectionManager connectionManager;
    private final CameraCompatibilityRegistry compatibilityRegistry;

    public CameraEngine() {
        this.profileRegistry = new CameraProfileRegistry();
        this.profileRegistry.register(new OnvifAdapter());
        this.profileRegistry.register(new RtspAdapter(CameraProtocol.RTSPS));
        this.profileRegistry.register(new RtspAdapter(CameraProtocol.RTSP));
        this.profileRegistry.register(new V380Adapter());
        this.profileRegistry.register(new MjpegAdapter());

        this.connectionManager = new CameraConnectionManager(profileRegistry);
        this.compatibilityRegistry = new CameraCompatibilityRegistry();
    }

    public static CameraEngine getInstance() {
        if (instance == null) {
            synchronized (CameraEngine.class) {
                if (instance == null) {
                    instance = new CameraEngine();
                }
            }
        }
        return instance;
    }

    public CameraProfileRegistry getProfileRegistry() {
        return profileRegistry;
    }

    public CameraConnectionManager getConnectionManager() {
        return connectionManager;
    }

    public CameraCompatibilityRegistry getCompatibilityRegistry() {
        return compatibilityRegistry;
    }
}
