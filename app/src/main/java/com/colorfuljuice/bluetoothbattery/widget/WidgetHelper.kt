package com.colorfuljuice.bluetoothbattery.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.colorfuljuice.bluetoothbattery.R
import com.colorfuljuice.bluetoothbattery.utils.DeviceType
import com.colorfuljuice.bluetoothbattery.utils.SystemBatteryInfo

object WidgetHelper {
    private const val TAG = "WidgetHelper"
    private const val PREFS_NAME = "widget_prefs"
    private const val CACHE_PREFS_NAME = "widget_battery_cache"

    /**
     * Widget 卡片上"手动刷新"按钮触发的自定义广播。
     * WidgetProvider 在 onReceive 里捕获这个 action 后重新读缓存并 updateAppWidget,
     * 不打开 App、不连 BLE,完全本地刷新。
     */
    const val ACTION_REFRESH_NOW = "com.colorfuljuice.bluetoothbattery.WIDGET_REFRESH_NOW"

    /**
     * App 侧触发的全量刷新广播,会同时触发三个 WidgetProvider 重绘。
     */
    const val ACTION_APP_REFRESH = "com.colorfuljuice.bluetoothbattery.WIDGET_APP_REFRESH"

    /**
     * 定时闹钟触发的周期刷新(WidgetTickReceiver)。
     * 与 [ACTION_REFRESH_NOW] 的区别:tick 强制读系统,但"数值没变就跳过 updateAppWidget",
     * 避免每分钟无谓地重绘桌面。
     */
    const val ACTION_WIDGET_TICK = "com.colorfuljuice.bluetoothbattery.WIDGET_WIDGET_TICK"

    /**
     * 附在刷新 intent 上的"显示内容没变就跳过重绘"开关,由 [refreshAllWidgets] 写入。
     * Provider 缺省按各自语义决定(tick / App 同步默认跳过,手动刷新不跳过)。
     */
    const val EXTRA_SKIP_UNCHANGED = "skip_unchanged"

    /**
     * App 侧写入的电量缓存的有效期。
     * 超过这个时间就认为缓存已经"冻住"了(典型场景:App 进程被回收,不再有人写缓存),
     * 此时 widget 不再无条件信任缓存,而是自己反射去读系统蓝牙缓存。
     */
    private const val CACHE_TTL_MS = 5 * 60 * 1000L

    /** 小组件莫奈取色开关(存在 widget_prefs 里,widget 进程可同步读取)。默认开启。 */
    private const val KEY_DYNAMIC_COLOR = "widget_dynamic_color"

    fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun getCachePrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun saveDeviceAddress(context: Context, widgetId: Int, address: String?) {
        getPrefs(context).edit().putString("widget_$widgetId", address).apply()
    }

    fun getDeviceAddress(context: Context, widgetId: Int): String? {
        return getPrefs(context).getString("widget_$widgetId", null)
    }

    fun saveWidgetType(context: Context, widgetId: Int, type: String) {
        getPrefs(context).edit().putString("widget_type_$widgetId", type).apply()
    }

    fun removeWidgetConfig(context: Context, widgetId: Int) {
        // 2x2 双设备 widget 用的是 widget_<id>_1 / widget_<id>_2,也要一并清掉
        getPrefs(context).edit()
            .remove("widget_$widgetId")
            .remove("widget_${widgetId}_1")
            .remove("widget_${widgetId}_2")
            .remove("widget_type_$widgetId")
            .remove(renderSignatureKey("1x3", widgetId))
            .remove(renderSignatureKey("2x2_single", widgetId))
            .remove(renderSignatureKey("2x2_dual", widgetId))
            .apply()
    }

    // ----- 渲染签名 -----
    // 周期 tick 时如果显示内容一点没变,就跳过 updateAppWidget:
    // 省电、也避免桌面因为"内容相同"的 RemoteViews 反复重排。
    // 注意只在 tick / app 主动同步时使用;系统触发的 onUpdate 必须无条件渲染,
    // 否则桌面进程重启后可能一直停留在 initialLayout。

