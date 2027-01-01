package com.camlibre.app.ui.design;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.WindowManager;

import com.camlibre.app.R;

/**
 * Native Android App Lock using official BiometricPrompt (API 28+) and
 * KeyguardManager device-credential fallback (API 26–27).
 * Zero external dependencies; always provides secure fallback via device PIN/pattern/password.
 */
public final class AppLockManager {

    public static final int REQ_DEVICE_CREDENTIAL = 4102;

    public interface AuthCallback {
        void onUnlocked();
        void onFailedOrCancelled(String reason);
    }

    private AppLockManager() {}

    public static boolean isDeviceLockAvailable(Context ctx) {
        if (ctx == null) return false;
        KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    /**
     * Applies FLAG_SECURE when App Lock is enabled so camera previews do not appear in Android Recents.
     */
    public static void applyRecentsPrivacyFlag(Activity activity, boolean appLockEnabled) {
        if (activity == null || activity.getWindow() == null) return;
        if (appLockEnabled) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @SuppressWarnings("deprecation")
    public static void promptUnlock(Activity activity, AuthCallback callback) {
        if (!isDeviceLockAvailable(activity)) {
            if (callback != null) callback.onUnlocked();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                    .setTitle(activity.getString(R.string.lock_title))
                    .setSubtitle(activity.getString(R.string.lock_subtitle))
                    .setAllowedAuthenticators(
                            BiometricManager.Authenticators.BIOMETRIC_STRONG
                                    | BiometricManager.Authenticators.BIOMETRIC_WEAK
                                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build();
            prompt.authenticate(new CancellationSignal(), activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            if (callback != null) callback.onUnlocked();
                        }
                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            if (callback != null) {
                                callback.onFailedOrCancelled(errString != null ? errString.toString() : "");
                            }
                        }
                    });
        } else {
            KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) {
                Intent intent = km.createConfirmDeviceCredentialIntent(
                        activity.getString(R.string.lock_title),
                        activity.getString(R.string.lock_subtitle));
                if (intent != null) {
                    activity.startActivityForResult(intent, REQ_DEVICE_CREDENTIAL);
                    return;
                }
            }
            if (callback != null) callback.onUnlocked();
        }
    }
}
