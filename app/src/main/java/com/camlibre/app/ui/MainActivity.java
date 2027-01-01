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
import com.camlibre.app.compatibility.DeviceCompatibilityEntry;
import com.camlibre.app.discovery.CameraDiscoveryManager;
import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.onboarding.SmartOnboardingController;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.security.UrlSanitizer;
import com.camlibre.app.storage.CameraStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MainActivity decoupled from protocol implementations.
 * Uses CameraEngine, CameraDiscoveryManager, SmartOnboardingController,
 * and CameraCompatibilityRegistry exclusively.
 */
public class MainActivity extends Activity {

    private CameraStore store;
    private CameraEngine engine;
    private CameraDiscoveryManager discoveryManager;
    private SmartOnboardingController onboardingController;

    private LinearLayout camerasContainer;
    private LinearLayout scanStatusBox;
    private LinearLayout discoveredContainer;
    private ProgressBar scanProgress;
    private TextView txtScanStatus;
    private Button btnScan;

    private final Map<String, View> discoveredRowMap = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new CameraStore(this);
        engine = CameraEngine.getInstance();
        discoveryManager = new CameraDiscoveryManager(this, engine.getConnectionManager());
        onboardingController = new SmartOnboardingController(engine.getConnectionManager());

        camerasContainer = findViewById(R.id.camerasContainer);
        scanStatusBox = findViewById(R.id.scanStatusBox);
        discoveredContainer = findViewById(R.id.discoveredContainer);
        scanProgress = findViewById(R.id.scanProgress);
        txtScanStatus = findViewById(R.id.txtScanStatus);
        btnScan = findViewById(R.id.btnScan);

