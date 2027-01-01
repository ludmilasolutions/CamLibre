package com.camlibre.app.media;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Hardware-accelerated H.264 / H.265 (HEVC) Annex-B decoder using Android MediaCodec.
 * Also supports direct MP4 recording (zero re-encoding) via MediaMuxer.
 */
public class HardwareVideoDecoder {

    public interface StatsListener {
        void onStats(int fps, int kbps, String codecName);
    }

    private final Surface surface;
    private final StatsListener statsListener;

    private MediaCodec codec;
    private boolean configured = false;
    private boolean isHevc = false;
    private int width = 1280;
    private int height = 720;

    private byte[] cachedVps;
    private byte[] cachedSps;
    private byte[] cachedPps;

    private long startTimeUs = 0;
    private int framesInWindow = 0;
    private long bytesInWindow = 0;
    private long lastStatsTs = 0;

    // Optional MP4 recording state
    private volatile boolean recording = false;
    private MediaMuxer muxer;
    private int muxerTrack = -1;
    private boolean muxerStarted = false;
    private long recordStartUs = 0;
    private File recordingFile;

    public HardwareVideoDecoder(Surface surface, StatsListener statsListener) {
        this.surface = surface;
        this.statsListener = statsListener;
    }

    public synchronized void setDimensions(int w, int h) {
        if (w > 0 && w <= 4096) this.width = w;
        if (h > 0 && h <= 4096) this.height = h;
    }

    public synchronized void startRecording(File outputFile) {
        this.recordingFile = outputFile;
        this.muxer = null;
        this.muxerTrack = -1;
        this.muxerStarted = false;
        this.recordStartUs = 0;
        this.recording = true;
    }

    public synchronized File stopRecording() {
        this.recording = false;
        File done = this.recordingFile;
        if (muxer != null) {
            try {
                if (muxerStarted) muxer.stop();
            } catch (Exception ignored) {}
            try {
                muxer.release();
            } catch (Exception ignored) {}
            muxer = null;
            muxerStarted = false;
            muxerTrack = -1;
        }
        return done;
    }

    public boolean isRecording() {
        return recording;
    }

    public synchronized void feedAnnexB(byte[] data, boolean hevcHint) {
        if (data == null || data.length < 4 || surface == null || !surface.isValid()) return;

        List<byte[]> nalUnits = splitAnnexBNals(data);
        if (nalUnits.isEmpty()) return;

        for (byte[] nal : nalUnits) {
            if (nal.length < 5) continue;
            int nalStart = (nal[2] == 1) ? 3 : 4;
            if (nalStart >= nal.length) continue;

            if (hevcHint) {
                int type = (nal[nalStart] >> 1) & 0x3F;
                if (type == 32) { cachedVps = nal; isHevc = true; }
                else if (type == 33) { cachedSps = nal; isHevc = true; }
                else if (type == 34) { cachedPps = nal; isHevc = true; }
            } else {
                int type = nal[nalStart] & 0x1F;
                if (type == 7) { cachedSps = nal; isHevc = false; }
                else if (type == 8) { cachedPps = nal; isHevc = false; }
            }
        }

        if (!configured) {
            if (isHevc && cachedVps != null && cachedSps != null && cachedPps != null) {
                initCodec(true);
            } else if (!isHevc && cachedSps != null && cachedPps != null) {
                initCodec(false);
            } else if (cachedSps != null) {
                initCodec(isHevc);
            } else {
                // Wait for first SPS/PPS keyframe
                return;
            }
        }

        if (codec == null) return;

        long nowUs = System.nanoTime() / 1000L;
        if (startTimeUs == 0) startTimeUs = nowUs;
        long ptsUs = nowUs - startTimeUs;

        boolean isKeyFrame = containsKeyFrame(nalUnits, isHevc);

        // Optional direct MP4 muxing
        if (recording) {
            writeToMuxer(data, ptsUs, isKeyFrame);
        }

        try {
            int inIdx = codec.dequeueInputBuffer(15000);
            if (inIdx >= 0) {
                ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                if (inBuf != null) {
                    inBuf.clear();
                    int copyLen = Math.min(data.length, inBuf.capacity());
                    inBuf.put(data, 0, copyLen);
                    codec.queueInputBuffer(inIdx, 0, copyLen, ptsUs, 0);
                }
            }

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int outIdx;
            while ((outIdx = codec.dequeueOutputBuffer(info, 0)) >= 0) {
                codec.releaseOutputBuffer(outIdx, true);
                framesInWindow++;
            }

            bytesInWindow += data.length;
            long nowMs = System.currentTimeMillis();
            if (lastStatsTs == 0) lastStatsTs = nowMs;
            long elapsed = nowMs - lastStatsTs;
            if (elapsed >= 1000 && statsListener != null) {
                int fps = (int) Math.round(framesInWindow * 1000.0 / elapsed);
                int kbps = (int) Math.round((bytesInWindow * 8.0) / elapsed);
                statsListener.onStats(fps, kbps, isHevc ? "H.265" : "H.264");
                framesInWindow = 0;
                bytesInWindow = 0;
                lastStatsTs = nowMs;
            }
        } catch (Exception e) {
            resetCodec();
        }
    }