    private fun renderSignatureKey(scope: String, widgetId: Int) = "render_sig_${scope}_$widgetId"

    fun getRenderSignature(context: Context, scope: String, widgetId: Int): String? {
        return getPrefs(context).getString(renderSignatureKey(scope, widgetId), null)
    }

    fun setRenderSignature(context: Context, scope: String, widgetId: Int, signature: String) {
        // commit:tick 进程随时可能被冻结,apply 的异步写可能丢
        getPrefs(context).edit().putString(renderSignatureKey(scope, widgetId), signature).commit()
    }

    // ----- 跨进程电量缓存 -----
    // 桌面 widget 在自己的进程里无法直接读 BluetoothBatteryService 的 StateFlow,
    // 所以 Service 在电量变化时把最新值写到这里;Widget 读取时优先从这里拿,
    // fallback 到反射读 Android 系统蓝牙缓存。
    // 同时记录更新时间戳,可在 UI 上提示"数据可能过期"。

    /**
     * 把单条 (address -> level + charging) 写入缓存。如果 level == null 表示不可用,缓存为 -1。
     * [chargingKnown]=false 表示这个充电状态只是占位值(反射没读到),此时保留缓存里的旧值,
     * 避免把 GATT 读到的"充电中"冲掉。
     */
    /**
     * 把单条 (address -> level + charging) 写入缓存。如果 level == null 表示不可用,缓存为 -1。
     * [chargingKnown]=false 表示这个充电状态只是占位值(反射没读到),此时保留缓存里的旧值,
     * 避免把 GATT 读到的"充电中"冲掉。
     *
     * 充电态在缓存里存成**三态**:一个 boolean "charging" 加一个 boolean "known"。
     * 只有 boolean 的话,"未知"和"确定没在充电"就分不出来了,Widget 会把
     * "还不知道"当成"没充电",把充电中的设备画成普通状态。
     */
    fun saveBatteryToCache(
        context: Context,
        address: String,
        level: Int?,
        isCharging: Boolean,
        chargingKnown: Boolean = true,
        left: Int? = null,
        right: Int? = null,
        case: Int? = null
    ) {
        val cachePrefs = getCachePrefs(context)
        val safe = level ?: -1
        val charging = if (chargingKnown) isCharging else cachePrefs.getBoolean("charging_$address", false)
        // 充电态"已知"与否:只有真读到充电特征/反射、或从电量涨跌推断出来,
        // 才算已知;占位值不改变原有的 known 位。
        val known = if (chargingKnown) true else cachePrefs.getBoolean("charging_known_$address", false)
        // 值完全没变就跳过 commit:心跳每 60 秒都会打到这里,
        // 一次 commit 是一次同步落盘,没必要为"没变化"反复 fsync。
        // 时间戳不更新也无妨:缓存变"过期"后读取路径会自己反射重读,结果一样。
        val subChanged = (left != null && cachePrefs.getInt("bat_left_$address", -1) != left) ||
                (right != null && cachePrefs.getInt("bat_right_$address", -1) != right) ||
                (case != null && cachePrefs.getInt("bat_case_$address", -1) != case)
        if (!subChanged && cachePrefs.getInt("bat_$address", -2) == safe &&
            cachePrefs.getBoolean("charging_$address", false) == charging &&
            cachePrefs.getBoolean("charging_known_$address", false) == known
        ) return

        // commit 而非 apply:widget 经常被系统拉起到新进程里读这份缓存,
        // apply 只是排队异步落盘,进程被回收时那次写入可能根本没落地。
        val editor = cachePrefs.edit()
            .putInt("bat_$address", safe)
            .putBoolean("charging_$address", charging)
            .putBoolean("charging_known_$address", known)
            .putLong("bat_${address}_ts", System.currentTimeMillis())
        // 子电量(左右耳/仓)只在真读到值时才更新,不用 null 冲掉已有数据
        left?.let { editor.putInt("bat_left_$address", it) }
        right?.let { editor.putInt("bat_right_$address", it) }
        case?.let { editor.putInt("bat_case_$address", it) }
        editor.commit()
    }

