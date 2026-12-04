package com.colorfuljuice.bluetoothbattery.ui.screens

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.colorfuljuice.bluetoothbattery.BluetoothBatteryViewModel
import com.colorfuljuice.bluetoothbattery.R
import com.colorfuljuice.bluetoothbattery.ui.theme.BatteryHigh
import com.colorfuljuice.bluetoothbattery.ui.theme.BatteryLow
import com.colorfuljuice.bluetoothbattery.ui.theme.BatteryMedium
import com.colorfuljuice.bluetoothbattery.ui.theme.BatteryUnknown
import com.colorfuljuice.bluetoothbattery.ui.theme.chargingAccentColor
import com.colorfuljuice.bluetoothbattery.ui.theme.ConnectedGreen
import com.colorfuljuice.bluetoothbattery.ui.theme.ErrorRed
import com.colorfuljuice.bluetoothbattery.utils.BluetoothDeviceWithBattery
import com.colorfuljuice.bluetoothbattery.utils.DeviceType

@Composable
fun DeviceTypeIcon(deviceType: DeviceType, modifier: Modifier = Modifier, alpha: Float = 1f) {
    val iconRes = when (deviceType) {
        DeviceType.HEADPHONE -> R.drawable.ic_device_headphone
        DeviceType.PEN -> R.drawable.ic_device_pen
        DeviceType.KEYBOARD -> R.drawable.ic_device_keyboard
        DeviceType.MOUSE -> R.drawable.ic_device_mouse
        DeviceType.OTHER -> R.drawable.ic_device_other
    }
    Icon(
        painter = painterResource(id = iconRes),
        contentDescription = null,
        modifier = modifier,
        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
    )
}

@Composable
fun DeviceListScreen(
    viewModel: BluetoothBatteryViewModel,
    onOpenDevice: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val devices by viewModel.devices.collectAsState()
    val visibleDevices by viewModel.visibleDevices.collectAsState()
    val isBluetoothEnabled by viewModel.isBluetoothEnabled.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val refreshCompleted by viewModel.refreshCompleted.collectAsState()
    val hiddenAddresses by viewModel.hiddenDeviceAddresses.collectAsState()
    var showManageDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Refresh rotation animation
    var isRefreshing by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (isRefreshing) 360f else 0f,
        animationSpec = if (isRefreshing) {
            tween(durationMillis = 800, easing = LinearEasing)
        } else {
            tween(durationMillis = 0)
        },
        label = "refresh_rotation"
    )

    // Watch for loading state to drive animation
    LaunchedEffect(isLoading) {
        isRefreshing = isLoading
    }

    // Toast on refresh completion
    LaunchedEffect(refreshCompleted) {
        if (refreshCompleted) {
            Toast.makeText(context, context.getString(R.string.refresh_done), Toast.LENGTH_SHORT).show()
            viewModel.consumeRefreshCompleted()
            isRefreshing = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.device_paired_count, visibleDevices.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                OutlinedButton(
                    onClick = { showManageDialog = true },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.device_manage))
                }
            }

            if (!isBluetoothEnabled) {
                BluetoothDisabledCard()
            } else if (isLoading && devices.isEmpty()) {
                LoadingIndicator()
            } else if (devices.isEmpty()) {
                EmptyState()
            } else if (visibleDevices.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.device_manage_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleDevices, key = { it.address }) { device ->
                        DeviceCard(
                            device = device,
                            onConnect = { viewModel.connectToDevice(device) },
                            onDisconnect = { viewModel.disconnectDevice(device.address) },
                            onOpen = { onOpenDevice(device.address) }
                        )
                    }
                }
            }
        }

        // Refresh FAB at bottom-left
        FloatingActionButton(
            onClick = {
                if (!isLoading) {
                    viewModel.loadPairedDevices()
                }
            },
            containerColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(24.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = stringResource(R.string.common_refresh),
                modifier = Modifier.rotate(rotation)
            )
        }
    }

    if (showManageDialog) {
        DeviceManageDialog(
            allDevices = devices,
            hiddenAddresses = hiddenAddresses,
            onToggle = { viewModel.toggleDeviceVisibility(it) },
            onDismiss = { showManageDialog = false }
        )
    }
}

@Composable
fun DeviceManageDialog(
    allDevices: List<BluetoothDeviceWithBattery>,
    hiddenAddresses: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.device_manage_title), fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.device_manage_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                LazyColumn {
                    items(allDevices, key = { it.address }) { device ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = device.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = device.address !in hiddenAddresses,
                                onCheckedChange = { onToggle(device.address) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_ok))
            }
        }
    )
}

