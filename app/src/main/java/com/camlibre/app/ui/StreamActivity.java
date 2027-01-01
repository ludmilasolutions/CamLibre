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
import android.view.Surface;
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

/**
 * Protocol-agnostic fullscreen viewer powered exclusively by Universal Camera Engine 2.0.
 * Dynamically displays ONLY controls supported by the active CameraSession's real CameraCapabilities.
 */
public class StreamActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_CAMERA_ID = "camera_id";

    private CameraProfile camera;
    private CameraStore store;
    private CameraConnectionManager connectionManager;
    private volatile CameraSession activeSession;

    private SurfaceView videoSurface;
    private ImageView mjpegView;
    private LinearLayout centerStatusCard;
    private ProgressBar centerSpinner;
    private TextView txtCenterStatus;
    private View topHud;
    private View bottomHud;
    private View ptzPanel;
    private View zoomRow;
    private TextView txtCamTitle;
    private TextView txtLiveTelemetry;
    private Button btnQuality;
    private Button btnSnapshot;
    private Button btnRecord;
    private Button btnAudio;
    private Button btnLight;
    private Button btnPtzToggle;
    private Button btnPresets;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    private final AtomicInteger streamGeneration = new AtomicInteger(0);
    private final AtomicReference<Bitmap> pendingMjpegFrame = new AtomicReference<>(null);
    private final AtomicBoolean mjpegUiPostPending = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private boolean hudVisible = true;
    private boolean surfaceReady = false;
    private boolean activityStarted = false;
    private boolean hasRenderedFrame = false;
    private int lightModeIndex = 0; // 0=Auto, 1=On, 2=Off

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_stream);

        store = new CameraStore(this);
        connectionManager = CameraEngine.getInstance().getConnectionManager();

        String camId = getIntent().getStringExtra(EXTRA_CAMERA_ID);
        camera = store.findById(camId);
        if (camera == null) {
            Toast.makeText(this, "Cámara no encontrada", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        videoSurface = findViewById(R.id.videoSurface);
        mjpegView = findViewById(R.id.mjpegView);
        centerStatusCard = findViewById(R.id.centerStatusCard);
        centerSpinner = findViewById(R.id.centerSpinner);
        txtCenterStatus = findViewById(R.id.txtCenterStatus);
        topHud = findViewById(R.id.topHud);
        bottomHud = findViewById(R.id.bottomHud);
        ptzPanel = findViewById(R.id.ptzPanel);
        zoomRow = findViewById(R.id.zoomRow);
        txtCamTitle = findViewById(R.id.txtCamTitle);
        txtLiveTelemetry = findViewById(R.id.txtLiveTelemetry);
        btnQuality = findViewById(R.id.btnQuality);
        btnSnapshot = findViewById(R.id.btnSnapshot);
        btnRecord = findViewById(R.id.btnRecord);
        btnAudio = findViewById(R.id.btnAudio);
        btnLight = findViewById(R.id.btnLight);
        btnPtzToggle = findViewById(R.id.btnPtzToggle);
        btnPresets = findViewById(R.id.btnPresets);

        txtCamTitle.setText(camera.name);
        btnQuality.setText(camera.hdQuality ? "HD" : "SD");

        boolean isMjpeg = camera.getCameraProtocol() == CameraProtocol.MJPEG;
        if (isMjpeg) {
            videoSurface.setVisibility(View.GONE);
            mjpegView.setVisibility(View.VISIBLE);
        } else {
            videoSurface.getHolder().addCallback(this);
        }

        // Hide all optional controls until verified by real CameraCapabilities
        applyCapabilitiesToUi(camera.verifiedCapabilities != null
                ? camera.verifiedCapabilities
                : CameraCapabilities.none());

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
        btnSnapshot.setOnClickListener(v -> takeSnapshot());
        btnRecord.setOnClickListener(v -> toggleRecording());

        btnQuality.setOnClickListener(v -> {
            CameraSession s = activeSession;
            if (s == null) return;
            camera.hdQuality = !camera.hdQuality;
            try { store.upsert(camera); } catch (SecureCredentialCipher.CredentialCryptoException ignored) {}
            btnQuality.setText(camera.hdQuality ? "HD" : "SD");
            s.selectStream(camera.hdQuality);
        });

        btnAudio.setOnClickListener(v -> {
            CameraSession s = activeSession;
            if (s == null) return;
            boolean nextMuted = !s.isAudioMuted();
            s.setAudioMuted(nextMuted);
            btnAudio.setText(nextMuted ? "Audio: Off" : "Audio: On");
        });

        btnLight.setOnClickListener(v -> {
            CameraSession s = activeSession;
            if (s == null) return;
            lightModeIndex = (lightModeIndex + 1) % 3;
            if (lightModeIndex == 0) {
                s.sendLight(ProtocolAdapter.LightSetting.AUTO);
                btnLight.setText("Luz: Auto");
            } else if (lightModeIndex == 1) {
                s.sendLight(ProtocolAdapter.LightSetting.ON);
                btnLight.setText("Luz: On");
            } else {
                s.sendLight(ProtocolAdapter.LightSetting.OFF);
                btnLight.setText("Luz: Off");
            }
        });

        btnPtzToggle.setOnClickListener(v -> {
            boolean show = ptzPanel.getVisibility() != View.VISIBLE;
            ptzPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        });

        btnPresets.setOnClickListener(v -> showPresetsDialog());

        setupPtzButton(R.id.btnPtzUp, ProtocolAdapter.PtzCommand.UP);
        setupPtzButton(R.id.btnPtzDown, ProtocolAdapter.PtzCommand.DOWN);
        setupPtzButton(R.id.btnPtzLeft, ProtocolAdapter.PtzCommand.LEFT);
        setupPtzButton(R.id.btnPtzRight, ProtocolAdapter.PtzCommand.RIGHT);
        setupPtzButton(R.id.btnZoomIn, ProtocolAdapter.PtzCommand.ZOOM_IN);
        setupPtzButton(R.id.btnZoomOut, ProtocolAdapter.PtzCommand.ZOOM_OUT);

        registerWifiMonitor();
    }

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
            zoomRow.setVisibility(c.zoom ? View.VISIBLE : View.GONE);
            btnPresets.setVisibility(c.presets ? View.VISIBLE : View.GONE);
            if (!c.ptz) ptzPanel.setVisibility(View.GONE);
        });
    }

    private void showPresetsDialog() {
        CameraSession s = activeSession;
        if (s == null) return;
        List<ProtocolAdapter.PtzPreset> presets = s.getPresets();
        if (presets.isEmpty()) {
            Toast.makeText(this, "La cámara no informó presets PTZ", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) names[i] = presets.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Ir a Preset PTZ")
                .setItems(names, (d, which) -> s.gotoPreset(presets.get(which).token))
                .show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        if (camera.getCameraProtocol() == CameraProtocol.MJPEG) {
            openSession(null);
        } else if (surfaceReady && videoSurface.getHolder().getSurface() != null
                && videoSurface.getHolder().getSurface().isValid()) {
            openSession(videoSurface.getHolder().getSurface());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        activityStarted = false;
        finalizeAndExportRecordingIfActive("Grabación finalizada al pasar a segundo plano");
        closeActiveSession();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        CameraSession s = activeSession;
        if (s != null) {
            s.getDiagnostics().logEvent("Cambio de orientación: "
                    + (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE ? "Horizontal" : "Vertical"));
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterWifiMonitor();
        finalizeAndExportRecordingIfActive("Grabación finalizada al cerrar reproductor");
        closeActiveSession();
    }

    private void openSession(Surface surface) {
        closeActiveSession();
        final int gen = streamGeneration.incrementAndGet();
        hasRenderedFrame = false;

        runOnUiIfAlive(() -> {
            centerStatusCard.setVisibility(View.VISIBLE);
            centerSpinner.setVisibility(View.VISIBLE);
            txtCenterStatus.setText("Conectando a " + camera.name + "...");
            txtLiveTelemetry.setText("Conectando...");
        });

        activeSession = connectionManager.openSession(camera, surface, camera.hdQuality, new CameraSession.Callback() {
            @Override
            public void onStateChanged(ConnectionState state, String detail) {
                if (streamGeneration.get() != gen) return;
                runOnUiIfAlive(() -> {
                    txtLiveTelemetry.setText(detail != null ? detail : state.label);
                    if (!hasRenderedFrame) txtCenterStatus.setText(detail != null ? detail : state.label);
                    if (state == ConnectionState.RECONNECTING) {
                        finalizeAndExportRecordingIfActive("Conexión interrumpida durante grabación");
                    }
                });
            }

            @Override
            public void onCapabilitiesChanged(CameraCapabilities capabilities) {
                if (streamGeneration.get() != gen) return;
                applyCapabilitiesToUi(capabilities);
            }

            @Override
            public void onFirstFrameRendered(String codec, int width, int height) {
                if (streamGeneration.get() != gen) return;
                hasRenderedFrame = true;
                // Persist lastSuccessfulProtocol asynchronously
                if (activeSession != null && !activeSession.getActiveProtocol().id.equals(camera.lastSuccessfulProtocol)) {
                    camera.lastSuccessfulProtocol = activeSession.getActiveProtocol().id;
                    camera.verifiedCapabilities = activeSession.getCapabilities();
                    new Thread(() -> {
                        try { store.upsert(camera); } catch (Exception ignored) {}
                    }, "CamLibre-PersistLastProto").start();
                }
                runOnUiIfAlive(() -> centerStatusCard.setVisibility(View.GONE));
            }

            @Override
            public void onStats(int fps, int kbps, String codec, int width, int height) {
                if (streamGeneration.get() != gen) return;
                String resTag = (width > 0 && height > 0) ? (" • " + width + "x" + height) : "";
                runOnUiIfAlive(() -> txtLiveTelemetry.setText(
                        "● EN VIVO • " + codec + resTag + " • " + fps + " FPS • " + kbps + " kbps"));
            }

            @Override
            public void onBitmapFrame(Bitmap bitmap, int width, int height) {
                if (streamGeneration.get() != gen) return;
                pendingMjpegFrame.set(bitmap);
                if (mjpegUiPostPending.compareAndSet(false, true)) {
                    mainHandler.post(() -> {
                        mjpegUiPostPending.set(false);
                        if (!isUiAlive() || streamGeneration.get() != gen) return;
                        Bitmap next = pendingMjpegFrame.get();
                        if (next != null && !next.isRecycled()) {
                            mjpegView.setImageBitmap(next);
                        }
                    });
                }
            }

            @Override
            public void onError(CameraError error) {
                if (streamGeneration.get() != gen) return;
                runOnUiIfAlive(() -> {
                    finalizeAndExportRecordingIfActive("Error de conexión durante grabación");
                    centerStatusCard.setVisibility(View.VISIBLE);
                    centerSpinner.setVisibility(error.recoverable ? View.VISIBLE : View.GONE);
                    txtCenterStatus.setText(error.userMessage);
                    txtLiveTelemetry.setText(error.recoverable ? "Reintentando..." : "Conexión detenida");
                });
            }

            @Override
            public void onRecordingStateChanged(String state) {}
        });
    }

    private void closeActiveSession() {
        streamGeneration.incrementAndGet();
        if (camera != null) {
            connectionManager.closeSession(camera.id);
        }
        activeSession = null;
        pendingMjpegFrame.set(null);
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
                    CameraSession s = activeSession;
                    if (s != null) s.getDiagnostics().setConnectionState("WI-FI DESCONECTADO");
                    runOnUiIfAlive(() -> {
                        txtLiveTelemetry.setText("Wi-Fi desconectado");
                        finalizeAndExportRecordingIfActive("Wi-Fi perdido durante grabación");
                    });
                }
                @Override
                public void onAvailable(Network network) {
                    CameraSession s = activeSession;
                    if (s != null) s.getDiagnostics().logEvent("Red Wi-Fi disponible");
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

    private void setupPtzButton(int id, ProtocolAdapter.PtzCommand cmd) {
        View btn = findViewById(id);
        if (btn == null) return;
        btn.setOnTouchListener((v, event) -> {
            CameraSession s = activeSession;
            if (s == null) return false;
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                s.sendPtz(cmd);
                v.setAlpha(0.6f);
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                s.sendPtz(ProtocolAdapter.PtzCommand.STOP);
                v.setAlpha(1.0f);
                return true;
            }
            return false;
        });
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (activityStarted && camera.getCameraProtocol() != CameraProtocol.MJPEG) {
            openSession(holder.getSurface());
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        finalizeAndExportRecordingIfActive("Superficie de video destruida");
        closeActiveSession();
    }

    private void toggleRecording() {
        CameraSession s = activeSession;
        if (s == null) {
            Toast.makeText(this, "Esperá a que el video esté conectado", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!s.isRecording()) {
            File cacheDir = getCacheDir();
            if (!Mp4IntegrityChecker.hasEnoughStorage(cacheDir, Mp4IntegrityChecker.MIN_FREE_BYTES_FOR_RECORDING)) {
                Toast.makeText(this, "Espacio insuficiente (mínimo 15 MB libres)", Toast.LENGTH_LONG).show();
                s.getDiagnostics().recordMediaError("Espacio insuficiente para iniciar grabación MP4");
                return;
            }
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File tempFile = new File(cacheDir, "CamLibre_" + ts + ".mp4");
            if (s.startRecording(tempFile)) {
                btnRecord.setText("⏹ Detener");
                btnRecord.setBackgroundResource(R.drawable.bg_btn_danger);
                Toast.makeText(this, "Grabando MP4 (solo video, sin audio)...", Toast.LENGTH_SHORT).show();
            }
        } else {
            finalizeAndExportRecordingIfActive("Grabación detenida por el usuario");
        }
    }

    private void finalizeAndExportRecordingIfActive(String reason) {
        CameraSession s = activeSession;
        if (s == null || !s.isRecording()) return;
        HardwareVideoDecoder.RecordingResult res = s.stopRecording();
        runOnUiIfAlive(() -> {
            btnRecord.setText("Grabar");
            btnRecord.setBackgroundResource(R.drawable.bg_btn_secondary);
        });
        s.getDiagnostics().logEvent(reason + " (" + res.framesWritten + " frames)");
        if (res.file == null || !res.validMp4) {
            if (res.file != null && res.file.exists()) res.file.delete();
            String msg = "Grabación no guardada: " + res.message;
            s.getDiagnostics().recordMediaError(msg);
            runOnUiIfAlive(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            return;
        }
        saveVideoToGallerySafely(res.file, s);
    }

    private void takeSnapshot() {
        CameraSession s = activeSession;
        if (s == null) return;
        if (!Mp4IntegrityChecker.hasEnoughStorage(getCacheDir(), 2L * 1024L * 1024L)) {
            Toast.makeText(this, "Espacio insuficiente para guardar la captura", Toast.LENGTH_LONG).show();
            return;
        }
        if (camera.getCameraProtocol() == CameraProtocol.MJPEG) {
            Bitmap bmp = s.getLatestBitmap();
            if (bmp == null || bmp.isRecycled()) {
                Toast.makeText(this, "Todavía no hay imagen renderizada", Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap copy = bmp.copy(bmp.getConfig() != null ? bmp.getConfig() : Bitmap.Config.ARGB_8888, false);
            saveBitmapToGallerySafely(copy, s);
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
                        saveBitmapToGallerySafely(bmp, s);
                    } else {
                        bmp.recycle();
                        runOnUiIfAlive(() -> Toast.makeText(this, "No se pudo capturar imagen (código " + result + ")", Toast.LENGTH_SHORT).show());
                    }
                }, mainHandler);
            } catch (Exception e) {
                bmp.recycle();
                Toast.makeText(this, "Error capturando imagen: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void saveBitmapToGallerySafely(Bitmap bmp, CameraSession session) {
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
                    if (pendingUri == null) throw new Exception("MediaStore devolvió URI nula");
                    try (OutputStream os = getContentResolver().openOutputStream(pendingUri)) {
                        if (os == null) throw new Exception("Flujo de salida nulo");
                        if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, os)) throw new Exception("Error comprimiendo JPEG");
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
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("Error creando carpeta");
                    File out = new File(dir, name);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)) throw new Exception("Error comprimiendo JPEG");
                        fos.flush();
                    }
                    savedLocation = out.getAbsolutePath();
                }
                session.getDiagnostics().logEvent("Foto guardada: " + savedLocation);
                runOnUiIfAlive(() -> Toast.makeText(this, "Foto guardada en " + savedLocation, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                if (pendingUri != null) {
                    try { getContentResolver().delete(pendingUri, null, null); } catch (Exception ignored) {}
                }
                session.getDiagnostics().recordMediaError("Error guardando foto: " + e.getMessage());
                runOnUiIfAlive(() -> Toast.makeText(this, "Error guardando foto: " + e.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            }
        }, "CamLibre-SavePhoto").start();
    }

    private void saveVideoToGallerySafely(File mp4File, CameraSession session) {
        new Thread(() -> {
            Uri pendingUri = null;
            boolean exportedSuccessfully = false;
            try {
                if (mp4File == null || !mp4File.exists() || mp4File.length() == 0) {
                    throw new Exception("Archivo temporal MP4 vacío");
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
                    if (pendingUri == null) throw new Exception("MediaStore devolvió URI nula");
                    long copied = 0;
                    try (OutputStream os = getContentResolver().openOutputStream(pendingUri);
                         FileInputStream fis = new FileInputStream(mp4File)) {
                        if (os == null) throw new Exception("Flujo de salida nulo");
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = fis.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            copied += n;
                        }
                        os.flush();
                    }
                    if (copied != expectedBytes) throw new Exception("Copia incompleta (" + copied + "/" + expectedBytes + ")");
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
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("Error creando carpeta");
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
                        throw new Exception("Copia incompleta");
                    }
                    exportedSuccessfully = true;
                    savedLocation = dest.getAbsolutePath() + " (solo video)";
                }
                if (exportedSuccessfully) mp4File.delete();
                session.getDiagnostics().logEvent("Video MP4 exportado: " + savedLocation);
                runOnUiIfAlive(() -> Toast.makeText(this, "Video guardado en " + savedLocation, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                if (pendingUri != null) {
                    try { getContentResolver().delete(pendingUri, null, null); } catch (Exception ignored) {}
                }
                session.getDiagnostics().recordMediaError("Error exportando MP4: " + e.getMessage());
                runOnUiIfAlive(() -> Toast.makeText(this, "Error guardando video: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "CamLibre-SaveVideo").start();
    }

    private void showDiagnosticsDialog() {
        CameraSession s = activeSession;
        String report = (s != null)
                ? s.getDiagnostics().buildSanitizedReport(Build.VERSION.SDK_INT, camera != null ? camera.password : null)
                : "Sin sesión activa.";
        new AlertDialog.Builder(this)
                .setTitle("Diagnóstico Local Sanitizado (v1.1.0)")
                .setMessage(report)
                .setPositiveButton("Copiar informe", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("CamLibre Diagnóstico", report));
                        Toast.makeText(this, "Informe sanitizado copiado", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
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
