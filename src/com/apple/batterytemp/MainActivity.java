package com.apple.batterytemp;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 42;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView tempView;
    private TextView adviceView;
    private TextView detailView;
    private Button toggleButton;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            handler.postDelayed(this, 2000L);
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
        // Make sure the ~5-minute widget alarm is armed (realtime-off mode).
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
        // Landscape (e.g. tablet) is short and wide: tighten spacing and
        // shrink the big temperature text so the buttons stay reachable;
        // the ScrollView still lets everything scroll if it does not fit.
        boolean landscape = getResources().getDisplayMetrics().widthPixels
                > getResources().getDisplayMetrics().heightPixels;
        int pad = dp(landscape ? 16 : 24);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("电池温度");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(33, 33, 33));
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        tempView = new TextView(this);
        tempView.setText("--.-°C");
        tempView.setTextSize(landscape ? 56 : 72);
        tempView.setTypeface(Typeface.DEFAULT_BOLD);
        tempView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tempParams = matchWrap();
        tempParams.topMargin = dp(landscape ? 12 : 24);
        root.addView(tempView, tempParams);

        adviceView = new TextView(this);
        adviceView.setTextSize(17);
        adviceView.setGravity(Gravity.CENTER);
        root.addView(adviceView, matchWrap());

        detailView = new TextView(this);
        detailView.setTextSize(16);
        detailView.setTextColor(Color.rgb(66, 66, 66));
        detailView.setLineSpacing(0, 1.5f);
        LinearLayout.LayoutParams detailParams = matchWrap();
        detailParams.topMargin = dp(landscape ? 16 : 28);
        root.addView(detailView, detailParams);

        Button historyButton = new Button(this);
        historyButton.setText("查看 4 小时温度曲线");
        historyButton.setTextSize(16);
        historyButton.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                startActivity(new Intent(MainActivity.this, HistoryActivity.class));
            }
        });
        LinearLayout.LayoutParams historyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        historyParams.topMargin = dp(landscape ? 20 : 32);
        root.addView(historyButton, historyParams);

        toggleButton = new Button(this);
        toggleButton.setTextSize(16);
        toggleButton.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                toggleService();
            }
        });
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        btnParams.topMargin = dp(12);
        root.addView(toggleButton, btnParams);

        TextView hint = new TextView(this);
        hint.setText("开启实时刷新后，桌面小组件和常驻通知每 15 秒更新一次；"
                + "不开时小组件约每 5 分钟更新一次（息屏/省电时系统可能延后）。\n"
                + "添加小组件：长按桌面空白处 → 小组件 → 电池温度。\n"
                + "温度历史：实时开每 15 秒记录一个点，不开约每 5 分钟一个点，"
                + "点上方按钮看过去 4 小时曲线。\n"
                + "为避免被系统杀掉，建议在系统设置中允许本应用自启动并关闭电池优化。");
        hint.setTextSize(13);
        hint.setTextColor(Color.rgb(117, 117, 117));
        LinearLayout.LayoutParams hintParams = matchWrap();
        hintParams.topMargin = dp(landscape ? 14 : 20);
        root.addView(hint, hintParams);

        // On wide screens (tablet landscape) cap the content width and
        // centre it instead of stretching edge to edge / hugging a corner.
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int contentWidth = Math.min(screenWidth, dp(640));
        FrameLayout container = new FrameLayout(this);
        container.addView(root, new FrameLayout.LayoutParams(
                contentWidth, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(container);
        return scroll;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void refreshUi() {
        BatteryInfo info = BatteryInfo.read(this);
        // History sample; deduped to >=10s apart inside HistoryStore.
        HistoryStore.record(this, info);
        tempView.setText(info.tempText());
        tempView.setTextColor(info.tempColor());
        adviceView.setText(info.adviceText());
        adviceView.setTextColor(info.tempColor());
        detailView.setText(
                "电量：" + info.percentText() + "\n"
                + "充电状态：" + info.statusText() + "\n"
                + info.powerText() + "\n"
                + "电流：" + info.currentText() + "\n"
                + "电压：" + info.voltageText() + "\n"
                + "电池健康：" + info.healthText() + "\n"
                + "更新时间：" + info.timeText());
        toggleButton.setText(TempService.running ? "停止实时刷新" : "开启实时刷新");
        BatteryWidgetProvider.updateAll(this);
    }

    private void toggleService() {
        if (TempService.running) {
            stopService(new Intent(this, TempService.class));
            Toast.makeText(this, "已停止实时刷新（小组件约每 5 分钟更新）",
                    Toast.LENGTH_SHORT).show();
            handler.postDelayed(new Runnable() {
                @Override public void run() { refreshUi(); }
            }, 300L);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            // Ask, but start anyway: without the permission the service and
            // widget still refresh, only the notification stays hidden.
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
        startForegroundService(new Intent(this, TempService.class));
        Toast.makeText(this, "已开启实时刷新（每 15 秒更新小组件）",
                Toast.LENGTH_SHORT).show();
        handler.postDelayed(new Runnable() {
                @Override public void run() { refreshUi(); }
            }, 300L);
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS
                && (grantResults.length == 0
                        || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this,
                    "未授予通知权限：小组件仍会刷新，但常驻通知不会显示",
                    Toast.LENGTH_LONG).show();
        }
    }
}
