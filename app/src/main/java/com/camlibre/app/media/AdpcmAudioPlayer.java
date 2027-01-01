package com.camlibre.app.media;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Decodes V380 8kHz mono IMA-ADPCM audio packets and plays them via Android AudioTrack.
 */
public class AdpcmAudioPlayer {

    private static final int MAX_PACKET_BYTES = 32 * 1024;

    private static final int[] INDEX_TABLE = {
            -1, -1, -1, -1, 2, 4, 6, 8,
            -1, -1, -1, -1, 2, 4, 6, 8
    };

    private static final int[] STEP_TABLE = {
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17,
            19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
            50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
            130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
            337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
            876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
            2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358,
            5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
            15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
    };

    private AudioTrack track;
    private volatile boolean muted = true;
    private int predictor = 0;
    private int stepIndex = 0;

    public AdpcmAudioPlayer() {
        try {
            int minBuf = AudioTrack.getMinBufferSize(
                    8000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 4096;
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(8000)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuf, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.play();
        } catch (Exception ignored) {
            track = null;
        }
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            resetDecoderState();
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public synchronized void resetDecoderState() {
        predictor = 0;
        stepIndex = 0;
    }

    public synchronized void playAdpcm(byte[] adpcm) {
        if (muted || track == null || adpcm == null || adpcm.length == 0 || adpcm.length > MAX_PACKET_BYTES) {
            return;
        }
        short[] pcm = decodeImaAdpcm(adpcm);
        try {
            track.write(pcm, 0, pcm.length);
        } catch (Exception ignored) {}
    }

    public short[] decodeImaAdpcm(byte[] data) {
        if (data == null || data.length == 0) return new short[0];
        int len = Math.min(data.length, MAX_PACKET_BYTES);
        short[] out = new short[len * 2];
        int outIdx = 0;
        for (int i = 0; i < len; i++) {
            byte b = data[i];
            out[outIdx++] = decodeNibble(b & 0x0F);
            out[outIdx++] = decodeNibble((b >> 4) & 0x0F);
        }
        return out;
    }

    private short decodeNibble(int nibble) {
        int step = STEP_TABLE[stepIndex];
        int diff = step >> 3;
        if ((nibble & 1) != 0) diff += step >> 2;
        if ((nibble & 2) != 0) diff += step >> 1;
        if ((nibble & 4) != 0) diff += step;
        if ((nibble & 8) != 0) predictor -= diff;
        else predictor += diff;

        if (predictor > 32767) predictor = 32767;
        else if (predictor < -32768) predictor = -32768;

        stepIndex += INDEX_TABLE[nibble & 0x0F];
        if (stepIndex < 0) stepIndex = 0;
        else if (stepIndex > 88) stepIndex = 88;

        return (short) predictor;
    }

    public synchronized void release() {
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) {}
            try { track.release(); } catch (Exception ignored) {}
            track = null;
        }
    }
}
