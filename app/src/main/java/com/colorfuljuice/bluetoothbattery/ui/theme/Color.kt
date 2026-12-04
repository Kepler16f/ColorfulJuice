package com.colorfuljuice.bluetoothbattery.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

val BatteryHigh = Color(0xFF4CAF50)
val BatteryMedium = Color(0xFFFFC107)
val BatteryLow = Color(0xFFF44336)
val BatteryUnknown = Color(0xFF9E9E9E)

val ConnectedGreen = Color(0xFF4CAF50)
val ChargingGreen = Color(0xFF4CAF50)
val ErrorRed = Color(0xFFF44336)

/**
 * 充电强调色(浅色主题)。
 *
 * 之前充电时电量条/数字/闪电标志统一用白色,在浅色主题下(卡片是白/浅灰)
 * 白条几乎和背景融为一体 —— 反而"看不出在不在充电"。
 * 改成蓝色系后,既能跟电量档位色(绿/琥珀/红)区分开,也不会被误读成"高电量绿"。
 */
val ChargingAccentLight = Color(0xFF1565C0)

/** 充电强调色(深色主题):深底上要更亮,才看得清圆环/电量条。 */
val ChargingAccentDark = Color(0xFF64B5F6)

/**
 * 当前主题下应该使用的充电强调色。
 *
 * 用 [MaterialTheme.colorScheme.background] 的亮度判断明暗,而不是读系统设置 ——
 * 这样在"跟随系统 / 强制浅色 / 强制深色"三种模式下都和实际渲染出来的背景一致。
 */
@Composable
fun chargingAccentColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) ChargingAccentDark else ChargingAccentLight
}
