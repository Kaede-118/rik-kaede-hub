package me.rerere.rikkahub.ui.components.ui.permission

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 首次启动权限向导的检查与持久化。
 *
 * 触发条件：本次安装/更新的 [android.content.pm.PackageInfo.lastUpdateTime] 与上次
 * 检查时不同，且工具实际会用到的权限有缺失。每次覆盖安装都会更新 lastUpdateTime，
 * 所以「重装后第一次打开」和「升级后第一次打开」都能覆盖；已授权的不再打扰。
 */
object PermissionOnboarding {

    private const val PREFS = "permission_onboarding"
    private const val KEY_CHECKED_UPDATE_TIME = "checked_update_time"
    private const val KEY_MIUI_LOCKSCREEN_CONFIRMED = "miui_lockscreen_confirmed"

    /** 需要运行时申请的权限（只列工具实际会用到的） */
    private val runtimePermissions: List<String> = buildList {
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CALENDAR)
        add(Manifest.permission.WRITE_CALENDAR)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** 当前缺失的权限分组 */
    data class Missing(
        val runtime: List<String>,
        val overlay: Boolean,
        val exactAlarm: Boolean,
        /** Android 14+ 的全屏通知特殊访问，锁屏闹钟界面需要 */
        val fullScreenIntent: Boolean,
        /** MIUI 专属「锁屏显示」；无法查询，只能用本地确认标记 */
        val miuiLockscreenDisplay: Boolean,
    ) {
        val isEmpty: Boolean
            get() = runtime.isEmpty() && !overlay && !exactAlarm && !fullScreenIntent &&
                !miuiLockscreenDisplay
    }

    /** 当前安装/更新后是否应该弹出；已弹过同一版本则不再弹 */
    fun shouldPrompt(context: Context): Boolean {
        val checkedAt = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_CHECKED_UPDATE_TIME, 0L)
        return checkedAt != updateTime(context) && !missing(context).isEmpty
    }

    /** 计算当前缺失的权限；从系统设置返回后也会重新调用 */
    fun missing(context: Context): Missing {
        val runtime = runtimePermissions.filterNot { granted(context, it) }
        val overlay = !Settings.canDrawOverlays(context)
        val exactAlarm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !(context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        val fullScreenIntent = Build.VERSION.SDK_INT >= 34 &&
            !(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .canUseFullScreenIntent()
        return Missing(
            runtime = runtime,
            overlay = overlay,
            exactAlarm = exactAlarm,
            fullScreenIntent = fullScreenIntent,
            miuiLockscreenDisplay = isMiui() && !context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_MIUI_LOCKSCREEN_CONFIRMED, false),
        )
    }

    /** 记录「这个安装版本已经检查过」，避免每次启动都弹 */
    fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_CHECKED_UPDATE_TIME, updateTime(context))
            .apply()
    }

    /** 用户确认已开启 MIUI「锁屏显示」 */
    fun markMiuiLockscreenConfirmed(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MIUI_LOCKSCREEN_CONFIRMED, true)
            .apply()
    }

    /** 小米系 ROM 才有「锁屏显示」这一项 */
    private fun isMiui(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return manufacturer.contains("xiaomi") || brand.contains("xiaomi") ||
            brand.contains("redmi") || brand.contains("poco")
    }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun updateTime(context: Context): Long = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    }.getOrDefault(0L)
}

/** 权限的中文显示名；同类权限合并成一组 */
/** 打开 MIUI 的权限编辑页（锁屏显示在「其他权限」里）；失败则退回应用详情页 */
private fun openMiuiPermissionEditor(context: Context) {
    val candidates = listOf(
        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            putExtra("extra_pkgname", context.packageName)
            putExtra("extra_package_uid", context.applicationInfo.uid)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + context.packageName),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    for (intent in candidates) {
        try {
            context.startActivity(intent)
            return
        } catch (_: Exception) {
            // 试下一个
        }
    }
}