    /** 读缓存的左右耳/仓电量;无记录返回 null。 */
    fun getCachedSubBatteries(context: Context, address: String): Triple<Int?, Int?, Int?> {
        val prefs = getCachePrefs(context)
        fun read(key: String): Int? = prefs.getInt(key, -1).takeIf { it in 0..100 }
        return Triple(read("bat_left_$address"), read("bat_right_$address"), read("bat_case_$address"))
    }

    /** 批量写入,在 WidgetHelper 内统一打批,避免频繁 commit。充电态未知时保留缓存旧值。 */
    /**
     * 批量写入,在 WidgetHelper 内统一打批,避免频繁 commit。充电态未知时保留缓存旧值。
     *
     * 电量同样遵循"读到才写"的原则:某个设备这一轮没读到电量(level == null)时,
     * **不能**用 -1 把缓存里已有的正确值冲掉 —— 否则 App 一次前台刷新,
     * 就能把 widget 上原本正常的数字变成"?"。
     */
    fun saveBatterySnapshotToCache(
        context: Context,
        devices: List<com.colorfuljuice.bluetoothbattery.utils.BluetoothDeviceWithBattery>
    ) {
        if (devices.isEmpty()) return
        val cachePrefs = getCachePrefs(context)
        val editor = cachePrefs.edit()
        val now = System.currentTimeMillis()
        for (device in devices) {
            val address = device.address
            val charging = if (device.chargingKnown) device.isCharging
                           else cachePrefs.getBoolean("charging_$address", false)
            val known = if (device.chargingKnown) true
                        else cachePrefs.getBoolean("charging_known_$address", false)
            // 这一轮没读到电量:保留缓存里的旧值(可能是 GATT 读到的),别用 -1 覆盖
            val cached = cachePrefs.getInt("bat_$address", -2)
            val level = device.batteryLevel ?: (if (cached in 0..100) cached else -1)
            editor.putInt("bat_$address", level)
            editor.putBoolean("charging_$address", charging)
            editor.putBoolean("charging_known_$address", known)
            editor.putLong("bat_${address}_ts", now)
            device.batteryLeft?.let { editor.putInt("bat_left_$address", it) }
            device.batteryRight?.let { editor.putInt("bat_right_$address", it) }
            device.batteryCase?.let { editor.putInt("bat_case_$address", it) }
        }
        editor.commit()
    }

    /** 读缓存。返回 null 表示没有任何记录。 */
    fun getCachedBatteryLevel(context: Context, address: String): Int? {
        if (!getCachePrefs(context).contains("bat_$address")) return null
        val v = getCachePrefs(context).getInt("bat_$address", -1)
        return if (v < 0) null else v
    }

    /**
     * 缓存里的充电态是否**已知**。
     *
     * 只有一个 boolean 时,"未知"和"确定没在充电"无法区分,
     * widget 会把"还不知道"画成"没充电"。用单独的 known 位把两者分开。
     */
    fun getCachedChargingKnown(context: Context, address: String): Boolean {
        return getCachePrefs(context).getBoolean("charging_known_$address", false)
    }

    fun getCachedCharging(context: Context, address: String): Boolean {
        return getCachePrefs(context).getBoolean("charging_$address", false)
    }

    fun getCachedBatteryTimestamp(context: Context, address: String): Long {
        return getCachePrefs(context).getLong("bat_${address}_ts", 0L)
    }

