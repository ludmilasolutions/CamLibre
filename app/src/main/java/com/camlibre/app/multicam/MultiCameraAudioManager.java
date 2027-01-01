package com.camlibre.app.multicam;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

import com.camlibre.app.engine.CameraSession;

import java.util.Map;

/**
 * Smart Selective Audio Manager (Fase I).
 *
 * Guarantees:
 * - All cameras start MUTED by default when opening Multi-Camera Monitoring.
 * - At most ONE camera may output audio at any moment (never mixes multiple camera audio tracks).
 * - Requests and abandons official Android AudioFocus (API 26+) and listens for
 *   ACTION_AUDIO_BECOMING_NOISY (headphone/Bluetooth disconnect) to mute cleanly.
 * - Never activates phone microphone or fakes two-way audio.
 */
public class MultiCameraAudioManager {

    public interface Listener {
        void onActiveAudioCameraChanged(String activeCameraId);
    }

    private volatile String activeAudioCameraId = null;
    private volatile Listener listener;

    private Context appContext;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private BroadcastReceiver noisyReceiver;

    public MultiCameraAudioManager(Context context) {
        if (context != null) {
            this.appContext = context.getApplicationContext();
            try {
                this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            } catch (Throwable ignored) {}
        }
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public String getActiveAudioCameraId() {
        return activeAudioCameraId;
    }

    public boolean isAudioActiveFor(String cameraId) {
        return cameraId != null && cameraId.equals(activeAudioCameraId);
    }

    /**
     * Selects a single camera for audio playback and mutes all other active sessions.
     * Passing null (or toggling the currently active camera) mutes all cameras.
     */
    public synchronized String toggleAudioFor(String cameraId, Map<String, CameraSession> sessions) {
        if (cameraId == null || cameraId.equals(activeAudioCameraId)) {
            muteAll(sessions);
            return null;
        }
        return selectAudioCamera(cameraId, sessions);
    }

    public synchronized String selectAudioCamera(String cameraId, Map<String, CameraSession> sessions) {
        if (cameraId == null || cameraId.isEmpty()) {
            muteAll(sessions);
            return null;
        }
        if (!requestAudioFocus(sessions)) {
            muteAll(sessions);
            return null;
        }
        registerNoisyReceiver(sessions);
        activeAudioCameraId = cameraId;
        applyMuteStates(sessions);
        notifyListener();
        return activeAudioCameraId;
    }

    public synchronized void muteAll(Map<String, CameraSession> sessions) {
        activeAudioCameraId = null;
        applyMuteStates(sessions);
        abandonAudioFocus();
        unregisterNoisyReceiver();
        notifyListener();
    }

    public synchronized void applyMuteStates(Map<String, CameraSession> sessions) {
        if (sessions == null) return;
        for (Map.Entry<String, CameraSession> e : sessions.entrySet()) {
            CameraSession s = e.getValue();
            if (s != null && !s.isClosed()) {
                boolean shouldUnmute = e.getKey().equals(activeAudioCameraId);
                s.setAudioMuted(!shouldUnmute);
            }
        }
    }

    public synchronized void onCameraRemoved(String cameraId, Map<String, CameraSession> sessions) {
        if (cameraId != null && cameraId.equals(activeAudioCameraId)) {
            muteAll(sessions);
        }
    }

    private boolean requestAudioFocus(Map<String, CameraSession> sessions) {
        if (audioManager == null) return true; // JVM unit-test mode
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build())
                            .setOnAudioFocusChangeListener(change -> {
                                if (change == AudioManager.AUDIOFOCUS_LOSS
                                        || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                    muteAll(sessions);
                                }
                            })
                            .build();
                }
                int res = audioManager.requestAudioFocus(focusRequest);
                return res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (Throwable ignored) {}
        return true;
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Throwable ignored) {}
    }

    private void registerNoisyReceiver(Map<String, CameraSession> sessions) {
        if (appContext == null || noisyReceiver != null) return;
        try {
            noisyReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                        muteAll(sessions);
                    }
                }
            };
            appContext.registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        } catch (Throwable ignored) {
            noisyReceiver = null;
        }
    }

    private void unregisterNoisyReceiver() {
        if (appContext != null && noisyReceiver != null) {
            try { appContext.unregisterReceiver(noisyReceiver); } catch (Throwable ignored) {}
            noisyReceiver = null;
        }
    }

    private void notifyListener() {
        Listener l = listener;
        if (l != null) l.onActiveAudioCameraChanged(activeAudioCameraId);
    }
}
