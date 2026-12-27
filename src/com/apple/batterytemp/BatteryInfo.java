package com.apple.batterytemp;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.BatteryManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Reads battery state from the sticky ACTION_BATTERY_CHANGED intent. */
public final class BatteryInfo {
    public float tempC = Float.NaN;
    public int percent = -1;
    public int status = BatteryManager.BATTERY_STATUS_UNKNOWN;
    public int plugged = 0;
    public float voltageV = Float.NaN;
    /** Battery current magnitude in mA (absolute value), NaN if unsupported. */
    public float currentMa = Float.NaN;
    /** Charge/discharge power in watts, NaN if current or voltage unknown. */
    public float powerW = Float.NaN;
    public int health = BatteryManager.BATTERY_HEALTH_UNKNOWN;
    public long timeMillis = System.currentTimeMillis();

    private BatteryInfo() {}

    public static BatteryInfo read(Context ctx) {
        BatteryInfo info = new BatteryInfo();
        Intent intent = ctx.registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) return info;
        int tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        if (tempTenths != Integer.MIN_VALUE) info.tempC = tempTenths / 10f;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0) info.percent = Math.round(level * 100f / scale);
        info.status = intent.getIntExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        info.plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int mv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        if (mv > 0) info.voltageV = mv / 1000f;
        info.health = intent.getIntExtra(
                BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
        info.currentMa = readCurrentMa(ctx);
        if (!Float.isNaN(info.currentMa) && !Float.isNaN(info.voltageV)) {
            info.powerW = info.currentMa / 1000f * info.voltageV;
        }
        return info;
    }

    /**
     * Reads battery current magnitude in mA, or NaN if the device does not
     * report it. Android documents CURRENT_NOW in microamperes, but some
     * OEMs report milliamperes instead, and the sign convention (positive
     * = charging vs discharging) also varies by vendor. So: take the
     * absolute value (charge/discharge label comes from battery status,
     * not the sign) and guess the unit by magnitude. A phone's battery
     * current in mA practically never exceeds ~10000 mA (10 A), while in
     * uA it is almost always above 10000 uA (10 mA) whenever the phone is
     * awake or charging. Threshold: |raw| >= 10000 -> uA, else mA.
     * Ambiguous only for a >10 A mA-reporting device or a <10 mA trickle,
     * both rare; the main screen shows the mA value so the user can sanity
     * check it against the wattage.
     */
    private static float readCurrentMa(Context ctx) {
        BatteryManager bm =
                (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        if (bm == null) return Float.NaN;
        int raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if (raw == Integer.MIN_VALUE) {
            raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
        }
        if (raw == Integer.MIN_VALUE) return Float.NaN;
        long abs = Math.abs((long) raw);
        return abs >= 10000L ? abs / 1000f : (float) abs;
    }

    /** True when plugged in or charging/full; drives the power label. */
    public boolean isPluggedOrCharging() {
        return isCharging() || plugged != 0;
    }

    public String powerLabel() {
        return isPluggedOrCharging() ? "充电功率" : "放电功率";
    }

    /** e.g. "充电功率 12.3 W", or "功率 -- W" when unsupported. */
    public String powerText() {
        if (Float.isNaN(powerW)) return "功率 -- W";
        return powerLabel() + String.format(Locale.US, " %.1f W", powerW);
    }

    public String currentText() {
        if (Float.isNaN(currentMa)) return "-- mA";
        return String.format(Locale.US, "%.0f mA", currentMa);
    }

    public boolean isCharging() {
        return status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    public String tempText() {
        if (Float.isNaN(tempC)) return "--.-°C";
        return String.format(Locale.US, "%.1f°C", tempC);
    }

    public String percentText() {
        return percent >= 0 ? percent + "%" : "--%";
    }

    public String statusText() {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return "充电中" + plugText();
            case BatteryManager.BATTERY_STATUS_FULL:
                return "已充满";
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                return "放电中（未充电）";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return "未充电" + plugText();
            default:
                return "状态未知";
        }
    }

    private String plugText() {
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_AC: return "（交流电）";
            case BatteryManager.BATTERY_PLUGGED_USB: return "（USB）";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "（无线）";
            default: return "";
        }
    }

    public String healthText() {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "良好";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "过热";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "已损坏";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "电压过高";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "故障";
            case BatteryManager.BATTERY_HEALTH_COLD: return "过冷";
            default: return "未知";
        }
    }

    public String voltageText() {
        if (Float.isNaN(voltageV)) return "-- V";
        return String.format(Locale.US, "%.2f V", voltageV);
    }

    public String timeText() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(timeMillis));
    }

    /** Green <35, orange 35-39.9, red >=40. */
    public int tempColor() {
        if (Float.isNaN(tempC) || tempC < 35f) return Color.rgb(46, 125, 50);
        if (tempC < 40f) return Color.rgb(239, 108, 0);
        return Color.rgb(198, 40, 40);
    }

    public String adviceText() {
        if (Float.isNaN(tempC)) return "暂无温度数据";
        if (tempC < 35f) return "温度正常";
        if (tempC < 40f) return "温度偏热，注意散热";
        return "温度过高，建议停止充电并降温";
    }
}
