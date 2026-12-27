# 电池温度（Android APK + 桌面小组件）

纯 Java、无 AndroidX、无网络权限、无广告、无数据收集。
包名 `com.apple.batterytemp`，minSdk 26，target/compile SDK 34。

## 功能
- 主界面：电池温度大字（°C，一位小数，`ACTION_BATTERY_CHANGED` 的
  `EXTRA_TEMPERATURE/10`）、电量%、充电状态、充电/放电功率、电流、
  电压、电池健康、更新时间，打开时每 2 秒刷新；
  <35°C 绿、35–39.9°C 橙、≥40°C 红。
- 功率（v1.1 新增）：`BATTERY_PROPERTY_CURRENT_NOW`（不支持时退
  `CURRENT_AVERAGE`，仍不支持显示「功率 -- W」）× `EXTRA_VOLTAGE`。
  各厂商电流单位（µA/mA）与符号不统一：取绝对值，|raw|≥10000 按 µA、
  否则按 mA 换算；充/放电标签以电池状态/plugged 为准。
  主界面、小组件、常驻通知三处均显示，主界面另显示电流 mA 便于核对。
- 桌面小组件（约 4×2，可缩放）：温度、功率、电量、充电状态、更新时间，
  点击打开 App；添加时即读取当前数据，不依赖服务。
- 「开启实时刷新」：前台服务（specialUse 类型）+ 常驻通知，
  每 15 秒更新小组件与通知，可停止。Android 13+ 会申请通知权限，
  拒绝时小组件仍刷新、仅通知不显示。
- 实时刷新关闭时（v1.1 新增）：AlarmManager 不精确闹钟
  （`setInexactRepeating`，非唤醒型，无精确闹钟权限）约每 5 分钟
  更新小组件；小组件添加/App 打开/服务停止时确保排上，全部移除时取消。
  息屏、doze、省电模式下系统可能延后，属系统限制，不保证准时。

- 历史温度曲线（v1.2 新增）：主界面「查看 4 小时温度曲线」打开独立页，
  纯自绘 View 显示过去 4 小时折线（X 轴每小时刻度、Y 轴自动范围、
  35/40°C 虚线参考线、折线绿/橙/红分段着色、当前/最高/最低/平均），
  手指滑动可查看某时刻温度。采样存 App 私有目录 `history.csv`
  （时间戳,温度,电量,功率），保留 48 小时自动清理；采样时机：实时
  服务每 15 秒、5 分钟闹钟（无小组件也记）、App 前台打开时
  （10 秒内去重）。超过 15 分钟无采样视为断档，曲线断开不连假线。
  限制：App 被杀/强制停止/重启后未打开 App 期间无采样，曲线有断档；
  无新增权限（无 BOOT_COMPLETED，靠小组件 onUpdate/App 打开恢复闹钟）。

## 版本
- v1.3（versionCode 4）：支持横竖屏自由切换（移除竖屏锁定，平板可用）；
  横屏下主界面间距更紧凑、内容限宽居中，历史曲线高度随屏幕自适应。
  与旧版同一 debug 签名，可覆盖安装保留小组件与数据。
- v1.2（versionCode 3）：新增 4 小时历史温度曲线与采样存储。
  与旧版同一 debug 签名，可覆盖安装保留小组件与数据。
- v1.1（versionCode 2）：新增充电/放电功率显示；实时刷新关时小组件
  约 5 分钟更新。与 v1.0 同一 debug 签名，可覆盖安装保留小组件。
- v1.0（versionCode 1）：温度 App + 小组件 + 15 秒实时刷新。

## 构建方法（手动链，无 Gradle）
需要 JDK 17 和 Android SDK（build-tools 34.0.0、platforms;android-34）：

```bash
# 安装 SDK 组件（示例）
mkdir -p /tmp/android-sdk/cmdline-tools
unzip commandlinetools-linux-*.zip -d /tmp/android-sdk/cmdline-tools
mv /tmp/android-sdk/cmdline-tools/cmdline-tools /tmp/android-sdk/cmdline-tools/latest
yes | /tmp/android-sdk/cmdline-tools/latest/bin/sdkmanager \
  --sdk_root=/tmp/android-sdk --licenses
/tmp/android-sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=/tmp/android-sdk \
  "build-tools;34.0.0" "platforms;android-34"

# 构建（aapt2 + javac + d8 + zipalign + apksigner，debug 签名）
ANDROID_SDK=/tmp/android-sdk ./build.sh ./battery-temp.apk
```

## 安装（vivo）
1. 把 `battery-temp.apk` 传到手机并打开安装；如提示，允许该来源
   「安装未知应用」。
2. 打开 App 授予通知权限（可选，拒绝不影响小组件刷新）。
3. 长按桌面空白处 → 小组件 → 电池温度，拖到桌面。
4. 点 App 内「开启实时刷新」后小组件每 15 秒更新；不开时约每
   5 分钟更新（息屏/省电时系统可能延后）。
   建议在系统设置中允许自启动、关闭电池优化，避免服务被杀。

注：APK 为 debug 签名，仅供侧载。自己构建时 `build.sh` 会在本地生成
`debug.keystore`（已加入 .gitignore，不要提交到仓库）；不同签名构建的
APK 不能互相覆盖安装，需先卸载旧版。

## 许可证
MIT，见 [LICENSE](LICENSE)。
