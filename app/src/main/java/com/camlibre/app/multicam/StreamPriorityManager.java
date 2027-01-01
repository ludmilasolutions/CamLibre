package com.camlibre.app.multicam;

import com.camlibre.app.model.CameraProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 6-Tier Stream Priority Manager (Fase F):
 * 1. Focused / Fullscreen camera (1000)
 * 2. Active PTZ camera (900)
 * 3. User-initiated active recording (850)
 * 4. Visible favorite camera (600)
 * 5. Other visible grid cameras (400)
 * 6. Off-screen / hidden cameras (100)
 */
public final class StreamPriorityManager {

    public static final int PRIORITY_FOCUSED = 1000;
    public static final int PRIORITY_PTZ = 900;
    public static final int PRIORITY_RECORDING = 850;
    public static final int PRIORITY_VISIBLE_FAVORITE = 600;
    public static final int PRIORITY_VISIBLE = 400;
    public static final int PRIORITY_OFFSCREEN = 100;

    public static final class StreamCandidate {
        public final CameraProfile profile;
        public final boolean focused;
        public final boolean ptzActive;
        public final boolean recording;
        public final boolean visible;
        public final int slotIndex;
        public final int score;

        public StreamCandidate(CameraProfile profile, boolean focused, boolean ptzActive,
                               boolean recording, boolean visible, int slotIndex) {
            this.profile = profile;
            this.focused = focused;
            this.ptzActive = ptzActive;
            this.recording = recording;
            this.visible = visible;
            this.slotIndex = slotIndex;
            this.score = computeScore(profile, focused, ptzActive, recording, visible);
        }
    }

    private StreamPriorityManager() {}

    public static int computeScore(CameraProfile profile, boolean focused, boolean ptzActive,
                                   boolean recording, boolean visible) {
        if (focused) return PRIORITY_FOCUSED;
        if (ptzActive) return PRIORITY_PTZ;
        if (recording) return PRIORITY_RECORDING;
        if (visible && profile != null && profile.favorite) return PRIORITY_VISIBLE_FAVORITE;
        if (visible) return PRIORITY_VISIBLE;
        return PRIORITY_OFFSCREEN;
    }

    public static List<StreamCandidate> rankCandidates(List<StreamCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) return Collections.emptyList();
        List<StreamCandidate> sorted = new ArrayList<>(candidates);
        Collections.sort(sorted, (a, b) -> {
            int cmp = Integer.compare(b.score, a.score);
            if (cmp != 0) return cmp;
            return Integer.compare(a.slotIndex, b.slotIndex);
        });
        return sorted;
    }
}
