package com.pavlinmavlin.soundalerts.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pavlinmavlin.soundalerts.AlertEngine
import com.pavlinmavlin.soundalerts.AlertType
import com.pavlinmavlin.soundalerts.AppSettings
import com.pavlinmavlin.soundalerts.MonitorService
import com.pavlinmavlin.soundalerts.SoundPlayer
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Bumped on every resume so permission states are re-read after returning from system settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Звуковые оповещения") }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                AlertType.entries.forEachIndexed { i, type ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(type.title) })
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GeneralPermissions(resumes)
                AlertTab(AlertType.entries[tab], resumes)
            }
        }
    }
}

/** Notifications and battery-optimization prompts; shown only while something is missing. */
@SuppressLint("BatteryLife")
@Composable
private fun GeneralPermissions(resumes: Int) {
    val context = LocalContext.current
    var notifGranted by remember(resumes) {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        )
    }
    val ignoringOptimizations = remember(resumes) {
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifGranted = it
    }
    if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        WarningCard(
            "Разрешите уведомления: в шторке будет видно, что приложение работает и какие оповещения активны.",
            "Разрешить",
        ) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
    if (!ignoringOptimizations) {
        WarningCard(
            "Отключите оптимизацию батареи для приложения, иначе система может остановить его в фоне.",
            "Отключить",
        ) {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
            )
        }
    }
}

@Composable
private fun AlertTab(type: AlertType, resumes: Int) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }

    var enabled by remember(type) { mutableStateOf(settings.isEnabled(type)) }
    var soundName by remember(type) { mutableStateOf(settings.soundName(type)) }

    // Permission this alert needs, if any.
    val runtimePermission = when (type) {
        AlertType.CALL -> Manifest.permission.READ_PHONE_STATE
        AlertType.SMS -> Manifest.permission.RECEIVE_SMS
        else -> null
    }
    var permissionOk by remember(type, resumes) { mutableStateOf(permissionGranted(context, type)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionOk = it
    }
    val askPermission = {
        if (runtimePermission != null) {
            permLauncher.launch(runtimePermission)
        } else if (type == AlertType.TELEGRAM) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = displayName(context, uri)
            settings.setSound(type, uri, name)
            soundName = name
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Оповещение включено", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it
                    settings.setEnabled(type, it)
                    if (!it) AlertEngine.cancel(context, type)
                    if (it && type == AlertType.BATTERY) AlertEngine.resetBattery(context)
                    if (it && !permissionOk) askPermission()
                    MonitorService.ensure(context)
                })
            }
            Text(description(type), style = MaterialTheme.typography.bodyMedium)
        }
    }

    if (enabled && !permissionOk) {
        WarningCard(
            when (type) {
                AlertType.CALL -> "Нужно разрешение на доступ к состоянию телефона, чтобы замечать пропущенные вызовы."
                AlertType.SMS -> "Нужно разрешение на получение SMS."
                else -> "Нужен доступ к уведомлениям: включите «Звуковые оповещения» в списке приложений."
            },
            if (type == AlertType.TELEGRAM) "Открыть настройки" else "Разрешить",
        ) { askPermission() }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (type == AlertType.BATTERY) {
                NumberField("Уровень заряда, %", settings.batteryLevel, 1..100, enabled) {
                    settings.batteryLevel = it
                    AlertEngine.resetBattery(context)
                    MonitorService.ensure(context)
                }
            }
            NumberField("Период, минут", settings.intervalMinutes(type), 1..1440, enabled, key = type) {
                settings.setIntervalMinutes(type, it)
            }
            NumberField("Сколько раз проигрывать", settings.repeatCount(type), 1..1000, enabled, key = type) {
                settings.setRepeatCount(type, it)
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Аудиофайл", style = MaterialTheme.typography.titleMedium)
            Text(soundName ?: "Стандартный звук уведомления")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pickSound.launch(arrayOf("audio/*")) }) { Text("Выбрать…") }
                if (soundName != null) {
                    OutlinedButton(onClick = {
                        settings.setSound(type, null, null)
                        soundName = null
                    }) { Text("Стандартный") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { SoundPlayer.play(context, settings.soundUri(type)) }) { Text("Проверить") }
                OutlinedButton(onClick = { SoundPlayer.stop() }) { Text("Стоп") }
            }
        }
    }

    SeriesStatus(type)
}

@Composable
private fun SeriesStatus(type: AlertType) {
    val context = LocalContext.current
    val version by AlertEngine.changes.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val series = remember(type, version, now) { AlertEngine.series(context, type) } ?: return
    val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(series.nextAt))
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Сейчас активно: осталось ${series.remaining}, следующее в $time")
            Button(onClick = { AlertEngine.cancel(context, type) }) { Text("Остановить") }
        }
    }
}

@Composable
private fun NumberField(
    label: String,
    initial: Int,
    range: IntRange,
    enabled: Boolean,
    key: Any? = null,
    onValid: (Int) -> Unit,
) {
    var text by remember(key, label) { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()
    val valid = value != null && value in range
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input.filter(Char::isDigit).take(5)
            text.toIntOrNull()?.takeIf { it in range }?.let(onValid)
        },
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = !valid,
        supportingText = if (valid) null else ({ Text("От ${range.first} до ${range.last}") }),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun WarningCard(text: String, action: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) { Text(action) }
        }
    }
}

private fun description(type: AlertType): String = when (type) {
    AlertType.BATTERY ->
        "Когда при зарядке заряд достигнет заданного уровня, звук играет сразу и затем повторяется через период. " +
            "Повторы прекращаются при разблокировке телефона или отключении зарядки."
    AlertType.CALL ->
        "После пропущенного вызова через период играет звук и повторяется заданное число раз. " +
            "Разблокировка телефона останавливает все повторы."
    AlertType.SMS ->
        "После пришедшего SMS через период играет звук и повторяется заданное число раз. " +
            "Разблокировка телефона останавливает все повторы."
    AlertType.TELEGRAM ->
        "После уведомления о сообщении в Telegram через период играет звук и повторяется заданное число раз. " +
            "Разблокировка телефона останавливает все повторы."
}

private fun hasPermission(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun permissionGranted(context: Context, type: AlertType): Boolean = when (type) {
    AlertType.BATTERY -> true
    AlertType.CALL -> hasPermission(context, Manifest.permission.READ_PHONE_STATE)
    AlertType.SMS -> hasPermission(context, Manifest.permission.RECEIVE_SMS)
    AlertType.TELEGRAM -> context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
}

private fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: uri.toString()
