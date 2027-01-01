package com.camlibre.app.nvr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import com.camlibre.app.R;
import com.camlibre.app.ui.MainActivity;

/**
 * Android 8.0–15 Compliant Foreground Recording Service (Fase S).
 *
 * Strict compliance rules:
 * - Started ONLY when explicitly authorized by the user (manual, continuous, or enabled schedule).
 * - Displays a visible, persistent notification with active camera count and an immediate Stop action.
 * - Uses foregroundServiceType="dataSync" (never abuses mediaPlayback/location/phoneCall).
 * - Returns START_NOT_STICKY so Android NEVER silently restarts recording after explicit stop or process kill.
 * - Never requests battery optimization exclusion and never tries to evade Doze.
 */
public final class ForegroundRecordingService extends Service {

    public static final String CHANNEL_ID = "camlibre_recording_channel";
    public static final int NOTIFICATION_ID = 4101;
    public static final String ACTION_START = "com.camlibre.app.action.START_NVR_FOREGROUND";
    public static final String ACTION_STOP_ALL = "com.camlibre.app.action.STOP_ALL_RECORDINGS";
    public static final String EXTRA_ACTIVE_COUNT = "active_count";

    public static boolean startIfAuthorized(Context context, int activeCameras) {
        if (context == null || activeCameras <= 0) return false;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL_ID);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        Intent i = new Intent(context, ForegroundRecordingService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_ACTIVE_COUNT, activeCameras);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
            return true;
        } catch (RuntimeException denied) {
            return false;
        }
    }

    public static void stopServiceCleanly(Context context) {
        if (context == null) return;
        try {
            context.stopService(new Intent(context, ForegroundRecordingService.class));
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP_ALL.equals(action)) {
            LocalNvrEngine engine = LocalNvrEngine.getInstance(this);
            if (engine != null) {
                for (LocalNvrEngine.ActiveRecordingSession session : engine.getAllActiveSessions()) {
                    engine.stopRecordingSessionAsync(session.camera.id,
                            RecordingState.TerminationReason.USER_STOPPED, System.currentTimeMillis(), null);
                }
            }
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }

        int active = intent != null ? intent.getIntExtra(EXTRA_ACTIVE_COUNT, 1) : 1;
        ensureNotificationChannel();
        Notification notif = buildNotification(Math.max(1, active));
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID, notif);
            }
        } catch (RuntimeException denied) {
            stopSessionsForRestriction();
            stopSelf();
        }
        // START_NOT_STICKY guarantees Android never silently restarts recordings after stop/kill
        return START_NOT_STICKY;
    }

    private void stopSessionsForRestriction() {
        LocalNvrEngine engine = LocalNvrEngine.getInstance(this);
        for (LocalNvrEngine.ActiveRecordingSession session : engine.getAllActiveSessions()) {
            engine.stopRecordingSessionAsync(session.camera.id,
                    RecordingState.TerminationReason.APP_BACKGROUND_RESTRICTED,
                    System.currentTimeMillis(), null);
        }
    }

    @Override
    public void onTimeout(int startId, int foregroundServiceType) {
        stopSessionsForRestriction();
        stopForegroundCompat();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopSessionsForRestriction();
        stopForegroundCompat();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.nvr_notif_channel_name),
                        NotificationManager.IMPORTANCE_LOW);
                ch.setDescription(getString(R.string.nvr_notif_channel_desc));
                nm.createNotificationChannel(ch);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification(int activeCount) {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);

        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, openIntent, piFlags);

        Intent stopIntent = new Intent(this, ForegroundRecordingService.class);
        stopIntent.setAction(ACTION_STOP_ALL);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent, piFlags);

        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        return b.setContentTitle(getString(R.string.nvr_notif_title))
                .setContentText(getString(R.string.nvr_notif_body, activeCount))
                .setSmallIcon(R.drawable.ic_cl_record)
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(
                        null, getString(R.string.nvr_notif_stop), stopPi).build())
                .build();
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {}
    }
}
