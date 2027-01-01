package com.camlibre.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.discovery.CameraDiscoveryManager;
import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.onboarding.SmartOnboardingController;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.ui.design.AppLockManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Smart Camera Onboarding 2.0 (Fase F) — 6-step guided setup wizard:
 * 1. Choose method (Wi-Fi Discovery first, IP, ONVIF, RTSP/RTSPS, V380, HTTP/MJPEG)
 * 2. Authorized Local Discovery (real progress, confidence levels, cancel)
 * 3. Connection & Credentials (show/hide password, Keystore explanation)
 * 4. Staged Connection Test (real stages, zero fake percentages, clear 3-part errors)
 * 5. Personalization (name, location, favorite, default quality)
 * 6. Confirmation & immediate live launch
 */
public class OnboardingActivity extends Activity {

    public static final String EXTRA_EDIT_CAMERA_ID = "edit_camera_id";

    private AppPreferences prefs;
    private Palette palette;
    private CameraStore store;
    private CameraDiscoveryManager discoveryManager;
    private SmartOnboardingController onboardingController;

    private LinearLayout rootLayout;
    private LinearLayout topBarContainer;
    private LinearLayout stepContent;
    private TextView txtStepBadge;

    private int currentStep = 1;
    private SmartOnboardingController.OnboardingMode selectedMode = SmartOnboardingController.OnboardingMode.AUTO_BY_IP;
    private CameraProfile draft = new CameraProfile();
    private ProbeResult lastProbeResult = null;
    private boolean editMode = false;