    private void initCodec(boolean hevc) {
        try {
            String mime = hevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
            MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
            if (hevc) {
                if (cachedVps != null && cachedSps != null && cachedPps != null) {
                    byte[] csd0 = concat(cachedVps, cachedSps, cachedPps);
                    format.setByteBuffer("csd-0", ByteBuffer.wrap(csd0));
                }
            } else {
                if (cachedSps != null) format.setByteBuffer("csd-0", ByteBuffer.wrap(cachedSps));
                if (cachedPps != null) format.setByteBuffer("csd-1", ByteBuffer.wrap(cachedPps));
            }
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, surface, null, 0);
            codec.start();
            configured = true;
        } catch (Exception e) {
            resetCodec();
        }
    }

    private void writeToMuxer(byte[] data, long ptsUs, boolean isKeyFrame) {
        try {
            if (!muxerStarted) {
                if (!isKeyFrame || recordingFile == null) return;
                String mime = isHevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
                MediaFormat fmt = MediaFormat.createVideoFormat(mime, width, height);
                if (isHevc && cachedVps != null && cachedSps != null && cachedPps != null) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(concat(cachedVps, cachedSps, cachedPps)));
                } else if (!isHevc && cachedSps != null && cachedPps != null) {
                    fmt.setByteBuffer("csd-0", ByteBuffer.wrap(cachedSps));
                    fmt.setByteBuffer("csd-1", ByteBuffer.wrap(cachedPps));
                }
                muxer = new MediaMuxer(recordingFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                muxerTrack = muxer.addTrack(fmt);
                muxer.start();
                muxerStarted = true;
                recordStartUs = ptsUs;
            }
            if (muxerStarted && muxer != null && muxerTrack >= 0) {
                MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                bi.offset = 0;
                bi.size = data.length;
                bi.presentationTimeUs = Math.max(0, ptsUs - recordStartUs);
                bi.flags = isKeyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(muxerTrack, ByteBuffer.wrap(data), bi);
            }
        } catch (Exception ignored) {
            stopRecording();
        }
    }

    private void resetCodec() {
        configured = false;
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

    public static List<byte[]> splitAnnexBNals(byte[] data) {
        List<byte[]> result = new ArrayList<>();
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

    private static boolean containsKeyFrame(List<byte[]> nals, boolean hevc) {
        for (byte[] nal : nals) {
            int start = (nal.length > 3 && nal[2] == 1) ? 3 : 4;
            if (start >= nal.length) continue;
            if (hevc) {
                int type = (nal[start] >> 1) & 0x3F;
                if (type == 19 || type == 20) return true;
            } else {
                int type = nal[start] & 0x1F;
                if (type == 5) return true;
            }
        }
        return false;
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
