package com.apple.batterytemp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Self-drawn line chart of battery temperature over the last 4 hours.
 * No chart library. Segment colour follows the app palette
 * (green <35, orange 35-39.9, red >=40); 35/40 reference lines are drawn
 * dashed when inside the Y range. Gaps longer than GAP_BREAK_MS break the
 * line instead of interpolating across periods with no samples (app
 * killed, phone off, ...). Touch/drag shows a crosshair with the nearest
 * sample's time and temperature.
 */
public class TempChartView extends View {

    public static final long WINDOW_MS = 4L * 60L * 60L * 1000L;
    // Normal sampling is 15s (realtime on) or ~5min (off, inexact alarm may
    // slip in doze). >15min between samples = 3x the slow cadence, treated
    // as a real gap and the line is broken there.
    private static final long GAP_BREAK_MS = 15L * 60L * 1000L;

    private static final int COLOR_GREEN = Color.rgb(46, 125, 50);
    private static final int COLOR_ORANGE = Color.rgb(239, 108, 0);
    private static final int COLOR_RED = Color.rgb(198, 40, 40);
    private static final int COLOR_GRID = Color.rgb(224, 224, 224);
    private static final int COLOR_AXIS_TEXT = Color.rgb(117, 117, 117);
    private static final int COLOR_TEXT = Color.rgb(33, 33, 33);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<HistoryStore.Point> points = new ArrayList<>();
    private long windowEndMillis = System.currentTimeMillis();
    private int selectedIndex = -1;

    // Plot geometry from the last draw, reused for touch mapping.
    private float plotLeft, plotRight, plotTop, plotBottom;
    private float yMin, yMax;

    public TempChartView(Context context) {
        super(context);
        setBackgroundColor(Color.WHITE);
    }

    public void setData(List<HistoryStore.Point> newPoints, long nowMillis) {
        points = newPoints != null ? newPoints : new ArrayList<HistoryStore.Point>();
        windowEndMillis = nowMillis;
        selectedIndex = -1;
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    private long windowStartMillis() {
        return windowEndMillis - WINDOW_MS;
    }

    private float xFor(long timeMillis) {
        float fraction = (float) (timeMillis - windowStartMillis()) / WINDOW_MS;
        return plotLeft + fraction * (plotRight - plotLeft);
    }

    private float yFor(float tempC) {
        float fraction = (tempC - yMin) / (yMax - yMin);
        return plotBottom - fraction * (plotBottom - plotTop);
    }

    private static int colorFor(float tempC) {
        if (tempC < 35f) return COLOR_GREEN;
        if (tempC < 40f) return COLOR_ORANGE;
        return COLOR_RED;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        plotLeft = dp(44);
        plotRight = w - dp(14);
        plotTop = dp(16);
        plotBottom = h - dp(30);
        if (plotRight <= plotLeft || plotBottom <= plotTop) return;

        computeYRange();
        drawGridAndAxes(canvas);
        drawThreshold(canvas, 35f, COLOR_ORANGE, "35°");
        drawThreshold(canvas, 40f, COLOR_RED, "40°");

        if (points.isEmpty()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_AXIS_TEXT);
            paint.setTextSize(sp(15));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("数据积累中，暂无历史记录",
                    (plotLeft + plotRight) / 2f, (plotTop + plotBottom) / 2f, paint);
            return;
        }

        drawLine(canvas);
        if (points.size() == 1) {
            HistoryStore.Point p = points.get(0);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(colorFor(p.tempC));
            canvas.drawCircle(xFor(p.timeMillis), yFor(p.tempC), dp(4), paint);
        }
        drawSelection(canvas);
    }

    private void computeYRange() {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (HistoryStore.Point p : points) {
            min = Math.min(min, p.tempC);
            max = Math.max(max, p.tempC);
        }
        if (points.isEmpty()) {
            min = 25f;
            max = 36f;
        }
        yMin = (float) Math.floor(min - 1f);
        // Always show the 35C reference line; once temps approach it, also
        // extend to show the 40C line.
        yMax = Math.max((float) Math.ceil(max + 1f), 36f);
        if (yMax >= 38f) yMax = Math.max(yMax, 41f);
        if (yMax - yMin < 6f) yMin = yMax - 6f;
    }