    private final Map<String, View> discoveredRows = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        palette = ThemeManager.applyActivityTheme(this, prefs);
        super.onCreate(savedInstanceState);
        AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled());

        store = new CameraStore(this);
        CameraEngine engine = CameraEngine.getInstance();
        discoveryManager = new CameraDiscoveryManager(this, engine.getConnectionManager());
        onboardingController = new SmartOnboardingController(engine.getConnectionManager());

        String editId = getIntent().getStringExtra(EXTRA_EDIT_CAMERA_ID);
        if (editId != null && !editId.isEmpty()) {
            CameraProfile existing = store.findById(editId);
            if (existing != null) {
                draft = existing;
                editMode = true;
                selectedMode = modeFromProfile(existing);
                currentStep = 3;
            }
        } else {
            draft.hdQuality = prefs.isDefaultHdQuality();
            draft.name = "";
        }

        buildShell();
        renderCurrentStep();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (discoveryManager != null) discoveryManager.cancel();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (discoveryManager != null) discoveryManager.cancel();
        if (editMode || currentStep <= 1 || currentStep == 6) {
            finish();
        } else if (currentStep == 4 || currentStep == 5) {
            currentStep = 3;
            renderCurrentStep();
        } else {
            currentStep = 1;
            renderCurrentStep();
        }
    }

    private void buildShell() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(palette.background);

        topBarContainer = new LinearLayout(this);
        topBarContainer.setOrientation(LinearLayout.VERTICAL);

        View backBtn = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_back, getString(R.string.action_back),
                palette.textPrimary, v -> onBackPressed());

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(ThemeManager.dp(this, 56));
        bar.setPadding(ThemeManager.dp(this, 4), ThemeManager.dp(this, 6), ThemeManager.dp(this, 16), ThemeManager.dp(this, 6));
        bar.addView(backBtn);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(editMode ? getString(R.string.menu_edit) : getString(R.string.onboarding_title));
        tvTitle.setTextColor(palette.textPrimary);
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        titles.addView(tvTitle);

        txtStepBadge = new TextView(this);
        txtStepBadge.setTextColor(palette.primary);
        txtStepBadge.setTextSize(12f);
        txtStepBadge.setTypeface(null, Typeface.BOLD);
        titles.addView(txtStepBadge);
        bar.addView(titles);

        topBarContainer.addView(bar);

        View div = new View(this);
        div.setBackgroundColor(palette.divider);
        div.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 1)));
        topBarContainer.addView(div);
        rootLayout.addView(topBarContainer);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.setFillViewport(true);

        stepContent = new LinearLayout(this);
        stepContent.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(this, 16);
        stepContent.setPadding(pad, pad, pad, ThemeManager.dp(this, 28));
        scroll.addView(stepContent);
        rootLayout.addView(scroll);

        setContentView(rootLayout);
        ThemeManager.applyEdgeToEdgePadding(topBarContainer, stepContent);
    }

    private void renderCurrentStep() {
        stepContent.removeAllViews();
        txtStepBadge.setText(getString(R.string.onboarding_step_indicator, currentStep));
        switch (currentStep) {
            case 1: renderStep1MethodPicker(); break;
            case 2: renderStep2WifiDiscovery(); break;
            case 3: renderStep3Credentials(); break;
            case 4: renderStep4ConnectionTest(); break;
            case 5: renderStep5Personalize(); break;
            case 6: renderStep6Confirmation(); break;
            default: finish(); break;
        }
    }

    // =========================================================================
    // Step 1 — Choose onboarding method (Wi-Fi discovery prioritized)
    // =========================================================================
    private void renderStep1MethodPicker() {
        addStepHeader(getString(R.string.onboarding_step1_title), getString(R.string.onboarding_step1_sub));

        addMethodOption(getString(R.string.onboarding_opt_wifi_title), getString(R.string.onboarding_opt_wifi_sub), true, v -> {
            currentStep = 2;
            renderCurrentStep();
        });
        addMethodOption(getString(R.string.onboarding_opt_ip_title), getString(R.string.onboarding_opt_ip_sub), false, v -> {
            selectedMode = SmartOnboardingController.OnboardingMode.AUTO_BY_IP;
            draft.protocol = CameraProfile.PROTO_ONVIF;
            draft.port = 80;
            currentStep = 3;
            renderCurrentStep();
        });
        addMethodOption(getString(R.string.onboarding_opt_onvif_title), getString(R.string.onboarding_opt_onvif_sub), false, v -> {
            selectedMode = SmartOnboardingController.OnboardingMode.ONVIF;
            draft.protocol = CameraProfile.PROTO_ONVIF;
            draft.port = 80;
            currentStep = 3;
            renderCurrentStep();
        });
        addMethodOption(getString(R.string.onboarding_opt_rtsp_title), getString(R.string.onboarding_opt_rtsp_sub), false, v -> {
            selectedMode = SmartOnboardingController.OnboardingMode.RTSP;
            draft.protocol = CameraProfile.PROTO_RTSP;
            draft.port = 554;
            currentStep = 3;
            renderCurrentStep();
        });
        addMethodOption(getString(R.string.onboarding_opt_v380_title), getString(R.string.onboarding_opt_v380_sub), false, v -> {
            selectedMode = SmartOnboardingController.OnboardingMode.V380;
            draft.protocol = CameraProfile.PROTO_V380;
            draft.port = 8800;
            currentStep = 3;
            renderCurrentStep();
        });
        addMethodOption(getString(R.string.onboarding_opt_mjpeg_title), getString(R.string.onboarding_opt_mjpeg_sub), false, v -> {
            selectedMode = SmartOnboardingController.OnboardingMode.MJPEG;
            draft.protocol = CameraProfile.PROTO_MJPEG;
            draft.port = 80;
            currentStep = 3;
            renderCurrentStep();
        });
    }

    private void addMethodOption(String title, String sub, boolean highlighted, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setMinimumHeight(ThemeManager.dp(this, 64));
        card.setGravity(Gravity.CENTER_VERTICAL);
        int pad = ThemeManager.dp(this, 16);
        card.setPadding(pad, ThemeManager.dp(this, 14), pad, ThemeManager.dp(this, 14));
        card.setBackground(ThemeManager.rippleRounded(
                highlighted ? ThemeManager.withAlpha(palette.primary, palette.isDark ? 34 : 22) : palette.surface,
                highlighted ? palette.primary : palette.divider,
                ThemeManager.dp(this, highlighted ? 2 : 1),
                ThemeManager.dp(this, 14),
                ThemeManager.withAlpha(palette.primary, 50)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(this, 10);
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(click);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(palette.textPrimary);
        tvT.setTextSize(15f);
        tvT.setTypeface(null, Typeface.BOLD);
        card.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(sub);
        tvS.setTextColor(highlighted ? palette.primary : palette.textSecondary);
        tvS.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeManager.dp(this, 3);
        tvS.setLayoutParams(slp);
        card.addView(tvS);

        stepContent.addView(card);
    }

    // =========================================================================
    // Step 2 — Authorized Local Wi-Fi Discovery
    // =========================================================================
    private void renderStep2WifiDiscovery() {
        List<NetworkScanner.LanInterface> lans = CameraDiscoveryManager.listLocalInterfaces();
        if (lans.isEmpty()) {
            stepContent.addView(CamLibreComponents.createEmptyState(
                    this, palette, R.drawable.ic_cl_wifi,
                    getString(R.string.empty_no_wifi_title),
                    getString(R.string.empty_no_wifi_body),
                    getString(R.string.onboarding_step2_use_manual),
                    v -> {
                        selectedMode = SmartOnboardingController.OnboardingMode.AUTO_BY_IP;
                        currentStep = 3;
                        renderCurrentStep();
                    }));
            return;
        }

        String subnetLabel = lans.get(0).localIp + "/" + lans.get(0).prefixLength;
        addStepHeader(getString(R.string.onboarding_step2_title),
                getString(R.string.onboarding_step2_confirm_msg, subnetLabel));

        LinearLayout loadingBox = CamLibreComponents.createLoadingState(
                this, palette, getString(R.string.onboarding_step2_scanning));
        stepContent.addView(loadingBox);

        TextView statusText = new TextView(this);
        statusText.setTextColor(palette.textSecondary);
        statusText.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ThemeManager.dp(this, 10);
        slp.bottomMargin = ThemeManager.dp(this, 10);
        statusText.setLayoutParams(slp);
        stepContent.addView(statusText);

        LinearLayout resultsContainer = new LinearLayout(this);
        resultsContainer.setOrientation(LinearLayout.VERTICAL);
        stepContent.addView(resultsContainer);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = ThemeManager.dp(this, 14);
        actionRow.setLayoutParams(alp);

        Button btnCancel = CamLibreComponents.createSecondaryButton(
                this, palette, getString(R.string.onboarding_step2_cancel_scan), v -> {
                    discoveryManager.cancel();
                    loadingBox.setVisibility(View.GONE);
                    v.setEnabled(false);
                });
        Button btnManual = CamLibreComponents.createSecondaryButton(
                this, palette, getString(R.string.onboarding_step2_use_manual), v -> {
                    discoveryManager.cancel();
                    selectedMode = SmartOnboardingController.OnboardingMode.AUTO_BY_IP;
                    currentStep = 3;
                    renderCurrentStep();
                });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = ThemeManager.dp(this, 8);
        btnCancel.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        btnManual.setLayoutParams(mlp);
        actionRow.addView(btnCancel);
        actionRow.addView(btnManual);
        stepContent.addView(actionRow);

        discoveredRows.clear();
        discoveryManager.startLocalScan(new NetworkScanner.Callback() {
            @Override
            public void onCameraFound(DiscoveredCamera camera) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    addOrReplaceDiscoveredRow(resultsContainer, camera);
                });
            }

            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    statusText.setText(message);
                });
            }

            @Override
            public void onFinished(int totalFound) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loadingBox.setVisibility(View.GONE);
                    btnCancel.setEnabled(false);
                    if (totalFound == 0) {
                        statusText.setText(getString(R.string.onboarding_step2_empty));
                    } else {
                        statusText.setText(getResources().getQuantityString(
                                R.plurals.devices_found_summary, totalFound, totalFound));
                    }
                });
            }
        });
    }

    private void addOrReplaceDiscoveredRow(LinearLayout container, DiscoveredCamera cam) {
        String key = cam.getUniqueKey();
        View old = discoveredRows.get(key);
        if (old != null) container.removeView(old);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(ThemeManager.roundedRect(
                palette.surface, palette.divider, ThemeManager.dp(this, 1), ThemeManager.dp(this, 12)));
        int pad = ThemeManager.dp(this, 12);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(this, 8);
        card.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(cam.label + " • " + cam.ip + ":" + cam.port);
        title.setTextColor(palette.textPrimary);
        title.setTextSize(14f);
        title.setTypeface(null, Typeface.BOLD);
        col.addView(title);

        TextView badge = new TextView(this);
        badge.setText(cam.confidence.label + " • " + cam.protocol);
        badge.setTextColor(cam.verified ? palette.success : palette.warning);
        badge.setTextSize(12f);
        badge.setTypeface(null, Typeface.BOLD);
        col.addView(badge);

        if (cam.verificationSource != null && !cam.verificationSource.isEmpty()) {
            TextView src = new TextView(this);
            src.setText(cam.verificationSource);
            src.setTextColor(palette.textSecondary);
            src.setTextSize(11.5f);
            col.addView(src);
        }

        Button btnSelect = CamLibreComponents.createPrimaryButton(
                this, palette, getString(R.string.onboarding_step2_select), v -> {
                    discoveryManager.cancel();
                    applyDiscoveredCameraToDraft(cam);
                    currentStep = 3;
                    renderCurrentStep();
                });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, ThemeManager.dp(this, 48));
        blp.leftMargin = ThemeManager.dp(this, 10);
        btnSelect.setLayoutParams(blp);

        card.addView(col);
        card.addView(btnSelect);
        discoveredRows.put(key, card);
        container.addView(card);
    }

    private void applyDiscoveredCameraToDraft(DiscoveredCamera cam) {
        draft.ip = cam.ip;
        draft.port = cam.port;
        draft.deviceId = cam.deviceId != null ? cam.deviceId : "";
        draft.mac = cam.mac != null ? cam.mac : "";
        draft.protocol = cam.protocol;
        draft.onvifEndpoint = cam.onvifXAddr != null ? cam.onvifXAddr : "";
        draft.streamUrl = cam.suggestedUrl != null ? cam.suggestedUrl : "";
        if (CameraProfile.PROTO_ONVIF.equals(cam.protocol)) {
            selectedMode = SmartOnboardingController.OnboardingMode.ONVIF;
        } else if (CameraProfile.PROTO_V380.equals(cam.protocol)) {
            selectedMode = SmartOnboardingController.OnboardingMode.V380;
        } else if (CameraProfile.PROTO_RTSP.equals(cam.protocol) || CameraProfile.PROTO_RTSPS.equals(cam.protocol)) {
            selectedMode = SmartOnboardingController.OnboardingMode.RTSP;
        } else if (CameraProfile.PROTO_MJPEG.equals(cam.protocol)) {
            selectedMode = SmartOnboardingController.OnboardingMode.MJPEG;
        } else {
            selectedMode = SmartOnboardingController.OnboardingMode.AUTO_BY_IP;
        }
    }

    // =========================================================================
    // Step 3 — Connection & Credentials
    // =========================================================================
    private void renderStep3Credentials() {
        addStepHeader(getString(R.string.onboarding_step3_title), getString(R.string.onboarding_step3_why));

        boolean needsUrl = (selectedMode == SmartOnboardingController.OnboardingMode.RTSP
                || selectedMode == SmartOnboardingController.OnboardingMode.MJPEG
                || selectedMode == SmartOnboardingController.OnboardingMode.ONVIF);
        boolean needsIp = (selectedMode == SmartOnboardingController.OnboardingMode.AUTO_BY_IP
                || selectedMode == SmartOnboardingController.OnboardingMode.V380
                || selectedMode == SmartOnboardingController.OnboardingMode.ONVIF);
        boolean needsDeviceId = (selectedMode == SmartOnboardingController.OnboardingMode.V380
                || selectedMode == SmartOnboardingController.OnboardingMode.AUTO_BY_IP);

        EditText etIp = needsIp ? addInput(getString(R.string.field_ip), draft.ip, InputType.TYPE_CLASS_TEXT) : null;
        EditText etPort = needsIp ? addInput(getString(R.string.field_port), String.valueOf(draft.port), InputType.TYPE_CLASS_NUMBER) : null;
        EditText etDeviceId = needsDeviceId ? addInput(getString(R.string.field_device_id), draft.deviceId, InputType.TYPE_CLASS_NUMBER) : null;
        String initialUrl = (selectedMode == SmartOnboardingController.OnboardingMode.ONVIF)
                ? draft.onvifEndpoint
                : draft.streamUrl;
        EditText etUrl = needsUrl ? addInput(getString(R.string.field_stream_url), initialUrl, InputType.TYPE_TEXT_VARIATION_URI) : null;

        EditText etUser = addInput(getString(R.string.field_username), draft.username, InputType.TYPE_CLASS_TEXT);

        // Password row with accessible Show/Hide toggle
        LinearLayout passRow = new LinearLayout(this);
        passRow.setOrientation(LinearLayout.HORIZONTAL);
        passRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prlp.bottomMargin = ThemeManager.dp(this, 12);
        passRow.setLayoutParams(prlp);

        EditText etPass = buildStyledEditText(getString(R.string.field_password), draft.password,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPass.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final boolean[] visible = { false };
        Button btnTogglePass = CamLibreComponents.createSecondaryButton(
                this, palette, getString(R.string.action_show_password), v -> {
                    visible[0] = !visible[0];
                    int pos = etPass.getSelectionStart();
                    etPass.setInputType(visible[0]
                            ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                            : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                    etPass.setSelection(Math.max(0, pos));
                    ((Button) v).setText(visible[0]
                            ? getString(R.string.action_hide_password)
                            : getString(R.string.action_show_password));
                });
        LinearLayout.LayoutParams tplp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, ThemeManager.dp(this, 48));
        tplp.leftMargin = ThemeManager.dp(this, 8);
        btnTogglePass.setLayoutParams(tplp);
        passRow.addView(etPass);
        passRow.addView(btnTogglePass);
        stepContent.addView(passRow);

        Button btnTest = CamLibreComponents.createPrimaryButton(
                this, palette, getString(R.string.action_test_connection), v -> {
                    if (!captureStep3IntoDraft(etIp, etPort, etDeviceId, etUrl, etUser, etPass)) return;
                    currentStep = 4;
                    renderCurrentStep();
                });
        LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 50));
        testLp.topMargin = ThemeManager.dp(this, 8);
        btnTest.setLayoutParams(testLp);
        stepContent.addView(btnTest);

        Button btnSkip = CamLibreComponents.createSecondaryButton(
                this, palette, getString(R.string.action_skip_test_advanced), v -> {
                    if (!captureStep3IntoDraft(etIp, etPort, etDeviceId, etUrl, etUser, etPass)) return;
                    lastProbeResult = null;
                    draft.lastKnownStatus = CameraProfile.STATUS_UNVERIFIED;
                    currentStep = 5;
                    renderCurrentStep();
                });
        LinearLayout.LayoutParams skipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 48));
        skipLp.topMargin = ThemeManager.dp(this, 10);
        btnSkip.setLayoutParams(skipLp);
        stepContent.addView(btnSkip);
    }

    private boolean captureStep3IntoDraft(EditText etIp, EditText etPort, EditText etDeviceId,
                                          EditText etUrl, EditText etUser, EditText etPass) {
        if (etIp != null) draft.ip = etIp.getText().toString().trim();
        if (etPort != null) {
            try { draft.port = Integer.parseInt(etPort.getText().toString().trim()); }
            catch (Exception ignored) {}
        }
        if (etDeviceId != null) draft.deviceId = etDeviceId.getText().toString().trim();
        if (etUrl != null) {
            String u = etUrl.getText().toString().trim();
            if (selectedMode == SmartOnboardingController.OnboardingMode.ONVIF) {
                draft.onvifEndpoint = u;
            } else {
                draft.streamUrl = u;
            }
        }
        draft.username = etUser.getText().toString().trim();
        draft.password = etPass.getText().toString();
        draft.normalizeCredentialsFromUrl();

        if (draft.ip.isEmpty() && draft.streamUrl.isEmpty() && draft.onvifEndpoint.isEmpty()) {
            Toast.makeText(this, getString(R.string.field_ip), Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    // =========================================================================
    // Step 4 — Real Staged Connection Test (zero fake percentages)
    // =========================================================================
    private void renderStep4ConnectionTest() {
        addStepHeader(getString(R.string.onboarding_step4_title), null);

        LinearLayout stagesCard = new LinearLayout(this);
        stagesCard.setOrientation(LinearLayout.VERTICAL);
        stagesCard.setBackground(ThemeManager.roundedRect(
                palette.surface, palette.divider, ThemeManager.dp(this, 1), ThemeManager.dp(this, 14)));
        int pad = ThemeManager.dp(this, 16);
        stagesCard.setPadding(pad, pad, pad, pad);

        int[] stageRes = {
                R.string.stage_connecting,
                R.string.stage_authenticating,
                R.string.stage_capabilities,
                R.string.stage_stream,
                R.string.stage_preview
        };
        TextView[] stageViews = new TextView[stageRes.length];
        for (int i = 0; i < stageRes.length; i++) {
            TextView tv = new TextView(this);
            tv.setText("○  " + getString(stageRes[i]));
            tv.setTextColor(palette.textSecondary);
            tv.setTextSize(14f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = ThemeManager.dp(this, 8);
            tv.setLayoutParams(lp);
            stagesCard.addView(tv);
            stageViews[i] = tv;
        }
        stepContent.addView(stagesCard);

        LinearLayout loading = CamLibreComponents.createLoadingState(this, palette, getString(R.string.stage_connecting));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = ThemeManager.dp(this, 12);
        loading.setLayoutParams(llp);
        stepContent.addView(loading);

        LinearLayout resultSlot = new LinearLayout(this);
        resultSlot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = ThemeManager.dp(this, 14);
        resultSlot.setLayoutParams(rlp);
        stepContent.addView(resultSlot);

        // Mark stage 0 active while probing off main thread
        stageViews[0].setText("●  " + getString(stageRes[0]));
        stageViews[0].setTextColor(palette.primary);

        onboardingController.testAndEnrichAsync(draft, selectedMode, 6000, (result, enriched) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            loading.setVisibility(View.GONE);
            lastProbeResult = result;

            if (result.success) {
                draft.lastKnownStatus = CameraProfile.STATUS_CONNECTED;
                draft.lastConnectedAt = System.currentTimeMillis();
                if (result.getMainStream() != null && result.getMainStream().width > 0) {
                    draft.lastKnownResolution = result.getMainStream().width + "x" + result.getMainStream().height;
                }
                for (int i = 0; i < stageViews.length; i++) {
                    boolean done = (i < 4) || (result.streamVerified);
                    stageViews[i].setText((done ? "✓  " : "○  ") + getString(stageRes[i]));
                    stageViews[i].setTextColor(done ? palette.success : palette.textSecondary);
                }

                TextView okMsg = new TextView(this);
                okMsg.setText(getString(R.string.onboarding_test_ok) + "\n"
                        + getString(R.string.onboarding_step6_caps, result.capabilities.toShortSummary()));
                okMsg.setTextColor(palette.success);
                okMsg.setTextSize(14f);
                okMsg.setTypeface(null, Typeface.BOLD);
                resultSlot.addView(okMsg);

                Button btnNext = CamLibreComponents.createPrimaryButton(
                        this, palette, getString(R.string.action_continue), v -> {
                            currentStep = 5;
                            renderCurrentStep();
                        });
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 50));
                nlp.topMargin = ThemeManager.dp(this, 14);
                btnNext.setLayoutParams(nlp);
                resultSlot.addView(btnNext);
            } else {
                CameraError err = result.error != null ? result.error : CameraError.of(CameraError.Code.UNKNOWN, "");
                if (err.isAuthFailure()) {
                    draft.lastKnownStatus = CameraProfile.STATUS_AUTH_ERROR;
                    stageViews[0].setText("✓  " + getString(stageRes[0]));
                    stageViews[0].setTextColor(palette.success);
                    stageViews[1].setText("✕  " + getString(stageRes[1]));
                    stageViews[1].setTextColor(palette.error);
                } else {
                    if (err.code == CameraError.Code.FIRMWARE_UNSUPPORTED || err.code == CameraError.Code.CLOUD_DEPENDENT) {
                        draft.lastKnownStatus = CameraProfile.STATUS_INCOMPATIBLE;
                    } else {
                        draft.lastKnownStatus = CameraProfile.STATUS_OFFLINE;
                    }
                    stageViews[0].setText("✕  " + getString(stageRes[0]));
                    stageViews[0].setTextColor(palette.error);
                }

                resultSlot.addView(CamLibreComponents.createErrorState(
                        this, palette, err,
                        getString(R.string.action_back), v -> {
                            currentStep = 3;
                            renderCurrentStep();
                        }));
            }
        }));
    }

    // =========================================================================
    // Step 5 — Personalization (Name, Location, Favorite, Quality)
    // =========================================================================
    private void renderStep5Personalize() {
        addStepHeader(getString(R.string.onboarding_step5_title), null);

        String suggestedName = (draft.name != null && !draft.name.trim().isEmpty())
                ? draft.name
                : (!draft.manufacturer.isEmpty() ? (draft.manufacturer + " " + draft.model).trim() : getString(R.string.nav_cameras));
        EditText etName = addInput(getString(R.string.field_camera_name), suggestedName, InputType.TYPE_CLASS_TEXT);

        // Location selector
        addFieldLabel(getString(R.string.field_location));
        String[] locations = {
                getString(R.string.location_home),
                getString(R.string.location_shop),
                getString(R.string.location_office),
                getString(R.string.location_warehouse),
                getString(R.string.location_outdoor),
                getString(R.string.location_other)
        };
        Spinner spLocation = new Spinner(this);
        spLocation.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, locations));
        spLocation.setMinimumHeight(ThemeManager.dp(this, 48));
        if (draft.location != null && !draft.location.isEmpty()) {
            for (int i = 0; i < locations.length; i++) {
                if (locations[i].equalsIgnoreCase(draft.location)) {
                    spLocation.setSelection(i);
                    break;
                }
            }
        }
        stepContent.addView(spLocation);

        // Quality selector
        addFieldLabel(getString(R.string.field_default_quality));
        String[] qualities = { getString(R.string.quality_hd), getString(R.string.quality_sd) };
        Spinner spQuality = new Spinner(this);
        spQuality.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, qualities));
        spQuality.setMinimumHeight(ThemeManager.dp(this, 48));
        spQuality.setSelection(draft.hdQuality ? 0 : 1);
        stepContent.addView(spQuality);

        CheckBox cbFavorite = new CheckBox(this);
        cbFavorite.setText(getString(R.string.field_favorite));
        cbFavorite.setTextColor(palette.textPrimary);
        cbFavorite.setChecked(draft.favorite);
        cbFavorite.setMinHeight(ThemeManager.dp(this, 48));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.topMargin = ThemeManager.dp(this, 10);
        cbFavorite.setLayoutParams(flp);
        stepContent.addView(cbFavorite);

        Button btnSave = CamLibreComponents.createPrimaryButton(
                this, palette, getString(R.string.action_save), v -> {
                    String n = etName.getText().toString().trim();
                    draft.name = n.isEmpty() ? getString(R.string.nav_cameras) : n;
                    draft.location = locations[spLocation.getSelectedItemPosition()];
                    draft.hdQuality = (spQuality.getSelectedItemPosition() == 0);
                    draft.favorite = cbFavorite.isChecked();
                    try {
                        store.upsert(draft);
                        currentStep = 6;
                        renderCurrentStep();
                    } catch (SecureCredentialCipher.CredentialCryptoException e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 50));
        slp.topMargin = ThemeManager.dp(this, 20);
        btnSave.setLayoutParams(slp);
        stepContent.addView(btnSave);
    }

    // =========================================================================
    // Step 6 — Confirmation & Open Now
    // =========================================================================
    private void renderStep6Confirmation() {
        String body = getString(R.string.onboarding_step6_saved, draft.name) + "\n\n"
                + (lastProbeResult != null && lastProbeResult.success
                ? getString(R.string.onboarding_step6_caps, lastProbeResult.capabilities.toShortSummary())
                : getString(R.string.onboarding_step6_unverified));

        stepContent.addView(CamLibreComponents.createEmptyState(
                this, palette, R.drawable.ic_cl_shield,
                getString(R.string.onboarding_step6_title),
                body,
                getString(R.string.action_open_now),
                v -> {
                    Intent i = new Intent(this, StreamActivity.class);
                    i.putExtra(StreamActivity.EXTRA_CAMERA_ID, draft.id);
                    startActivity(i);
                    finish();
                }));

        Button btnDone = CamLibreComponents.createSecondaryButton(
                this, palette, getString(R.string.action_close), v -> finish());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(this, 48));
        dlp.topMargin = ThemeManager.dp(this, 14);
        btnDone.setLayoutParams(dlp);
        stepContent.addView(btnDone);
    }

    private void addStepHeader(String title, String subtitle) {
        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(palette.textPrimary);
        tvT.setTextSize(20f);
        tvT.setTypeface(null, Typeface.BOLD);
        stepContent.addView(tvT);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvS = new TextView(this);
            tvS.setText(subtitle);
            tvS.setTextColor(palette.textSecondary);
            tvS.setTextSize(13.5f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeManager.dp(this, 6);
            slp.bottomMargin = ThemeManager.dp(this, 16);
            tvS.setLayoutParams(slp);
            stepContent.addView(tvS);
        } else {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.bottomMargin = ThemeManager.dp(this, 14);
            tvT.setLayoutParams(tlp);
        }
    }

    private void addFieldLabel(String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(palette.textSecondary);
        tv.setTextSize(12.5f);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeManager.dp(this, 10);
        lp.bottomMargin = ThemeManager.dp(this, 4);
        tv.setLayoutParams(lp);
        stepContent.addView(tv);
    }

    private EditText addInput(String hint, String value, int inputType) {
        EditText et = buildStyledEditText(hint, value, inputType);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(this, 10);
        et.setLayoutParams(lp);
        stepContent.addView(et);
        return et;
    }

    private EditText buildStyledEditText(String hint, String value, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value != null ? value : "");
        et.setInputType(inputType);
        et.setTextColor(palette.textPrimary);
        et.setHintTextColor(palette.textSecondary);
        et.setTextSize(14.5f);
        et.setMinHeight(ThemeManager.dp(this, 48));
        et.setBackground(ThemeManager.roundedRect(
                palette.surface, palette.divider, ThemeManager.dp(this, 1), ThemeManager.dp(this, 12)));
        int hPad = ThemeManager.dp(this, 14);
        int vPad = ThemeManager.dp(this, 12);
        et.setPadding(hPad, vPad, hPad, vPad);
        return et;
    }

    private static SmartOnboardingController.OnboardingMode modeFromProfile(CameraProfile p) {
        if (CameraProfile.PROTO_ONVIF.equals(p.protocol)) return SmartOnboardingController.OnboardingMode.ONVIF;
        if (CameraProfile.PROTO_RTSP.equals(p.protocol) || CameraProfile.PROTO_RTSPS.equals(p.protocol))
            return SmartOnboardingController.OnboardingMode.RTSP;
        if (CameraProfile.PROTO_MJPEG.equals(p.protocol)) return SmartOnboardingController.OnboardingMode.MJPEG;
        return SmartOnboardingController.OnboardingMode.V380;
    }
}
