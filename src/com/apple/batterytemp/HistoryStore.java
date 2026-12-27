package com.apple.batterytemp;

import android.content.Context;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Append-only history of battery samples in the app's private files dir.
 *
 * Format: one CSV line per sample in history.csv:
 *   epochMillis,tempC,percent,powerW   (powerW may be empty if unknown)
 *
 * Sampling cadence comes from the existing mechanisms: the realtime
 * foreground service ticks every 15s, the inexact alarm fires about every
 * 5 minutes, and the foreground UI refreshes every 2s. record() dedupes
 * samples closer than MIN_INTERVAL_MS so the 2s UI refresh does not flood
 * the file. Only the last RETENTION_MS (48h) is kept; older lines are
 * pruned periodically. All access is serialized on a static lock (single
 * process app), corrupt lines are skipped on read.
 */
public final class HistoryStore {

    public static final class Point {
        public final long timeMillis;
        public final float tempC;
        public final int percent;
        public final float powerW;

        Point(long timeMillis, float tempC, int percent, float powerW) {
            this.timeMillis = timeMillis;
            this.tempC = tempC;
            this.percent = percent;
            this.powerW = powerW;
        }
    }

    private static final String FILE_NAME = "history.csv";
    private static final long MIN_INTERVAL_MS = 10_000L;
    private static final long RETENTION_MS = 48L * 60L * 60L * 1000L;
    private static final long PRUNE_INTERVAL_MS = 60L * 60L * 1000L;
    private static final long PRUNE_SIZE_BYTES = 512L * 1024L;

    private static final Object LOCK = new Object();
    private static long lastRecordedMillis = -1L; // -1 = not yet loaded
    private static long lastPruneMillis = 0L;

    private HistoryStore() {}

    /** Records one sample (deduped); safe to call from any thread. */
    public static void record(Context context, BatteryInfo info) {
        if (info == null || Float.isNaN(info.tempC)) return;
        long now = info.timeMillis;
        synchronized (LOCK) {
            try {
                File file = file(context);
                if (lastRecordedMillis < 0) {
                    lastRecordedMillis = readLastTimestamp(file);
                }
                if (now - lastRecordedMillis < MIN_INTERVAL_MS) return;
                String line = String.format(Locale.US, "%d,%.1f,%d,%s\n",
                        now, info.tempC, info.percent,
                        Float.isNaN(info.powerW)
                                ? "" : String.format(Locale.US, "%.2f", info.powerW));
                FileOutputStream out = new FileOutputStream(file, true);
                try {
                    out.write(line.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } finally {
                    out.close();
                }
                lastRecordedMillis = now;
                if (now - lastPruneMillis >= PRUNE_INTERVAL_MS
                        || file.length() > PRUNE_SIZE_BYTES) {
                    pruneLocked(file, now - RETENTION_MS);
                    lastPruneMillis = now;
                }
            } catch (IOException | RuntimeException ignored) {
                // History is best-effort: never crash sampling/UI for it.
            }
        }
    }

    /** Points at or after sinceMillis, oldest first. Corrupt lines skipped. */
    public static List<Point> readSince(Context context, long sinceMillis) {
        synchronized (LOCK) {
            List<Point> points = new ArrayList<>();
            File file = file(context);
            if (!file.exists()) return points;
            try {
                long now = System.currentTimeMillis();
                if (now - lastPruneMillis >= PRUNE_INTERVAL_MS
                        || file.length() > PRUNE_SIZE_BYTES) {
                    pruneLocked(file, now - RETENTION_MS);
                    lastPruneMillis = now;
                }
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        new FileInputStream(file), StandardCharsets.UTF_8));
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        Point p = parse(line);
                        if (p != null && p.timeMillis >= sinceMillis) {
                            points.add(p);
                        }
                    }
                } finally {
                    reader.close();
                }
            } catch (IOException | RuntimeException ignored) {
                // Return whatever was parsed so far.
            }
            Collections.sort(points, new Comparator<Point>() {
                @Override
                public int compare(Point a, Point b) {
                    return Long.compare(a.timeMillis, b.timeMillis);
                }
            });
            return points;
        }
    }

    private static File file(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), FILE_NAME);
    }

    private static Point parse(String line) {
        if (line == null) return null;
        String[] parts = line.trim().split(",", -1);
        if (parts.length < 2) return null;
        try {
            long ts = Long.parseLong(parts[0].trim());
            float temp = Float.parseFloat(parts[1].trim());
            if (ts <= 0 || Float.isNaN(temp) || temp < -30f || temp > 100f) {
                return null;
            }
            int percent = -1;
            float power = Float.NaN;
            if (parts.length > 2 && !parts[2].trim().isEmpty()) {
                percent = Integer.parseInt(parts[2].trim());
            }
            if (parts.length > 3 && !parts[3].trim().isEmpty()) {
                power = Float.parseFloat(parts[3].trim());
            }
            return new Point(ts, temp, percent, power);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long readLastTimestamp(File file) {
        long last = 0L;
        if (!file.exists()) return last;
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    Point p = parse(line);
                    if (p != null && p.timeMillis > last) last = p.timeMillis;
                }
            } finally {
                reader.close();
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return last;
    }

    /** Rewrites the file keeping only lines at/after cutoff. Caller holds LOCK. */
    private static void pruneLocked(File file, long cutoffMillis) throws IOException {
        if (!file.exists()) return;
        List<String> keep = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                Point p = parse(line);
                if (p != null && p.timeMillis >= cutoffMillis) {
                    keep.add(line.trim());
                }
            }
        } finally {
            reader.close();
        }
        File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8));
        try {
            for (String line : keep) {
                writer.write(line);
                writer.write('\n');
            }
            writer.flush();
        } finally {
            writer.close();
        }
        if (!tmp.renameTo(file)) {
            // Fallback: overwrite in place.
            FileOutputStream out = new FileOutputStream(file);
            try {
                for (String line : keep) {
                    out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                }
                out.flush();
            } finally {
                out.close();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}
