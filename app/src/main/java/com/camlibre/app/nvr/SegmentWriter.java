package com.camlibre.app.nvr;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import com.camlibre.app.media.HardwareVideoDecoder;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/**
 * Direct-Stream Segmented MP4 Writer (Fase D & Fase G).
 *
 * Key engineering guarantees:
 * - Direct remux of encoded H.264 / H.265 Annex-B access units WITHOUT video re-encoding
 *   and WITHOUT requiring a Surface or hardware MediaCodec decoder!
 * - Waits strictly for complete parameter sets (SPS+PPS for H.264; VPS+SPS+PPS for H.265)
 *   AND a valid IDR keyframe before starting any segment.
 * - Enforces strictly monotonic presentation timestamps (guards against out-of-order B-frame
 *   or camera clock jump regressions without corrupting MP4 edit lists).
 * - Automatically detects codec changes, parameter-set/resolution changes, and segment duration
 *   thresholds (default 5 min), rotating cleanly on the next keyframe boundary.
 * - Honestly classifies audio & MJPEG compatibility:
 *     - AAC (ADTS/raw) eligible for direct MP4 audio track when audio recording is explicitly enabled.
 *     - G.711 A-law / u-law / IMA-ADPCM are NOT silently shoved into invalid MP4 tracks: flagged video-only
 *       unless native AAC encoding is active.
 *     - MJPEG is never wrapped into fake/invalid MP4 containers.
 */
public final class SegmentWriter {

    public enum AudioRecordCapability {
        VIDEO_ONLY_BY_POLICY("Solo video (audio desactivado por privacidad)"),
        AAC_DIRECT_SUPPORTED("Video + Audio AAC directo"),
        AUDIO_FORMAT_UNSUPPORTED_IN_MP4("Solo video (codec de audio no compatible directo con MP4)"),
        NO_AUDIO_TRACK("Solo video (la cámara no envía audio)");

        public final String labelEs;
        AudioRecordCapability(String labelEs) { this.labelEs = labelEs; }
    }

    /**
     * Abstraction over Android MediaMuxer so JVM/Device Lab tests can inject deterministic
     * sinks or simulate disk-full / I/O write failures at any sample.
     */
    public interface MuxerSink {
        void open(File outputFile, String videoMime, int width, int height,
                  byte[] csd0, byte[] csd1, boolean hasAacAudio, int sampleRate, int channels) throws IOException;
        void writeVideoSample(byte[] data, long ptsUs, boolean keyFrame) throws IOException;
        void writeAudioSample(byte[] data, long ptsUs) throws IOException;
        void closeAndFinalize() throws IOException;
        void abortAndRelease();
    }

    /** Default native Android MediaMuxer implementation (zero external dependencies). */
    public static final class AndroidMediaMuxerSink implements MuxerSink {
        private MediaMuxer muxer;
        private int videoTrack = -1;
        private int audioTrack = -1;
        private boolean started = false;

        @Override
        public void open(File outputFile, String videoMime, int width, int height,
                         byte[] csd0, byte[] csd1, boolean hasAacAudio, int sampleRate, int channels) throws IOException {
            muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaFormat vf = MediaFormat.createVideoFormat(videoMime, Math.max(16, width), Math.max(16, height));
            if (csd0 != null) vf.setByteBuffer("csd-0", ByteBuffer.wrap(csd0));
            if (csd1 != null) vf.setByteBuffer("csd-1", ByteBuffer.wrap(csd1));
            videoTrack = muxer.addTrack(vf);

            if (hasAacAudio && sampleRate > 0 && channels > 0) {
                MediaFormat af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels);
                // Minimal AudioSpecificConfig (AAC-LC)
                byte[] asc = buildAacAudioSpecificConfig(sampleRate, channels);
                af.setByteBuffer("csd-0", ByteBuffer.wrap(asc));
                audioTrack = muxer.addTrack(af);
            }
            muxer.start();
            started = true;
        }

        @Override
        public void writeVideoSample(byte[] data, long ptsUs, boolean keyFrame) throws IOException {
            if (!started || muxer == null || videoTrack < 0) throw new IOException("Muxer no iniciado");
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            bi.offset = 0;
            bi.size = data.length;
            bi.presentationTimeUs = ptsUs;
            bi.flags = keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
            muxer.writeSampleData(videoTrack, ByteBuffer.wrap(data), bi);
        }

