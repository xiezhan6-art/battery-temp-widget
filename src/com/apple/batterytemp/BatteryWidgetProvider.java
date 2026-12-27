package com.apple.batterytemp;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.widget.RemoteViews;

public class BatteryWidgetProvider extends AppWidgetProvider {

    /** Custom broadcast fired by the ~5-minute inexact alarm. */
    public static final String ACTION_REFRESH_5MIN =
            "com.apple.batterytemp.WIDGET_REFRESH_5MIN";
    private static final long FIVE_MINUTES_MS = 5L * 60L * 1000L;
    private static final int ALARM_REQUEST_CODE = 10;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_REFRESH_5MIN.equals(intent.getAction())) {
            // Inexact repeating alarm: it reschedules itself, no need to
            // re-arm here. When the realtime foreground service is running
            // it already refreshes every 15s; this extra refresh is a
            // harmless no-op duplicate and keeps things simple/safe if the
            // service was killed silently.
            // Record a history sample even if no widget is placed, so the
            // 4-hour curve keeps accumulating with realtime refresh off.
            HistoryStore.record(context, BatteryInfo.read(context));
            updateAll(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        HistoryStore.record(context, BatteryInfo.read(context));
        for (int id : appWidgetIds) {
            updateWidget(context, manager, id);
        }
        // Also covers reboot: the system calls onUpdate for placed widgets,
        // which re-arms the 5-minute alarm lost across the reboot.
        scheduleFiveMinuteAlarm(context);
    }

    @Override
    public void onEnabled(Context context) {
        scheduleFiveMinuteAlarm(context);
    }

    @Override
    public void onDisabled(Context context) {
        // All widgets removed: keep the 5-minute alarm anyway, it now also
        // records history samples for the 4-hour temperature curve.
        scheduleFiveMinuteAlarm(context);
    }

    /**
     * Ensures the ~5-minute widget refresh alarm is armed (used when
     * realtime refresh is off; harmless duplicate when it is on).
     * Inexact, non-wakeup alarm: no exact-alarm permission needed, and the
     * system may batch/delay it while the screen is off or in doze/power
     * saving -- the widget is not visible then anyway, and it catches up
     * when the device wakes. So "~5 minutes", never guaranteed exact.
     * Armed even when no widget is placed, because the alarm also records
     * a history sample (~5-minute cadence) for the temperature curve.
     */
    public static void scheduleFiveMinuteAlarm(Context context) {
        AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        alarms.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + FIVE_MINUTES_MS,
                FIVE_MINUTES_MS,
                alarmPendingIntent(context));
    }

    public static void cancelFiveMinuteAlarm(Context context) {
        AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) {
            alarms.cancel(alarmPendingIntent(context));
        }
    }

    private static PendingIntent alarmPendingIntent(Context context) {
        Intent intent = new Intent(context, BatteryWidgetProvider.class)
                .setAction(ACTION_REFRESH_5MIN);
        return PendingIntent.getBroadcast(
                context, ALARM_REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Refresh every placed widget; safe to call from activity/service. */
    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(
                new ComponentName(context, BatteryWidgetProvider.class));
        for (int id : ids) {
            updateWidget(context, manager, id);
        }
    }

    private static void updateWidget(Context context, AppWidgetManager manager, int id) {
        BatteryInfo info = BatteryInfo.read(context);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_layout);
        views.setTextViewText(R.id.widget_temp, info.tempText());
        views.setTextColor(R.id.widget_temp, info.tempColor());
        views.setTextViewText(R.id.widget_power, info.powerText());
        views.setTextViewText(R.id.widget_info,
                "电量 " + info.percentText() + " · " + info.statusText());
        views.setTextViewText(R.id.widget_time, "更新 " + info.timeText());

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        manager.updateAppWidget(id, views);
    }
}