    /**
     * 主动让三个 WidgetProvider 全部重绘一次。
     *
     * 这里直接实例化 provider 并调用 [AppWidgetProvider.onReceive],而不是 sendBroadcast:
     * App 进程本来就在运行,走广播要经过系统队列(后台/冻结进程时还会被延后或合并),
     * 直接调用是同步的,点了就立刻画。
     *
     * @param force true = 跳过缓存新鲜度判断,强制读系统蓝牙缓存(tick / 手动刷新语义);
     *              false = 信任 App 刚写进去的电量缓存(App 主动同步语义)。
     * @param skipUnchanged true = 显示内容一点没变就跳过 updateAppWidget(省电);
     *                      false = 无条件重绘(用于重启/升级后强制回写)。
     */
    fun refreshAllWidgets(context: Context, force: Boolean = false, skipUnchanged: Boolean = true) {
        val action = if (force) ACTION_WIDGET_TICK else ACTION_APP_REFRESH
        val intent = Intent().setAction(action).putExtra(EXTRA_SKIP_UNCHANGED, skipUnchanged)
        val providers = listOf(Widget1x3(), Widget2x2Single(), Widget2x2Dual())
        for (provider in providers) {
            try {
                provider.onReceive(context, intent)
            } catch (e: Exception) {
                Log.e(TAG, "refreshAllWidgets failed for ${provider.javaClass.simpleName}", e)
            }
        }
        Log.d(TAG, "refreshAllWidgets: rendered 3 providers (force=$force, skip=$skipUnchanged)")
    }

    fun updateWidgetById(context: Context, widgetId: Int, mode: String) {
        val provider = when (mode) {
            "2x2_dual" -> Widget2x2Dual()
            "2x2_single" -> Widget2x2Single()
            else -> Widget1x3()
        }
        try {
            provider.onReceive(
                context,
                Intent().setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(widgetId))
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update widget $widgetId", e)
        }
        // 配置/换设备后把心跳闹钟补上(闹钟是跨重启自续的,重复排一次无害)
        WidgetRefreshScheduler.scheduleNext(context)
    }

    /** 当前桌面上是否还有本应用的任意一个 widget。 */
    fun hasAnyWidget(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return providerClasses(context).any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
    }

