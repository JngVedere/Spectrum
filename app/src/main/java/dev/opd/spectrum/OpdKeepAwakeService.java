package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;
import android.service.quicksettings.TileService;
import android.util.Log;
import android.widget.Toast;

/** User-controlled global screen hold. Never changes screen_off_timeout or wakes a sleeping display. */
public final class OpdKeepAwakeService extends Service {
    static final String CHANGED = "dev.opd.spectrum.OPD_KEEP_AWAKE_CHANGED";
    private static final String STOP = "dev.opd.spectrum.OPD_KEEP_AWAKE_STOP";
    private static final String CHANNEL = "opd_keep_awake";
    private static final int NOTICE = 7311;
    private static volatile boolean active;

    private PowerManager.WakeLock lock;
    private boolean registered;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                release();
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()) && active) {
                try {
                    PowerManager power = getSystemService(PowerManager.class);
                    if (power != null && power.isInteractive()) hold();
                } catch (RuntimeException failure) {
                    failed(failure);
                }
            }
        }
    };

    static boolean active() { return active; }

    static void stop(Context context) {
        context.getApplicationContext().stopService(new Intent(context.getApplicationContext(), OpdKeepAwakeService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null) throw new IllegalStateException("NotificationManager unavailable");
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, tr("켜진채 유지"), NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop = PendingIntent.getService(
                    this, 0, new Intent(this, OpdKeepAwakeService.class).setAction(STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent open = PendingIntent.getActivity(
                    this, 0, new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notice = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_tile_keep_awake)
                    .setContentTitle(tr("켜진채 유지 켜짐"))
                    .setContentText(tr("자동으로 화면이 꺼지지 않습니다. 끄려면 타일이나 아래 버튼을 누르세요."))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setContentIntent(open)
                    .addAction(new Notification.Action.Builder(null, tr("끄기"), stop).build())
                    .build();
            startForeground(NOTICE, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            PowerManager power = getSystemService(PowerManager.class);
            if (power == null || !power.isWakeLockLevelSupported(PowerManager.SCREEN_BRIGHT_WAKE_LOCK)) {
                throw new UnsupportedOperationException("Screen wake lock unavailable");
            }
            if (lock == null) {
                // Window KEEP_SCREEN_ON only covers our own window; the tile must work across apps without changing timeout.
                lock = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "Spectrum:OpdKeepAwake");
                lock.setReferenceCounted(false);
            }
            if (!registered) {
                IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED);
                registered = true;
            }
            if (power.isInteractive()) hold();
            active = true;
            publish();
            return START_NOT_STICKY;
        } catch (RuntimeException failure) {
            failed(failure);
            return START_NOT_STICKY;
        }
    }

    private void hold() {
        if (lock != null && !lock.isHeld()) lock.acquire();
    }

    private void release() {
        if (lock != null && lock.isHeld()) lock.release();
    }

    private void failed(RuntimeException failure) {
        active = false;
        release();
        publish();
        Log.w("OpdKeepAwake", "Screen hold unavailable", failure);
        Toast.makeText(this, tr("‘켜진채 유지’를 켜지 못했습니다."), Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void publish() {
        sendBroadcast(new Intent(CHANGED).setPackage(getPackageName()));
        TileService.requestListeningState(this, new ComponentName(this, OpdKeepAwakeTile.class));
        OpdWidget.refresh(this);
    }

    @Override public void onDestroy() {
        active = false;
        release();
        if (registered) {
            unregisterReceiver(screen);
            registered = false;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        publish();
        super.onDestroy();
    }
}