        btnScan.setOnClickListener(v -> confirmAndStartScan());
        findViewById(R.id.btnAddCamera).setOnClickListener(v -> showSmartOnboardingDialog(null, null));
        findViewById(R.id.btnCeshi).setOnClickListener(v -> showToolsMenuDialog());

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
        if (discoveryManager != null) {
            discoveryManager.cancel();
        }
        if (btnScan != null) btnScan.setEnabled(true);
        if (scanProgress != null) scanProgress.setVisibility(View.GONE);
    }

    private boolean isUiAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void confirmAndStartScan() {
        List<NetworkScanner.LanInterface> lans = CameraDiscoveryManager.listLocalInterfaces();
        String lanDesc = lans.isEmpty()
                ? "No se detectó una red Wi-Fi privada activa."
                : ("Red local autorizada: " + lans.get(0).localIp + "/" + lans.get(0).prefixLength);

        new AlertDialog.Builder(this)
                .setTitle("Confirmar descubrimiento local")
                .setMessage(lanDesc + "\n\nCamLibre buscará cámaras únicamente dentro de tu red Wi-Fi local (ONVIF WS-Discovery, V380 UDP y puertos locales). Nunca escanea Internet ni prueba contraseñas automáticamente.")
                .setPositiveButton("Iniciar escaneo", (d, w) -> startNetworkScan())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void startNetworkScan() {
        cancelActiveScan();
        discoveredContainer.removeAllViews();
        discoveredRowMap.clear();
        scanStatusBox.setVisibility(View.VISIBLE);
        scanProgress.setVisibility(View.VISIBLE);
        txtScanStatus.setText("Buscando cámaras en tu red Wi-Fi local...");
        btnScan.setEnabled(false);

        discoveryManager.startLocalScan(new NetworkScanner.Callback() {
            @Override
            public void onCameraFound(DiscoveredCamera camera) {
                runOnUiThread(() -> {
                    if (!isUiAlive()) return;
                    addOrReplaceDiscoveredCameraRow(camera);
                });
            }

            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (!isUiAlive()) return;
                    txtScanStatus.setText(message);
                });
            }

            @Override
            public void onFinished(int totalFound) {
                runOnUiThread(() -> {
                    if (!isUiAlive()) return;
                    scanProgress.setVisibility(View.GONE);
                    btnScan.setEnabled(true);
                    if (totalFound == 0) {
                        txtScanStatus.setText("No se detectaron dispositivos automáticamente en la LAN. Podés agregarla manualmente con '+ Agregar'.");
                    } else {
                        txtScanStatus.setText("Se encontraron " + totalFound + " dispositivo(s). Tocá 'Configurar' para autenticar y probar conexión:");
                    }
                });
            }
        });
    }

    private void addOrReplaceDiscoveredCameraRow(DiscoveredCamera cam) {
        String key = cam.getUniqueKey();
        View old = discoveredRowMap.get(key);
        if (old != null) discoveredContainer.removeView(old);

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
        btnUse.setOnClickListener(v -> showSmartOnboardingDialog(null, cam));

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
                    "2. Tocá 'Escanear Wi-Fi' para descubrir dispositivos ONVIF/V380 en tu LAN.\n" +
                    "3. Tocá '+ Agregar' para usar el Asistente Inteligente (IP, ONVIF, RTSP/RTSPS, V380 o HTTP/MJPEG) con prueba de conexión antes de guardar.\n\n" +
                    "Privacidad: credenciales cifradas con Android Keystore (AES-256-GCM), sin publicidad y sin nube obligatoria."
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
        sub.setPadding(0, dp(4), 0, dp(4));

        card.addView(top);
        card.addView(sub);

        if (cam.verifiedCapabilities != null) {
            TextView caps = new TextView(this);
            caps.setText("Capacidades: " + cam.verifiedCapabilities.toShortSummary());
            caps.setTextColor(Color.parseColor("#38BDF8"));
            caps.setTextSize(11.5f);
            caps.setPadding(0, 0, 0, dp(8));
            card.addView(caps);
        }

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
        btnEdit.setOnClickListener(v -> showSmartOnboardingDialog(cam, null));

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

    /**
     * Smart Camera Onboarding wizard dialog (Fase I) with pre-save Test Connection button,
     * capability preview, and friendly Spanish error classification.
     */
    private void showSmartOnboardingDialog(CameraProfile existing, DiscoveredCamera discovered) {
        final CameraProfile draft = existing != null ? existing : new CameraProfile();
        if (discovered != null) {
            draft.name = discovered.label;
            draft.protocol = discovered.protocol;
            draft.ip = discovered.ip;
            draft.port = discovered.port;
            draft.deviceId = discovered.deviceId;
            draft.mac = discovered.mac;
            draft.onvifEndpoint = discovered.onvifXAddr;
            draft.streamUrl = discovered.suggestedUrl;
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        form.setPadding(pad, dp(10), pad, dp(10));
        scroll.addView(form);

        EditText edtName = addInput(form, "Nombre de la cámara", draft.name, InputType.TYPE_CLASS_TEXT);

        form.addView(makeLabel("Modo de conexión"));
        Spinner spMode = new Spinner(this);
        SmartOnboardingController.OnboardingMode[] modes = SmartOnboardingController.OnboardingMode.values();
        String[] modeLabels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) modeLabels[i] = modes[i].label;
        spMode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, modeLabels));

        if (CameraProfile.PROTO_ONVIF.equals(draft.protocol)) spMode.setSelection(1);
        else if (CameraProfile.PROTO_RTSP.equals(draft.protocol) || CameraProfile.PROTO_RTSPS.equals(draft.protocol)) spMode.setSelection(2);
        else if (CameraProfile.PROTO_V380.equals(draft.protocol)) spMode.setSelection(3);
        else if (CameraProfile.PROTO_MJPEG.equals(draft.protocol)) spMode.setSelection(4);
        else spMode.setSelection(0);
        form.addView(spMode);

        LinearLayout ipBox = new LinearLayout(this);
        ipBox.setOrientation(LinearLayout.VERTICAL);
        EditText edtIp = addInput(ipBox, "IP local (IPv4/IPv6 o hostname local)", draft.ip, InputType.TYPE_CLASS_TEXT);
        EditText edtPort = addInput(ipBox, "Puerto (80 ONVIF / 8800 V380 / 554 RTSP)",
                String.valueOf(draft.port > 0 ? draft.port : 80), InputType.TYPE_CLASS_NUMBER);
        EditText edtDevId = addInput(ipBox, "Device ID (solo requerido para V380)", draft.deviceId, InputType.TYPE_CLASS_NUMBER);
        form.addView(ipBox);

        LinearLayout onvifBox = new LinearLayout(this);
        onvifBox.setOrientation(LinearLayout.VERTICAL);
        EditText edtOnvif = addInput(onvifBox, "Endpoint ONVIF (ej. http://192.168.1.50/onvif/device_service)",
                draft.onvifEndpoint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        form.addView(onvifBox);

        LinearLayout urlBox = new LinearLayout(this);
        urlBox.setOrientation(LinearLayout.VERTICAL);
        EditText edtUrl = addInput(urlBox, "URL del stream (rtsp://, rtsps://, http:// o https://)",
                draft.streamUrl, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        form.addView(urlBox);

        EditText edtUser = addInput(form, "Usuario autorizado del dispositivo", draft.username, InputType.TYPE_CLASS_TEXT);
        EditText edtPass = addInput(form, "Contraseña del dispositivo (cifrada con Keystore)", draft.password,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        form.addView(makeLabel("Calidad predeterminada"));
        Spinner spQuality = new Spinner(this);
        spQuality.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{ "Alta (Stream principal / HD)", "Fluida (Stream secundario / SD)" }));
        spQuality.setSelection(draft.hdQuality ? 0 : 1);
        form.addView(spQuality);

        // Pre-save Test Connection button + live result card
        Button btnTest = new Button(this);
        btnTest.setText("🔍 Probar conexión y detectar capacidades");
        btnTest.setAllCaps(false);
        btnTest.setTextColor(Color.parseColor("#06121A"));
        btnTest.setBackgroundResource(R.drawable.bg_btn_primary);
        LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        testLp.topMargin = dp(12);
        btnTest.setLayoutParams(testLp);
        form.addView(btnTest);

        TextView txtTestResult = new TextView(this);
        txtTestResult.setTextSize(12.5f);
        txtTestResult.setTextColor(Color.parseColor("#94A3B8"));
        txtTestResult.setPadding(0, dp(8), 0, dp(4));
        txtTestResult.setText("Tip: probá la conexión antes de guardar para verificar modelo, streams reales y capacidades.");
        form.addView(txtTestResult);

        TextView secNotice = new TextView(this);
        secNotice.setText("Seguridad: usá CamLibre solo con dispositivos propios o autorizados en redes Wi-Fi locales de confianza.");
        secNotice.setTextSize(11f);
        secNotice.setTextColor(Color.parseColor("#F59E0B"));
        secNotice.setPadding(0, dp(6), 0, dp(4));
        form.addView(secNotice);

        spMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                SmartOnboardingController.OnboardingMode m = modes[pos];
                ipBox.setVisibility((m == SmartOnboardingController.OnboardingMode.AUTO_BY_IP
                        || m == SmartOnboardingController.OnboardingMode.V380
                        || m == SmartOnboardingController.OnboardingMode.ONVIF) ? View.VISIBLE : View.GONE);
                onvifBox.setVisibility(m == SmartOnboardingController.OnboardingMode.ONVIF ? View.VISIBLE : View.GONE);
                urlBox.setVisibility((m == SmartOnboardingController.OnboardingMode.RTSP
                        || m == SmartOnboardingController.OnboardingMode.MJPEG) ? View.VISIBLE : View.GONE);
                edtDevId.setVisibility((m == SmartOnboardingController.OnboardingMode.V380
                        || m == SmartOnboardingController.OnboardingMode.AUTO_BY_IP) ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        Runnable populateDraftFromUi = () -> {
            SmartOnboardingController.OnboardingMode m = modes[spMode.getSelectedItemPosition()];
            draft.name = edtName.getText().toString().trim();
            if (draft.name.isEmpty()) draft.name = "Mi Cámara";
            draft.ip = edtIp.getText().toString().trim();
            try {
                int p = Integer.parseInt(edtPort.getText().toString().trim());
                draft.port = (p > 0 && p <= 65535) ? p : (m == SmartOnboardingController.OnboardingMode.V380 ? 8800 : 80);
            } catch (Exception e) {
                draft.port = (m == SmartOnboardingController.OnboardingMode.V380 ? 8800 : 80);
            }
            draft.deviceId = edtDevId.getText().toString().trim();
            draft.onvifEndpoint = edtOnvif.getText().toString().trim();
            draft.streamUrl = edtUrl.getText().toString().trim();
            draft.username = edtUser.getText().toString().trim();
            if (draft.username.isEmpty()) draft.username = "admin";
            draft.password = edtPass.getText().toString();
            draft.hdQuality = spQuality.getSelectedItemPosition() == 0;

            if (m == SmartOnboardingController.OnboardingMode.ONVIF) draft.protocol = CameraProfile.PROTO_ONVIF;
            else if (m == SmartOnboardingController.OnboardingMode.RTSP) {
                draft.protocol = draft.streamUrl.toLowerCase().startsWith("rtsps://")
                        ? CameraProfile.PROTO_RTSPS : CameraProfile.PROTO_RTSP;
            } else if (m == SmartOnboardingController.OnboardingMode.V380) draft.protocol = CameraProfile.PROTO_V380;
            else if (m == SmartOnboardingController.OnboardingMode.MJPEG) draft.protocol = CameraProfile.PROTO_MJPEG;
            else draft.protocol = CameraProfile.PROTO_ONVIF;
            draft.normalizeCredentialsFromUrl();
        };

        btnTest.setOnClickListener(v -> {
            populateDraftFromUi.run();
            SmartOnboardingController.OnboardingMode m = modes[spMode.getSelectedItemPosition()];
            btnTest.setEnabled(false);
            txtTestResult.setTextColor(Color.parseColor("#38BDF8"));
            txtTestResult.setText("Probando conexión con el dispositivo...");

            onboardingController.testAndEnrichAsync(draft, m, 6000, (ProbeResult res, CameraProfile enriched) ->
                    runOnUiThread(() -> {
                        if (!isUiAlive()) return;
                        btnTest.setEnabled(true);
                        if (res.success) {
                            txtTestResult.setTextColor(Color.parseColor("#00D4AA"));
                            String devTitle = (!res.manufacturer.isEmpty() ? res.manufacturer + " " + res.model : res.protocol.displayName).trim();
                            txtTestResult.setText("✓ Conexión verificada (" + devTitle + ")\n"
                                    + "Protocolo: " + res.protocol.displayName + "\n"
                                    + "Capacidades: " + res.capabilities.toShortSummary() + "\n"
                                    + "Streams detectados: " + res.streams.size());
                            if (!enriched.name.isEmpty()) edtName.setText(enriched.name);
                            if (!enriched.streamUrl.isEmpty()) edtUrl.setText(enriched.streamUrl);
                            if (!enriched.onvifEndpoint.isEmpty()) edtOnvif.setText(enriched.onvifEndpoint);
                        } else {
                            txtTestResult.setTextColor(Color.parseColor("#F87171"));
                            String errMsg = res.error != null ? res.error.userMessage : "No se pudo conectar";
                            txtTestResult.setText("✗ " + errMsg);
                        }
                    }));
        });

        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Asistente Inteligente de Cámara" : "Editar Cámara")
                .setView(scroll)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    populateDraftFromUi.run();
                    String targetHost = draft.getTargetHost();
                    if (!targetHost.isEmpty() && !UrlSanitizer.isPrivateLanHost(targetHost)) {
                        Toast.makeText(this, "Advertencia: '" + targetHost + "' no es una IP local privada.", Toast.LENGTH_LONG).show();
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

    private void showToolsMenuDialog() {
        String[] options = {
                "Desbloquear RTSP en V380 (ceshi.ini)",
                "Ver guía de compatibilidad de marcas (21 familias)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Herramientas y Compatibilidad")
                .setItems(options, (d, which) -> {
                    if (which == 0) showCeshiHelperDialog();
                    else showCompatibilityRegistryDialog();
                })
                .show();
    }

    private void showCompatibilityRegistryDialog() {
        StringBuilder sb = new StringBuilder();
        for (DeviceCompatibilityEntry e : engine.getCompatibilityRegistry().getAll()) {
            sb.append("• ").append(e.vendorOrPlatform)
                    .append(" [").append(e.status.label).append("]\n")
                    .append("  Protocolos: ").append(e.documentedProtocols.isEmpty() ? "Ninguno abierto" : e.documentedProtocols).append("\n")
                    .append("  Nota: ").append(e.limitations).append("\n\n");
        }
        new AlertDialog.Builder(this)
                .setTitle("Registro de Compatibilidad (v1.1.0)")
                .setMessage(sb.toString())
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private void showCeshiHelperDialog() {
        String msg = "Algunas cámaras V380 Pro traen RTSP/ONVIF desactivado de fábrica y cifran el puerto 8800.\n\n" +
                "Si tu cámara tiene ranura microSD y firmware compatible, podés habilitar RTSP estándar:\n\n" +
                "1. Tocá 'Exportar ceshi.ini' abajo.\n" +
                "2. Copiá 'ceshi.ini' a la raíz de la microSD.\n" +
                "3. Encendé la cámara con la microSD 3 minutos.\n" +
                "4. Borrá 'ceshi.ini' y reiniciá la cámara.\n" +
                "5. Usá '+ Agregar' en modo ONVIF o RTSP.";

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
