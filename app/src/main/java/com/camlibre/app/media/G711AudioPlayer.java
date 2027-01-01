package com.camlibre.app.media;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Pure-Java G.711 A-law (PCMA, RTP PT 8) and u-law (PCMU, RTP PT 0) 8 kHz mono
 * decoder + Android AudioTrack player for standard ONVIF/RTSP IP cameras.
 */
public class G711AudioPlayer {

    private static final int MAX_PACKET_BYTES = 16 * 1024;

    private AudioTrack track;
    private volatile boolean muted = true;

    public G711AudioPlayer() {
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
    }

    public boolean isMuted() {
        return muted;
    }

    public synchronized void play(byte[] payload, boolean isMuLaw) {
        if (muted || track == null || payload == null || payload.length == 0 || payload.length > MAX_PACKET_BYTES) {
            return;
        }
        short[] pcm = isMuLaw ? decodeMuLaw(payload) : decodeALaw(payload);
        try {
            track.write(pcm, 0, pcm.length);
        } catch (Exception ignored) {}
    }

    public static short[] decodeALaw(byte[] data) {
        if (data == null || data.length == 0) return new short[0];
        int len = Math.min(data.length, MAX_PACKET_BYTES);
        short[] out = new short[len];
        for (int i = 0; i < len; i++) {
            int aVal = (data[i] & 0xFF) ^ 0x55;
            int t = (aVal & 0x0F) << 4;
            int seg = (aVal & 0x70) >> 4;
            switch (seg) {
                case 0: t += 8; break;
                case 1: t += 0x108; break;
                default: t += 0x108; t <<= (seg - 1); break;
            }
            out[i] = (short) ((aVal & 0x80) != 0 ? t : -t);
        }
        return out;
    }

    public static short[] decodeMuLaw(byte[] data) {
        if (data == null || data.length == 0) return new short[0];
        int len = Math.min(data.length, MAX_PACKET_BYTES);
        short[] out = new short[len];
        for (int i = 0; i < len; i++) {
            int uVal = ~(data[i] & 0xFF);
            int t = ((uVal & 0x0F) << 3) + 0x84;
            t <<= ((uVal & 0x70) >> 4);
            out[i] = (short) ((uVal & 0x80) != 0 ? (0x84 - t) : (t - 0x84));
        }
        return out;
    }

    public synchronized void release() {
        if (track != null) {
            try { track.stop(); } catch (Exception ignored) {}
            try { track.release(); } catch (Exception ignored) {}
            track = null;
        }
    }
}
