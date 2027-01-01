package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;
import com.camlibre.app.R;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.remote.EncryptedConfigBackupManager;
import com.camlibre.app.storage.CameraStore;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Explicit SAF selection, authenticated local backups, additive imports only. */
final class ConfigBackupController {
    private static final int EXPORT = 8371, IMPORT = 8372, MAX_BYTES = 1024 * 1024;
    private final MainActivity host;
    private final CameraStore store;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    ConfigBackupController(MainActivity host, CameraStore store) {
        this.host = host;
        this.store = store;
    }

    @SuppressWarnings("deprecation")
    void choose(boolean export) {
        Intent i = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(export ? "application/json" : "*/*");
        if (export) i.putExtra(Intent.EXTRA_TITLE, "CamLibre-config-encrypted.json");
        host.startActivityForResult(i, export ? EXPORT : IMPORT);
    }

    boolean handleResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != EXPORT && requestCode != IMPORT) return false;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        boolean export = requestCode == EXPORT;
        EditText pass = new EditText(host);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setHint(R.string.backup_passphrase);
        new AlertDialog.Builder(host)
                .setTitle(export ? R.string.backup_export : R.string.backup_import)
                .setMessage(export ? R.string.backup_export_note : R.string.backup_import_note)
                .setView(pass)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    char[] chars = new char[pass.length()];
                    pass.getText().getChars(0, pass.length(), chars, 0);
                    pass.setText("");
                    io.execute(() -> process(uri, export, chars));
                }).show();
        return true;
    }

    private void process(Uri uri, boolean export, char[] password) {
        try {
            List<CameraProfile> current = store.loadAll();
            if (store.getLastError() != null) throw new IllegalStateException();
            for (CameraProfile p : current) if (p.credentialDecryptFailed) throw new IllegalStateException();
            if (export) {
                byte[] payload = EncryptedConfigBackupManager.exportEncryptedConfig(current, password, true)
                        .getBytes(StandardCharsets.UTF_8);
                if (payload.length > MAX_BYTES) throw new IllegalArgumentException();
                try (OutputStream out = host.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new java.io.IOException();
                    out.write(payload);
                }
                showResult(true);
            } else {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                try (InputStream in = host.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException();
                    byte[] chunk = new byte[8192];
                    int count;
                    while ((count = in.read(chunk)) != -1) {
                        if (buf.size() + count > MAX_BYTES) throw new java.io.IOException();
                        buf.write(chunk, 0, count);
                    }
                }
                Set<String> ids = new HashSet<>();
                for (CameraProfile p : current) ids.add(p.id);
                EncryptedConfigBackupManager.ImportPlan plan = EncryptedConfigBackupManager.decryptAndPlanImport(
                        buf.toString(StandardCharsets.UTF_8.name()), password, ids);
                host.runOnUiThread(() -> confirm(plan));
            }
        } catch (Exception failure) {
            showResult(false);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void confirm(EncryptedConfigBackupManager.ImportPlan plan) {
        if (host.isFinishing() || host.isDestroyed()) return;
        new AlertDialog.Builder(host).setTitle(R.string.backup_import)
                .setMessage(host.getString(R.string.backup_preview, plan.newProfiles.size(),
                        plan.conflictingProfiles.size() + plan.duplicateSkippedInFile))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try {
                        // Re-read immediately before saving: never overwrite an existing ID.
                        List<CameraProfile> current = new ArrayList<>(store.loadAll());
                        if (store.getLastError() != null) throw new IllegalStateException();
                        Set<String> ids = new HashSet<>();
                        for (CameraProfile p : current) {
                            if (p.credentialDecryptFailed) throw new IllegalStateException();
                            ids.add(p.id);
                        }
                        for (CameraProfile p : plan.newProfiles) if (ids.add(p.id)) current.add(p);
                        store.saveAll(current);
                        host.refreshCurrentTabFromChild();
                        showResult(true);
                    } catch (Exception failure) {
                        showResult(false);
                    }
                }).show();
    }

    private void showResult(boolean success) {
        host.runOnUiThread(() -> {
            if (!host.isFinishing() && !host.isDestroyed())
                Toast.makeText(host, success ? R.string.backup_success : R.string.backup_failed,
                        Toast.LENGTH_LONG).show();
        });
    }

    void shutdown() { io.shutdownNow(); }
}
