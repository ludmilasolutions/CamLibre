package com.camlibre.app.engine;

import android.graphics.Bitmap;
import android.view.Surface;

import com.camlibre.app.media.AdpcmAudioPlayer;
import com.camlibre.app.media.G711AudioPlayer;
import com.camlibre.app.media.HardwareVideoDecoder;

import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Decoupled media rendering & recording pipeline owned by CameraSession.
 * Bridges encoded H.264/H.265, MJPEG bitmaps, IMA-ADPCM, and G.711 A-law/u-law audio.
 */
public class MediaPipeline {

    public interface Listener {
        void onFirstFrameRendered(String codecName, int width, int height);
        void onResolutionChanged(int width, int height, String codecName);
        void onStats(int renderedFps, int receivedKbps, String codecName, int width, int height);
        void onBitmapFrame(Bitmap bitmap, int width, int height);
        void onMediaError(String message);
        void onFrameDropped();
        void onRecordingStateChanged(String state);
    }

    public interface EncodedFrameTap {
        void onEncodedVideoFrame(byte[] annexBData, boolean isHevc, long ptsUs, long wallMs);
    }

    private final Listener listener;
    private HardwareVideoDecoder videoDecoder;
    private AdpcmAudioPlayer adpcmAudioPlayer;
    private G711AudioPlayer g711AudioPlayer;
    private final AtomicReference<Bitmap> latestBitmap = new AtomicReference<>(null);
    private volatile EncodedFrameTap encodedFrameTap;
    private volatile boolean muted = true;
    private volatile boolean firstBitmapDelivered = false;
    private volatile int lastBitmapW = 0;
    private volatile int lastBitmapH = 0;

    public void setEncodedFrameTap(EncodedFrameTap tap) {
        this.encodedFrameTap = tap;
    }

    public MediaPipeline(Surface surface, Listener listener) {
        this.listener = listener;
        if (surface != null) {
            this.videoDecoder = new HardwareVideoDecoder(surface, new HardwareVideoDecoder.Callback() {
                @Override
                public void onFirstFrameRendered(String codecName, int width, int height) {
                    if (listener != null) listener.onFirstFrameRendered(codecName, width, height);
                }

                @Override
                public void onResolutionChanged(int width, int height, String codecName) {
                    if (listener != null) listener.onResolutionChanged(width, height, codecName);
                }

                @Override
                public void onStats(int renderedFps, int receivedKbps, String codecName, int width, int height) {
                    if (listener != null) listener.onStats(renderedFps, receivedKbps, codecName, width, height);
                }

                @Override
                public void onMediaError(String message) {
                    if (listener != null) listener.onMediaError(message);
                }

                @Override
                public void onFrameDropped() {
                    if (listener != null) listener.onFrameDropped();
                }

                @Override
                public void onRecordingStateChanged(String state) {
                    if (listener != null) listener.onRecordingStateChanged(state);
                }
            });
        }
    }

    public void setDimensionsHint(int width, int height) {
        if (videoDecoder != null) videoDecoder.setDimensions(width, height);
    }

    public void feedEncodedVideo(byte[] annexBData, boolean isHevc) {
        EncodedFrameTap tap = this.encodedFrameTap;
        if (tap != null && annexBData != null && annexBData.length >= 4) {
            long nowMs = System.currentTimeMillis();
            tap.onEncodedVideoFrame(annexBData, isHevc, System.nanoTime() / 1000L, nowMs);
        }
        if (videoDecoder != null) {
            videoDecoder.feedAnnexB(annexBData, isHevc);
        }
    }

    public void feedBitmap(Bitmap bitmap, int width, int height) {
        latestBitmap.set(bitmap);
        lastBitmapW = width;
        lastBitmapH = height;
        if (!firstBitmapDelivered) {
            firstBitmapDelivered = true;
            if (listener != null) listener.onFirstFrameRendered("MJPEG", width, height);
        }
        if (listener != null) listener.onBitmapFrame(bitmap, width, height);
    }

    public void feedMjpegStats(int fps, int kbps) {
        if (listener != null) listener.onStats(fps, kbps, "MJPEG", lastBitmapW, lastBitmapH);
    }

    public Bitmap getLatestBitmap() {
        return latestBitmap.get();
    }

    public synchronized void feedAdpcmAudio(byte[] payload) {
        if (muted || payload == null || payload.length == 0) return;
        if (adpcmAudioPlayer == null) {
            adpcmAudioPlayer = new AdpcmAudioPlayer();
            adpcmAudioPlayer.setMuted(false);
        }
        adpcmAudioPlayer.playAdpcm(payload);
    }

    public synchronized void feedG711Audio(byte[] payload, boolean isMuLaw) {
        if (muted || payload == null || payload.length == 0) return;
        if (g711AudioPlayer == null) {
            g711AudioPlayer = new G711AudioPlayer();
            g711AudioPlayer.setMuted(false);
        }
        g711AudioPlayer.play(payload, isMuLaw);
    }

    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
        if (adpcmAudioPlayer != null) adpcmAudioPlayer.setMuted(muted);
        if (g711AudioPlayer != null) g711AudioPlayer.setMuted(muted);
    }

    public boolean isMuted() {
        return muted;
    }

    public synchronized void resetAudioState() {
        if (adpcmAudioPlayer != null) adpcmAudioPlayer.resetDecoderState();
    }

    public boolean startRecording(File outputFile) {
        return videoDecoder != null && videoDecoder.startRecording(outputFile);
    }

    public HardwareVideoDecoder.RecordingResult stopRecording() {
        if (videoDecoder == null) {
            return new HardwareVideoDecoder.RecordingResult(null, 0, false, "Decodificador de video no inicializado");
        }
        return videoDecoder.stopRecording();
    }

    public boolean isRecording() {
        return videoDecoder != null && videoDecoder.isRecording();
    }

    public synchronized void release() {
        if (videoDecoder != null) {
            videoDecoder.release();
            videoDecoder = null;
        }
        if (adpcmAudioPlayer != null) {
            adpcmAudioPlayer.release();
            adpcmAudioPlayer = null;
        }
        if (g711AudioPlayer != null) {
            g711AudioPlayer.release();
            g711AudioPlayer = null;
        }
        latestBitmap.set(null);
    }
}
