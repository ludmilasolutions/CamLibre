package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.storage.PreviewCacheManager;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.ui.design.AppLockManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.PtzControlView;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Professional Live Player (Fases G & H) powered by Universal Camera Engine 2.0.
 *
 * Features:
 * - Aspect-ratio preserving video canvas with Digital Pinch-to-Zoom (1.0x–4.0x), Double-Tap Zoom,
 *   Pan when zoomed, and explicit "Digital Nx • Reset" badge (strictly separate from Optical PTZ Zoom).
 * - Capability-gated controls (never shows unsupported controls or fake 2-way mic).
 * - Dedicated PtzControlView guaranteeing STOP on release/cancel/detach/exit + 12s safety timeout.
 * - Play/Pause, live RecordingIndicator timer, atomic MediaStore export, and real PreviewCache capture.
 * - Honest LIVE badge ONLY when a real frame is rendered and session is STREAMING.
 */
public class StreamActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_CAMERA_ID = "camera_id";
    public static final String EXTRA_GROUP_CAMERA_IDS = "group_camera_ids";
    private static final float MIN_DIGITAL_ZOOM = 1.0f;
    private static final float MAX_DIGITAL_ZOOM = 4.0f;

    private AppPreferences prefs;
    private Palette palette;
    private CameraProfile camera;
    private java.util.ArrayList<String> groupCameraIds = new java.util.ArrayList<>();
    private CameraStore store;
    private PreviewCacheManager previewCache;
    private CameraConnectionManager connectionManager;
    private volatile CameraSession activeSession;

    private FrameLayout videoViewport;
    private SurfaceView videoSurface;
    private ImageView mjpegView;
    private LinearLayout centerOverlaySlot;
    private LinearLayout topHud;
    private LinearLayout bottomHud;
    private PtzControlView ptzControlView;

    private TextView txtCamTitle;
    private TextView txtLiveBadge;
    private TextView txtTelemetry;
    private TextView txtRecordingBadge;
    private TextView txtDigitalZoomBadge;

    private ImageButton btnPlayPause;
    private ImageButton btnAudio;
    private ImageButton btnSnapshot;
    private ImageButton btnRecord;
    private Button btnQuality;
    private ImageButton btnPtzToggle;
    private Button btnLight;
    private ImageButton btnFullscreen;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    private final AtomicInteger streamGeneration = new AtomicInteger(0);
    private final AtomicReference<Bitmap> pendingMjpegFrame = new AtomicReference<>(null);
    private final AtomicBoolean mjpegUiPostPending = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private float digitalScale = 1.0f;
    private float panX = 0f;
    private float panY = 0f;
    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private boolean draggingPan = false;

    private boolean hudVisible = true;
    private boolean surfaceReady = false;
    private boolean activityStarted = false;
    private boolean userPaused = false;
    private boolean hasRenderedFrame = false;
    private boolean previewSavedThisSession = false;
    private boolean fullscreenLandscape = false;
    private int videoWidth = 16;
    private int videoHeight = 9;
    private int lightModeIndex = 0; // 0=Auto, 1=On, 2=Off
    private long recordingStartMs = 0L;
    private final java.util.concurrent.ExecutorService nvrCommands =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile String manualNvrCameraId;
    private volatile boolean nvrCommandPending;
    private final com.camlibre.app.ai.MotionDetector motionDetector = new com.camlibre.app.ai.MotionDetector();
    private final com.camlibre.app.ai.EventDeduplicator motionDedup = new com.camlibre.app.ai.EventDeduplicator();
    private final com.camlibre.app.ai.SmartAlertManager motionAlerts = new com.camlibre.app.ai.SmartAlertManager();
    private com.camlibre.app.ai.EventRecordingCoordinator eventRecorder;
    private volatile boolean motionBusy;
    private final Runnable motionTick = new Runnable() {
        @Override public void run() {
            if (!activityStarted || !prefs.isLiveMotionEnabled()) return;
            mainHandler.postDelayed(this, 1000);
            if (motionBusy || !surfaceReady || !hasRenderedFrame || activeSession == null
                    || camera.getCameraProtocol() == CameraProtocol.MJPEG || nvrCommands.isShutdown()) return;
            final int generation = streamGeneration.get();
            final CameraProfile target = camera;
            final Bitmap frame = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888);
            motionBusy = true;
            try {
                PixelCopy.request(videoSurface, frame, result -> {
                    if (result != PixelCopy.SUCCESS || generation != streamGeneration.get() || nvrCommands.isShutdown()) {
                        frame.recycle();
                        motionBusy = false;
                        return;
                    }
                    nvrCommands.execute(() -> {
                        try {
                            if (generation != streamGeneration.get() || !prefs.isLiveMotionEnabled()) return;
                            com.camlibre.app.nvr.LocalNvrEngine nvr =
                                    com.camlibre.app.nvr.LocalNvrEngine.getInstance(getApplicationContext());
                            if (eventRecorder == null) eventRecorder = new com.camlibre.app.ai.EventRecordingCoordinator(nvr, 65536);
                            int expired = eventRecorder.tickPostEventExpirations(System.currentTimeMillis());
                            if (expired > 0 && nvr.getActiveRecordingCount() == 0)
                                com.camlibre.app.nvr.ForegroundRecordingService.stopServiceCleanly(getApplicationContext());
                            com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals env =
                                    com.camlibre.app.nvr.LocalNvrEngine.readEnvironment(getApplicationContext());
                            if (!com.camlibre.app.ai.SmartAlertManager.computeAdaptivePlan(env.thermalSeverity,
                                    env.lowMemory, env.batteryPercent, env.charging, nvr.getActiveRecordingCount()).analysisAllowed) {
                                eventRecorder.stopOwned(target.id, System.currentTimeMillis(), getApplicationContext());
                                return;
                            }
                            int[] pixels = new int[96 * 54];
                            frame.getPixels(pixels, 0, 96, 0, 0, 96, 54);
                            byte[] luma = new byte[pixels.length];
                            for (int i = 0; i < pixels.length; i++) {
                                int rgb = pixels[i];
                                luma[i] = (byte) (((rgb >> 16 & 255) * 77 + (rgb >> 8 & 255) * 150 + (rgb & 255) * 29) >> 8);
                            }
                            com.camlibre.app.ai.MotionDetector.MotionAnalysisResult event =
                                    motionDetector.analyzeLumaFrame(target.id, luma, 96, 54, System.currentTimeMillis());
                            if (event.event == null || generation != streamGeneration.get()) return;
                            boolean existed = nvr.isRecording(target.id);
                            boolean recorded = eventRecorder.onRealMotionEvent(target, event.event,
                                    new com.camlibre.app.nvr.ai.Mission05Contracts.EventRecordingPolicy(true, 0, 15),
                                    env, null);
                            if (recorded && !existed && eventRecorder.ownsRecording(target.id)) {
                                if (!com.camlibre.app.nvr.ForegroundRecordingService.startIfAuthorized(
                                        getApplicationContext(), nvr.getActiveRecordingCount())) {
                                    eventRecorder.stopOwned(target.id, System.currentTimeMillis(), getApplicationContext());
                                } else {
                                    mainHandler.post(() -> {
                                        if (generation != streamGeneration.get()) return;
                                        mainHandler.removeCallbacks(recordingTimerTick);
                                        mainHandler.post(recordingTimerTick);
                                    });
                                }
                            }
                            if (motionDedup.evaluate(event.event, 15000, 30000).allowAlertNotification) {
                                java.util.Calendar now = java.util.Calendar.getInstance();
                                motionAlerts.dispatchLocalAlert(getApplicationContext(), event.event, target.name,
                                        motionDetector.getZoneConfig(target.id),
                                        now.get(java.util.Calendar.HOUR_OF_DAY)*60 + now.get(java.util.Calendar.MINUTE));
                            }
                        } catch (RuntimeException failure) {
                            if (eventRecorder != null)
                                eventRecorder.stopOwned(target.id, System.currentTimeMillis(), getApplicationContext());
                        } finally {
                            frame.recycle();
                            motionBusy = false;
                        }
                    });
                }, mainHandler);
            } catch (RuntimeException unavailable) {
                frame.recycle();
                motionBusy = false;
            }
        }
    };


    private final Runnable recordingTimerTick = new Runnable() {
        @Override
        public void run() {
            com.camlibre.app.nvr.LocalNvrEngine.ActiveRecordingSession rec =
                    com.camlibre.app.nvr.LocalNvrEngine.getInstance(StreamActivity.this)
                            .getActiveSession(camera.id);
            if (rec != null) {
                boolean writing = rec.state == com.camlibre.app.nvr.RecordingState.RECORDING;
                long elapsed = Math.max(0, System.currentTimeMillis() - rec.sessionStartMs);
                txtRecordingBadge.setText(writing ? "● REC " + RecordingsRepository.formatDuration(elapsed)
                        : getString(R.string.player_record_start) + "…");
                txtRecordingBadge.setVisibility(View.VISIBLE);
                mainHandler.postDelayed(this, 1000L);
            } else {
                txtRecordingBadge.setVisibility(View.GONE);
                btnRecord.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        palette = ThemeManager.DARK_PALETTE;
        setTheme(R.style.Theme_CamLibre_Fullscreen);
        super.onCreate(savedInstanceState);

        if (prefs.isKeepScreenOn()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled());
        ThemeManager.configureSystemBars(this, true);

        store = new CameraStore(this);
        previewCache = new PreviewCacheManager(this);
        connectionManager = CameraEngine.getInstance().getConnectionManager();
        connectionManager.configureAccess(this);

        String camId = getIntent().getStringExtra(EXTRA_CAMERA_ID);
        java.util.ArrayList<String> incomingGroup = getIntent().getStringArrayListExtra(EXTRA_GROUP_CAMERA_IDS);
        if (incomingGroup != null) {
            groupCameraIds.clear();
            groupCameraIds.addAll(incomingGroup);
        }
        camera = store.findById(camId);
        if (camera == null) {
            Toast.makeText(this, getString(R.string.empty_search_title), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        buildPlayerUi();
        setupGestures();
        applyCapabilitiesToUi(camera.verifiedCapabilities != null
                ? camera.verifiedCapabilities
                : CameraCapabilities.none());
        registerWifiMonitor();
    }

    private void buildPlayerUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // Video Viewport (centered aspect-ratio container)
        videoViewport = new FrameLayout(this);
        videoViewport.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        videoViewport.setBackgroundColor(Color.BLACK);

        videoSurface = new SurfaceView(this);
        videoSurface.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        videoSurface.getHolder().addCallback(this);

        mjpegView = new ImageView(this);
        mjpegView.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        mjpegView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mjpegView.setVisibility(View.GONE);

        boolean isMjpeg = camera.getCameraProtocol() == CameraProtocol.MJPEG;
        if (isMjpeg) {
            videoSurface.setVisibility(View.GONE);
            mjpegView.setVisibility(View.VISIBLE);
        }
        videoViewport.addView(videoSurface);
        videoViewport.addView(mjpegView);
        root.addView(videoViewport);

        // Center Status / Loading / Error overlay
        centerOverlaySlot = new LinearLayout(this);
        centerOverlaySlot.setOrientation(LinearLayout.VERTICAL);
        centerOverlaySlot.setGravity(Gravity.CENTER);
        int cPad = ThemeManager.dp(this, 24);
        centerOverlaySlot.setPadding(cPad, cPad, cPad, cPad);
        centerOverlaySlot.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        showCenterLoading(getString(R.string.status_connecting));
        root.addView(centerOverlaySlot);

        // Top HUD
        topHud = new LinearLayout(this);
        topHud.setOrientation(LinearLayout.HORIZONTAL);
        topHud.setGravity(Gravity.CENTER_VERTICAL);
        topHud.setBackgroundColor(0xB30B0F14);
        topHud.setPadding(ThemeManager.dp(this, 4), ThemeManager.dp(this, 8),
                ThemeManager.dp(this, 6), ThemeManager.dp(this, 8));
        topHud.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        View btnBack = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_back, getString(R.string.action_back), Color.WHITE, v -> finish());

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout nameLine = new LinearLayout(this);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);

        txtCamTitle = new TextView(this);
        txtCamTitle.setText(camera.name);
        txtCamTitle.setTextColor(Color.WHITE);
        txtCamTitle.setTextSize(15.5f);
        txtCamTitle.setTypeface(null, Typeface.BOLD);
        txtCamTitle.setMaxLines(1);
        nameLine.addView(txtCamTitle);

        txtLiveBadge = new TextView(this);
        txtLiveBadge.setText("● " + getString(R.string.status_live));
        txtLiveBadge.setTextColor(Color.WHITE);
        txtLiveBadge.setTextSize(10.5f);
        txtLiveBadge.setTypeface(null, Typeface.BOLD);
        txtLiveBadge.setBackground(ThemeManager.roundedRect(0xFFDC2626, 0, 0, ThemeManager.dp(this, 6)));
        txtLiveBadge.setPadding(ThemeManager.dp(this, 6), ThemeManager.dp(this, 2),
                ThemeManager.dp(this, 6), ThemeManager.dp(this, 2));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = ThemeManager.dp(this, 8);
        txtLiveBadge.setLayoutParams(llp);
        txtLiveBadge.setVisibility(View.GONE); // NEVER shown until real frame is rendered!
        nameLine.addView(txtLiveBadge);
        titleCol.addView(nameLine);

        txtTelemetry = new TextView(this);
        txtTelemetry.setText(camera.protocol + " • " + getString(R.string.status_connecting));
        txtTelemetry.setTextColor(0xFFCBD5E1);
        txtTelemetry.setTextSize(11.5f);
        titleCol.addView(txtTelemetry);

        Button btnDiag = new Button(this);
        btnDiag.setText("Diag");
        btnDiag.setAllCaps(false);
        btnDiag.setTextColor(Color.WHITE);
        btnDiag.setTextSize(12f);
        btnDiag.setMinWidth(ThemeManager.dp(this, 48));
        btnDiag.setMinHeight(ThemeManager.dp(this, 48));
        btnDiag.setContentDescription(getString(R.string.player_diagnostics));
        btnDiag.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF334155, ThemeManager.dp(this, 1), ThemeManager.dp(this, 10), 0x44438CFF));
        btnDiag.setOnClickListener(v -> showDiagnosticsDialog());

        View btnEditCam = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_settings,
                getString(R.string.player_camera_settings), Color.WHITE, v -> {
                    Intent i = new Intent(this, OnboardingActivity.class);
                    i.putExtra(OnboardingActivity.EXTRA_EDIT_CAMERA_ID, camera.id);
                    startActivity(i);
                });

        topHud.addView(btnBack);
        topHud.addView(titleCol);
        if (groupCameraIds.size() > 1) {
            Button btnPrev = new Button(this);
            btnPrev.setText("◀");
            btnPrev.setTextColor(Color.WHITE);
            btnPrev.setTextSize(13f);
            btnPrev.setMinWidth(ThemeManager.dp(this, 48));
            btnPrev.setMinHeight(ThemeManager.dp(this, 48));
            btnPrev.setContentDescription(getString(R.string.focus_prev_camera));
            btnPrev.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF334155, ThemeManager.dp(this, 1), ThemeManager.dp(this, 10), 0x44438CFF));
            btnPrev.setOnClickListener(v -> switchFocusedCamera(-1));

            Button btnNext = new Button(this);
            btnNext.setText("▶");
            btnNext.setTextColor(Color.WHITE);
            btnNext.setTextSize(13f);
            btnNext.setMinWidth(ThemeManager.dp(this, 48));
            btnNext.setMinHeight(ThemeManager.dp(this, 48));
            btnNext.setContentDescription(getString(R.string.focus_next_camera));
            btnNext.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF334155, ThemeManager.dp(this, 1), ThemeManager.dp(this, 10), 0x44438CFF));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, ThemeManager.dp(this, 48));
            nlp.leftMargin = ThemeManager.dp(this, 4);
            nlp.rightMargin = ThemeManager.dp(this, 4);
            btnNext.setLayoutParams(nlp);
            btnNext.setOnClickListener(v -> switchFocusedCamera(1));

            topHud.addView(btnPrev);
            topHud.addView(btnNext);
        }
        topHud.addView(btnDiag);
        topHud.addView(btnEditCam);
        root.addView(topHud);

        // Floating Recording Indicator + Digital Zoom Badge (top-right under HUD)
        LinearLayout badgesCol = new LinearLayout(this);
        badgesCol.setOrientation(LinearLayout.VERTICAL);
        badgesCol.setGravity(Gravity.END);
        FrameLayout.LayoutParams bclp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        bclp.setMargins(0, ThemeManager.dp(this, 76), ThemeManager.dp(this, 14), 0);
        badgesCol.setLayoutParams(bclp);

        txtRecordingBadge = new TextView(this);
        txtRecordingBadge.setTextColor(Color.WHITE);
        txtRecordingBadge.setTextSize(12f);
        txtRecordingBadge.setTypeface(null, Typeface.BOLD);
        txtRecordingBadge.setBackground(ThemeManager.roundedRect(0xE6DC2626, 0, 0, ThemeManager.dp(this, 999)));
        txtRecordingBadge.setPadding(ThemeManager.dp(this, 10), ThemeManager.dp(this, 5),
                ThemeManager.dp(this, 10), ThemeManager.dp(this, 5));
        txtRecordingBadge.setVisibility(View.GONE);
        badgesCol.addView(txtRecordingBadge);

        txtDigitalZoomBadge = new TextView(this);
        txtDigitalZoomBadge.setTextColor(Color.WHITE);
        txtDigitalZoomBadge.setTextSize(11.5f);
        txtDigitalZoomBadge.setTypeface(null, Typeface.BOLD);
        txtDigitalZoomBadge.setBackground(ThemeManager.roundedRect(0xCC1C2430, 0xFF22D3EE, ThemeManager.dp(this, 1), ThemeManager.dp(this, 999)));
        txtDigitalZoomBadge.setPadding(ThemeManager.dp(this, 10), ThemeManager.dp(this, 6),
                ThemeManager.dp(this, 10), ThemeManager.dp(this, 6));
        txtDigitalZoomBadge.setContentDescription(getString(R.string.player_digital_zoom_reset));
        LinearLayout.LayoutParams zblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        zblp.topMargin = ThemeManager.dp(this, 6);
        txtDigitalZoomBadge.setLayoutParams(zblp);
        txtDigitalZoomBadge.setVisibility(View.GONE);
        txtDigitalZoomBadge.setOnClickListener(v -> resetDigitalZoom());
        badgesCol.addView(txtDigitalZoomBadge);
        root.addView(badgesCol);

        // PTZ Control Center Overlay (Fase H)
        ptzControlView = new PtzControlView(this, palette, new PtzControlView.Listener() {
            @Override public void onPtzCommand(ProtocolAdapter.PtzCommand command) {
                CameraSession s = activeSession;
                if (s != null) s.sendPtz(command);
            }
            @Override public void onPresetsRequested() {
                showPresetsDialog();
            }
        });
        FrameLayout.LayoutParams ptzLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        ptzLp.setMargins(0, 0, ThemeManager.dp(this, 14), ThemeManager.dp(this, 88));
        ptzControlView.setLayoutParams(ptzLp);
        ptzControlView.setVisibility(View.GONE);
        root.addView(ptzControlView);

        // Bottom HUD (Scrollable action dock — strictly capability-gated)
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.HORIZONTAL);
        bottomHud.setGravity(Gravity.CENTER_VERTICAL);
        bottomHud.setBackgroundColor(0xCC0B0F14);
        bottomHud.setPadding(ThemeManager.dp(this, 8), ThemeManager.dp(this, 8),
                ThemeManager.dp(this, 8), ThemeManager.dp(this, 10));
        bottomHud.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        HorizontalScrollView dockScroll = new HorizontalScrollView(this);
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);

        btnPlayPause = makeDockIcon(R.drawable.ic_cl_pause, getString(R.string.player_play_pause), v -> togglePlayPause());
        btnAudio = makeDockIcon(R.drawable.ic_cl_audio_off, getString(R.string.player_audio_off), v -> toggleAudio());
        btnSnapshot = makeDockIcon(R.drawable.ic_cl_photo, getString(R.string.player_snapshot), v -> takeSnapshot());
        btnRecord = makeDockIcon(R.drawable.ic_cl_record, getString(R.string.player_record_start), v -> toggleRecording());
        btnQuality = makeDockPill(camera.hdQuality ? "HD" : "SD", getString(R.string.player_quality), v -> toggleQuality());
        btnPtzToggle = makeDockIcon(R.drawable.ic_cl_ptz, getString(R.string.player_ptz), v -> {
            boolean show = ptzControlView.getVisibility() != View.VISIBLE;
            ptzControlView.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) ptzControlView.forceStop();
        });
        btnLight = makeDockPill(getString(R.string.light_auto), getString(R.string.player_light), v -> cycleLight());
        btnFullscreen = makeDockIcon(R.drawable.ic_cl_fullscreen, getString(R.string.player_fullscreen), v -> toggleFullscreenOrientation());

        dock.addView(btnPlayPause);
        dock.addView(btnAudio);
        dock.addView(btnSnapshot);
        dock.addView(btnRecord);
        dock.addView(btnQuality);
        dock.addView(btnPtzToggle);
        dock.addView(btnLight);
        dock.addView(btnFullscreen);

        dockScroll.addView(dock);
        bottomHud.addView(dockScroll);
        root.addView(bottomHud);

        setContentView(root);
        ThemeManager.applyEdgeToEdgePadding(topHud, bottomHud);
    }

    private ImageButton makeDockIcon(int iconRes, String desc, View.OnClickListener click) {
        ImageButton ib = CamLibreComponents.createIconButton(this, palette, iconRes, desc, Color.WHITE, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ThemeManager.dp(this, 50), ThemeManager.dp(this, 48));
        lp.rightMargin = ThemeManager.dp(this, 6);
        ib.setLayoutParams(lp);
        ib.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF293241, ThemeManager.dp(this, 1), ThemeManager.dp(this, 12), 0x44438CFF));
        return ib;
    }

    private Button makeDockPill(String text, String desc, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(12.5f);
        b.setTypeface(null, Typeface.BOLD);
        b.setContentDescription(desc);
        b.setMinHeight(ThemeManager.dp(this, 48));
        b.setPadding(ThemeManager.dp(this, 14), 0, ThemeManager.dp(this, 14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, ThemeManager.dp(this, 48));
        lp.rightMargin = ThemeManager.dp(this, 6);
        b.setLayoutParams(lp);
        b.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF293241, ThemeManager.dp(this, 1), ThemeManager.dp(this, 12), 0x44438CFF));
        b.setOnClickListener(click);
        return b;
    }

    // =========================================================================
    // Digital Zoom, Pan & Single/Double Tap Gestures (Fase G)
    // =========================================================================
    private void setupGestures() {
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                digitalScale = Math.max(MIN_DIGITAL_ZOOM, Math.min(MAX_DIGITAL_ZOOM, digitalScale * detector.getScaleFactor()));
                applyDigitalZoomTransform();
                return true;
            }
        });

        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                toggleHudVisibility();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (digitalScale > 1.05f) {
                    resetDigitalZoom();
                } else {
                    digitalScale = 2.0f;
                    applyDigitalZoomTransform();
                }
                return true;
            }
        });

        videoViewport.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                draggingPan = true;
            } else if (action == MotionEvent.ACTION_MOVE && draggingPan && !scaleDetector.isInProgress() && digitalScale > 1.01f) {
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                panX += dx;
                panY += dy;
                applyDigitalZoomTransform();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                draggingPan = false;
            }
            return true;
        });
    }

    private void applyDigitalZoomTransform() {
        View target = (camera.getCameraProtocol() == CameraProtocol.MJPEG) ? mjpegView : videoSurface;
        if (digitalScale <= 1.01f) {
            digitalScale = 1.0f;
            panX = 0f;
            panY = 0f;
            txtDigitalZoomBadge.setVisibility(View.GONE);
        } else {
            float maxDx = Math.max(0f, (target.getWidth() * (digitalScale - 1f)) / 2f);
            float maxDy = Math.max(0f, (target.getHeight() * (digitalScale - 1f)) / 2f);
            panX = Math.max(-maxDx, Math.min(maxDx, panX));
            panY = Math.max(-maxDy, Math.min(maxDy, panY));
            txtDigitalZoomBadge.setText(getString(R.string.player_digital_zoom_badge, digitalScale)
                    + " • " + getString(R.string.player_digital_zoom_reset));
            txtDigitalZoomBadge.setVisibility(View.VISIBLE);
        }
        target.setScaleX(digitalScale);
        target.setScaleY(digitalScale);
        target.setTranslationX(panX);
        target.setTranslationY(panY);
    }

    private void resetDigitalZoom() {
        digitalScale = 1.0f;
        panX = 0f;
        panY = 0f;
        applyDigitalZoomTransform();
    }

    private void updateAspectRatio(int w, int h) {
        if (w <= 0 || h <= 0 || videoViewport == null) return;
        videoWidth = w;
        videoHeight = h;
        int availW = videoViewport.getWidth();
        int availH = videoViewport.getHeight();
        if (availW <= 0 || availH <= 0) return;

        float videoRatio = (float) w / (float) h;
        float viewRatio = (float) availW / (float) availH;
        int targetW = availW;
        int targetH = availH;
        if (videoRatio > viewRatio) {
            targetH = Math.round(availW / videoRatio);
        } else {
            targetW = Math.round(availH * videoRatio);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(targetW, targetH, Gravity.CENTER);
        videoSurface.setLayoutParams(lp);
    }

    private void toggleHudVisibility() {
        hudVisible = !hudVisible;
        int vis = hudVisible ? View.VISIBLE : View.GONE;
        topHud.setVisibility(vis);
        bottomHud.setVisibility(vis);
        if (!hudVisible) {
            ptzControlView.setVisibility(View.GONE);
            ptzControlView.forceStop();
        }
    }

    // =========================================================================
    // Capability-Gated Controls
    // =========================================================================
    private void applyCapabilitiesToUi(CameraCapabilities caps) {
        if (caps == null) caps = CameraCapabilities.none();
        final CameraCapabilities c = caps;
        runOnUiIfAlive(() -> {
            btnSnapshot.setVisibility(c.snapshots ? View.VISIBLE : View.GONE);
            btnRecord.setVisibility(c.recording ? View.VISIBLE : View.GONE);
            btnAudio.setVisibility(c.audio ? View.VISIBLE : View.GONE);
            btnLight.setVisibility(c.lightControl ? View.VISIBLE : View.GONE);
            btnPtzToggle.setVisibility(c.ptz ? View.VISIBLE : View.GONE);
            btnQuality.setVisibility((c.qualitySelection || c.secondaryStream) ? View.VISIBLE : View.GONE);
            ptzControlView.applyCapabilities(c);
            if (!c.ptz) ptzControlView.setVisibility(View.GONE);
        });
    }

    private void switchFocusedCamera(int delta) {
        if (groupCameraIds.size() < 2 || camera == null) return;
        int idx = groupCameraIds.indexOf(camera.id);
        if (idx < 0) idx = 0;
        int nextIdx = (idx + delta + groupCameraIds.size()) % groupCameraIds.size();
        CameraProfile nextCam = store.findById(groupCameraIds.get(nextIdx));
        if (nextCam == null || nextCam.id.equals(camera.id)) return;

        // Cleanly stop PTZ and close current session before opening next (prevents duplicate connections)
        ptzControlView.forceStop();
        ptzControlView.setVisibility(View.GONE);
        stopEverything(true);
        resetDigitalZoom();
        userPaused = false;
        btnPlayPause.setImageResource(R.drawable.ic_cl_pause);

        camera = nextCam;
        txtCamTitle.setText(camera.name);
        txtTelemetry.setText(camera.protocol + " • " + getString(R.string.status_connecting));
        txtLiveBadge.setVisibility(View.GONE);
        btnQuality.setText(camera.hdQuality ? "HD" : "SD");

        boolean isMjpeg = camera.getCameraProtocol() == CameraProtocol.MJPEG;
        videoSurface.setVisibility(isMjpeg ? View.GONE : View.VISIBLE);
        mjpegView.setVisibility(isMjpeg ? View.VISIBLE : View.GONE);
        if (isMjpeg) mjpegView.setImageDrawable(null);

        applyCapabilitiesToUi(camera.verifiedCapabilities != null
                ? camera.verifiedCapabilities
                : CameraCapabilities.none());
        maybeStartStream();
    }

    private void togglePlayPause() {
        userPaused = !userPaused;
        if (userPaused) {
            stopEverything(true);
            btnPlayPause.setImageResource(R.drawable.ic_cl_play);
            txtLiveBadge.setVisibility(View.GONE);
            showCenterPaused();
        } else {
            btnPlayPause.setImageResource(R.drawable.ic_cl_pause);
            maybeStartStream();
        }
    }

    private void toggleAudio() {
        CameraSession s = activeSession;
        if (s == null) return;
        boolean nextMuted = !s.isAudioMuted();
        s.setAudioMuted(nextMuted);
        btnAudio.setImageResource(nextMuted ? R.drawable.ic_cl_audio_off : R.drawable.ic_cl_audio_on);
        btnAudio.setContentDescription(getString(nextMuted ? R.string.player_audio_off : R.string.player_audio_on));
    }

    private void toggleQuality() {
        CameraSession s = activeSession;
        if (s == null) return;
        camera.hdQuality = !camera.hdQuality;
        try { store.upsert(camera); } catch (SecureCredentialCipher.CredentialCryptoException ignored) {}
        btnQuality.setText(camera.hdQuality ? "HD" : "SD");
        s.selectStream(camera.hdQuality);
    }

    private void cycleLight() {
        CameraSession s = activeSession;
        if (s == null) return;
        lightModeIndex = (lightModeIndex + 1) % 3;
        if (lightModeIndex == 0) {
            s.sendLight(ProtocolAdapter.LightSetting.AUTO);
            btnLight.setText(getString(R.string.light_auto));
        } else if (lightModeIndex == 1) {
            s.sendLight(ProtocolAdapter.LightSetting.ON);
            btnLight.setText(getString(R.string.light_on));
        } else {
            s.sendLight(ProtocolAdapter.LightSetting.OFF);
            btnLight.setText(getString(R.string.light_off));
        }
    }

    private void toggleFullscreenOrientation() {
        fullscreenLandscape = !fullscreenLandscape;
        setRequestedOrientation(fullscreenLandscape
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    private void showPresetsDialog() {
        CameraSession s = activeSession;
        if (s == null) return;
        List<ProtocolAdapter.PtzPreset> presets = s.getPresets();
        if (presets.isEmpty()) {
            Toast.makeText(this, getString(R.string.ptz_no_presets), Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) names[i] = presets.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.ptz_presets))
                .setItems(names, (d, which) -> s.gotoPreset(presets.get(which).token))
                .setNegativeButton(getString(R.string.action_cancel), null)
                .show();
    }

    // =========================================================================
    // Android Lifecycle & Universal Camera Engine Session
    // =========================================================================
    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        if (!userPaused) maybeStartStream();
    }

    @Override
    protected void onStop() {
        super.onStop();
        activityStarted = false;
        ptzControlView.forceStop();
        stopEverything(true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterWifiMonitor();
        stopEverything(false);
        nvrCommands.shutdown();
        mainHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        fullscreenLandscape = (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE);
        videoViewport.post(() -> updateAspectRatio(videoWidth, videoHeight));
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (activityStarted && !userPaused) maybeStartStream();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        ptzControlView.forceStop();
        stopEverything(true);
    }

    private void maybeStartStream() {
        if (!activityStarted || isFinishing() || isDestroyed() || userPaused) return;
        boolean isMjpeg = camera.getCameraProtocol() == CameraProtocol.MJPEG;
        if (!isMjpeg && !surfaceReady) return;
        if (activeSession != null && !activeSession.isClosed()) return;

        final int gen = streamGeneration.incrementAndGet();
        hasRenderedFrame = false;
        previewSavedThisSession = false;
        txtLiveBadge.setVisibility(View.GONE);
        showCenterLoading(getString(R.string.status_connecting));

        Surface surface = isMjpeg ? null : videoSurface.getHolder().getSurface();
        CameraSession session = connectionManager.openSession(camera, surface, camera.hdQuality,
                new CameraSession.Callback() {
                    @Override
                    public void onStateChanged(ConnectionState state, String detail) {
                        if (gen != streamGeneration.get()) return;
                        runOnUiIfAlive(() -> {
                            txtTelemetry.setText(camera.protocol + " • " + detail);
                            if (state == ConnectionState.STREAMING && hasRenderedFrame) {
                                centerOverlaySlot.setVisibility(View.GONE);
                                txtLiveBadge.setVisibility(View.VISIBLE);
                            } else if (state == ConnectionState.RECONNECTING || state == ConnectionState.BUFFERING
                                    || state == ConnectionState.CONNECTING || state == ConnectionState.AUTHENTICATING) {
                                txtLiveBadge.setVisibility(View.GONE);
                                if (!hasRenderedFrame) showCenterLoading(detail);
                            }
                        });
                    }

                    @Override
                    public void onCapabilitiesChanged(CameraCapabilities capabilities) {
                        if (gen != streamGeneration.get()) return;
                        applyCapabilitiesToUi(capabilities);
                        camera.verifiedCapabilities = capabilities;
                        try { store.upsert(camera); } catch (Exception ignored) {}
                    }

                    @Override
                    public void onFirstFrameRendered(String codec, int width, int height) {
                        if (gen != streamGeneration.get()) return;
                        hasRenderedFrame = true;
                        updateCameraRealStatus(CameraProfile.STATUS_CONNECTED, width > 0 ? (width + "x" + height) : "");
                        runOnUiIfAlive(() -> {
                            centerOverlaySlot.setVisibility(View.GONE);
                            txtLiveBadge.setVisibility(View.VISIBLE);
                            updateAspectRatio(width, height);
                            capturePreviewIfEnabled(null);
                            mainHandler.removeCallbacks(motionTick);
                            if (prefs.isLiveMotionEnabled()) mainHandler.post(motionTick);
                        });
                    }

                    @Override
                    public void onStats(int fps, int kbps, String codec, int width, int height) {
                        if (gen != streamGeneration.get()) return;
                        runOnUiIfAlive(() -> {
                            String res = (width > 0 && height > 0) ? (width + "x" + height + " • ") : "";
                            txtTelemetry.setText(camera.protocol + " • " + codec + " • " + res + fps + " fps • " + kbps + " kbps");
                        });
                    }

                    @Override
                    public void onBitmapFrame(Bitmap bitmap, int width, int height) {
                        if (gen != streamGeneration.get()) return;
                        pendingMjpegFrame.set(bitmap);
                        if (mjpegUiPostPending.compareAndSet(false, true)) {
                            runOnUiIfAlive(() -> {
                                mjpegUiPostPending.set(false);
                                Bitmap latest = pendingMjpegFrame.getAndSet(null);
                                if (latest != null && !latest.isRecycled()) {
                                    if (!hasRenderedFrame) {
                                        hasRenderedFrame = true;
                                        centerOverlaySlot.setVisibility(View.GONE);
                                        txtLiveBadge.setVisibility(View.VISIBLE);
                                        updateCameraRealStatus(CameraProfile.STATUS_CONNECTED, width + "x" + height);
                                        capturePreviewIfEnabled(latest);
                                    }
                                    mjpegView.setImageBitmap(latest);
                                }
                            });
                        }
                    }

                    @Override
                    public void onError(CameraError error) {
                        if (gen != streamGeneration.get()) return;
                        if (error.isAuthFailure()) {
                            updateCameraRealStatus(CameraProfile.STATUS_AUTH_ERROR, "");
                        } else if (error.code == CameraError.Code.FIRMWARE_UNSUPPORTED
                                || error.code == CameraError.Code.CLOUD_DEPENDENT) {
                            updateCameraRealStatus(CameraProfile.STATUS_INCOMPATIBLE, "");
                        } else {
                            updateCameraRealStatus(CameraProfile.STATUS_OFFLINE, "");
                        }
                        runOnUiIfAlive(() -> {
                            txtLiveBadge.setVisibility(View.GONE);
                            showCenterError(error);
                        });
                    }

                    @Override
                    public void onRecordingStateChanged(String state) {
                        if (gen != streamGeneration.get()) return;
                        runOnUiIfAlive(() -> txtTelemetry.setText(camera.protocol + " • " + state));
                    }
                });

        session.setAudioMuted(prefs.isStartAudioMuted());
        btnAudio.setImageResource(prefs.isStartAudioMuted() ? R.drawable.ic_cl_audio_off : R.drawable.ic_cl_audio_on);
        activeSession = session;
    }

    private void updateCameraRealStatus(String status, String res) {
        camera.lastKnownStatus = status;
        if (res != null && !res.isEmpty()) camera.lastKnownResolution = res;
        if (CameraProfile.STATUS_CONNECTED.equals(status)) camera.lastConnectedAt = System.currentTimeMillis();
        try { store.upsert(camera); } catch (Exception ignored) {}
    }

    private void capturePreviewIfEnabled(Bitmap mjpegBitmap) {
        if (!prefs.isPreviewsEnabled() || previewSavedThisSession) return;
        previewSavedThisSession = true;
        if (mjpegBitmap != null && !mjpegBitmap.isRecycled()) {
            Bitmap copy = mjpegBitmap.copy(Bitmap.Config.RGB_565, false);
            if (copy != null) {
                new Thread(() -> {
                    previewCache.savePreviewBitmap(camera.id, copy);
                    copy.recycle();
                }, "CamLibre-PreviewSave").start();
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && videoSurface.getWidth() > 0 && videoSurface.getHeight() > 0) {
            try {
                Bitmap bmp = Bitmap.createBitmap(
                        Math.min(640, videoSurface.getWidth()),
                        Math.min(360, videoSurface.getHeight()),
                        Bitmap.Config.ARGB_8888);
                PixelCopy.request(videoSurface, bmp, result -> {
                    if (result == PixelCopy.SUCCESS) {
                        new Thread(() -> {
                            previewCache.savePreviewBitmap(camera.id, bmp);
                            bmp.recycle();
                        }, "CamLibre-PreviewSave").start();
                    } else {
                        bmp.recycle();
                    }
                }, mainHandler);
            } catch (Exception ignored) {}
        }
    }

    private void stopEverything(boolean exportActiveRecording) {
        streamGeneration.incrementAndGet();
        mainHandler.removeCallbacks(motionTick);
        if (camera != null && !nvrCommands.isShutdown()) {
            String motionCamera = camera.id;
            nvrCommands.execute(() -> {
                if (eventRecorder != null) eventRecorder.stopOwned(motionCamera, System.currentTimeMillis(), getApplicationContext());
                motionDetector.resetCamera(motionCamera);
            });
        }
        mainHandler.removeCallbacks(recordingTimerTick);
        recordingStartMs = 0L;
        if (txtRecordingBadge != null) txtRecordingBadge.setVisibility(View.GONE);

        String nvrId = manualNvrCameraId;
        manualNvrCameraId = null;
        if (nvrId != null && !nvrCommands.isShutdown()) {
            nvrCommands.execute(() -> com.camlibre.app.nvr.LocalNvrEngine.getInstance(getApplicationContext())
                    .stopRecordingSession(nvrId, com.camlibre.app.nvr.RecordingState.TerminationReason.USER_STOPPED,
                            System.currentTimeMillis(), getApplicationContext()));
        }
        CameraSession s = activeSession;
        activeSession = null;
        if (s != null) {
            if (exportActiveRecording && s.isRecording()) {
                HardwareVideoDecoder.RecordingResult res = s.stopRecording();
                if (res != null && res.validMp4 && res.file != null) {
                    exportMp4ToGallery(res.file);
                }
            }
            connectionManager.closeSession(camera.id);
        }
    }

    // =========================================================================
    // Center Overlays (Loading / Paused / Structured Error)
    // =========================================================================
    private void showCenterLoading(String message) {
        centerOverlaySlot.removeAllViews();
        centerOverlaySlot.setVisibility(View.VISIBLE);
        centerOverlaySlot.addView(CamLibreComponents.createLoadingState(this, palette, message));
    }

    private void showCenterPaused() {
        centerOverlaySlot.removeAllViews();
        centerOverlaySlot.setVisibility(View.VISIBLE);
        centerOverlaySlot.addView(CamLibreComponents.createEmptyState(
                this, palette, R.drawable.ic_cl_play,
                getString(R.string.player_paused_overlay),
                camera.name,
                getString(R.string.player_play_pause),
                v -> togglePlayPause()));
    }

    private void showCenterError(CameraError error) {
        centerOverlaySlot.removeAllViews();
        centerOverlaySlot.setVisibility(View.VISIBLE);
        // Never offer auto-retry button for AUTH_FAILED — direct user to edit credentials instead!
        String actionText = error.isAuthFailure()
                ? getString(R.string.menu_edit)
                : (error.recoverable ? getString(R.string.action_retry) : getString(R.string.player_diagnostics));
        View.OnClickListener click = v -> {
            if (error.isAuthFailure()) {
                Intent i = new Intent(this, OnboardingActivity.class);
                i.putExtra(OnboardingActivity.EXTRA_EDIT_CAMERA_ID, camera.id);
                startActivity(i);
            } else if (error.recoverable) {
                stopEverything(false);
                maybeStartStream();
            } else {
                showDiagnosticsDialog();
            }
        };
        centerOverlaySlot.addView(CamLibreComponents.createErrorState(this, palette, error, actionText, click));
    }

    // =========================================================================
    // Snapshot & MP4 Recording (preserving all Mission 00 integrity guarantees)
    // =========================================================================
    private void takeSnapshot() {
        if (camera.getCameraProtocol() == CameraProtocol.MJPEG) {
            CameraSession s = activeSession;
            Bitmap latest = s != null ? s.getLatestBitmap() : null;
            if (latest == null) {
                Toast.makeText(this, getString(R.string.player_photo_failed), Toast.LENGTH_SHORT).show();
                return;
            }
            saveBitmapToGallery(latest);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && videoSurface.getWidth() > 0 && videoSurface.getHeight() > 0) {
            Bitmap bmp = Bitmap.createBitmap(videoSurface.getWidth(), videoSurface.getHeight(), Bitmap.Config.ARGB_8888);
            PixelCopy.request(videoSurface, bmp, result -> {
                if (result == PixelCopy.SUCCESS) {
                    saveBitmapToGallery(bmp);
                } else {
                    Toast.makeText(this, getString(R.string.player_photo_failed), Toast.LENGTH_SHORT).show();
                }
                bmp.recycle();
            }, mainHandler);
        }
    }

    private void saveBitmapToGallery(Bitmap bmp) {
        if (prefs.isPreviewsEnabled()) {
            previewCache.savePreviewBitmap(camera.id, bmp);
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String filename = RecordingsRepository.buildSafeCaptureFilename(camera.name, ts, "jpg");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CamLibre");
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null || !bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                            throw new IllegalStateException("JPEG write failed");
                        }
                    }
                    cv.clear();
                    cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                    getContentResolver().update(uri, cv, null, null);
                    Toast.makeText(this, getString(R.string.player_photo_saved), Toast.LENGTH_SHORT).show();
                    return;
                }
            } else {
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "CamLibre");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, filename);
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                }
                Toast.makeText(this, getString(R.string.player_photo_saved), Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Exception ignored) {}
        Toast.makeText(this, getString(R.string.player_photo_failed), Toast.LENGTH_SHORT).show();
    }

    private void toggleRecording() {
        CameraSession current = activeSession;
        if (current == null || camera == null || nvrCommandPending) return;
        com.camlibre.app.nvr.LocalNvrEngine nvr =
                com.camlibre.app.nvr.LocalNvrEngine.getInstance(getApplicationContext());
        CameraProfile target = camera;
        boolean stop = nvr.isRecording(target.id);
        if (!stop && android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 991);
            return;
        }
        if (stop && prefs.isLiveMotionEnabled()) {
            prefs.setLiveMotionEnabled(false);
            mainHandler.removeCallbacks(motionTick);
        }
        int generation = streamGeneration.get();
        nvrCommandPending = true;
        btnRecord.setEnabled(false);
        // Record only while this visible live session exists, until headless lifecycle is certified.
        if (!stop) manualNvrCameraId = target.id;
        nvrCommands.execute(() -> {
            boolean ok = false;
            try {
                if (stop) {
                    ok = nvr.stopRecordingSession(target.id,
                            com.camlibre.app.nvr.RecordingState.TerminationReason.USER_STOPPED,
                            System.currentTimeMillis(), getApplicationContext()).success;
                } else if (generation == streamGeneration.get()) {
                    nvr.refreshStoragePreferences(getApplicationContext());
                    com.camlibre.app.nvr.RecordingPolicyEngine.PolicyDecision decision =
                            nvr.startLiveOrHeadlessRecording(target, true, false,
                                    com.camlibre.app.nvr.LocalNvrEngine.readEnvironment(getApplicationContext()),
                                    null, "", System.currentTimeMillis(), getApplicationContext());
                    ok = decision.action == com.camlibre.app.nvr.RecordingPolicyEngine.ConflictAction.START_NEW;
                    if (ok && generation != streamGeneration.get()) {
                        nvr.stopRecordingSession(target.id,
                                com.camlibre.app.nvr.RecordingState.TerminationReason.USER_STOPPED,
                                System.currentTimeMillis(), getApplicationContext());
                        ok = false;
                    }
                }
            } catch (RuntimeException failure) {
                if (!stop && nvr.isRecording(target.id)) {
                    nvr.stopRecordingSession(target.id,
                            com.camlibre.app.nvr.RecordingState.TerminationReason.WRITE_ERROR,
                            System.currentTimeMillis(), getApplicationContext());
                }
            } finally {
                boolean success = ok;
                mainHandler.post(() -> {
                    nvrCommandPending = false;
                    if (isFinishing() || isDestroyed()) return;
                    btnRecord.setEnabled(true);
                    mainHandler.removeCallbacks(recordingTimerTick);
                    if (!stop && success) {
                        btnRecord.setColorFilter(0xFFEF4444, PorterDuff.Mode.SRC_IN);
                        mainHandler.post(recordingTimerTick);
                    } else {
                        manualNvrCameraId = null;
                        txtRecordingBadge.setVisibility(View.GONE);
                        btnRecord.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
                        Toast.makeText(this, getString(success ? R.string.player_recording_saved
                                : R.string.player_recording_failed), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void exportMp4ToGallery(File tempFile) {
        Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(tempFile);
        if (!check.valid) {
            Toast.makeText(this, getString(R.string.player_recording_failed) + " (" + check.reason + ")", Toast.LENGTH_LONG).show();
            return;
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String filename = RecordingsRepository.buildSafeCaptureFilename(camera.name, ts, "mp4");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, filename);
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CamLibre");
                cv.put(MediaStore.Video.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new IllegalStateException("MediaStore insert null");
                try (FileInputStream fis = new FileInputStream(tempFile);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IllegalStateException("OutputStream null");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fis.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                }
                cv.clear();
                cv.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
                tempFile.delete();
                Toast.makeText(this, getString(R.string.player_recording_saved), Toast.LENGTH_LONG).show();
            } else {
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CamLibre");
                if (!dir.exists()) dir.mkdirs();
                File dst = new File(dir, filename);
                try (FileInputStream fis = new FileInputStream(tempFile);
                     FileOutputStream fos = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fis.read(buf)) > 0) fos.write(buf, 0, n);
                }
                tempFile.delete();
                Toast.makeText(this, getString(R.string.player_recording_saved), Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, getString(R.string.player_recording_failed), Toast.LENGTH_LONG).show();
        }
    }

    private void showDiagnosticsDialog() {
        CameraSession s = activeSession;
        String report = (s != null)
                ? s.getDiagnostics().buildSanitizedReport(Build.VERSION.SDK_INT, camera.password)
                : "Sin sesión activa.";
        CamLibreComponents.showDiagnosticPanel(this, report);
    }

    private void registerWifiMonitor() {
        try {
            connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connectivityManager == null) return;
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    runOnUiIfAlive(() -> {
                        if (activityStarted && !userPaused && prefs.isSafeAutoReconnect()
                                && (activeSession == null || activeSession.isClosed())) {
                            maybeStartStream();
                        }
                    });
                }
            };
            connectivityManager.registerNetworkCallback(req, networkCallback);
        } catch (Exception ignored) {}
    }

    private void unregisterWifiMonitor() {
        if (connectivityManager != null && networkCallback != null) {
            try { connectivityManager.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) {}
            networkCallback = null;
        }
    }

    private void runOnUiIfAlive(Runnable r) {
        if (!isFinishing() && !isDestroyed()) {
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) r.run();
            });
        }
    }
}
