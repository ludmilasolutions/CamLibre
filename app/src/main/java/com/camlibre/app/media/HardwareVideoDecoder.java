package com.camlibre.app.media;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Hardware-accelerated H.264 / H.265 (HEVC) Annex-B decoder using Android MediaCodec.
 *
 * Hardened in v1.0.1:
 * - Requires complete parameter sets (SPS+PPS for H.264; VPS+SPS+PPS for H.265) before init.
 * - Reconfigures automatically on codec switch or SPS/VPS change.
 * - Detects real decoded dimensions via MediaCodec.INFO_OUTPUT_FORMAT_CHANGED.
 * - Feeds individual NAL units without silent buffer truncation.
 * - Controlled backpressure dropping non-keyframes if decoder falls behind.
 * - Distinguishes received bytes from truly rendered frames.
 * - Safe MP4 recording (video-only) starting strictly on valid IDR keyframe with monotonic PTS
 *   and ISO-BMFF integrity validation on finalization.
 */
public class HardwareVideoDecoder {

    public interface Callback {
        void onFirstFrameRendered(String codecName, int width, int height);
        void onResolutionChanged(int width, int height, String codecName);
        void onStats(int renderedFps, int receivedKbps, String codecName, int width, int height);
        void onMediaError(String message);
        void onFrameDropped();
        void onRecordingStateChanged(String state);
    }

    public static final class RecordingResult {
        public final File file;
        public final int framesWritten;
        public final boolean validMp4;
        public final boolean videoOnly;
        public final String message;

        public RecordingResult(File file, int framesWritten, boolean validMp4, String message) {
            this.file = file;
            this.framesWritten = framesWritten;
            this.validMp4 = validMp4;
            this.videoOnly = true;
            this.message = message;
        }
    }

    private final Surface surface;
    private final Callback callback;

    private MediaCodec codec;
    private boolean configured = false;
    private boolean isHevc = false;
    private boolean firstFrameDelivered = false;
    private int width = 1280;
    private int height = 720;

    private byte[] cachedVps;
    private byte[] cachedSps;
    private byte[] cachedPps;

    private long startTimeUs = 0;
    private long lastPtsUs = -1;
    private int renderedFramesInWindow = 0;
    private long receivedBytesInWindow = 0;
    private long lastStatsTs = 0;
    private int consecutiveDequeueMisses = 0;
    private boolean awaitingKeyFrameRecovery = false;

    // Optional MP4 recording state (video-only)
    private volatile boolean recording = false;
    private MediaMuxer muxer;
    private int muxerTrack = -1;
    private boolean muxerStarted = false;
    private long recordStartUs = 0;
    private long lastMuxerPtsUs = -1;
    private int recordedVideoFrames = 0;
    private File recordingFile;

    public HardwareVideoDecoder(Surface surface, Callback callback) {
        this.surface = surface;
        this.callback = callback;
    }

    public synchronized void setDimensions(int w, int h) {
        if (w > 0 && w <= 4096) this.width = w;
        if (h > 0 && h <= 4096) this.height = h;
    }

    public synchronized boolean startRecording(File outputFile) {
        if (outputFile == null) return false;
        this.recordingFile = outputFile;
        this.muxer = null;
        this.muxerTrack = -1;
        this.muxerStarted = false;
        this.recordStartUs = 0;
        this.lastMuxerPtsUs = -1;
        this.recordedVideoFrames = 0;
        this.recording = true;
        if (callback != null) {
            callback.onRecordingStateChanged("ESPERANDO KEYFRAME (solo video)");
        }
        return true;
    }

    public synchronized RecordingResult stopRecording() {
        boolean wasRecording = this.recording;
        this.recording = false;
        File target = this.recordingFile;
        int frames = this.recordedVideoFrames;
        boolean started = this.muxerStarted;

        if (muxer != null) {
            try {
                if (muxerStarted) {
                    muxer.stop();
                }
            } catch (Exception e) {
                if (callback != null) {
                    callback.onMediaError("Error finalizando contenedor MP4: " + e.getMessage());
                }
            }
            try {
                muxer.release();
            } catch (Exception ignored) {}
            muxer = null;
            muxerStarted = false;
            muxerTrack = -1;
        }
        this.recordingFile = null;
        this.recordedVideoFrames = 0;

        if (callback != null) {
            callback.onRecordingStateChanged("INACTIVA (solo video)");
        }

        if (!wasRecording || target == null) {
            return new RecordingResult(null, 0, false, "No había grabación activa");
        }
        if (!started || frames == 0) {
            return new RecordingResult(target, 0, false, "No se recibió un keyframe válido durante la grabación");
        }
        Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(target);
        return new RecordingResult(target, frames, check.valid, check.reason);
    }