private fun permissionLabel(permission: String): String = when (permission) {
    Manifest.permission.CAMERA -> "相机"
    Manifest.permission.RECORD_AUDIO -> "麦克风"
    Manifest.permission.POST_NOTIFICATIONS -> "通知"
    Manifest.permission.READ_CALENDAR,
    Manifest.permission.WRITE_CALENDAR -> "日历"
    Manifest.permission.READ_CONTACTS -> "通讯录"
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION -> "定位"
    else -> permission.substringAfterLast('.')
}

/**
 * 首次启动权限向导。
 *
 * 只在传入 [enabled] 为 true（已完成 App 内引导、有可用模型）时检查；
 * 运行时权限走系统弹窗，悬浮窗与精确闹钟只能跳系统设置页，返回后会重新检查。
 */
@Composable
fun PermissionOnboardingHost(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var missing by remember { mutableStateOf(PermissionOnboarding.missing(context)) }
    var visible by remember { mutableStateOf(false) }

    // enabled 在首次启动流程结束后才变 true，不能只在 remember 里算一次
    LaunchedEffect(enabled, context) {
        if (enabled) {
            visible = PermissionOnboarding.shouldPrompt(context)
        }
    }

    // 从悬浮窗/精确闹钟设置页返回时刷新，已授权就不必再显示
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && visible) {
                missing = PermissionOnboarding.missing(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        missing = PermissionOnboarding.missing(context)
        if (missing.isEmpty) {
            PermissionOnboarding.markChecked(context)
            visible = false
        }
    }

    fun dismiss() {
        PermissionOnboarding.markChecked(context)
        visible = false
    }

    if (!visible) return

    // 同组权限只显示一次（日历/定位各有读写两条）
    val runtimeLabels = missing.runtime.map(::permissionLabel).distinct()

    AlertDialog(
        modifier = modifier,
        onDismissRequest = { dismiss() },
        title = { Text("权限检查（安装后一次）") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "安装或更新后的首次启动会检查一次，下面只列当前缺的权限；已经给过的不再重复要。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (runtimeLabels.isNotEmpty()) {
                    Text("待授权：" + runtimeLabels.joinToString("、"))
                }
                if (missing.overlay) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "悬浮窗：后台打开闹钟/计时器需要它",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + context.packageName),
                                )
                            )
                        }) { Text("去设置") }
                    }
                }
                if (missing.fullScreenIntent) {
                    Text(
                        "锁屏全屏提醒：闹钟需要在锁屏上显示停止界面。若锁屏仍不显示，再到系统通知设置里打开「锁屏显示」。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = {
                            if (Build.VERSION.SDK_INT >= 34) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                            Uri.parse("package:" + context.packageName),
                                        )
                                    )
                                }
                            }
                        }) { Text("去设置") }
                    }
                }
                if (missing.miuiLockscreenDisplay) {
                    Text(
                        "锁屏显示（MIUI）：不开的话，锁屏上不会显示闹钟，解锁后才出现。手动开过就点「已经开了」；没开就点「去开启」，路径：应用权限 → 其他权限 → 锁屏显示。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { openMiuiPermissionEditor(context) }) {
                            Text("去开启")
                        }
                        TextButton(onClick = {
                            PermissionOnboarding.markMiuiLockscreenConfirmed(context)
                            missing = PermissionOnboarding.missing(context)
                            if (missing.isEmpty) {
                                PermissionOnboarding.markChecked(context)
                                visible = false
                            }
                        }) { Text("已经开了") }
                    }
                }
                if (missing.exactAlarm) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "精确闹钟：定时提醒需要它",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                        Uri.parse("package:" + context.packageName),
                                    )
                                )
                            }
                        }) { Text("去设置") }
                    }
                }
            }
        },
        confirmButton = {
            if (missing.runtime.isNotEmpty()) {
                TextButton(onClick = {
                    launcher.launch(missing.runtime.toTypedArray())
                }) { Text("申请运行时权限") }
            }
        },
        dismissButton = {
            TextButton(onClick = { dismiss() }) { Text("以后再说") }
        },
    )
}
