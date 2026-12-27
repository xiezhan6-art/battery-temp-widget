package com.apple.batterytemp;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/** Full-screen history page: last-4-hours temperature chart + stats. */
public class HistoryActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TempChartView chartView;
    private TextView statsView;
    private TextView noteView;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 15_000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        BatteryWidgetProvider.scheduleFiveMinuteAlarm(this);
        handler.removeCallbacks(refresher);
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    private ScrollView buildUi() {
        boolean landscape = getResources().getDisplayMetrics().widthPixels
                > getResources().getDisplayMetrics().heightPixels;
        int pad = dp(landscape ? 16 : 20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("过去 4 小时温度曲线");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(33, 33, 33));
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        statsView = new TextView(this);
        statsView.setTextSize(15);
        statsView.setTextColor(Color.rgb(66, 66, 66));
        statsView.setGravity(Gravity.CENTER);
        statsView.setLineSpacing(0, 1.4f);
        LinearLayout.LayoutParams statsParams = matchWrap();
        statsParams.topMargin = dp(12);
        root.addView(statsView, statsParams);

        chartView = new TempChartView(this);
        // Chart height follows the screen instead of a fixed 400dp: in
        // landscape it shrinks to fit the short height (page still
        // scrolls), on a tall tablet it grows, capped so it stays sane.
        // Width is MATCH_PARENT, so landscape automatically gets a wider
        // chart; TempChartView draws axes/labels from its actual size.
        int screenHeightDp = Math.round(
                getResources().getDisplayMetrics().heightPixels
                        / getResources().getDisplayMetrics().density);
        int chartHeightDp = Math.max(280, Math.min(560,
                Math.round(screenHeightDp * 0.58f)));
        LinearLayout.LayoutParams chartParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(chartHeightDp));
        chartParams.topMargin = dp(landscape ? 12 : 16);
        root.addView(chartView, chartParams);

        noteView = new TextView(this);
        noteView.setTextSize(13);
        noteView.setTextColor(Color.rgb(117, 117, 117));
        noteView.setLineSpacing(0, 1.4f);
        LinearLayout.LayoutParams noteParams = matchWrap();
        noteParams.topMargin = dp(landscape ? 12 : 16);
        root.addView(noteView, noteParams);

        // Cap width on tablets and centre; chart uses the wider width in
        // landscape without stretching across an entire large display.
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int contentWidth = Math.min(screenWidth, dp(960));
        FrameLayout container = new FrameLayout(this);
        container.addView(root, new FrameLayout.LayoutParams(
                contentWidth, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(container);
        return scroll;
    }

    private void refresh() {
        // Record the current reading first so "now" is on the chart.
        BatteryInfo info = BatteryInfo.read(this);
        HistoryStore.record(this, info);

        long now = System.currentTimeMillis();
        List<HistoryStore.Point> points =
                HistoryStore.readSince(this, now - TempChartView.WINDOW_MS);
        chartView.setData(points, now);

        if (points.isEmpty()) {
            statsView.setText("当前 " + info.tempText() + "，暂无历史数据");
        } else {
            float min = Float.MAX_VALUE;
            float max = -Float.MAX_VALUE;
            double sum = 0;
            for (HistoryStore.Point p : points) {
                min = Math.min(min, p.tempC);
                max = Math.max(max, p.tempC);
                sum += p.tempC;
            }
            float avg = (float) (sum / points.size());
            statsView.setText(String.format(Locale.US,
                    "当前 %s\n最高 %.1f°C · 最低 %.1f°C · 平均 %.1f°C（共 %d 个采样点）",
                    info.tempText(), max, min, avg, points.size()));
        }

        String note = "橙色虚线 35°C、红色虚线 40°C；折线颜色随温度变"
                + "（绿 <35、橙 35–39.9、红 ≥40）。手指在图上滑动可查看"
                + "某一时刻的温度。\n"
                + "记录密度：实时刷新开时每 15 秒一个点，不开时约每 5 分钟"
                + "一个点，打开 App 时也会记录。";
        if (points.size() < 2) {
            note += "\n数据积累中：刚开始记录时曲线点很少，过一会儿再来看"
                    + "会更完整。";
        }
        note += "\n没有采样点的时段（App 被系统杀掉、强制停止、重启后未"
                + "打开 App 等）曲线会断开，不会用假数据连线。";
        noteView.setText(note);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
