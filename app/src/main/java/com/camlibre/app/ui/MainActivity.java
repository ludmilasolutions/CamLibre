package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.security.UrlSanitizer;
import com.camlibre.app.storage.CameraStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private CameraStore store;
    private LinearLayout camerasContainer;
    private LinearLayout scanStatusBox;
    private LinearLayout discoveredContainer;
    private ProgressBar scanProgress;
    private TextView txtScanStatus;
    private Button btnScan;

    private NetworkScanner activeScanner;
    private final Map<String, View> discoveredRowMap = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new CameraStore(this);
        camerasContainer = findViewById(R.id.camerasContainer);
        scanStatusBox = findViewById(R.id.scanStatusBox);
        discoveredContainer = findViewById(R.id.discoveredContainer);
        scanProgress = findViewById(R.id.scanProgress);
        txtScanStatus = findViewById(R.id.txtScanStatus);
        btnScan = findViewById(R.id.btnScan);

        btnScan.setOnClickListener(v -> startNetworkScan());
        findViewById(R.id.btnAddCamera).setOnClickListener(v -> showCameraEditorDialog(null, null));
        findViewById(R.id.btnCeshi).setOnClickListener(v -> showCeshiHelperDialog());

        renderSavedCameras();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderSavedCameras();
    }

    @Override
    protected void onStop() {
        super.onStop();
        cancelActiveScan();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelActiveScan();
    }

    private void cancelActiveScan() {
        if (activeScanner != null) {
            activeScanner.cancel();
            activeScanner = null;
        }
        if (btnScan != null) {
            btnScan.setEnabled(true);
        }
        if (scanProgress != null) {
            scanProgress.setVisibility(View.GONE);
        }
    }

    private boolean isUiAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void startNetworkScan() {
        cancelActiveScan();
        discoveredContainer.removeAllViews();
        discoveredRowMap.clear();
        scanStatusBox.setVisibility(View.VISIBLE);
        scanProgress.setVisibility(View.VISIBLE);
        txtScanStatus.setText("Buscando cámaras en tu red Wi-Fi local...");
        btnScan.setEnabled(false);

        final NetworkScanner scanner = new NetworkScanner(this);
        activeScanner = scanner;
        scanner.scanAsync(new NetworkScanner.Callback() {
            @Override
            public void onCameraFound(DiscoveredCamera camera) {
                runOnUiThread(() -> {
                    if (!isUiAlive() || activeScanner != scanner) return;
                    addOrReplaceDiscoveredCameraRow(camera);
                });
            }

            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (!isUiAlive() || activeScanner != scanner) return;
                    txtScanStatus.setText(message);
                });
            }

            @Override
            public void onFinished(int totalFound) {
                runOnUiThread(() -> {
                    if (!isUiAlive() || activeScanner != scanner) return;
                    scanProgress.setVisibility(View.GONE);
                    btnScan.setEnabled(true);
                    if (totalFound == 0) {
                        txtScanStatus.setText("No se detectaron cámaras automáticamente en la LAN. Verificá tu Wi-Fi o agregala manualmente.");
                    } else {
                        txtScanStatus.setText("Se encontraron " + totalFound + " dispositivo(s). Verificá las credenciales al agregar:");
                    }
                });
            }
        });
    }

    private void addOrReplaceDiscoveredCameraRow(DiscoveredCamera cam) {
        String key = cam.getUniqueKey();
        View old = discoveredRowMap.get(key);
        if (old != null) {
            discoveredContainer.removeView(old);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_input);
        int pad = dp(10);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);

        TextView info = new TextView(this);
        info.setText(cam.getSummary());
        info.setTextColor(cam.verified ? Color.parseColor("#F1F5F9") : Color.parseColor("#CBD5E1"));
        info.setTextSize(12.5f);
        info.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button btnUse = new Button(this);
        btnUse.setText("Configurar");
        btnUse.setAllCaps(false);
        btnUse.setTextSize(12f);
        btnUse.setTextColor(Color.parseColor("#06121A"));
        btnUse.setBackgroundResource(R.drawable.bg_btn_primary);
        btnUse.setContentDescription("Configurar dispositivo " + cam.ip);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42));
        btnLp.leftMargin = dp(8);
        btnUse.setLayoutParams(btnLp);
        btnUse.setPadding(dp(12), 0, dp(12), 0);
        btnUse.setOnClickListener(v -> showCameraEditorDialog(null, cam));

        row.addView(info);
        row.addView(btnUse);
        discoveredRowMap.put(key, row);
        discoveredContainer.addView(row);
    }

    private void renderSavedCameras() {
        camerasContainer.removeAllViews();
        List<CameraProfile> list = store.loadAll();

        if (store.getLastError() != null) {
            TextView warn = new TextView(this);
            warn.setText("Aviso de seguridad: " + store.getLastError());
            warn.setTextColor(Color.parseColor("#F59E0B"));
            warn.setTextSize(12.5f);
            warn.setBackgroundResource(R.drawable.bg_card);
            warn.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.bottomMargin = dp(10);
            warn.setLayoutParams(wlp);
            camerasContainer.addView(warn);
        }

        if (list.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setBackgroundResource(R.drawable.bg_card);
            int p = dp(18);
            empty.setPadding(p, p, p, p);

            TextView title = new TextView(this);
            title.setText("Todavía no agregaste cámaras");
            title.setTextColor(Color.parseColor("#F1F5F9"));
            title.setTextSize(16f);
            title.setTypeface(null, Typeface.BOLD);

            TextView desc = new TextView(this);
            desc.setText(
                    "1. Conectá tu celular al mismo Wi-Fi local que tu cámara.\n" +
                    "2. Tocá 'Escanear Wi-Fi' para detectar dispositivos en tu LAN privada.\n" +
                    "3. También podés agregar cámaras V380 Pro, RTSP o HTTP/MJPEG tocando '+ Agregar'.\n\n" +
                    "Seguridad: tus contraseñas se cifran con Android Keystore (AES-256-GCM) y nunca se respaldan en la nube. Usá protocolos heredados (V380/RTSP/HTTP) únicamente en redes Wi-Fi locales de confianza."
            );
            desc.setTextColor(Color.parseColor("#94A3B8"));
            desc.setTextSize(13f);
            desc.setPadding(0, dp(8), 0, 0);

            empty.addView(title);
            empty.addView(desc);
            camerasContainer.addView(empty);
            return;
        }

        for (CameraProfile cam : list) {
            camerasContainer.addView(buildCameraCard(cam));
        }
    }

    private View buildCameraCard(CameraProfile cam) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int p = dp(14);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(12);
        card.setLayoutParams(cardLp);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView nameView = new TextView(this);
        nameView.setText(cam.name);
        nameView.setTextColor(Color.parseColor("#F1F5F9"));
        nameView.setTextSize(17f);
        nameView.setTypeface(null, Typeface.BOLD);
        nameView.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(this);
        badge.setText(cam.protocol);
        badge.setTextColor(Color.parseColor("#00D4AA"));
        badge.setTextSize(11f);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setBackgroundResource(R.drawable.bg_chip);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));

        top.addView(nameView);
        top.addView(badge);

        TextView sub = new TextView(this);
        sub.setText(cam.getSubtitle());
        sub.setTextColor(Color.parseColor("#94A3B8"));
        sub.setTextSize(12.5f);
        sub.setPadding(0, dp(4), 0, dp(8));

        card.addView(top);
        card.addView(sub);

        if (cam.credentialDecryptFailed) {
            TextView err = new TextView(this);
            err.setText("⚠ Error de Keystore: volvé a ingresar la contraseña en Editar.");
            err.setTextColor(Color.parseColor("#F59E0B"));
            err.setTextSize(12f);
            err.setPadding(0, 0, 0, dp(8));
            card.addView(err);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        Button btnWatch = new Button(this);
        btnWatch.setText("▶ Ver en vivo");
        btnWatch.setAllCaps(false);
        btnWatch.setTextSize(13f);
        btnWatch.setTypeface(null, Typeface.BOLD);
        btnWatch.setTextColor(Color.parseColor("#06121A"));
        btnWatch.setBackgroundResource(R.drawable.bg_btn_primary);
        btnWatch.setContentDescription("Ver cámara " + cam.name + " en vivo");
        LinearLayout.LayoutParams watchLp = new LinearLayout.LayoutParams(0, dp(48), 2f);
        watchLp.rightMargin = dp(8);
        btnWatch.setLayoutParams(watchLp);
        btnWatch.setOnClickListener(v -> openStream(cam));

        Button btnEdit = new Button(this);
        btnEdit.setText("Editar");
        btnEdit.setAllCaps(false);
        btnEdit.setTextSize(12.5f);
        btnEdit.setTextColor(Color.parseColor("#F1F5F9"));
        btnEdit.setBackgroundResource(R.drawable.bg_btn_secondary);
        btnEdit.setContentDescription("Editar cámara " + cam.name);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        editLp.rightMargin = dp(8);
        btnEdit.setLayoutParams(editLp);
        btnEdit.setOnClickListener(v -> showCameraEditorDialog(cam, null));

        Button btnDel = new Button(this);
        btnDel.setText("Borrar");
        btnDel.setAllCaps(false);
        btnDel.setTextSize(12.5f);
        btnDel.setTextColor(Color.parseColor("#F87171"));
        btnDel.setBackgroundResource(R.drawable.bg_btn_secondary);
        btnDel.setContentDescription("Borrar cámara " + cam.name);
        btnDel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1f));
        btnDel.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Eliminar cámara")
                .setMessage("¿Eliminar '" + cam.name + "'?")
                .setPositiveButton("Eliminar", (d, w) -> {
                    try {
                        store.delete(cam.id);
                        renderSavedCameras();
                    } catch (SecureCredentialCipher.CredentialCryptoException e) {
                        Toast.makeText(this, "Error de Keystore al actualizar perfiles", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show());

        actions.addView(btnWatch);
        actions.addView(btnEdit);
        actions.addView(btnDel);

        card.addView(actions);
        return card;
    }

    private void openStream(CameraProfile cam) {
        Intent intent = new Intent(this, StreamActivity.class);
        intent.putExtra(StreamActivity.EXTRA_CAMERA_ID, cam.id);
        startActivity(intent);
    }

    private void showCameraEditorDialog(CameraProfile existing, DiscoveredCamera discovered) {
        CameraProfile draft = existing != null ? existing : new CameraProfile();
        if (discovered != null) {
            draft.name = discovered.label;
            draft.protocol = discovered.protocol;
            draft.ip = discovered.ip;
            draft.port = discovered.port;
            draft.deviceId = discovered.deviceId;
            draft.mac = discovered.mac;
            draft.streamUrl = discovered.suggestedUrl;
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        form.setPadding(pad, dp(10), pad, dp(10));
        scroll.addView(form);

        EditText edtName = addInput(form, "Nombre de la cámara", draft.name, InputType.TYPE_CLASS_TEXT);

        form.addView(makeLabel("Protocolo"));
        Spinner spProto = new Spinner(this);
        String[] protos = {
                "V380 Pro (LAN Puerto 8800)",
                "RTSP Universal (H.264 / H.265)",
                "HTTP / MJPEG (Universal)"
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, protos);
        spProto.setAdapter(adapter);
        if (CameraProfile.PROTO_RTSP.equals(draft.protocol)) spProto.setSelection(1);
        else if (CameraProfile.PROTO_MJPEG.equals(draft.protocol)) spProto.setSelection(2);
        else spProto.setSelection(0);
        form.addView(spProto);

        LinearLayout v380Box = new LinearLayout(this);
        v380Box.setOrientation(LinearLayout.VERTICAL);
        EditText edtIp = addInput(v380Box, "IP local de la cámara (ej. 192.168.1.50)", draft.ip, InputType.TYPE_CLASS_TEXT);
        EditText edtPort = addInput(v380Box, "Puerto TCP (por defecto 8800)", String.valueOf(draft.port > 0 ? draft.port : 8800), InputType.TYPE_CLASS_NUMBER);
        EditText edtDevId = addInput(v380Box, "Device ID (número de 8 dígitos del equipo)", draft.deviceId, InputType.TYPE_CLASS_NUMBER);
        form.addView(v380Box);

        LinearLayout urlBox = new LinearLayout(this);
        urlBox.setOrientation(LinearLayout.VERTICAL);
        EditText edtUrl = addInput(urlBox, "URL del stream (sin contraseña incrustada)", draft.streamUrl,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        TextView presetHint = new TextView(this);
        presetHint.setText("Rutas comunes (verificar según tu modelo): rtsp://IP:554/live/ch00_0 • /stream1 • http://IP:8080/mjpeg");
        presetHint.setTextSize(11.5f);
        presetHint.setTextColor(Color.parseColor("#94A3B8"));
        presetHint.setPadding(0, dp(4), 0, dp(4));
        urlBox.addView(presetHint);
        form.addView(urlBox);

        EditText edtUser = addInput(form, "Usuario del dispositivo (por defecto admin)", draft.username, InputType.TYPE_CLASS_TEXT);
        EditText edtPass = addInput(form, "Contraseña del dispositivo (se cifra con Keystore)", draft.password,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        TextView secNotice = new TextView(this);
        secNotice.setText("Aviso: V380 LAN, RTSP y HTTP transmiten video sin cifrado TLS en la red local. Usá CamLibre únicamente en redes Wi-Fi confiables y con dispositivos propios o autorizados.");
        secNotice.setTextSize(11f);
        secNotice.setTextColor(Color.parseColor("#F59E0B"));
        secNotice.setPadding(0, dp(10), 0, dp(4));
        form.addView(secNotice);

        spProto.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (pos == 0) {
                    v380Box.setVisibility(View.VISIBLE);
                    urlBox.setVisibility(View.GONE);
                } else {
                    v380Box.setVisibility(View.GONE);
                    urlBox.setVisibility(View.VISIBLE);
                    if (edtUrl.getText().toString().trim().isEmpty()) {
                        String ipGuess = edtIp.getText().toString().trim();
                        if (ipGuess.isEmpty()) ipGuess = "192.168.1.50";
                        edtUrl.setText(pos == 1
                                ? "rtsp://" + ipGuess + ":554/live/ch00_0"
                                : "http://" + ipGuess + ":8080/mjpeg");
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Agregar Cámara Wi-Fi" : "Editar Cámara")
                .setView(scroll)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    int sel = spProto.getSelectedItemPosition();
                    draft.name = edtName.getText().toString().trim();
                    if (draft.name.isEmpty()) draft.name = "Mi Cámara";
                    draft.username = edtUser.getText().toString().trim();
                    if (draft.username.isEmpty()) draft.username = "admin";
                    draft.password = edtPass.getText().toString();

                    if (sel == 0) {
                        draft.protocol = CameraProfile.PROTO_V380;
                        draft.ip = edtIp.getText().toString().trim();
                        try {
                            int parsedPort = Integer.parseInt(edtPort.getText().toString().trim());
                            draft.port = (parsedPort > 0 && parsedPort <= 65535) ? parsedPort : 8800;
                        } catch (Exception e) {
                            draft.port = 8800;
                        }
                        draft.deviceId = edtDevId.getText().toString().trim();
                        if (draft.ip.isEmpty() || draft.deviceId.isEmpty()) {
                            Toast.makeText(this, "Ingresá la IP y el Device ID de tu cámara V380", Toast.LENGTH_LONG).show();
                            return;
                        }
                    } else if (sel == 1) {
                        draft.protocol = CameraProfile.PROTO_RTSP;
                        draft.streamUrl = edtUrl.getText().toString().trim();
                        if (!draft.streamUrl.startsWith("rtsp://")) {
                            Toast.makeText(this, "La URL RTSP debe empezar con rtsp://", Toast.LENGTH_LONG).show();
                            return;
                        }
                    } else {
                        draft.protocol = CameraProfile.PROTO_MJPEG;
                        draft.streamUrl = edtUrl.getText().toString().trim();
                        if (!draft.streamUrl.startsWith("http://") && !draft.streamUrl.startsWith("https://")) {
                            Toast.makeText(this, "La URL HTTP/MJPEG debe empezar con http:// o https://", Toast.LENGTH_LONG).show();
                            return;
                        }
                    }

                    draft.normalizeCredentialsFromUrl();
                    String targetHost = draft.getTargetHost();
                    if (!targetHost.isEmpty() && !UrlSanitizer.isPrivateLanHost(targetHost)) {
                        Toast.makeText(this, "Advertencia: '" + targetHost + "' no es una IP de red local privada.", Toast.LENGTH_LONG).show();
                    }

                    try {
                        store.upsert(draft);
                        renderSavedCameras();
                        Toast.makeText(this, "Cámara guardada con credenciales cifradas", Toast.LENGTH_SHORT).show();
                    } catch (SecureCredentialCipher.CredentialCryptoException e) {
                        Toast.makeText(this, "No se pudo cifrar con Android Keystore: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showCeshiHelperDialog() {
        String msg = "Algunas cámaras V380 Pro traen RTSP/ONVIF desactivado de fábrica y cifran el puerto 8800.\n\n" +
                "Si tu cámara tiene ranura microSD y firmware compatible, podés habilitar RTSP estándar:\n\n" +
                "1. Tocá 'Exportar ceshi.ini' abajo.\n" +
                "2. Copiá el archivo 'ceshi.ini' a la raíz de la tarjeta microSD.\n" +
                "3. Apagá la cámara, insertá la microSD y encendela 3 minutos.\n" +
                "4. Apagala, borrá 'ceshi.ini' de la microSD y encendela.\n" +
                "5. Agregala en CamLibre en modo RTSP (ej. rtsp://IP_CAMARA:554/live/ch00_0).\n\n" +
                "Nota: los firmwares más recientes pueden ignorar ceshi.ini; CamLibre no elude cifrados del fabricante.";

        new AlertDialog.Builder(this)
                .setTitle("Habilitar RTSP en V380 Pro")
                .setMessage(msg)
                .setPositiveButton("Exportar ceshi.ini", (d, w) -> {
                    try {
                        String path = CameraStore.exportCeshiIni(this);
                        Toast.makeText(this, "Guardado en: " + path, Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Error al exportar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setPadding(0, dp(8), 0, dp(2));
        return tv;
    }

    private EditText addInput(LinearLayout parent, String label, String initial, int inputType) {
        parent.addView(makeLabel(label));
        EditText et = new EditText(this);
        et.setText(initial != null ? initial : "");
        et.setInputType(inputType);
        et.setSingleLine(true);
        parent.addView(et);
        return et;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
