package com.camlibre.app.ui;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Bitmap;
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
import com.camlibre.app.media.AdpcmAudioPlayer;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.MjpegClient;
import com.camlibre.app.protocol.RtspClient;
import com.camlibre.app.protocol.V380Client;
import com.camlibre.app.storage.CameraStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class StreamActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_CAMERA_ID = "camera_id";

    private CameraProfile camera;
    private CameraStore store;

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

    private volatile Bitmap latestMjpegFrame;
    private boolean hudVisible = true;
    private int lightModeIndex = 0; // 0=Auto, 1=On, 2=Off
    private boolean hasReceivedVideo = false;
    private File tempRecordFile;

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
        findViewById(R.id.btnSnapshot).setOnClickListener(v -> takeSnapshot());
        btnRecord.setOnClickListener(v -> toggleRecording());

        btnQuality.setOnClickListener(v -> {
            camera.hdQuality = !camera.hdQuality;
            store.upsert(camera);
            btnQuality.setText(camera.hdQuality ? "HD" : "SD");
            restartStream();
        });

        btnAudio.setOnClickListener(v -> {
            if (audioPlayer == null) return;
            boolean nextMuted = !audioPlayer.isMuted();
            audioPlayer.setMuted(nextMuted);
            btnAudio.setText(nextMuted ? "Audio: Off" : "Audio: On");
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

        if (isMjpeg) {
            startMjpegStream();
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
        startHardwareStream(holder);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopAllStreams();
    }

    private void restartStream() {
        stopAllStreams();
        if (CameraProfile.PROTO_MJPEG.equals(camera.protocol)) {
            startMjpegStream();
        } else if (videoSurface.getHolder().getSurface() != null && videoSurface.getHolder().getSurface().isValid()) {
            startHardwareStream(videoSurface.getHolder());
        }
    }

    private void startHardwareStream(SurfaceHolder holder) {
        hasReceivedVideo = false;
        runOnUiThread(() -> {
            centerStatusCard.setVisibility(View.VISIBLE);
            centerSpinner.setVisibility(View.VISIBLE);
            txtCenterStatus.setText("Conectando a " + camera.name + "...");
        });

        videoDecoder = new HardwareVideoDecoder(holder.getSurface(), (fps, kbps, codecName) ->
                runOnUiThread(() -> {
                    txtLiveTelemetry.setText("● EN VIVO • " + codecName + " • " + fps + " FPS • " + kbps + " kbps");
                    if (!hasReceivedVideo) {
                        hasReceivedVideo = true;
                        centerStatusCard.setVisibility(View.GONE);
                    }
                })
        );

        if (CameraProfile.PROTO_V380.equals(camera.protocol)) {
            audioPlayer = new AdpcmAudioPlayer();
            audioPlayer.setMuted(true);
            int devId = 0;
            try { devId = Integer.parseInt(camera.deviceId.trim()); } catch (Exception ignored) {}

            v380Client = new V380Client(
                    camera.ip, camera.port, devId, camera.username, camera.password, camera.hdQuality,
                    new V380Client.Listener() {
                        @Override
                        public void onStatus(String status) {
                            runOnUiThread(() -> {
                                txtLiveTelemetry.setText(status);
                                if (!hasReceivedVideo) txtCenterStatus.setText(status);
                            });
                        }

                        @Override
                        public void onStreamInfo(int w, int h, int fps, boolean hasPtz, String codecHint) {
                            if (videoDecoder != null) videoDecoder.setDimensions(w, h);
                        }

                        @Override
                        public void onVideoFrame(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                            if (videoDecoder != null) {
                                videoDecoder.feedAnnexB(annexBData, isHevc);
                                if (!hasReceivedVideo) {
                                    hasReceivedVideo = true;
                                    runOnUiThread(() -> centerStatusCard.setVisibility(View.GONE));
                                }
                            }
                        }

                        @Override
                        public void onAudioFrame(byte[] adpcmPayload) {
                            if (audioPlayer != null) audioPlayer.playAdpcm(adpcmPayload);
                        }

                        @Override
                        public void onError(String message) {
                            runOnUiThread(() -> {
                                centerStatusCard.setVisibility(View.VISIBLE);
                                centerSpinner.setVisibility(View.GONE);
                                txtCenterStatus.setText(message);
                                txtLiveTelemetry.setText("Error de conexión");
                            });
                        }
                    });
            v380Client.start();
        } else {
            rtspClient = new RtspClient(camera.streamUrl, camera.username, camera.password,
                    new RtspClient.Listener() {
                        @Override
                        public void onStatus(String status) {
                            runOnUiThread(() -> {
                                txtLiveTelemetry.setText(status);
                                if (!hasReceivedVideo) txtCenterStatus.setText(status);
                            });
                        }

                        @Override
                        public void onCodecDetected(boolean isHevc, List<byte[]> initialParamSets) {}

                        @Override
                        public void onVideoNal(byte[] annexBData, boolean isKeyFrame, boolean isHevc) {
                            if (videoDecoder != null) {
                                videoDecoder.feedAnnexB(annexBData, isHevc);
                                if (!hasReceivedVideo) {
                                    hasReceivedVideo = true;
                                    runOnUiThread(() -> centerStatusCard.setVisibility(View.GONE));
                                }
                            }
                        }

                        @Override
                        public void onError(String message) {
                            runOnUiThread(() -> {
                                centerStatusCard.setVisibility(View.VISIBLE);
                                centerSpinner.setVisibility(View.GONE);
                                txtCenterStatus.setText(message);
                                txtLiveTelemetry.setText("Error RTSP");
                            });
                        }
                    });
            rtspClient.start();
        }
    }

    private void startMjpegStream() {
        hasReceivedVideo = false;
        mjpegClient = new MjpegClient(camera.streamUrl, camera.username, camera.password,
                new MjpegClient.Listener() {
                    @Override
                    public void onStatus(String status) {
                        runOnUiThread(() -> {
                            txtLiveTelemetry.setText(status);
                            if (!hasReceivedVideo) txtCenterStatus.setText(status);
                        });
                    }

                    @Override
                    public void onFrame(Bitmap bitmap) {
                        latestMjpegFrame = bitmap;
                        runOnUiThread(() -> {
                            mjpegView.setImageBitmap(bitmap);
                            if (!hasReceivedVideo) {
                                hasReceivedVideo = true;
                                centerStatusCard.setVisibility(View.GONE);
                            }
                        });
                    }

                    @Override
                    public void onError(String message) {
                        runOnUiThread(() -> {
                            centerStatusCard.setVisibility(View.VISIBLE);
                            centerSpinner.setVisibility(View.GONE);
                            txtCenterStatus.setText(message);
                        });
                    }
                });
        mjpegClient.start();
    }

    private void toggleRecording() {
        if (videoDecoder == null) return;
        if (!videoDecoder.isRecording()) {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            tempRecordFile = new File(getCacheDir(), "CamLibre_" + ts + ".mp4");
            videoDecoder.startRecording(tempRecordFile);
            btnRecord.setText("⏹ Detener");
            btnRecord.setBackgroundResource(R.drawable.bg_btn_danger);
            Toast.makeText(this, "Grabando video MP4...", Toast.LENGTH_SHORT).show();
        } else {
            File recorded = videoDecoder.stopRecording();
            btnRecord.setText("Grabar");
            btnRecord.setBackgroundResource(R.drawable.bg_btn_secondary);
            if (recorded != null && recorded.exists() && recorded.length() > 1024) {
                saveVideoToGallery(recorded);
            } else {
                Toast.makeText(this, "Grabación demasiado corta (esperá un keyframe)", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void takeSnapshot() {
        if (CameraProfile.PROTO_MJPEG.equals(camera.protocol)) {
            Bitmap bmp = latestMjpegFrame;
            if (bmp == null) {
                Toast.makeText(this, "Todavía no hay imagen", Toast.LENGTH_SHORT).show();
                return;
            }
            saveBitmapToGallery(bmp);
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && videoSurface.getWidth() > 0 && videoSurface.getHeight() > 0) {
            Bitmap bmp = Bitmap.createBitmap(videoSurface.getWidth(), videoSurface.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(videoSurface, bmp, result -> {
                    if (result == PixelCopy.SUCCESS) {
                        saveBitmapToGallery(bmp);
                    } else {
                        runOnUiThread(() -> Toast.makeText(this, "No se pudo capturar imagen", Toast.LENGTH_SHORT).show());
                    }
                }, new Handler(Looper.getMainLooper()));
            } catch (Exception e) {
                Toast.makeText(this, "Error capturando: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "Captura no disponible en esta versión", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveBitmapToGallery(Bitmap bmp) {
        new Thread(() -> {
            try {
                String name = "CamLibre_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CamLibre");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            if (os != null) bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
                        }
                    }
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "CamLibre");
                    if (!dir.exists()) dir.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(new File(dir, name))) {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                    }
                }
                runOnUiThread(() -> Toast.makeText(this, "Foto guardada en Galería (Pictures/CamLibre)", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Error guardando foto: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void saveVideoToGallery(File mp4File) {
        new Thread(() -> {
            try {
                String name = mp4File.getName();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                    cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CamLibre");
                    Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri);
                             FileInputStream fis = new FileInputStream(mp4File)) {
                            if (os != null) {
                                byte[] buf = new byte[16384];
                                int n;
                                while ((n = fis.read(buf)) > 0) os.write(buf, 0, n);
                            }
                        }
                    }
                    mp4File.delete();
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CamLibre");
                    if (!dir.exists()) dir.mkdirs();
                    mp4File.renameTo(new File(dir, name));
                }
                runOnUiThread(() -> Toast.makeText(this, "Video guardado en Movies/CamLibre", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Error guardando video: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void stopAllStreams() {
        if (v380Client != null) { v380Client.stop(); v380Client = null; }
        if (rtspClient != null) { rtspClient.stop(); rtspClient = null; }
        if (mjpegClient != null) { mjpegClient.stop(); mjpegClient = null; }
        if (videoDecoder != null) { videoDecoder.release(); videoDecoder = null; }
        if (audioPlayer != null) { audioPlayer.release(); audioPlayer = null; }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAllStreams();
    }
}