    public boolean isRecording() {
        return recording;
    }

    public synchronized void feedAnnexB(byte[] data, boolean hevcHint) {
        if (data == null || data.length < 4 || surface == null || !surface.isValid()) return;

        List<byte[]> nalUnits = splitAnnexBNals(data);
        if (nalUnits.isEmpty()) return;

        receivedBytesInWindow += data.length;

        boolean codecChanged = configured && (hevcHint != isHevc);
        boolean paramSetChanged = false;

        for (byte[] nal : nalUnits) {
            int nalType = extractNalType(nal, hevcHint);
            if (nalType < 0) continue;

            if (hevcHint) {
                if (nalType == 32) {
                    if (!Arrays.equals(cachedVps, nal)) { cachedVps = nal; paramSetChanged = true; }
                } else if (nalType == 33) {
                    if (!Arrays.equals(cachedSps, nal)) { cachedSps = nal; paramSetChanged = true; }
                } else if (nalType == 34) {
                    if (!Arrays.equals(cachedPps, nal)) { cachedPps = nal; paramSetChanged = true; }
                }
            } else {
                if (nalType == 7) {
                    if (!Arrays.equals(cachedSps, nal)) { cachedSps = nal; paramSetChanged = true; }
                } else if (nalType == 8) {
                    if (!Arrays.equals(cachedPps, nal)) { cachedPps = nal; paramSetChanged = true; }
                }
            }
        }

        if (codecChanged) {
            cachedVps = null;
            cachedSps = null;
            cachedPps = null;
            resetCodec();
            // Re-capture parameter sets from this frame
            for (byte[] nal : nalUnits) {
                int nalType = extractNalType(nal, hevcHint);
                if (hevcHint) {
                    if (nalType == 32) cachedVps = nal;
                    else if (nalType == 33) cachedSps = nal;
                    else if (nalType == 34) cachedPps = nal;
                } else {
                    if (nalType == 7) cachedSps = nal;
                    else if (nalType == 8) cachedPps = nal;
                }
            }
        } else if (configured && paramSetChanged) {
            // Resolution or codec profile changed mid-stream: cleanly reconfigure
            resetCodec();
        }

        if (!configured) {
            if (hevcHint) {
                if (cachedVps != null && cachedSps != null && cachedPps != null) {
                    isHevc = true;
                    initCodec(true);
                } else {
                    return; // Wait until full HEVC VPS+SPS+PPS are present
                }
            } else {
                if (cachedSps != null && cachedPps != null) {
                    isHevc = false;
                    initCodec(false);
                } else {
                    return; // Wait until full H.264 SPS+PPS are present
                }
            }
        }

        if (codec == null) return;

        long ptsUs = nextMonotonicPtsUs();
        boolean isKeyFrame = containsKeyFrame(nalUnits, isHevc);

        // Optional direct MP4 recording (video-only)
        if (recording) {
            writeAccessUnitToMuxer(data, ptsUs, isKeyFrame);
        }

        // Backpressure recovery: if decoder fell behind, skip P-frames until next IDR keyframe
        if (awaitingKeyFrameRecovery) {
            if (!isKeyFrame) {
                if (callback != null) callback.onFrameDropped();
                drainDecoderOutput();
                return;
            }
            awaitingKeyFrameRecovery = false;
        }

        // Feed NAL units individually to avoid overflowing a single input buffer
        for (byte[] nal : nalUnits) {
            if (nal.length < 4) continue;
            try {
                int inIdx = codec.dequeueInputBuffer(8000);
                if (inIdx < 0) {
                    consecutiveDequeueMisses++;
                    if (callback != null) callback.onFrameDropped();
                    if (consecutiveDequeueMisses >= 4) {
                        awaitingKeyFrameRecovery = true;
                        consecutiveDequeueMisses = 0;
                    }
                    drainDecoderOutput();
                    return;
                }
                consecutiveDequeueMisses = 0;

                ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                if (inBuf == null) {
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0);
                    continue;
                }
                if (nal.length > inBuf.capacity()) {
                    // Never silently truncate: skip oversized NAL and wait for next keyframe
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0);
                    awaitingKeyFrameRecovery = true;
                    if (callback != null) {
                        callback.onMediaError("NAL excede capacidad del buffer MediaCodec (" + nal.length + " > " + inBuf.capacity() + ")");
                    }
                    return;
                }

                inBuf.clear();
                inBuf.put(nal);
                int nalType = extractNalType(nal, isHevc);
                int flags = isConfigNal(nalType, isHevc) ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0;
                codec.queueInputBuffer(inIdx, 0, nal.length, ptsUs, flags);
            } catch (Exception e) {
                if (callback != null) {
                    callback.onMediaError("Error alimentando MediaCodec: " + e.getMessage());
                }
                resetCodec();
                return;
            }
        }

        drainDecoderOutput();
        emitStatsIfDue();
    }

    private void drainDecoderOutput() {
        if (codec == null) return;
        try {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int outIdx;
            while ((outIdx = codec.dequeueOutputBuffer(info, 0)) >= 0
                    || outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFmt = codec.getOutputFormat();
                    int newW = extractFormatWidth(outFmt, width);
                    int newH = extractFormatHeight(outFmt, height);
                    if (newW > 0 && newH > 0 && (newW != width || newH != height)) {
                        width = newW;
                        height = newH;
                        if (callback != null) {
                            callback.onResolutionChanged(width, height, isHevc ? "H.265" : "H.264");
                        }
                    }
                } else {
                    boolean doRender = info.size > 0;
                    codec.releaseOutputBuffer(outIdx, doRender);
                    if (doRender) {
                        renderedFramesInWindow++;
                        if (!firstFrameDelivered) {
                            firstFrameDelivered = true;
                            if (callback != null) {
                                callback.onFirstFrameRendered(isHevc ? "H.265" : "H.264", width, height);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (callback != null) {
                callback.onMediaError("Error renderizando salida MediaCodec: " + e.getMessage());
            }
            resetCodec();
        }
    }

    private void emitStatsIfDue() {
        long nowMs = System.currentTimeMillis();
        if (lastStatsTs == 0) {
            lastStatsTs = nowMs;
            return;
        }
        long elapsed = nowMs - lastStatsTs;
        if (elapsed >= 1000 && callback != null) {
            int fps = (int) Math.round(renderedFramesInWindow * 1000.0 / elapsed);
            int kbps = (int) Math.round((receivedBytesInWindow * 8.0) / elapsed);
            callback.onStats(fps, kbps, isHevc ? "H.265" : "H.264", width, height);
            renderedFramesInWindow = 0;
            receivedBytesInWindow = 0;
            lastStatsTs = nowMs;
        }
    }

    private long nextMonotonicPtsUs() {
        long nowUs = System.nanoTime() / 1000L;
        if (startTimeUs == 0) startTimeUs = nowUs;
        long pts = nowUs - startTimeUs;
        if (pts <= lastPtsUs) {
            pts = lastPtsUs + 1000L; // +1 ms monotonic guarantee
        }
        lastPtsUs = pts;
        return pts;
    }

    private void initCodec(boolean hevc) {
        try {
            String mime = hevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
            MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
            if (hevc) {
                format.setByteBuffer("csd-0", ByteBuffer.wrap(concat(cachedVps, cachedSps, cachedPps)));
            } else {
                format.setByteBuffer("csd-0", ByteBuffer.wrap(cachedSps));
                format.setByteBuffer("csd-1", ByteBuffer.wrap(cachedPps));
            }
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, surface, null, 0);
            codec.start();
            configured = true;
            awaitingKeyFrameRecovery = false;
        } catch (Exception e) {
            if (callback != null) {
                callback.onMediaError("Error inicializando MediaCodec (" + (hevc ? "H.265" : "H.264") + "): " + e.getMessage());
            }
            resetCodec();
        }
    }

    private void writeAccessUnitToMuxer(byte[] data, long ptsUs, boolean isKeyFrame) {
        try {
            if (!muxerStarted) {
                if (!isKeyFrame || recordingFile == null) return;
                if (isHevc && (cachedVps == null || cachedSps == null || cachedPps == null)) return;
                if (!isHevc && (cachedSps == null || cachedPps == null)) return;

                String mime = isHevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
                MediaFormat fmt = MediaFormat.createVideoFormat(mime, width, height);
                if (isHevc) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(concat(cachedVps, cachedSps, cachedPps)));
                } else {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(cachedSps));
                    fmt.setByteBuffer("csd-1", ByteBuffer.wrap(cachedPps));
                }
                muxer = new MediaMuxer(recordingFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                muxerTrack = muxer.addTrack(fmt);
                muxer.start();
                muxerStarted = true;
                recordStartUs = ptsUs;
                lastMuxerPtsUs = -1;
                if (callback != null) {
                    callback.onRecordingStateChanged("GRABANDO MP4 (solo video)");
                }
            }
            if (muxerStarted && muxer != null && muxerTrack >= 0) {
                long relPts = Math.max(0L, ptsUs - recordStartUs);
                if (relPts <= lastMuxerPtsUs) {
                    relPts = lastMuxerPtsUs + 1000L;
                }
                lastMuxerPtsUs = relPts;

                MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                bi.offset = 0;
                bi.size = data.length;
                bi.presentationTimeUs = relPts;
                bi.flags = isKeyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(muxerTrack, ByteBuffer.wrap(data), bi);
                recordedVideoFrames++;
            }
        } catch (Exception e) {
            if (callback != null) {
                callback.onMediaError("Error escribiendo grabación MP4: " + e.getMessage());
            }
            stopRecording();
        }
    }

    private void resetCodec() {
        configured = false;
        firstFrameDelivered = false;
        consecutiveDequeueMisses = 0;
        if (codec != null) {
            try { codec.stop(); } catch (Exception ignored) {}
            try { codec.release(); } catch (Exception ignored) {}
            codec = null;
        }
    }

    public synchronized void release() {
        stopRecording();
        resetCodec();
    }

    private static int extractFormatWidth(MediaFormat fmt, int fallback) {
        try {
            if (fmt.containsKey("crop-right") && fmt.containsKey("crop-left")) {
                return fmt.getInteger("crop-right") - fmt.getInteger("crop-left") + 1;
            }
            if (fmt.containsKey(MediaFormat.KEY_WIDTH)) {
                return fmt.getInteger(MediaFormat.KEY_WIDTH);
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static int extractFormatHeight(MediaFormat fmt, int fallback) {
        try {
            if (fmt.containsKey("crop-bottom") && fmt.containsKey("crop-top")) {
                return fmt.getInteger("crop-bottom") - fmt.getInteger("crop-top") + 1;
            }
            if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                return fmt.getInteger(MediaFormat.KEY_HEIGHT);
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    public static int extractNalType(byte[] nal, boolean hevc) {
        if (nal == null || nal.length < 4) return -1;
        int start = (nal[2] == 1) ? 3 : ((nal.length > 4 && nal[2] == 0 && nal[3] == 1) ? 4 : -1);
        if (start < 0 || start >= nal.length) return -1;
        return hevc ? ((nal[start] >> 1) & 0x3F) : (nal[start] & 0x1F);
    }

    public static boolean isConfigNal(int nalType, boolean hevc) {
        if (hevc) return nalType == 32 || nalType == 33 || nalType == 34;
        return nalType == 7 || nalType == 8;
    }

    public static boolean containsKeyFrame(List<byte[]> nals, boolean hevc) {
        for (byte[] nal : nals) {
            int type = extractNalType(nal, hevc);
            if (hevc) {
                if (type == 19 || type == 20) return true;
            } else {
                if (type == 5) return true;
            }
        }
        return false;
    }

    public static List<byte[]> splitAnnexBNals(byte[] data) {
        List<byte[]> result = new ArrayList<>();
        if (data == null || data.length < 3) return result;
        int start = -1;
        for (int i = 0; i <= data.length - 3; i++) {
            int codeLen = 0;
            if (i <= data.length - 4 && data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 0 && data[i + 3] == 1) {
                codeLen = 4;
            } else if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                codeLen = 3;
            }
            if (codeLen > 0) {
                if (start >= 0 && i > start) {
                    byte[] nal = new byte[i - start];
                    System.arraycopy(data, start, nal, 0, nal.length);
                    result.add(nal);
                }
                start = i;
                i += codeLen - 1;
            }
        }
        if (start >= 0 && start < data.length) {
            byte[] nal = new byte[data.length - start];
            System.arraycopy(data, start, nal, 0, nal.length);
            result.add(nal);
        }
        return result;
    }

    private static byte[] concat(byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) total += a.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, out, pos, a.length);
            pos += a.length;
        }
        return out;
    }
}
