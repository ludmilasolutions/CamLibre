package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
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
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.diagnostics.SessionDiagnostics;
import com.camlibre.app.media.AdpcmAudioPlayer;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.MjpegClient;
import com.camlibre.app.protocol.RtspClient;
import com.camlibre.app.protocol.V380Client;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.CameraStore;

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

public class StreamActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_CAMERA_ID = "camera_id";

    private CameraProfile camera;
    private CameraStore store;
    private final SessionDiagnostics diagnostics = new SessionDiagnostics();

    private SurfaceView videoSurface;
    private ImageView mjpegView;
    private LinearLayout centerStatusCard;
    private ProgressBar centerSpinner;
    private TextView txtCenterStatus;
    private View topHud;
    private View bottomHud;
    private View ptzPanel;
    private TextView txtCamTitle;
    private TextView txtLiveTelemetry;
    private Button btnQuality;
    private Button btnRecord;
    private Button btnAudio;
    private Button btnLight;
    private Button btnPtzToggle;

    private HardwareVideoDecoder videoDecoder;
    private AdpcmAudioPlayer audioPlayer;
    private V380Client v380Client;
    private RtspClient rtspClient;
    private MjpegClient mjpegClient;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    private final AtomicInteger streamGeneration = new AtomicInteger(0);
    private final AtomicReference<Bitmap> latestMjpegFrame = new AtomicReference<>(null);
    private final AtomicBoolean mjpegUiPostPending = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean hudVisible = true;
    private boolean surfaceReady = false;
    private boolean activityStarted = false;
    private int lightModeIndex = 0; // 0=Auto, 1=On, 2=Off
    private boolean hasRenderedFrame = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_stream);

        store = new CameraStore(this);
        String camId = getIntent().getStringExtra(EXTRA_CAMERA_ID);
        camera = store.findById(camId);
        if (camera == null) {
            Toast.makeText(this, "Cámara no encontrada", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        diagnostics.reset(camera.protocol);

        videoSurface = findViewById(R.id.videoSurface);
        mjpegView = findViewById(R.id.mjpegView);
        centerStatusCard = findViewById(R.id.centerStatusCard);
        centerSpinner = findViewById(R.id.centerSpinner);
        txtCenterStatus = findViewById(R.id.txtCenterStatus);
        topHud = findViewById(R.id.topHud);
        bottomHud = findViewById(R.id.bottomHud);
        ptzPanel = findViewById(R.id.ptzPanel);
        txtCamTitle = findViewById(R.id.txtCamTitle);
        txtLiveTelemetry = findViewById(R.id.txtLiveTelemetry);
        btnQuality = findViewById(R.id.btnQuality);
        btnRecord = findViewById(R.id.btnRecord);
        btnAudio = findViewById(R.id.btnAudio);
        btnLight = findViewById(R.id.btnLight);
        btnPtzToggle = findViewById(R.id.btnPtzToggle);

        txtCamTitle.setText(camera.name);
        btnQuality.setText(camera.hdQuality ? "HD" : "SD");

        boolean isV380 = CameraProfile.PROTO_V380.equals(camera.protocol);
        boolean isMjpeg = CameraProfile.PROTO_MJPEG.equals(camera.protocol);

        btnQuality.setVisibility(isV380 ? View.VISIBLE : View.GONE);
        btnAudio.setVisibility(isV380 ? View.VISIBLE : View.GONE);
        btnLight.setVisibility(isV380 ? View.VISIBLE : View.GONE);
        btnPtzToggle.setVisibility(isV380 ? View.VISIBLE : View.GONE);
        btnRecord.setVisibility(isMjpeg ? View.GONE : View.VISIBLE);

        if (isMjpeg) {
            videoSurface.setVisibility(View.GONE);
            mjpegView.setVisibility(View.VISIBLE);
        } else {
            videoSurface.getHolder().addCallback(this);
        }

        View.OnClickListener toggleHud = v -> {
            hudVisible = !hudVisible;
            int vis = hudVisible ? View.VISIBLE : View.GONE;
            topHud.setVisibility(vis);
            bottomHud.setVisibility(vis);
            if (!hudVisible) ptzPanel.setVisibility(View.GONE);
        };
        videoSurface.setOnClickListener(toggleHud);
        mjpegView.setOnClickListener(toggleHud);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnDiagnostics).setOnClickListener(v -> showDiagnosticsDialog());
        findViewById(R.id.btnSnapshot).setOnClickListener(v -> takeSnapshot());
        btnRecord.setOnClickListener(v -> toggleRecording());

        btnQuality.setOnClickListener(v -> {
            camera.hdQuality = !camera.hdQuality;
            try {
                store.upsert(camera);
            } catch (SecureCredentialCipher.CredentialCryptoException ignored) {}
            btnQuality.setText(camera.hdQuality ? "HD" : "SD");
            diagnostics.logEvent("Cambio de calidad a " + (camera.hdQuality ? "HD" : "SD"));
            restartStream();
        });

        btnAudio.setOnClickListener(v -> {
            if (audioPlayer == null) return;
            boolean nextMuted = !audioPlayer.isMuted();
            audioPlayer.setMuted(nextMuted);
            btnAudio.setText(nextMuted ? "Audio: Off" : "Audio: On");
            diagnostics.logEvent(nextMuted ? "Audio silenciado" : "Audio activado");
        });

        btnLight.setOnClickListener(v -> {
            if (v380Client == null) return;
            lightModeIndex = (lightModeIndex + 1) % 3;
            if (lightModeIndex == 0) {
                v380Client.sendLight(V380Client.LightMode.AUTO);
                btnLight.setText("Luz: Auto");
            } else if (lightModeIndex == 1) {
                v380Client.sendLight(V380Client.LightMode.ON);
                btnLight.setText("Luz: On");
            } else {
                v380Client.sendLight(V380Client.LightMode.OFF);
                btnLight.setText("Luz: Off");
            }
        });

        btnPtzToggle.setOnClickListener(v -> {
            boolean show = ptzPanel.getVisibility() != View.VISIBLE;
            ptzPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        });

        setupPtzButton(R.id.btnPtzUp, V380Client.PtzDirection.UP);
        setupPtzButton(R.id.btnPtzDown, V380Client.PtzDirection.DOWN);
        setupPtzButton(R.id.btnPtzLeft, V380Client.PtzDirection.LEFT);
        setupPtzButton(R.id.btnPtzRight, V380Client.PtzDirection.RIGHT);

        registerWifiMonitor();
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        if (CameraProfile.PROTO_MJPEG.equals(camera.protocol)) {
            startMjpegStream();
        } else if (surfaceReady && videoSurface.getHolder().getSurface() != null
                && videoSurface.getHolder().getSurface().isValid()) {
            startHardwareStream(videoSurface.getHolder());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        activityStarted = false;
        // Finalize & export any active MP4 recording BEFORE tearing down the stream
        finalizeAndExportRecordingIfActive("Grabación finalizada al pasar a segundo plano");
        stopAllStreams();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        diagnostics.logEvent("Cambio de orientación: " +
                (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE ? "Horizontal" : "Vertical"));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterWifiMonitor();
        finalizeAndExportRecordingIfActive("Grabación finalizada al cerrar reproductor");
        stopAllStreams();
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
                public void onLost(Network network) {
                    diagnostics.setConnectionState("WI-FI DESCONECTADO");
                    runOnUiIfAlive(() -> {
                        txtLiveTelemetry.setText("Wi-Fi desconectado");
                        if (videoDecoder != null && videoDecoder.isRecording()) {
                            finalizeAndExportRecordingIfActive("Wi-Fi perdido durante grabación");
                        }
                    });
                }

                @Override
                public void onAvailable(Network network) {
                    diagnostics.logEvent("Red Wi-Fi disponible");
                }
            };
            connectivityManager.registerNetworkCallback(req, networkCallback);
        } catch (Exception ignored) {}
    }

    private void unregisterWifiMonitor() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {}
            networkCallback = null;
        }
    }

    private void setupPtzButton(int id, V380Client.PtzDirection dir) {
        View btn = findViewById(id);
        btn.setOnTouchListener((v, event) -> {
            if (v380Client == null) return false;
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                v380Client.sendPtz(dir);
                v.setAlpha(0.6f);
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                v380Client.sendPtz(V380Client.PtzDirection.STOP);
                v.setAlpha(1.0f);
                return true;
            }
            return false;
        });
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (activityStarted) {
            startHardwareStream(holder);
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        finalizeAndExportRecordingIfActive("Superficie de video destruida");
        stopAllStreams();
    }

    private void restartStream() {
        finalizeAndExportRecordingIfActive("Grabación guardada antes de reiniciar stream");
        stopAllStreams();
        if (!activityStarted) return;
        if (CameraProfile.PROTO_MJPEG.equals(camera.protocol)) {
            startMjpegStream();
        } else if (surfaceReady && videoSurface.getHolder().getSurface() != null
                && videoSurface.getHolder().getSurface().isValid()) {
            startHardwareStream(videoSurface.getHolder());
        }
    }

    private void startHardwareStream(SurfaceHolder holder) {
        stopAllStreams();
        final int gen = streamGeneration.incrementAndGet();
        hasRenderedFrame = false;
        diagnostics.setConnectionState("CONECTANDO");

        runOnUiIfAlive(() -> {
            centerStatusCard.setVisibility(View.VISIBLE);
            centerSpinner.setVisibility(View.VISIBLE);
            txtCenterStatus.setText("Conectando a " + camera.name + "...");
            txtLiveTelemetry.setText("Conectando...");
        });

        videoDecoder = new HardwareVideoDecoder(holder.getSurface(), new HardwareVideoDecoder.Callback() {
            @Override
            public void onFirstFrameRendered(String codecName, int w, int h) {
                if (streamGeneration.get() != gen) return;
                hasRenderedFrame = true;
                diagnostics.setConnectionState("EN VIVO");
                diagnostics.setCodecAndResolution(codecName, w, h);
                runOnUiIfAlive(() -> centerStatusCard.setVisibility(View.GONE));
            }

            @Override
            public void onResolutionChanged(int w, int h, String codecName) {
                if (streamGeneration.get() != gen) return;
                diagnostics.setCodecAndResolution(codecName, w, h);
                diagnostics.logEvent("Resolución real detectada: " + w + "x" + h + " (" + codecName + ")");
            }

            @Override
            public void onStats(int renderedFps, int receivedKbps, String codecName, int w, int h) {
                if (streamGeneration.get() != gen) return;
                diagnostics.updateLiveStats(renderedFps, receivedKbps, codecName);
                diagnostics.setCodecAndResolution(codecName, w, h);
                runOnUiIfAlive(() -> txtLiveTelemetry.setText(
                        "● EN VIVO • " + codecName + " • " + w + "x" + h + " • " + renderedFps + " FPS • " + receivedKbps + " kbps"
                ));
            }

            @Override
            public void onMediaError(String message) {
                if (streamGeneration.get() != gen) return;
                diagnostics.recordMediaError(message);
            }

            @Override
            public void onFrameDropped() {
                if (streamGeneration.get() != gen) return;
                diagnostics.incrementDroppedFrames();
            }

            @Override
            public void onRecordingStateChanged(String state) {
                if (streamGeneration.get() != gen) return;
                diagnostics.setRecordingState(state);
            }
        });

        if (CameraProfile.PROTO_V380.equals(camera.protocol)) {
            audioPlayer = new AdpcmAudioPlayer();
            audioPlayer.setMuted(true);
            runOnUiIfAlive(() -> btnAudio.setText("Audio: Off"));

            int devId = 0;
            try { devId = Integer.parseInt(camera.deviceId.trim()); } catch (Exception ignored) {}

            v380Client = new V380Client(
                    camera.ip, camera.port, devId, camera.username, camera.password, camera.hdQuality,
                    new V380Client.Listener() {
                        @Override
                        public void onStatus(String status) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.logEvent(status);
                            runOnUiIfAlive(() -> {
                                txtLiveTelemetry.setText(status);
                                if (!hasRenderedFrame) txtCenterStatus.setText(status);
                            });
                        }

                        @Override
                        public void onReconnecting(int attempt) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.incrementReconnections();
                            diagnostics.setConnectionState("RECONECTANDO");
                            if (audioPlayer != null) audioPlayer.resetDecoderState();
                            runOnUiIfAlive(() -> finalizeAndExportRecordingIfActive("Conexión interrumpida durante grabación"));
                        }

                        @Override
                        public void onStreamInfo(int w, int h, int fps, boolean hasPtz, String codecHint) {
                            if (streamGeneration.get() != gen) return;
                            if (videoDecoder != null) videoDecoder.setDimensions(w, h);
                            diagnostics.setCodecAndResolution(codecHint, w, h);
                        }

                        @Override
                        public void onVideoFrame(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                            if (streamGeneration.get() != gen) return;
                            if (videoDecoder != null) {
                                videoDecoder.feedAnnexB(annexBData, isHevc);
                            }
                        }

                        @Override
                        public void onAudioFrame(byte[] adpcmPayload) {
                            if (streamGeneration.get() != gen) return;
                            if (audioPlayer != null) audioPlayer.playAdpcm(adpcmPayload);
                        }

                        @Override
                        public void onError(String message, boolean permanent) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.setConnectionState(permanent ? "ERROR PERMANENTE" : "ERROR TEMPORAL");
                            diagnostics.recordError(message);
                            runOnUiIfAlive(() -> {
                                if (videoDecoder != null && videoDecoder.isRecording()) {
                                    finalizeAndExportRecordingIfActive("Error de conexión durante grabación");
                                }
                                centerStatusCard.setVisibility(View.VISIBLE);
                                centerSpinner.setVisibility(permanent ? View.GONE : View.VISIBLE);
                                txtCenterStatus.setText(message);
                                txtLiveTelemetry.setText(permanent ? "Conexión detenida" : "Reintentando...");
                            });
                        }
                    });
            v380Client.start();
        } else {
            rtspClient = new RtspClient(camera.streamUrl, camera.username, camera.password,
                    new RtspClient.Listener() {
                        @Override
                        public void onStatus(String status) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.logEvent(status);
                            runOnUiIfAlive(() -> {
                                txtLiveTelemetry.setText(status);
                                if (!hasRenderedFrame) txtCenterStatus.setText(status);
                            });
                        }

                        @Override
                        public void onReconnecting(int attempt) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.incrementReconnections();
                            diagnostics.setConnectionState("RECONECTANDO");
                            runOnUiIfAlive(() -> finalizeAndExportRecordingIfActive("Conexión RTSP interrumpida"));
                        }

                        @Override
                        public void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.setCodecAndResolution(isHevc ? "H.265" : "H.264", 0, 0);
                        }

                        @Override
                        public void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                            if (streamGeneration.get() != gen) return;
                            if (videoDecoder != null) {
                                videoDecoder.feedAnnexB(annexBData, isHevc);
                            }
                        }

                        @Override
                        public void onError(String message, boolean permanent) {
                            if (streamGeneration.get() != gen) return;
                            diagnostics.setConnectionState(permanent ? "ERROR PERMANENTE" : "ERROR TEMPORAL");
                            diagnostics.recordError(message);
                            runOnUiIfAlive(() -> {
                                if (videoDecoder != null && videoDecoder.isRecording()) {
                                    finalizeAndExportRecordingIfActive("Error RTSP durante grabación");
                                }
                                centerStatusCard.setVisibility(View.VISIBLE);
                                centerSpinner.setVisibility(permanent ? View.GONE : View.VISIBLE);
                                txtCenterStatus.setText(message);
                                txtLiveTelemetry.setText(permanent ? "Error RTSP" : "Reconectando RTSP...");
                            });
                        }
                    });
            rtspClient.start();
        }
    }

    private void startMjpegStream() {
        stopAllStreams();
        final int gen = streamGeneration.incrementAndGet();
        hasRenderedFrame = false;
        diagnostics.setConnectionState("CONECTANDO");

        mjpegClient = new MjpegClient(camera.streamUrl, camera.username, camera.password,
                new MjpegClient.Listener() {
                    @Override
                    public void onStatus(String status) {
                        if (streamGeneration.get() != gen) return;
                        diagnostics.logEvent(status);
                        runOnUiIfAlive(() -> {
                            txtLiveTelemetry.setText(status);
                            if (!hasRenderedFrame) txtCenterStatus.setText(status);
                        });
                    }

                    @Override
                    public void onReconnecting(int attempt) {
                        if (streamGeneration.get() != gen) return;
                        diagnostics.incrementReconnections();
                        diagnostics.setConnectionState("RECONECTANDO");
                    }

                    @Override
                    public void onFrame(Bitmap bitmap, int width, int height) {
                        if (streamGeneration.get() != gen) {
                            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                            return;
                        }
                        diagnostics.setCodecAndResolution("MJPEG", width, height);
                        // Coalesce frames so the main thread is never saturated
                        latestMjpegFrame.set(bitmap);
                        if (mjpegUiPostPending.compareAndSet(false, true)) {
                            mainHandler.post(() -> {
                                mjpegUiPostPending.set(false);
                                if (!isUiAlive() || streamGeneration.get() != gen) return;
                                Bitmap next = latestMjpegFrame.get();
                                if (next != null && !next.isRecycled()) {
                                    mjpegView.setImageBitmap(next);
                                    if (!hasRenderedFrame) {
                                        hasRenderedFrame = true;
                                        diagnostics.setConnectionState("EN VIVO");
                                        centerStatusCard.setVisibility(View.GONE);
                                    }
                                }
                            });
                        }
                    }

                    @Override
                    public void onStats(int fps, int kbps) {
                        if (streamGeneration.get() != gen) return;
                        diagnostics.updateLiveStats(fps, kbps, "MJPEG");
                        runOnUiIfAlive(() -> txtLiveTelemetry.setText(
                                "● EN VIVO • MJPEG • " + diagnostics.getWidth() + "x" + diagnostics.getHeight()
                                        + " • " + fps + " FPS • " + kbps + " kbps"
                        ));
                    }

                    @Override
                    public void onError(String message, boolean permanent) {
                        if (streamGeneration.get() != gen) return;
                        diagnostics.setConnectionState(permanent ? "ERROR PERMANENTE" : "ERROR TEMPORAL");
                        diagnostics.recordError(message);
                        runOnUiIfAlive(() -> {
                            centerStatusCard.setVisibility(View.VISIBLE);
                            centerSpinner.setVisibility(permanent ? View.GONE : View.VISIBLE);
                            txtCenterStatus.setText(message);
                        });
                    }
                });
        mjpegClient.start();
    }

    private void toggleRecording() {
        if (videoDecoder == null) {
            Toast.makeText(this, "Esperá a que el video esté conectado", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!videoDecoder.isRecording()) {
            File cacheDir = getCacheDir();
            if (!Mp4IntegrityChecker.hasEnoughStorage(cacheDir, Mp4IntegrityChecker.MIN_FREE_BYTES_FOR_RECORDING)) {
                Toast.makeText(this, "Espacio insuficiente en el dispositivo (se requieren al menos 15 MB libres)", Toast.LENGTH_LONG).show();
                diagnostics.recordMediaError("Espacio insuficiente para iniciar grabación MP4");
                return;
            }
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File tempFile = new File(cacheDir, "CamLibre_" + ts + ".mp4");
            videoDecoder.startRecording(tempFile);
            btnRecord.setText("⏹ Detener");
            btnRecord.setBackgroundResource(R.drawable.bg_btn_danger);
            Toast.makeText(this, "Grabando MP4 (solo video, sin audio)...", Toast.LENGTH_SHORT).show();
        } else {
            finalizeAndExportRecordingIfActive("Grabación detenida por el usuario");
        }
    }

    private void finalizeAndExportRecordingIfActive(String reason) {
        if (videoDecoder == null || !videoDecoder.isRecording()) return;
        HardwareVideoDecoder.RecordingResult res = videoDecoder.stopRecording();
        runOnUiIfAlive(() -> {
            btnRecord.setText("Grabar");
            btnRecord.setBackgroundResource(R.drawable.bg_btn_secondary);
        });
        diagnostics.logEvent(reason + " (" + res.framesWritten + " frames)");

        if (res.file == null || !res.validMp4) {
            if (res.file != null && res.file.exists()) {
                res.file.delete();
            }
            String msg = "Grabación no guardada: " + res.message;
            diagnostics.recordMediaError(msg);
            runOnUiIfAlive(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            return;
        }

        saveVideoToGallerySafely(res.file);
    }

    private void takeSnapshot() {
        if (!Mp4IntegrityChecker.hasEnoughStorage(getCacheDir(), 2L * 1024L * 1024L)) {
            Toast.makeText(this, "Espacio insuficiente para guardar la captura", Toast.LENGTH_LONG).show();
            return;
        }
        if (CameraProfile.PROTO_MJPEG.equals(camera.protocol)) {
            Bitmap bmp = latestMjpegFrame.get();
            if (bmp == null || bmp.isRecycled()) {
                Toast.makeText(this, "Todavía no hay imagen renderizada", Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap copy = bmp.copy(bmp.getConfig() != null ? bmp.getConfig() : Bitmap.Config.ARGB_8888, false);
            saveBitmapToGallerySafely(copy);
            return;
        }

        if (!hasRenderedFrame) {
            Toast.makeText(this, "Esperá a que aparezca la primera imagen", Toast.LENGTH_SHORT).show();
            return;
        }

        if (videoSurface.getWidth() > 0 && videoSurface.getHeight() > 0
                && videoSurface.getHolder().getSurface() != null
                && videoSurface.getHolder().getSurface().isValid()) {
            Bitmap bmp = Bitmap.createBitmap(videoSurface.getWidth(), videoSurface.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(videoSurface, bmp, result -> {
                    if (result == PixelCopy.SUCCESS) {
                        saveBitmapToGallerySafely(bmp);
                    } else {
                        bmp.recycle();
                        runOnUiIfAlive(() -> Toast.makeText(this, "No se pudo capturar la imagen (código " + result + ")", Toast.LENGTH_SHORT).show());
                    }
                }, mainHandler);
            } catch (Exception e) {
                bmp.recycle();
                Toast.makeText(this, "Error capturando imagen: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "Superficie de video no disponible", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveBitmapToGallerySafely(Bitmap bmp) {
        new Thread(() -> {
            Uri pendingUri = null;
            try {
                String name = "CamLibre_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
                String savedLocation;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CamLibre");
                    cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

                    pendingUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    if (pendingUri == null) {
                        throw new Exception("MediaStore devolvió URI nula");
                    }
                    try (OutputStream os = getContentResolver().openOutputStream(pendingUri)) {
                        if (os == null) throw new Exception("No se pudo abrir flujo de salida");
                        if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, os)) {
                            throw new Exception("Fallo al comprimir JPEG");
                        }
                        os.flush();
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(pendingUri, done, null, null);
                    pendingUri = null;
                    savedLocation = "Galería (Pictures/CamLibre)";
                } else {
                    File base = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                    if (base == null) throw new Exception("Almacenamiento externo no disponible");
                    File dir = new File(base, "CamLibre");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("No se pudo crear carpeta Pictures/CamLibre");
                    File out = new File(dir, name);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)) {
                            throw new Exception("Fallo al comprimir JPEG");
                        }
                        fos.flush();
                    }
                    if (!out.exists() || out.length() == 0) {
                        throw new Exception("Archivo de foto vacío tras escritura");
                    }
                    savedLocation = out.getAbsolutePath();
                }

                diagnostics.logEvent("Foto guardada: " + savedLocation);
                runOnUiIfAlive(() -> Toast.makeText(this, "Foto guardada en " + savedLocation, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                if (pendingUri != null) {
                    try { getContentResolver().delete(pendingUri, null, null); } catch (Exception ignored) {}
                }
                diagnostics.recordMediaError("Error guardando foto: " + e.getMessage());
                runOnUiIfAlive(() -> Toast.makeText(this, "Error guardando foto: " + e.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (bmp != null && !bmp.isRecycled()) {
                    bmp.recycle();
                }
            }
        }, "CamLibre-SavePhoto").start();
    }

    private void saveVideoToGallerySafely(File mp4File) {
        new Thread(() -> {
            Uri pendingUri = null;
            boolean exportedSuccessfully = false;
            try {
                if (mp4File == null || !mp4File.exists() || mp4File.length() == 0) {
                    throw new Exception("Archivo temporal MP4 no encontrado o vacío");
                }
                String name = mp4File.getName();
                long expectedBytes = mp4File.length();
                String savedLocation;

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CamLibre");
                    cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

                    pendingUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (pendingUri == null) {
                        throw new Exception("MediaStore devolvió URI nula para video");
                    }
                    long copied = 0;
                    try (OutputStream os = getContentResolver().openOutputStream(pendingUri);
                         FileInputStream fis = new FileInputStream(mp4File)) {
                        if (os == null) throw new Exception("No se pudo abrir flujo de salida MediaStore");
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = fis.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            copied += n;
                        }
                        os.flush();
                    }
                    if (copied != expectedBytes) {
                        throw new Exception("Exportación incompleta (" + copied + "/" + expectedBytes + " bytes)");
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(pendingUri, done, null, null);
                    pendingUri = null;
                    exportedSuccessfully = true;
                    savedLocation = "Movies/CamLibre (solo video)";
                } else {
                    File base = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                    if (base == null) throw new Exception("Almacenamiento externo no disponible");
                    File dir = new File(base, "CamLibre");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("No se pudo crear carpeta Movies/CamLibre");
                    File dest = new File(dir, name);
                    long copied = 0;
                    try (FileInputStream fis = new FileInputStream(mp4File);
                         FileOutputStream fos = new FileOutputStream(dest)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = fis.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            copied += n;
                        }
                        fos.flush();
                    }
                    if (copied != expectedBytes) {
                        dest.delete();
                        throw new Exception("Copia incompleta (" + copied + "/" + expectedBytes + " bytes)");
                    }
                    exportedSuccessfully = true;
                    savedLocation = dest.getAbsolutePath() + " (solo video)";
                }

                // Only remove temporary file AFTER verified export
                if (exportedSuccessfully) {
                    mp4File.delete();
                }
                diagnostics.logEvent("Video MP4 exportado: " + savedLocation);
                runOnUiIfAlive(() -> Toast.makeText(this, "Video guardado en " + savedLocation, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                if (pendingUri != null) {
                    try { getContentResolver().delete(pendingUri, null, null); } catch (Exception ignored) {}
                }
                diagnostics.recordMediaError("Error exportando MP4 (temporal conservado): " + e.getMessage());
                runOnUiIfAlive(() -> Toast.makeText(this, "Error guardando video: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "CamLibre-SaveVideo").start();
    }

    private void showDiagnosticsDialog() {
        String report = diagnostics.buildSanitizedReport(Build.VERSION.SDK_INT, camera != null ? camera.password : null);
        new AlertDialog.Builder(this)
                .setTitle("Diagnóstico Local (Sin datos sensibles)")
                .setMessage(report)
                .setPositiveButton("Copiar informe", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("CamLibre Diagnóstico", report));
                        Toast.makeText(this, "Informe sanitizado copiado al portapapeles", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void stopAllStreams() {
        streamGeneration.incrementAndGet();
        if (v380Client != null) { v380Client.stop(); v380Client = null; }
        if (rtspClient != null) { rtspClient.stop(); rtspClient = null; }
        if (mjpegClient != null) { mjpegClient.stop(); mjpegClient = null; }
        if (videoDecoder != null) { videoDecoder.release(); videoDecoder = null; }
        if (audioPlayer != null) { audioPlayer.release(); audioPlayer = null; }
        latestMjpegFrame.set(null);
    }

    private boolean isUiAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void runOnUiIfAlive(Runnable action) {
        if (!isUiAlive()) return;
        runOnUiThread(() -> {
            if (isUiAlive()) action.run();
        });
    }
}