    /** 所有已配置 widget 绑定的设备地址(去重)。 */
    fun getWidgetAddresses(context: Context): List<String> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        val prefs = getPrefs(context)
        val result = linkedSetOf<String>()
        for (cls in providerClasses(context)) {
            for (id in manager.getAppWidgetIds(ComponentName(context, cls))) {
                getDeviceAddress(context, id)?.takeIf { it.isNotBlank() }?.let { result.add(it) }
                prefs.getString("widget_${id}_1", null)?.takeIf { it.isNotBlank() }?.let { result.add(it) }
                prefs.getString("widget_${id}_2", null)?.takeIf { it.isNotBlank() }?.let { result.add(it) }
            }
        }
        return result.toList()
    }

    private fun providerClasses(context: Context): List<Class<*>> = listOf(
        Widget1x3::class.java,
        Widget2x2Single::class.java,
        Widget2x2Dual::class.java
    )

    @SuppressLint("MissingPermission")
    fun findDeviceByName(context: Context, address: String): BluetoothDevice? {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter ?: return null
        return try {
            adapter.getRemoteDevice(address)
        } catch (e: Exception) {
            Log.e(TAG, "Error finding device $address", e)
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun getDeviceName(context: Context, address: String): String {
        val device = findDeviceByName(context, address) ?: return "Unknown"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                device.alias ?: device.name ?: "Unknown"
            } else {
                device.name ?: "Unknown"
            }
        } catch (e: Exception) {
            "Unknown"
        }
    }

    /**
     * 读电量+充电状态,优先级:
     *  1) App 侧写入的缓存,且未超过 [CACHE_TTL_MS](说明 App 还在正常喂数据);
     *  2) 自己反射读系统蓝牙缓存 —— 这一步不需要 App 进程存活、不需要建立 BLE 连接,
     *     是"App 没打开 / 进程被回收后 widget 仍能拿到新数据"的关键;
     *  3) 系统也读不到时,才退回旧缓存(至少还能显示上次的值)。
     *
     * @param forceSystem 跳过第 1 步,直接读系统。手动刷新按钮和周期 tick 必须走这条路:
     *                    否则 App 被"墓碑"冻住后的 5 分钟里缓存仍然"新鲜",
     *                    点刷新拿到的还是旧值 —— 表现就是"点了没反应"。
     */
    @SuppressLint("MissingPermission")
    @JvmOverloads
    fun getBatteryInfo(context: Context, address: String, forceSystem: Boolean = false): SystemBatteryInfo? {
        val cached = getCachedBatteryLevel(context, address)
        val isFresh = System.currentTimeMillis() - getCachedBatteryTimestamp(context, address) < CACHE_TTL_MS

        if (!forceSystem && cached != null && isFresh) {
            return SystemBatteryInfo(cached, getCachedCharging(context, address), getCachedChargingKnown(context, address))
        }

        readSystemBattery(context, address)?.let { live ->
            // 反射拿不到充电态时保留缓存旧值(可能是 GATT 读到的"充电中")
            var charging = if (live.chargingKnown) live.isCharging else getCachedCharging(context, address)
            var chargingKnown = live.chargingKnown || getCachedChargingKnown(context, address)
            // 充电态从未真正读到过时,用电量涨跌推断:涨=充电中,跌=未充电。
            // 手写笔等外设不暴露任何充电特征,这是它们唯一的充电检测途径;
            // 上下涨落是电量报告的物理约束,推断可靠,且之后电量的真实读数(特征/反射)随时可以纠正。
            if (!chargingKnown && cached != null && live.level != cached) {
                charging = live.level > cached
                chargingKnown = true
            }
            // 充电态仍然未知时,不能把 known 硬写成 true —— 那会把"占位 false"固化成"确定没充电"
            saveBatteryToCache(context, address, live.level, charging, chargingKnown = chargingKnown)
            return SystemBatteryInfo(live.level, charging, chargingKnown)
        }

        return cached?.let {
            SystemBatteryInfo(it, getCachedCharging(context, address), getCachedChargingKnown(context, address))
        }
    }

    /** 反射读系统蓝牙缓存里的电量与充电状态(隐藏 API,失败返回 null)。 */
    @SuppressLint("MissingPermission")
    private fun readSystemBattery(context: Context, address: String): SystemBatteryInfo? {
        val device = findDeviceByName(context, address) ?: return null
        var level: Int? = null
        var charging = false
        var chargingKnown = false
        try {
            val method = device.javaClass.getMethod("getBatteryLevel")
            val l = method.invoke(device) as? Int
            if (l != null && l in 0..100) level = l
        } catch (_: Exception) {}
        try {
            val method = device.javaClass.getMethod("getIsCharging")
            val c = method.invoke(device) as? Boolean
            if (c != null) {
                charging = c
                chargingKnown = true
            }
        } catch (_: Exception) {}
        return level?.let { SystemBatteryInfo(it, charging, chargingKnown) }
    }

    /**
     * 反射读设备的系统级连接状态(与 Service.isDeviceCurrentlyConnected 同一招)。
     * widget 渲染连接状态小圆点用;反射失败按"未连接"处理 —— 系统缓存还在、
     * 设备实际已离开的场景远多于反射失效的场景。
     */
    @SuppressLint("MissingPermission")
    fun isDeviceConnected(context: Context, address: String): Boolean {
        val device = findDeviceByName(context, address) ?: return false
        return try {
            device.javaClass.getMethod("isConnected").invoke(device) as? Boolean ?: false
        } catch (_: Exception) {
            false
        }
    }

    /** 连接状态圆点颜色:绿 = 已连接,灰 = 未连接。 */
    fun getConnDotColor(connected: Boolean): Int =
        if (connected) 0xFF4CAF50.toInt() else 0xFFBDBDBD.toInt()

    @SuppressLint("MissingPermission")
    fun getDeviceType(context: Context, address: String): DeviceType {
        val device = findDeviceByName(context, address) ?: return DeviceType.OTHER
        val nameLower = try { device.name?.lowercase() ?: "" } catch (_: Exception) { "" }
        if (nameLower.contains("pen") || nameLower.contains("stylus") || nameLower.contains("pencil"))
            return DeviceType.PEN
        if (nameLower.contains("mouse") || nameLower.contains("\u9f20\u6807"))
            return DeviceType.MOUSE
        if (nameLower.contains("keyboard") || nameLower.contains("\u952e\u76d8") ||
            nameLower.contains("keychron") || nameLower.contains("logitech k"))
            return DeviceType.KEYBOARD
        try {
            val clazz = device.bluetoothClass ?: return DeviceType.OTHER
            when (clazz.majorDeviceClass) {
                android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO -> return DeviceType.HEADPHONE
                android.bluetooth.BluetoothClass.Device.Major.COMPUTER -> {
                    val deviceClass = clazz.deviceClass
                    return when (deviceClass) {
                        android.bluetooth.BluetoothClass.Device.PERIPHERAL_KEYBOARD,
                        android.bluetooth.BluetoothClass.Device.PERIPHERAL_KEYBOARD_POINTING -> DeviceType.KEYBOARD
                        android.bluetooth.BluetoothClass.Device.PERIPHERAL_POINTING,
                        android.bluetooth.BluetoothClass.Device.PERIPHERAL_NON_KEYBOARD_NON_POINTING -> DeviceType.MOUSE
                        else -> DeviceType.KEYBOARD
                    }
                }
            }
        } catch (_: Exception) {}
        return DeviceType.OTHER
    }

    fun getDeviceTypeIconRes(type: DeviceType): Int {
        return when (type) {
            DeviceType.HEADPHONE -> R.drawable.ic_device_headphone
            DeviceType.PEN -> R.drawable.ic_device_pen
            DeviceType.KEYBOARD -> R.drawable.ic_device_keyboard
            DeviceType.MOUSE -> R.drawable.ic_device_mouse
            DeviceType.OTHER -> R.drawable.ic_device_other
        }
    }

    // ----- 莫奈取色(Material You 动态配色)-----
    //
    // 思路:能交给桌面进程解析的颜色,一律用"资源 id"下发(卡片背景、文字、刷新图标、
    // 分隔线、电量圆环),这些资源在 values-v31 / values-night-v31 里引用
    // @android:color/system_*,桌面按自己当前的壁纸色板 + 深浅色去解析,
    // 换壁纸、切深色时桌面直接重新取色,不用等 App 重绘。
    //
    // 电量条是 App 侧画好的 Bitmap,只能在 App 进程里解析颜色(闪电图标在 API 31+ 已改用
    // setImageTintList 资源下发,随桌面即时切换);为此把"当前取到的颜色"写进渲染签名
    // ([themeSignature]),下一次心跳发现配色变了就会重绘,不会一直停在旧颜色。

    /** 系统是否支持莫奈取色(Android 12 / API 31 起才有 system_* 动态色板)。 */
    fun isDynamicColorSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** 小组件当前是否使用莫奈取色:系统支持 且 用户没关。 */
    fun isDynamicColorEnabled(context: Context): Boolean =
        isDynamicColorSupported() && getPrefs(context).getBoolean(KEY_DYNAMIC_COLOR, true)

    /** 写入开关(commit:紧接着就要重绘 widget,必须同步落盘)。 */
    fun setDynamicColorEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).commit()
    }

    private fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

    /**
     * 参与渲染签名的配色指纹:开关、深浅色、以及 App 进程里实际取到的强调色。
     * 换壁纸 / 切深色 / 切开关后指纹变化,心跳就不会因为"电量没变"而跳过重绘。
     */
    fun themeSignature(context: Context): String {
        val night = isNightMode(context)
        if (!isDynamicColorEnabled(context)) return "static|$night"
        val accent = ContextCompat.getColor(context, R.color.widget_dyn_level_high)
        val charging = ContextCompat.getColor(context, R.color.widget_dyn_charging)
        val track = ContextCompat.getColor(context, R.color.widget_dyn_track)
        return "dyn|$night|${Integer.toHexString(accent)}|${Integer.toHexString(charging)}|${Integer.toHexString(track)}"
    }

    /** 用颜色资源设置文字颜色:API 31+ 交给桌面解析(随壁纸/深浅色实时变化),低版本退回 int。 */
    private fun setTextColorRes(context: Context, views: RemoteViews, viewId: Int, colorRes: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(viewId, "setTextColor", colorRes)
        } else {
            views.setTextColor(viewId, ContextCompat.getColor(context, colorRes))
        }
    }

    /**
     * 莫奈模式下替换卡片的"静态"配色:背景、刷新图标、次要文字、分隔线。
     * 关闭莫奈取色(或系统低于 Android 12)时什么都不做,保持布局里原来的颜色。
     *
     * 必须在设置电量文字颜色**之前**调用:RemoteViews 的动作按顺序执行,
     * 后面 [setBatteryTextColor] 会覆盖这里给百分比设置的默认色。
     */
    fun applyDynamicTheme(
        context: Context,
        views: RemoteViews,
        rootId: Int,
        secondaryTextIds: IntArray = IntArray(0),
        tertiaryTextIds: IntArray = IntArray(0),
        dividerIds: IntArray = IntArray(0)
    ) {
        if (!isDynamicColorEnabled(context)) return
        views.setInt(rootId, "setBackgroundResource", R.drawable.widget_card_bg_dynamic)
        views.setImageViewResource(R.id.widget_refresh_btn, R.drawable.ic_widget_refresh_dynamic)
        for (id in secondaryTextIds) setTextColorRes(context, views, id, R.color.widget_dyn_text_secondary)
        for (id in tertiaryTextIds) setTextColorRes(context, views, id, R.color.widget_dyn_text_tertiary)
        for (id in dividerIds) views.setInt(id, "setBackgroundResource", R.color.widget_dyn_divider)
    }

    /** 电量百分比文字的颜色资源(莫奈模式):充电=tertiary,高电量=primary,中/低保持琥珀/红。 */
    private fun getBatteryColorRes(level: Int?, isCharging: Boolean): Int = when {
        isCharging -> R.color.widget_dyn_charging
        level == null -> R.color.widget_dyn_unknown
        level > 60 -> R.color.widget_dyn_level_high
        level > 20 -> R.color.widget_level_medium
        else -> R.color.widget_level_low
    }

    /** 设置电量百分比文字颜色。莫奈模式走颜色资源(桌面实时取色),否则沿用原来的固定色。 */
    fun setBatteryTextColor(context: Context, views: RemoteViews, viewId: Int, level: Int?, isCharging: Boolean) {
        if (isDynamicColorEnabled(context)) {
            setTextColorRes(context, views, viewId, getBatteryColorRes(level, isCharging))
        } else {
            views.setTextColor(viewId, getBatteryColor(context, level, isCharging))
        }
    }

    /** 2x2 单设备的电量圆环 drawable,莫奈模式下换成引用动态色板的版本。 */
    fun getRingRes(context: Context, level: Int?, isCharging: Boolean): Int {
        val dynamic = isDynamicColorEnabled(context)
        return when {
            isCharging -> if (dynamic) R.drawable.widget_ring_dyn_charging else R.drawable.widget_ring_battery_charging
            level == null -> if (dynamic) R.drawable.widget_ring_dyn_unknown else R.drawable.widget_ring_battery_unknown
            level <= 20 -> if (dynamic) R.drawable.widget_ring_dyn_low else R.drawable.widget_ring_battery_low
            level <= 50 -> if (dynamic) R.drawable.widget_ring_dyn_medium else R.drawable.widget_ring_battery_medium
            else -> if (dynamic) R.drawable.widget_ring_dyn_high else R.drawable.widget_ring_battery_high
        }
    }

    /** 电量条底槽颜色(莫奈模式用 accent1 浅色调,否则原来的浅灰)。 */
    private fun getBarTrackColor(context: Context, default: Int): Int =
        if (isDynamicColorEnabled(context)) ContextCompat.getColor(context, R.color.widget_dyn_track) else default

    /**
     * 充电时统一的强调色(随系统深/浅色主题自动切换)。
     *
     * 这里以前是写死的白色:深色主题下白条很清晰,但浅色主题下 widget 卡片背景是
     * #F5F5F5,白条几乎和背景融成一片 —— 反而看不出"正在充电"。
     * 改成读颜色资源:浅色主题用深蓝 #FF1565C0(values/colors.xml),
     * 深色主题用亮蓝 #FF64B5F6(values-night/colors.xml),
     * 既能和电量档位色(绿/琥珀/红)区分开,浅色深色下都看得清。
     */
    fun getChargingColor(context: Context): Int =
        if (isDynamicColorEnabled(context)) ContextCompat.getColor(context, R.color.widget_dyn_charging)
        else ContextCompat.getColor(context, R.color.charging_accent)

    /**
     * 给闪电图标上色。莫奈模式 + Android 12+ 用 setImageTintList 下发颜色资源,
     * 由桌面按当前壁纸和深浅色解析,切深色时立即跟着变;其余情况沿用 setColorFilter(int)。
     */
    fun setChargingIconColor(context: Context, views: RemoteViews, viewId: Int) {
        if (isDynamicColorEnabled(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(viewId, "setImageTintList", R.color.widget_dyn_charging)
        } else {
            views.setInt(viewId, "setColorFilter", getChargingColor(context))
        }
    }

    /**
     * 电量显示颜色:充电中统一用充电强调色,否则按电量等级分色(绿/琥珀/红)。
     *
     * 充电时不再按电量等级分色,是为了避免"条是蓝的、数字是绿的、闪电是绿的"这种不统一。
     */
    fun getBatteryColor(context: Context, level: Int?, isCharging: Boolean = false): Int {
        if (isCharging) return getChargingColor(context)
        val dynamic = isDynamicColorEnabled(context)
        if (level == null) {
            return if (dynamic) ContextCompat.getColor(context, R.color.widget_dyn_unknown) else 0xFF9E9E9E.toInt()
        }
        return when {
            level > 60 -> if (dynamic) ContextCompat.getColor(context, R.color.widget_dyn_level_high) else 0xFF4CAF50.toInt()
            level > 20 -> 0xFFFFC107.toInt()
            else -> 0xFFF44336.toInt()
        }
    }

    fun setRemoteImageView(context: Context, views: RemoteViews, viewId: Int, drawableRes: Int) {
        val drawable = context.getDrawable(drawableRes) ?: return
        val bitmap = Bitmap.createBitmap(
            drawable.intrinsicWidth.coerceAtLeast(1),
            drawable.intrinsicHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        views.setImageViewBitmap(viewId, bitmap)
    }

    fun setBatteryBar(context: Context, views: RemoteViews, viewId: Int, progress: Int, level: Int?, isCharging: Boolean = false) {
        val density = context.resources.displayMetrics.density
        val widthPx = (300 * density).toInt()
        val heightPx = (6 * density).toInt()
        val color = getBatteryColor(context, level, isCharging)
        val bgColor = getBarTrackColor(context, 0xFFE0E0E0.toInt())
        val cornerRadius = 4 * density

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = bgColor
        }
        val bgRect = android.graphics.RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)

        val progressWidth = (widthPx * progress.coerceIn(0, 100) / 100f)
        if (progressWidth > 0f) {
            val fgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
            }
            val fgRect = android.graphics.RectF(0f, 0f, progressWidth, heightPx.toFloat())
            canvas.drawRoundRect(fgRect, cornerRadius, cornerRadius, fgPaint)
        }

        views.setImageViewBitmap(viewId, bitmap)
    }

    fun setBatteryBarSmall(context: Context, views: RemoteViews, viewId: Int, progress: Int, level: Int?, isCharging: Boolean = false) {
        val density = context.resources.displayMetrics.density
        val widthPx = (300 * density).toInt()
        val heightPx = (5 * density).toInt()
        val color = getBatteryColor(context, level, isCharging)
        val bgColor = getBarTrackColor(context, 0xFFE8E8E8.toInt())
        val cornerRadius = 2 * density

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = bgColor
        }
        val bgRect = android.graphics.RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)

        val progressWidth = (widthPx * progress.coerceIn(0, 100) / 100f)
        if (progressWidth > 0f) {
            val fgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
            }
            val fgRect = android.graphics.RectF(0f, 0f, progressWidth, heightPx.toFloat())
            canvas.drawRoundRect(fgRect, cornerRadius, cornerRadius, fgPaint)
        }

        views.setImageViewBitmap(viewId, bitmap)
    }
}
