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
import com.camlibre.app.storage.CameraStore;

import java.util.List;

public class MainActivity extends Activity {

    private CameraStore store;
    private LinearLayout camerasContainer;
    private LinearLayout scanStatusBox;
    private LinearLayout discoveredContainer;
    private ProgressBar scanProgress;
    private TextView txtScanStatus;
    private Button btnScan;

    private NetworkScanner activeScanner;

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
    protected void onDestroy() {
        super.onDestroy();
        if (activeScanner != null) activeScanner.cancel();
    }

    private void startNetworkScan() {
        if (activeScanner != null) {
            activeScanner.cancel();
        }
        discoveredContainer.removeAllViews();
        scanStatusBox.setVisibility(View.VISIBLE);
        scanProgress.setVisibility(View.VISIBLE);
        txtScanStatus.setText("Buscando cámaras V380 Pro, ONVIF y RTSP en tu Wi-Fi...");
        btnScan.setEnabled(false);

        activeScanner = new NetworkScanner(this);
        activeScanner.scanAsync(new NetworkScanner.Callback() {
            @Override
            public void onCameraFound(DiscoveredCamera camera) {
                runOnUiThread(() -> addDiscoveredCameraRow(camera));
            }

            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> txtScanStatus.setText(message));
            }

            @Override
            public void onFinished(int totalFound) {
                runOnUiThread(() -> {
                    scanProgress.setVisibility(View.GONE);
                    btnScan.setEnabled(true);
                    if (totalFound == 0) {
                        txtScanStatus.setText("No se detectaron cámaras automáticamente. Verificá que estés en el mismo Wi-Fi o agregala manualmente.");
                    } else {
                        txtScanStatus.setText("Se encontraron " + totalFound + " cámara(s). Tocá una para configurarla:");
                    }
                });
            }
        });
    }

    private void addDiscoveredCameraRow(DiscoveredCamera cam) {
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
        info.setTextColor(Color.parseColor("#F1F5F9"));
        info.setTextSize(13f);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        info.setLayoutParams(infoLp);

        Button btnUse = new Button(this);
        btnUse.setText("Usar");
        btnUse.setAllCaps(false);
        btnUse.setTextSize(12f);
        btnUse.setTextColor(Color.parseColor("#06121A"));
        btnUse.setBackgroundResource(R.drawable.bg_btn_primary);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
        btnLp.leftMargin = dp(8);
        btnUse.setLayoutParams(btnLp);
        btnUse.setPadding(dp(12), 0, dp(12), 0);
        btnUse.setOnClickListener(v -> showCameraEditorDialog(null, cam));

        row.addView(info);
        row.addView(btnUse);
        discoveredContainer.addView(row);
    }

    private void renderSavedCameras() {
        camerasContainer.removeAllViews();
        List<CameraProfile> list = store.loadAll();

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
                    "1. Conectá tu celular al mismo Wi-Fi que tu cámara V380 Pro.\n" +
                    "2. Tocá 'Escanear Wi-Fi' para detectar la IP y el Device ID automáticamente.\n" +
                    "3. También podés agregar cualquier cámara RTSP, ONVIF o HTTP/MJPEG tocando '+ Agregar'.\n\n" +
                    "Nota V380 Pro: usá la contraseña del dispositivo (no la de tu cuenta V380). Si nunca la cambiaste, podés fijarla una vez en V380 Pro → Ajustes → Contraseña del dispositivo."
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

        // Header row: name + protocol badge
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
        sub.setPadding(0, dp(4), 0, dp(12));

        // Action buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        Button btnWatch = new Button(this);
        btnWatch.setText("▶ Ver en vivo");
        btnWatch.setAllCaps(false);
        btnWatch.setTextSize(13f);
        btnWatch.setTypeface(null, Typeface.BOLD);
        btnWatch.setTextColor(Color.parseColor("#06121A"));
        btnWatch.setBackgroundResource(R.drawable.bg_btn_primary);
        LinearLayout.LayoutParams watchLp = new LinearLayout.LayoutParams(0, dp(40), 2f);
        watchLp.rightMargin = dp(8);
        btnWatch.setLayoutParams(watchLp);
        btnWatch.setOnClickListener(v -> openStream(cam));

        Button btnEdit = new Button(this);
        btnEdit.setText("Editar");
        btnEdit.setAllCaps(false);
        btnEdit.setTextSize(12.5f);
        btnEdit.setTextColor(Color.parseColor("#F1F5F9"));
        btnEdit.setBackgroundResource(R.drawable.bg_btn_secondary);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        editLp.rightMargin = dp(8);
        btnEdit.setLayoutParams(editLp);
        btnEdit.setOnClickListener(v -> showCameraEditorDialog(cam, null));

        Button btnDel = new Button(this);
        btnDel.setText("Borrar");
        btnDel.setAllCaps(false);
        btnDel.setTextSize(12.5f);
        btnDel.setTextColor(Color.parseColor("#F87171"));
        btnDel.setBackgroundResource(R.drawable.bg_btn_secondary);
        btnDel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
        btnDel.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Eliminar cámara")
                .setMessage("¿Eliminar '" + cam.name + "'?")
                .setPositiveButton("Eliminar", (d, w) -> {
                    store.delete(cam.id);
                    renderSavedCameras();
                })
                .setNegativeButton("Cancelar", null)
                .show());

        actions.addView(btnWatch);
        actions.addView(btnEdit);
        actions.addView(btnDel);

        card.addView(top);
        card.addView(sub);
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

        TextView lblProto = makeLabel("Protocolo");
        form.addView(lblProto);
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

        // V380-specific fields container
        LinearLayout v380Box = new LinearLayout(this);
        v380Box.setOrientation(LinearLayout.VERTICAL);
        EditText edtIp = addInput(v380Box, "IP de la cámara (ej. 192.168.1.50)", draft.ip, InputType.TYPE_CLASS_TEXT);
        EditText edtPort = addInput(v380Box, "Puerto TCP (por defecto 8800)", String.valueOf(draft.port > 0 ? draft.port : 8800), InputType.TYPE_CLASS_NUMBER);
        EditText edtDevId = addInput(v380Box, "Device ID (número de 8 dígitos de la etiqueta/app)", draft.deviceId, InputType.TYPE_CLASS_NUMBER);
        form.addView(v380Box);

        // URL-specific fields container (RTSP / MJPEG)
        LinearLayout urlBox = new LinearLayout(this);
        urlBox.setOrientation(LinearLayout.VERTICAL);
        EditText edtUrl = addInput(urlBox, "URL del stream (rtsp://... o http://...)", draft.streamUrl, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        TextView presetHint = new TextView(this);
        presetHint.setText("Ejemplos: rtsp://192.168.1.50:554/live/ch00_0 (V380) • /stream1 (Tapo) • http://192.168.1.50:81/stream (MJPEG)");
        presetHint.setTextSize(11.5f);
        presetHint.setTextColor(Color.parseColor("#94A3B8"));
        presetHint.setPadding(0, dp(4), 0, dp(4));
        urlBox.addView(presetHint);
        form.addView(urlBox);

        EditText edtUser = addInput(form, "Usuario (por defecto admin)", draft.username, InputType.TYPE_CLASS_TEXT);
        EditText edtPass = addInput(form, "Contraseña del dispositivo", draft.password, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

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
                            draft.port = Integer.parseInt(edtPort.getText().toString().trim());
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
                            Toast.makeText(this, "La URL HTTP/MJPEG debe empezar con http://", Toast.LENGTH_LONG).show();
                            return;
                        }
                    }

                    store.upsert(draft);
                    renderSavedCameras();
                    Toast.makeText(this, "Cámara guardada", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showCeshiHelperDialog() {
        String msg = "Algunas cámaras V380 Pro traen RTSP/ONVIF oculto de fábrica y cifran el puerto 8800.\n\n" +
                "Si tu cámara tiene ranura microSD, podés desbloquear RTSP estándar para siempre:\n\n" +
                "1. Tocá 'Exportar ceshi.ini' abajo.\n" +
                "2. Copiá el archivo 'ceshi.ini' a la raíz de la tarjeta microSD.\n" +
                "3. Apagá la cámara, insertá la microSD y encendela 3 minutos.\n" +
                "4. Apagala, borrá 'ceshi.ini' de la microSD y encendela.\n" +
                "5. Agregala en CamLibre en modo RTSP con:\n" +
                "   rtsp://IP_CAMARA:554/live/ch00_0";

        new AlertDialog.Builder(this)
                .setTitle("Desbloquear RTSP en V380 Pro")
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
