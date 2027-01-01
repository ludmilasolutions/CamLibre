package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import com.camlibre.app.R;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.PlaybackEngine;
import com.camlibre.app.nvr.RecordingExportManager;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.StorageBudgetManager;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CamLibreFileProvider;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.ui.design.AppLockManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Professional Local Historical Playback Activity (Fase L & Fase M).
 *
 * Uses Android's native VideoView / MediaPlayer with capability-gated speeds (0.5x–4.0x),
 * ±10s seeking, cross-segment auto-advance with discontinuity notices, protect toggle,
 * local bookmarks, lossless export, and secure CamLibreFileProvider sharing.
 */
public final class PlaybackActivity extends Activity {

    public static final String EXTRA_SEGMENT_ID = "segment_id";
    public static final String EXTRA_CAMERA_ID = "camera_id";
    public static final String EXTRA_FILE_PATH = "file_path";
    public static final String EXTRA_CONTENT_URI = "content_uri";
    public static final String EXTRA_DISPLAY_NAME = "display_name";

    private Palette palette;
    private AppPreferences prefs;
    private LocalNvrEngine nvrEngine;
    private String playbackPinnedId;
    private final PlaybackEngine playbackEngine = new PlaybackEngine();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService exportExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CamLibre-ExportIO");
        t.setDaemon(true);
        return t;
    });

    private VideoView videoView;
    private MediaPlayer activePlayer;
    private TextView txtTitle;
    private TextView txtMeta;
    private TextView txtTime;
    private SeekBar seekBar;
    private Button btnPlayPause;
    private Button btnSpeed;
    private Button btnMute;
    private Button btnProtect;

    private String directFilePath = "";
    private String directContentUri = "";
    private String directDisplayName = "";
    private boolean userSeeking = false;

    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (videoView != null && !userSeeking) {
                try {
                    int dur = videoView.getDuration();
                    int pos = videoView.getCurrentPosition();
                    if (dur > 0) {
                        seekBar.setMax(dur);
                        seekBar.setProgress(pos);
                        txtTime.setText(RecordingsRepository.formatDuration(pos)
                                + " / " + RecordingsRepository.formatDuration(dur));
                    }
                } catch (Exception ignored) {}
            }
            uiHandler.postDelayed(this, 500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        palette = ThemeManager.DARK_PALETTE;
        setTheme(R.style.Theme_CamLibre_Fullscreen);
        super.onCreate(savedInstanceState);

        AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled());
        ThemeManager.configureSystemBars(this, true);

        nvrEngine = LocalNvrEngine.getInstance(this);

        String segId = getIntent().getStringExtra(EXTRA_SEGMENT_ID);
        String camId = getIntent().getStringExtra(EXTRA_CAMERA_ID);
        directFilePath = getIntent().getStringExtra(EXTRA_FILE_PATH) != null
                ? getIntent().getStringExtra(EXTRA_FILE_PATH) : "";
        directContentUri = getIntent().getStringExtra(EXTRA_CONTENT_URI) != null
                ? getIntent().getStringExtra(EXTRA_CONTENT_URI) : "";
        directDisplayName = getIntent().getStringExtra(EXTRA_DISPLAY_NAME) != null
                ? getIntent().getStringExtra(EXTRA_DISPLAY_NAME) : getString(R.string.playback_title);

        if (nvrEngine != null && segId != null && !segId.isEmpty()) {
            List<SegmentRecord> segs = nvrEngine.getIndexRepository().querySegments(camId, 0, 0, false, 200, 0);
            playbackEngine.loadSegmentsAscending(segs);
            playbackEngine.selectSegmentById(segId);
        }

        buildUi();
        loadCurrentSource();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        videoView = new VideoView(this);
        videoView.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        root.addView(videoView);

        // Top HUD
        LinearLayout topHud = new LinearLayout(this);
        topHud.setOrientation(LinearLayout.HORIZONTAL);
        topHud.setGravity(Gravity.CENTER_VERTICAL);
        topHud.setBackgroundColor(0xC00B0F14);
        topHud.setPadding(ThemeManager.dp(this, 6), ThemeManager.dp(this, 8),
                ThemeManager.dp(this, 10), ThemeManager.dp(this, 8));
        topHud.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        View btnBack = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_back, getString(R.string.action_back), Color.WHITE, v -> finish());
        topHud.addView(btnBack);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        txtTitle = new TextView(this);
        txtTitle.setTextColor(Color.WHITE);
        txtTitle.setTextSize(15f);
        txtTitle.setTypeface(null, Typeface.BOLD);
        txtTitle.setMaxLines(1);
        titleCol.addView(txtTitle);

        txtMeta = new TextView(this);
        txtMeta.setTextColor(0xFFCBD5E1);
        txtMeta.setTextSize(11.5f);
        titleCol.addView(txtMeta);
        topHud.addView(titleCol);
        root.addView(topHud);

        // Bottom HUD
        LinearLayout bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setBackgroundColor(0xD90B0F14);
        bottomHud.setPadding(ThemeManager.dp(this, 12), ThemeManager.dp(this, 8),
                ThemeManager.dp(this, 12), ThemeManager.dp(this, 10));
        bottomHud.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        txtTime = new TextView(this);
        txtTime.setText("00:00 / 00:00");
        txtTime.setTextColor(0xFFE2E8F0);
        txtTime.setTextSize(12f);
        bottomHud.addView(txtTime);

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) {
                    txtTime.setText(RecordingsRepository.formatDuration(progress)
                            + " / " + RecordingsRepository.formatDuration(sb.getMax()));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                try { videoView.seekTo(sb.getProgress()); } catch (Exception ignored) {}
            }
        });
        bottomHud.addView(seekBar);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        btnPlayPause = makeControlBtn("❚❚", v -> togglePlayPause());
        Button btnRew = makeControlBtn(getString(R.string.playback_rewind), v -> seekByMs(-10_000));
        Button btnFwd = makeControlBtn(getString(R.string.playback_forward), v -> seekByMs(10_000));
        btnSpeed = makeControlBtn(getString(R.string.playback_speed, 1.0f), v -> cycleSpeed());
        btnMute = makeControlBtn("🔊", v -> toggleMute());
        Button btnPrev = makeControlBtn("⏮", v -> {
            SegmentRecord prev = playbackEngine.stepPreviousSegment();
            if (prev != null) loadCurrentSource();
        });
        Button btnNext = makeControlBtn("⏭", v -> advanceNextSegment());
        btnProtect = makeControlBtn("🔒", v -> toggleProtect());
        Button btnBookmark = makeControlBtn("★", v -> showAddBookmarkDialog());
        Button btnExport = makeControlBtn(getString(R.string.playback_export), v -> exportCurrentLossless());
        Button btnShare = makeControlBtn(getString(R.string.media_action_share), v -> shareCurrentSafely());

        controls.addView(btnPlayPause);
        controls.addView(btnRew);
        controls.addView(btnFwd);
        controls.addView(btnSpeed);
        controls.addView(btnMute);
        if (playbackEngine.getPlaylistSize() > 1) {
            controls.addView(btnPrev);
            controls.addView(btnNext);
        }
        if (playbackEngine.getCurrentSegment() != null) {
            controls.addView(btnProtect);
            controls.addView(btnBookmark);
        }
        controls.addView(btnExport);
        controls.addView(btnShare);

        scroll.addView(controls);
        bottomHud.addView(scroll);
        root.addView(bottomHud);

        setContentView(root);
        ThemeManager.applyEdgeToEdgePadding(topHud, bottomHud);
    }

    private Button makeControlBtn(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(12.5f);
        b.setMinWidth(ThemeManager.dp(this, 48));
        b.setMinHeight(ThemeManager.dp(this, 48));
        b.setPadding(ThemeManager.dp(this, 10), 0, ThemeManager.dp(this, 10), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, ThemeManager.dp(this, 48));
        lp.rightMargin = ThemeManager.dp(this, 6);
        b.setLayoutParams(lp);
        b.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF334155,
                ThemeManager.dp(this, 1), ThemeManager.dp(this, 10), 0x44438CFF));
        b.setOnClickListener(click);
        return b;
    }

    private void loadCurrentSource() {
        SegmentRecord seg = playbackEngine.getCurrentSegment();
        if (nvrEngine != null) {
            if (videoView != null) videoView.stopPlayback();
            nvrEngine.unpinSegment(playbackPinnedId);
            playbackPinnedId = seg == null ? null : seg.segmentId;
            nvrEngine.pinSegment(playbackPinnedId);
        }
        Uri uri = null;
        if (seg != null) {
            txtTitle.setText(seg.cameraName + " • " + DateFormat.getDateTimeInstance(
                    DateFormat.SHORT, DateFormat.SHORT).format(new Date(seg.startMs)));
            txtMeta.setText(seg.codec + (seg.hasAudio ? " • Audio" : " • " + getString(R.string.playback_video_only))
                    + " • " + RecordingsRepository.formatBytes(seg.sizeBytes)
                    + (seg.discontinuityNote.isEmpty() ? "" : (" • " + seg.discontinuityNote)));
            btnProtect.setText(seg.protectedFlag ? "🔒" : "🔓");
            if (seg.contentUri != null && !seg.contentUri.isEmpty() && StorageBudgetManager.isSafeLocalUri(seg.contentUri)) {
                uri = Uri.parse(seg.contentUri);
            } else if (seg.filePath != null && !seg.filePath.isEmpty()) {
                File f = new File(seg.filePath);
                if (f.exists()) uri = Uri.fromFile(f);
            }
        } else {
            txtTitle.setText(directDisplayName);
            txtMeta.setText(getString(R.string.playback_title));
            if (!directContentUri.isEmpty() && StorageBudgetManager.isSafeLocalUri(directContentUri)) {
                uri = Uri.parse(directContentUri);
            } else if (!directFilePath.isEmpty()) {
                File f = new File(directFilePath);
                if (f.exists()) uri = Uri.fromFile(f);
            }
        }

        if (uri == null) {
            Toast.makeText(this, getString(R.string.empty_recordings_title), Toast.LENGTH_LONG).show();
            return;
        }

        videoView.setOnPreparedListener(mp -> {
            activePlayer = mp;
            applyAudioAndSpeed();
            videoView.start();
            btnPlayPause.setText("❚❚");
            uiHandler.removeCallbacks(progressTick);
            uiHandler.post(progressTick);
        });
        videoView.setOnCompletionListener(mp -> {
            if (playbackEngine.getPlaylistSize() > 1) {
                advanceNextSegment();
            } else {
                btnPlayPause.setText("▶");
            }
        });
        videoView.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, "Error de reproducción local (" + what + ")", Toast.LENGTH_LONG).show();
            return true;
        });
        videoView.setVideoURI(uri);
    }

    private void advanceNextSegment() {
        PlaybackEngine.SegmentTransition tr = playbackEngine.advanceToNextSegment(true);
        if (tr.nextSegment != null) {
            if (!tr.notice.isEmpty()) {
                Toast.makeText(this, tr.notice, Toast.LENGTH_SHORT).show();
            }
            loadCurrentSource();
        } else {
            Toast.makeText(this, tr.notice, Toast.LENGTH_SHORT).show();
            btnPlayPause.setText("▶");
        }
    }

    private void togglePlayPause() {
        try {
            if (videoView.isPlaying()) {
                videoView.pause();
                btnPlayPause.setText("▶");
            } else {
                videoView.start();
                btnPlayPause.setText("❚❚");
            }
        } catch (Exception ignored) {}
    }

    private void seekByMs(int delta) {
        try {
            int next = Math.max(0, Math.min(videoView.getDuration(), videoView.getCurrentPosition() + delta));
            videoView.seekTo(next);
        } catch (Exception ignored) {}
    }

    private void cycleSpeed() {
        float[] speeds = PlaybackEngine.getSupportedPlaybackSpeeds(Build.VERSION.SDK_INT);
        float cur = playbackEngine.getCurrentSpeed();
        int idx = 0;
        for (int i = 0; i < speeds.length; i++) {
            if (Math.abs(speeds[i] - cur) < 0.05f) { idx = (i + 1) % speeds.length; break; }
        }
        playbackEngine.setSpeed(speeds[idx], Build.VERSION.SDK_INT);
        btnSpeed.setText(getString(R.string.playback_speed, playbackEngine.getCurrentSpeed()));
        applyAudioAndSpeed();
    }

    private void toggleMute() {
        playbackEngine.setMuted(!playbackEngine.isMuted());
        btnMute.setText(playbackEngine.isMuted() ? "🔇" : "🔊");
        applyAudioAndSpeed();
    }

    private void applyAudioAndSpeed() {
        if (activePlayer == null) return;
        try {
            float vol = playbackEngine.isMuted() ? 0f : 1f;
            activePlayer.setVolume(vol, vol);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PlaybackParams pp = activePlayer.getPlaybackParams();
                pp.setSpeed(playbackEngine.getCurrentSpeed());
                activePlayer.setPlaybackParams(pp);
            }
        } catch (Exception ignored) {}
    }

    private void toggleProtect() {
        SegmentRecord seg = playbackEngine.getCurrentSegment();
        if (seg == null || nvrEngine == null) return;
        if (seg.protectedFlag) {
            nvrEngine.getProtectedManager().unprotectSegment(seg.segmentId);
            seg.protectedFlag = false;
        } else {
            nvrEngine.getProtectedManager().protectSegment(seg.segmentId, "Protegida desde reproductor");
            seg.protectedFlag = true;
        }
        btnProtect.setText(seg.protectedFlag ? "🔒" : "🔓");
    }

    private void showAddBookmarkDialog() {
        SegmentRecord seg = playbackEngine.getCurrentSegment();
        if (seg == null || nvrEngine == null) return;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(this, 16);
        form.setPadding(pad, pad, pad, pad);
        EditText etTitle = new EditText(this);
        etTitle.setHint(getString(R.string.nvr_bookmark_title_hint));
        EditText etNote = new EditText(this);
        etNote.setHint(getString(R.string.nvr_bookmark_note_hint));
        form.addView(etTitle);
        form.addView(etNote);

        long offsetMs = 0L;
        try { offsetMs = Math.max(0L, videoView.getCurrentPosition()); } catch (Exception ignored) {}
        final long markTs = seg.startMs + offsetMs;

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.nvr_bookmark_add))
                .setView(form)
                .setPositiveButton(getString(R.string.action_save), (d, w) -> {
                    nvrEngine.getProtectedManager().addBookmark(
                            seg.segmentId, seg.cameraId, markTs,
                            etTitle.getText().toString(), etNote.getText().toString());
                    Toast.makeText(this, "Marcador guardado localmente", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(getString(R.string.action_cancel), null)
                .show();
    }

    private void exportCurrentLossless() {
        File src = resolveCurrentDiskFile();
        if (src == null || nvrEngine == null) {
            Toast.makeText(this, "Solo disponible para archivos locales de CamLibre", Toast.LENGTH_SHORT).show();
            return;
        }
        String outName = "CamLibre_Export_" + System.currentTimeMillis() + ".mp4";
        SegmentRecord selected = playbackEngine.getCurrentSegment();
        final String pinId = selected == null ? null : selected.segmentId;
        nvrEngine.pinSegment(pinId);
        exportExec.execute(() -> {
            try {
                RecordingExportManager.ExportResult res = nvrEngine.getExportManager().exportFullSegment(
                        src, nvrEngine.getExportsDir(), outName, new AtomicBoolean(false), null);
                runOnUiThread(() -> Toast.makeText(this,
                        res.success ? getString(R.string.playback_exported, res.exportedFile.getName()) : res.message,
                        Toast.LENGTH_LONG).show());
            } finally {
                nvrEngine.unpinSegment(pinId);
            }
        });
    }

    private void shareCurrentSafely() {
        Uri shareUri = null;
        File diskFile = resolveCurrentDiskFile();
        if (diskFile != null) {
            shareUri = CamLibreFileProvider.buildUriForFile(this, diskFile);
        } else if (!directContentUri.isEmpty() && directContentUri.startsWith("content://")) {
            shareUri = Uri.parse(directContentUri);
        }
        if (shareUri == null) {
            Toast.makeText(this, "No se pudo preparar un URI seguro para compartir", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("video/mp4");
        share.putExtra(Intent.EXTRA_STREAM, shareUri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.media_action_share)));
    }

    private File resolveCurrentDiskFile() {
        SegmentRecord seg = playbackEngine.getCurrentSegment();
        String path = seg != null ? seg.filePath : directFilePath;
        if (path == null || path.isEmpty()) return null;
        File f = new File(path);
        return f.exists() ? f : null;
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { if (videoView != null && videoView.isPlaying()) videoView.pause(); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        exportExec.shutdown();
        if (nvrEngine != null) nvrEngine.unpinSegment(playbackPinnedId);
        try { if (videoView != null) videoView.stopPlayback(); } catch (Exception ignored) {}
    }
}
