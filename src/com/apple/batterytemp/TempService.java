package com.apple.batterytemp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Foreground service that refreshes the widget + persistent notification
 * every 15 seconds. Declared as specialUse for Android 14+.
 */
public class TempService extends Service {
    public static final String ACTION_STOP = "com.apple.batterytemp.STOP";
    public static volatile boolean running = false;

    private static final String CHANNEL_ID = "battery_temp";
    private static final int NOTIFICATION_ID = 1001;
    private static final long INTERVAL_MS = 15_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, INTERVAL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        Notification notification = buildNotification(BatteryInfo.read(this));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        // Back to ~5-minute widget refresh now that realtime is off.
        BatteryWidgetProvider.scheduleFiveMinuteAlarm(this);
        BatteryWidgetProvider.updateAll(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void refresh() {
        BatteryInfo info = BatteryInfo.read(this);
        HistoryStore.record(this, info);
        BatteryWidgetProvider.updateAll(this);
        NotificationManager nm =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            // If POST_NOTIFICATIONS was denied this is a no-op visually;
            // the service and widget refresh keep working.
            nm.notify(NOTIFICATION_ID, buildNotification(info));
        }
    }

    private void createChannel() {
        NotificationManager nm =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "电池温度实时刷新", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("常驻通知显示当前电池温度");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification(BatteryInfo info) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, TempService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("电池温度 " + info.tempText()
                        + " · " + info.powerText())
                .setContentText("电量 " + info.percentText() + " · " + info.statusText()
                        + " · " + info.adviceText())
                .setSubText("更新 " + info.timeText())
                .setContentIntent(openPending)
                .addAction(new Notification.Action.Builder(
                        null, "停止实时刷新", stopPending).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }
}