    private void drawGridAndAxes(Canvas canvas) {
        float span = yMax - yMin;
        float step = span <= 8f ? 2f : (span <= 20f ? 5f : 10f);
        paint.setTextSize(sp(11));
        for (float t = (float) Math.ceil(yMin / step) * step; t <= yMax; t += step) {
            float y = yFor(t);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(COLOR_GRID);
            canvas.drawLine(plotLeft, y, plotRight, y, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_AXIS_TEXT);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(String.format(Locale.US, "%.0f°", t),
                    plotLeft - dp(6), y + sp(4), paint);
        }
        // X axis: hourly ticks from -4h to now, labelled with clock time.
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        paint.setColor(COLOR_AXIS_TEXT);
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i <= 4; i++) {
            long t = windowStartMillis() + i * 60L * 60L * 1000L;
            float x = xFor(t);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(COLOR_GRID);
            canvas.drawLine(x, plotTop, x, plotBottom, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLOR_AXIS_TEXT);
            String label = i == 4 ? "现在" : fmt.format(new Date(t));
            // Keep edge labels inside the view.
            float labelX = Math.max(dp(20), Math.min(w() - dp(20), x));
            canvas.drawText(label, labelX, plotBottom + dp(20), paint);
        }
        // Axis border.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Color.rgb(189, 189, 189));
        canvas.drawRect(plotLeft, plotTop, plotRight, plotBottom, paint);
    }

    private float w() {
        return getWidth();
    }

    private void drawThreshold(Canvas canvas, float tempC, int color, String label) {
        if (tempC < yMin || tempC > yMax) return;
        float y = yFor(tempC);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(color);
        paint.setPathEffect(new DashPathEffect(new float[]{dp(6), dp(4)}, 0));
        canvas.drawLine(plotLeft, y, plotRight, y, paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(sp(11));
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(label, plotRight - dp(4), y - dp(4), paint);
    }

    private void drawLine(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 1; i < points.size(); i++) {
            HistoryStore.Point a = points.get(i - 1);
            HistoryStore.Point b = points.get(i);
            if (b.timeMillis - a.timeMillis > GAP_BREAK_MS) continue; // gap
            paint.setColor(colorFor(Math.max(a.tempC, b.tempC)));
            canvas.drawLine(xFor(a.timeMillis), yFor(a.tempC),
                    xFor(b.timeMillis), yFor(b.tempC), paint);
        }
        // Dots when sparse so isolated samples are visible.
        if (points.size() <= 80) {
            paint.setStyle(Paint.Style.FILL);
            for (HistoryStore.Point p : points) {
                paint.setColor(colorFor(p.tempC));
                canvas.drawCircle(xFor(p.timeMillis), yFor(p.tempC), dp(2.2f), paint);
            }
        }
    }

    private void drawSelection(Canvas canvas) {
        if (selectedIndex < 0 || selectedIndex >= points.size()) return;
        HistoryStore.Point p = points.get(selectedIndex);
        float x = xFor(p.timeMillis);
        float y = yFor(p.tempC);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Color.rgb(97, 97, 97));
        canvas.drawLine(x, plotTop, x, plotBottom, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colorFor(p.tempC));
        canvas.drawCircle(x, y, dp(4.5f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, dp(4.5f), paint);

        String text = new SimpleDateFormat("HH:mm:ss", Locale.US)
                .format(new Date(p.timeMillis))
                + String.format(Locale.US, "  %.1f°C", p.tempC)
                + (p.percent >= 0 ? "  电量" + p.percent + "%" : "");
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(sp(13));
        float textWidth = paint.measureText(text);
        float boxW = textWidth + dp(16);
        float boxH = dp(30);
        float boxLeft = Math.max(dp(4), Math.min(w() - boxW - dp(4), x - boxW / 2f));
        float boxTop = Math.max(dp(4), y - boxH - dp(14));
        if (boxTop < dp(4) + 1) boxTop = Math.min(plotBottom - boxH, y + dp(14));
        RectF box = new RectF(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH);
        paint.setColor(Color.argb(230, 33, 33, 33));
        canvas.drawRoundRect(box, dp(6), dp(6), paint);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, box.centerX(), box.centerY() + sp(4.5f), paint);
        paint.setColor(COLOR_TEXT);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (points.isEmpty()) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                selectNearest(event.getX());
                // Keep the parent ScrollView from stealing horizontal drags.
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void selectNearest(float touchX) {
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            float dist = Math.abs(xFor(points.get(i).timeMillis) - touchX);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        if (best != selectedIndex) {
            selectedIndex = best;
            invalidate();
        }
    }
}