@Composable
fun BluetoothDisabledCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Bluetooth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = stringResource(R.string.device_bluetooth_disabled),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.device_bluetooth_disabled_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
fun LoadingIndicator() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(48.dp),
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.device_loading),
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
fun EmptyState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.device_empty),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.device_empty_desc),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DeviceCard(
    device: BluetoothDeviceWithBattery,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpen: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            // 点卡片空白处进详情页;内部按钮的点击事件自己消费,不会冒泡到这
            .clickable(onClick = onOpen),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (device.isConnected) ConnectedGreen.copy(alpha = 0.15f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        DeviceTypeIcon(
                            deviceType = device.deviceType,
                            modifier = Modifier.size(24.dp),
                            alpha = if (device.isConnected) 1f else 0.4f
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = device.address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (device.isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp
                    )
                } else if (!device.isConnected) {
                    Button(
                        onClick = onConnect,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.device_connect))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onConnect) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh battery",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LinkOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.device_disconnect))
                        }
                    }
                }
            }

            // Battery display
            if (device.isConnected || device.batteryLevel != null) {
                Spacer(modifier = Modifier.height(16.dp))
                if (device.deviceType == DeviceType.HEADPHONE && (device.batteryLeft != null || device.batteryRight != null || device.batteryCase != null)) {
                    HeadphoneBatteryIndicator(device = device)
                } else {
                    BatteryIndicator(batteryLevel = device.batteryLevel, isCharging = device.isCharging)
                }
            }

            if (device.error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                ErrorMessage(error = device.error)
            }
        }
    }
}

@Composable
fun HeadphoneBatteryIndicator(device: BluetoothDeviceWithBattery) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (device.batteryLeft != null) {
            SubBatteryRow(label = stringResource(R.string.battery_left), level = device.batteryLeft, isCharging = device.isCharging)
        }
        if (device.batteryRight != null) {
            SubBatteryRow(label = stringResource(R.string.battery_right), level = device.batteryRight, isCharging = device.isCharging)
        }
        if (device.batteryCase != null) {
            SubBatteryRow(label = stringResource(R.string.battery_case), level = device.batteryCase, isCharging = device.isCharging)
        }
        // If no split data, show main battery
        if (device.batteryLeft == null && device.batteryRight == null && device.batteryCase == null) {
            BatteryIndicator(batteryLevel = device.batteryLevel, isCharging = device.isCharging)
        }
    }
}

@Composable
fun SubBatteryRow(label: String, level: Int, isCharging: Boolean = false) {
    // 充电强调色:浅色主题下白色会和卡片背景糊在一起,用深蓝才看得清
    val accent = chargingAccentColor()
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCharging) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = stringResource(R.string.charging),
                        // 充电时闪电标志与电量条、数字统一用充电强调色
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                }
                Text(
                    text = "$level%",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isCharging) accent else when {
                        level > 60 -> BatteryHigh
                        level > 20 -> BatteryMedium
                        else -> BatteryLow
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = level / 100f,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = if (isCharging) accent else when {
                level > 60 -> BatteryHigh
                level > 20 -> BatteryMedium
                else -> BatteryLow
            },
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@Composable
fun BatteryIndicator(batteryLevel: Int?, isCharging: Boolean = false) {
    // 充电强调色:浅色主题下白色会和卡片背景糊在一起,用深蓝才看得清
    val accent = chargingAccentColor()
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.device_battery_level),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCharging) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = stringResource(R.string.charging),
                        // 充电时闪电标志与电量条、数字统一用充电强调色
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                Text(
                    text = if (batteryLevel != null) "$batteryLevel%" else stringResource(R.string.device_battery_unknown),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isCharging) accent else when {
                        batteryLevel == null -> BatteryUnknown
                        batteryLevel > 60 -> BatteryHigh
                        batteryLevel > 20 -> BatteryMedium
                        else -> BatteryLow
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = (batteryLevel ?: 0) / 100f,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = when {
                isCharging -> accent
                batteryLevel == null -> BatteryUnknown
                batteryLevel > 60 -> BatteryHigh
                batteryLevel > 20 -> BatteryMedium
                else -> BatteryLow
            },
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@Composable
fun ErrorMessage(error: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ErrorRed.copy(alpha = 0.1f))
            .padding(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Error,
            contentDescription = null,
            tint = ErrorRed,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = ErrorRed
        )
    }
}
