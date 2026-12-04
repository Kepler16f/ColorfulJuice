# ColorfulJuice

一款简洁的 Android 蓝牙设备电量查看器，支持读取已配对蓝牙设备的电池电量。

## 功能

- 自动发现并列出已配对的蓝牙设备
- 支持 BLE Battery Service (0x180F) 读取电量
- 支持通过系统反射读取 HFP/A2DP 设备电量（适用于大部分蓝牙耳机、手环等）
- 支持读取耳机左右耳 / 充电盒的独立电量
- 充电状态识别：支持 0x2A1A / 0x2BED 充电特征，无特征设备用电量涨跌推断
- 连接超时可配置（3-30 秒）
- 电量自动刷新（关闭 / 30秒-10分钟）
- 设备管理：显示/隐藏指定设备
- 设备详情页：连接状态、充电状态、深度读取
- 低电量提醒通知（阈值可配置）
- 桌面小部件：1×3 电量条 / 2×2 单设备 / 2×2 双设备
- 应用内更新：检查 GitHub Release，应用内下载 APK 并调起系统安装器
- 多语言支持：简体中文 / 繁體中文 / English
- Material 3 设计风格，底部导航栏

## 系统要求

- Android 8.0 (API 26) 及以上
- 蓝牙 BLE 支持

## 下载

前往 [Releases](https://github.com/Kepler16f/ColorfulJuice/releases) 页面下载最新 APK。

## 技术栈

- Kotlin
- Jetpack Compose + Material 3
- Android BLE API
- DataStore Preferences
- Coroutines + Flow
- GitHub Actions CI/CD

## 构建

```bash
git clone https://github.com/Kepler16f/ColorfulJuice.git
cd ColorfulJuice
./gradlew assembleDebug
```

APK 输出路径：`app/build/outputs/apk/debug/app-debug.apk`

运行单元测试：

```bash
./gradlew test
```

## 项目结构

```
app/src/main/java/com/colorfuljuice/bluetoothbattery/
├── MainActivity.kt              # 主界面，权限管理
├── BluetoothBatteryViewModel.kt # ViewModel，状态管理
├── utils/
│   ├── BluetoothBatteryService.kt  # 蓝牙核心服务
│   ├── LowBatteryAlert.kt          # 低电量提醒通知
│   └── UpdateManager.kt            # 应用内更新：检查 / 下载 / 安装
├── ui/
│   ├── screens/
│   │   ├── DeviceListScreen.kt  # 设备列表页
│   │   ├── DeviceDetailScreen.kt # 设备详情页
│   │   └── SettingsScreen.kt    # 设置页
│   ├── components/
│   │   └── UpdateDialog.kt      # 更新进度 / 安装对话框
│   └── theme/                   # 主题配色
└── widget/                      # 桌面小部件（1×3、2×2 单/双设备）
```

## 设计说明

### 电量读取的三条路径

按可靠性降级：

1. **GATT 标准服务** —— `0x180F` Battery Service 的 `0x2A19` 电量特征，最准确。
2. **系统反射** —— `BluetoothDevice.getBatteryLevel()` / `getIsCharging()`（隐藏 API），
   读的是系统蓝牙栈缓存，不需要建立 BLE 连接，App 没打开时也能拿到值。
3. **兜底** —— 两者都拿不到时显示「未知」。

充电状态额外有两条补充路径：`0x2A1A` Battery Power State 和 `0x2BED` Battery Level Status；
对于只暴露电量、没有任何充电特征的设备（如手写笔），用电量涨跌推断充电状态。

### 充电状态的三态模型

充电状态不是简单的 `Boolean`，而是「已知充电 / 已知未充电 / 未知」三态。
原因是系统反射经常拿不到充电态，如果粗暴地写成 `false`，会把 GATT 辛苦读到的
「充电中」覆盖掉。三态会一路透传到 Widget 的缓存层。

### Widget 的跨进程刷新

桌面小部件运行在独立进程，读不到 App 的 StateFlow。方案是：

- App 把电量写入 SharedPreferences 缓存，Widget 按 TTL（5 分钟）判断新鲜度；
- 缓存过期时 Widget 自己反射读系统蓝牙缓存，不依赖 App 进程存活；
- 用「渲染签名」比对，内容没变就跳过 `updateAppWidget`，省电并减少桌面重排。

进程被系统冻结（墓碑）后，协程和 Handler 全部停摆，因此改用 AlarmManager 的
`setExactAndAllowWhileIdle` 闹钟每 60 秒把进程叫醒一次 —— 这是冻结场景下唯一可靠的节拍来源。

## License

MIT
