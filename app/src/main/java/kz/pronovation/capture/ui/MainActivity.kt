package kz.pronovation.capture.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kz.pronovation.capture.*
import kz.pronovation.capture.R
import kz.pronovation.capture.adb.PairingNotice
import kz.pronovation.capture.monitor.MonitorService

private const val ANNOUNCEMENT = "Здравствуйте! Вы связались с компанией ProNovation Solutions. С вашего согласия мы запишем этот разговор. Вы согласны на запись?"
class MainActivity : ComponentActivity() {
    private var openCall by mutableIntStateOf(0)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "active") openCall++
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == "active") openCall++
        setContent { Home(application as CaptureApp, openCall) }
    }
}

@Composable internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
@Composable internal fun Heading(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)
@Composable internal fun Label(text: String) = Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
private val pages = mapOf("Обзор" to R.drawable.studio_overview, "Звонок" to R.drawable.studio_wave,
    "Записи" to R.drawable.studio_history, "Настройки" to R.drawable.studio_settings)
@Composable private fun Home(app: CaptureApp, openCall: Int) {
    val settings by app.preferences.data.collectAsStateWithLifecycle(emptyPreferences())
    val state by app.status.collectAsStateWithLifecycle()
    val theme = settings[themeKey] ?: "Системная"
    val dark = when(theme) { "Тёмная" -> true; "Светлая" -> false; else -> isSystemInDarkTheme() }
    val colors = if (dark) Night else Day
    val ctx = LocalContext.current
    SideEffect {
        (ctx as? ComponentActivity)?.window?.insetsController?.setSystemBarsAppearance(
            if (dark) 0 else android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf("Обзор") }
    var error by rememberSaveable { mutableStateOf("") }
    val toggle: (Boolean) -> Unit = { on ->
        scope.launch {
            runCatching {
                app.preferences.edit { it[monitorKey] = on }
                val i = Intent(ctx, MonitorService::class.java)
                if (on) ctx.startForegroundService(i) else ctx.stopService(i)
            }.onFailure { error = "Не удалось изменить мониторинг: ${it.localizedMessage}" }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) toggle(true) else error = "Для уведомления о согласии разрешите уведомления в настройках Android."
    }
    LaunchedEffect(openCall) { if (openCall > 0) page = "Звонок" }
    LaunchedEffect(state.call) { if (state.call != 0L && state.phase == Phase.CALL_DETECTED) page = "Звонок" }
    BackHandler(page != "Обзор") { page = if (page in listOf("ADB","Диагностика")) "Настройки" else "Обзор" }
    MaterialTheme(colorScheme = colors, typography = studioType) {
        Scaffold(bottomBar = {
            NavigationBar(containerColor = colors.surfaceContainerLow, tonalElevation = 0.dp) {
                pages.forEach { (item, icon) ->
                    NavigationBarItem(selected = page == item || (item == "Настройки" && page !in pages),
                        onClick = { page = item }, icon = { StudioIcon(icon) },
                        label = { Text(item, style = studioType.labelMedium) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = colors.primaryContainer,
                            selectedIconColor = colors.onPrimaryContainer, selectedTextColor = colors.primary,
                            unselectedIconColor = colors.onSurfaceVariant, unselectedTextColor = colors.onSurfaceVariant))
                }
            }
        }) { inset ->
            val base = Modifier.fillMaxSize().padding(inset).padding(horizontal = 20.dp)
            if (page == "Записи") History(app, base, state.call != 0L) { error = it }
            else key(page) {
                Column(base.verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioBrand()
                    when(page) {
                        "Обзор" -> {
                            Heading("Центр звонков")
                            CallPanel(state)
                            if (state.call != 0L)
                                Button(onClick = { page = "Звонок" }, modifier = Modifier.fillMaxWidth()) { Text("Открыть звонок") }
                            val on = settings[monitorKey] == true
                            Panel {
                                GroupTitle(R.drawable.studio_settings, "Мониторинг")
                                Text("После ответа в WhatsApp откройте уведомление, произнесите предупреждение и дождитесь явного согласия.",
                                    style = studioType.bodyMedium, color = colors.onSurfaceVariant)
                                FilledTonalButton(onClick = {
                                    if (on) toggle(false)
                                    else if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) toggle(true)
                                    else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (on) "Выключить мониторинг" else "Включить мониторинг") }
                                SettingRow("Настроить беспроводной ADB") { page = "Настройки" }
                            }
                        }
                        "Звонок" -> {
                            Heading(if (state.call != 0L) "Активный звонок" else "Звонок")
                            CallPanel(state)
                            when (state.phase) {
                                Phase.CALL_DETECTED -> Panel {
                                    Text("Прочитайте собеседнику вслух", style = MaterialTheme.typography.titleLarge)
                                    Text(ANNOUNCEMENT)
                                    Text("Дождитесь явного «да». При отказе или молчании выберите второй вариант.")
                                    Button(onClick = { command(ctx, 'Y', state.call) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("Да, услышал согласие. Записать")
                                    }
                                    OutlinedButton(onClick = { command(ctx, 'N', state.call) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("Отказ или нет ответа")
                                    }
                                }
                                Phase.RECORDING -> FilledTonalButton(
                                    onClick = { command(ctx, 'N', state.call) }, modifier = Modifier.fillMaxWidth()
                                ) { Text("Остановить запись") }
                                Phase.SAVED -> TextButton(onClick = { page = "Записи" }) { Text("Открыть записи") }
                                else -> Unit
                            }
                        }
                        "Настройки" -> {
                            Heading("Настройки")
                            Panel {
                                GroupTitle(R.drawable.studio_theme, "Оформление")
                                ThemeSelector(theme) { choice -> scope.launch { app.preferences.edit { it[themeKey] = choice } } }
                            }
                            ModelPanel(app)
                            Panel {
                                GroupTitle(R.drawable.studio_phone, "Подключение и устройство")
                                Column {
                                    DeveloperSettingsButton { error = it }
                                    HorizontalDivider(color = colors.outlineVariant)
                                    SettingRow("Порт подключения") { page = "ADB" }
                                    HorizontalDivider(color = colors.outlineVariant)
                                    SettingRow("Диагностика") { page = "Диагностика" }
                                    HorizontalDivider(color = colors.outlineVariant)
                                    SettingRow("Разрешения и батарея") {
                                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                                    }
                                }
                            }
                            Text("ProNovation Call Capture 0.5\nJemRec 1.3 · scrcpy v4.1 · Apache-2.0",
                                style = technical, color = colors.onSurfaceVariant)
                        }
                        "ADB" -> AdbPage(app, settings[portKey] ?: 0)
                        "Диагностика" -> {
                            Heading("Диагностика")
                            Panel {
                                Text("Телефон · ${android.os.Build.MODEL}\nAndroid ${android.os.Build.VERSION.RELEASE}")
                                Text("Канал рекордера · " + if (state.connected) "подключён" else "нет подключения")
                                Text("Передача объявления в WhatsApp · не поддерживается этой версией. Оператор произносит фразу вслух.")
                            }
                            val logs by app.diagnostics.collectAsStateWithLifecycle()
                            Label("События с запуска")
                            logs.forEach { Text(it, style = technical) }
                        }
                    }
                }
            }
        }
        if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("Сообщение") }, text = { Text(error) },
            confirmButton = { TextButton(onClick = { error = "" }) { Text("Закрыть") } })
    }
}
private fun command(ctx: Context, op: Char, id: Long) {
    if (id != 0L) ctx.startService(Intent(ctx, MonitorService::class.java).setAction(op.toString()).putExtra("id",id))
}
@Composable private fun AdbPage(app: CaptureApp, savedPort: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var connect by rememberSaveable(savedPort) { mutableStateOf(if (savedPort > 0) savedPort.toString() else "") }
    var result by rememberSaveable { mutableStateOf("") }
    Heading("Порт подключения")
    Panel {
        Label("Подключение")
        Text("Оставьте поле пустым для автопоиска. Вручную укажите порт из строки «IP-адрес и порт» на главном экране беспроводной отладки.")
        OutlinedTextField(connect, {connect = it.filter(Char::isDigit).take(5)}, label = {Text("Порт подключения")},singleLine = true)
        Button(enabled = connect.isEmpty() || connect.toIntOrNull() in 1..65535, onClick = {
            scope.launch { app.preferences.edit { it[portKey] = connect.toIntOrNull() ?: 0 }; result = "Сохранено. Включите мониторинг на экране обзора." }
        }) { Text("Сохранить порт") }
    }
    if (result.isNotBlank()) Text(result)
}

@Composable private fun DeveloperSettingsButton(report: (String) -> Unit) {
    val ctx = LocalContext.current
    fun open() {
        runCatching {
            PairingNotice.begin(ctx)
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }.onFailure { report(it.localizedMessage ?: "Откройте настройки разработчика вручную.") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) open() else report("Для ввода порта и кода разрешите уведомления в настройках приложения.")
    }
    SettingRow("Настройки разработчика") {
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) open()
        else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