        @Override
        public void writeAudioSample(byte[] data, long ptsUs) throws IOException {
            if (!started || muxer == null || audioTrack < 0) return;
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            bi.offset = 0;
            bi.size = data.length;
            bi.presentationTimeUs = ptsUs;
            bi.flags = 0;
            muxer.writeSampleData(audioTrack, ByteBuffer.wrap(data), bi);
        }

        @Override
        public void closeAndFinalize() throws IOException {
            if (muxer != null) {
                try {
                    if (started) muxer.stop();
                } finally {
                    try { muxer.release(); } catch (Exception ignored) {}
                    muxer = null;
                    started = false;
                }
            }
        }

        @Override
        public void abortAndRelease() {
            if (muxer != null) {
                try { if (started) muxer.stop(); } catch (Exception ignored) {}
                try { muxer.release(); } catch (Exception ignored) {}
                muxer = null;
                started = false;
            }
        }

        private static byte[] buildAacAudioSpecificConfig(int sampleRate, int channels) {
            int freqIdx = 4; // 44100 default
            int[] freqs = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000};
            for (int i = 0; i < freqs.length; i++) {
                if (freqs[i] == sampleRate) { freqIdx = i; break; }
            }
            int objType = 2; // AAC-LC
            int b0 = (objType << 3) | (freqIdx >> 1);
            int b1 = ((freqIdx & 1) << 7) | ((channels & 0x0F) << 3);
            return new byte[]{(byte) b0, (byte) b1};
        }
    }

    public static final class WriteOutcome {
        public final boolean rotationNeeded;
        public final RecordingState.TerminationReason rotationReason;
        public final boolean frameWritten;
        public final boolean ptsAdjusted;

        public WriteOutcome(boolean rotationNeeded, RecordingState.TerminationReason rotationReason,
                            boolean frameWritten, boolean ptsAdjusted) {
            this.rotationNeeded = rotationNeeded;
            this.rotationReason = rotationReason;
            this.frameWritten = frameWritten;
            this.ptsAdjusted = ptsAdjusted;
        }
    }

    private final MuxerSink sink;
    private final long targetSegmentDurationMs;
    private final boolean audioRequested;

    private File activeTempFile;
    private boolean opened = false;
    private boolean isHevc = false;
    private int width = 1280;
    private int height = 720;
    private byte[] cachedVps;
    private byte[] cachedSps;
    private byte[] cachedPps;

    private long segmentWallStartMs = 0L;
    private long firstPtsUs = -1L;
    private long lastVideoPtsUs = -1L;
    private long lastAudioPtsUs = -1L;
    private int videoFramesWritten = 0;
    private int audioFramesWritten = 0;
    private long bytesWritten = 0L;
    private int nonMonotonicPtsCorrections = 0;
    private boolean aacTrackActive = false;
    private AudioRecordCapability audioCapability = AudioRecordCapability.VIDEO_ONLY_BY_POLICY;

    public SegmentWriter(MuxerSink sink, int segmentDurationMinutes, boolean audioRequested) {
        this.sink = sink != null ? sink : new AndroidMediaMuxerSink();
        int safeMins = RecordingPolicyEngine.CameraRecordingPolicy.sanitizeSegmentMinutes(segmentDurationMinutes);
        this.targetSegmentDurationMs = safeMins * 60_000L;
        this.audioRequested = audioRequested;
        this.audioCapability = audioRequested
                ? AudioRecordCapability.NO_AUDIO_TRACK
                : AudioRecordCapability.VIDEO_ONLY_BY_POLICY;
    }

    /** Evaluates honest audio recording capability for a given codec string. */
    public static AudioRecordCapability classifyAudioCapability(boolean audioRequested, String audioCodec) {
        if (!audioRequested) return AudioRecordCapability.VIDEO_ONLY_BY_POLICY;
        if (audioCodec == null || audioCodec.trim().isEmpty()) return AudioRecordCapability.NO_AUDIO_TRACK;
        String norm = audioCodec.trim().toUpperCase(java.util.Locale.US);
        if (norm.contains("AAC") || norm.contains("MP4A")) {
            return AudioRecordCapability.AAC_DIRECT_SUPPORTED;
        }
        // G.711 (PCMA/PCMU) and IMA-ADPCM are NOT natively accepted as raw tracks by Android MediaMuxer MP4
        return AudioRecordCapability.AUDIO_FORMAT_UNSUPPORTED_IN_MP4;
    }

    /** MJPEG cannot be directly remuxed into a valid H.264/H.265 MP4 without expensive re-encoding. */
    public static boolean supportsDirectMp4Remux(String protocolOrCodec) {
        if (protocolOrCodec == null) return false;
        String p = protocolOrCodec.trim().toUpperCase(java.util.Locale.US);
        return !p.contains("MJPEG") && !p.contains("JPEG");
    }

    public synchronized void prepareNewSegment(File tempFile, int widthHint, int heightHint, String sourceAudioCodec) {
        this.activeTempFile = tempFile;
        if (widthHint > 0 && widthHint <= 4096) this.width = widthHint;
        if (heightHint > 0 && heightHint <= 4096) this.height = heightHint;
        this.audioCapability = classifyAudioCapability(audioRequested, sourceAudioCodec);
        this.aacTrackActive = (this.audioCapability == AudioRecordCapability.AAC_DIRECT_SUPPORTED);
        this.opened = false;
        this.segmentWallStartMs = 0L;
        this.firstPtsUs = -1L;
        this.lastVideoPtsUs = -1L;
        this.lastAudioPtsUs = -1L;
        this.videoFramesWritten = 0;
        this.audioFramesWritten = 0;
        this.bytesWritten = 0L;
        this.nonMonotonicPtsCorrections = 0;
    }

    /**
     * Feeds an encoded H.264 or H.265 Annex-B access unit directly to the MP4 muxer.
     * Detects codec/resolution changes and keyframe-aligned segment duration boundaries.
     */
    public synchronized WriteOutcome writeAccessUnit(byte[] annexBData, boolean hevcHint,
                                                     long sourcePtsUs, long nowWallMs) throws IOException {
        if (annexBData == null || annexBData.length < 4 || activeTempFile == null) {
            return new WriteOutcome(false, RecordingState.TerminationReason.NONE, false, false);
        }

        List<byte[]> nals = HardwareVideoDecoder.splitAnnexBNals(annexBData);
        if (nals.isEmpty()) {
            return new WriteOutcome(false, RecordingState.TerminationReason.NONE, false, false);
        }

        boolean codecChanged = opened && (hevcHint != isHevc);
        boolean paramSetChanged = false;
        for (byte[] nal : nals) {
            int t = HardwareVideoDecoder.extractNalType(nal, hevcHint);
            if (t < 0) continue;
            if (hevcHint) {
                if (t == 32 && !Arrays.equals(cachedVps, nal)) { cachedVps = nal; paramSetChanged = true; }
                else if (t == 33 && !Arrays.equals(cachedSps, nal)) { cachedSps = nal; paramSetChanged = true; }
                else if (t == 34 && !Arrays.equals(cachedPps, nal)) { cachedPps = nal; paramSetChanged = true; }
            } else {
                if (t == 7 && !Arrays.equals(cachedSps, nal)) { cachedSps = nal; paramSetChanged = true; }
                else if (t == 8 && !Arrays.equals(cachedPps, nal)) { cachedPps = nal; paramSetChanged = true; }
            }
        }

        if (codecChanged) {
            return new WriteOutcome(true, RecordingState.TerminationReason.CODEC_CHANGED, false, false);
        }
        if (opened && paramSetChanged) {
            return new WriteOutcome(true, RecordingState.TerminationReason.RESOLUTION_CHANGED, false, false);
        }

        boolean isKeyFrame = HardwareVideoDecoder.containsKeyFrame(nals, hevcHint);

        // If active segment reached target duration, rotate cleanly RIGHT ON the next IDR keyframe
        if (opened && isKeyFrame && segmentWallStartMs > 0
                && (nowWallMs - segmentWallStartMs) >= targetSegmentDurationMs) {
            return new WriteOutcome(true, RecordingState.TerminationReason.SEGMENT_ROTATED, false, false);
        }

        if (!opened) {
            boolean paramsReady = hevcHint
                    ? (cachedVps != null && cachedSps != null && cachedPps != null)
                    : (cachedSps != null && cachedPps != null);
            if (!paramsReady || !isKeyFrame) {
                // Wait strictly for full parameter sets + valid IDR keyframe
                return new WriteOutcome(false, RecordingState.TerminationReason.NONE, false, false);
            }
            this.isHevc = hevcHint;
            String mime = hevcHint ? "video/hevc" : "video/avc";
            byte[] csd0;
            byte[] csd1 = null;
            if (hevcHint) {
                csd0 = concat3(cachedVps, cachedSps, cachedPps);
            } else {
                csd0 = cachedSps;
                csd1 = cachedPps;
            }
            sink.open(activeTempFile, mime, width, height, csd0, csd1, aacTrackActive, 16000, 1);
            opened = true;
            segmentWallStartMs = nowWallMs;
            firstPtsUs = sourcePtsUs >= 0 ? sourcePtsUs : (nowWallMs * 1000L);
        }

        long rawRelPts = (sourcePtsUs >= 0 ? sourcePtsUs : (nowWallMs * 1000L)) - firstPtsUs;
        if (rawRelPts < 0) rawRelPts = 0;

        // Monotonic PTS guard (protects against B-frame reorder/clock regression crashes in MediaMuxer)
        boolean ptsAdjusted = false;
        long safePts = rawRelPts;
        if (lastVideoPtsUs >= 0 && safePts <= lastVideoPtsUs) {
            safePts = lastVideoPtsUs + 33_333L; // +33.3 ms monotonic fallback
            ptsAdjusted = true;
            nonMonotonicPtsCorrections++;
        }
        lastVideoPtsUs = safePts;

        sink.writeVideoSample(annexBData, safePts, isKeyFrame);
        videoFramesWritten++;
        bytesWritten += annexBData.length;
        return new WriteOutcome(false, RecordingState.TerminationReason.NONE, true, ptsAdjusted);
    }

    public synchronized void writeAacAudioFrame(byte[] aacPayload, long sourcePtsUs, long nowWallMs) throws IOException {
        if (!opened || !aacTrackActive || aacPayload == null || aacPayload.length == 0) return;
        long rawRelPts = (sourcePtsUs >= 0 ? sourcePtsUs : (nowWallMs * 1000L)) - firstPtsUs;
        if (rawRelPts < 0) rawRelPts = 0;
        if (lastAudioPtsUs >= 0 && rawRelPts <= lastAudioPtsUs) {
            rawRelPts = lastAudioPtsUs + 21_333L;
        }
        lastAudioPtsUs = rawRelPts;
        sink.writeAudioSample(aacPayload, rawRelPts);
        audioFramesWritten++;
        bytesWritten += aacPayload.length;
    }

    public synchronized void closeSegment() throws IOException {
        if (opened) {
            try {
                sink.closeAndFinalize();
            } finally {
                opened = false;
            }
        } else {
            sink.abortAndRelease();
        }
    }

    public synchronized void abortSegment() {
        opened = false;
        sink.abortAndRelease();
    }

    public boolean isOpened() { return opened; }
    public boolean isHevc() { return isHevc; }
    public String getCodecLabel() { return isHevc ? "H.265" : "H.264"; }
    public int getVideoFramesWritten() { return videoFramesWritten; }
    public int getAudioFramesWritten() { return audioFramesWritten; }
    public long getBytesWritten() { return bytesWritten; }
    public long getSegmentWallStartMs() { return segmentWallStartMs; }
    public int getNonMonotonicPtsCorrections() { return nonMonotonicPtsCorrections; }
    public boolean isAacTrackActive() { return aacTrackActive && audioFramesWritten > 0; }
    public AudioRecordCapability getAudioCapability() { return audioCapability; }
    public File getActiveTempFile() { return activeTempFile; }

    private static byte[] concat3(byte[] a, byte[] b, byte[] c) {
        byte[] out = new byte[a.length + b.length + c.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        System.arraycopy(c, 0, out, a.length + b.length, c.length);
        return out;
    }
}
