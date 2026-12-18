package com.minerphone.original

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.minerphone.original.config.SettingsRepository
import com.minerphone.original.core.crypto.WalletQrParser
import com.minerphone.original.service.MiningService
import com.minerphone.original.service.MiningStateStore
import com.minerphone.original.ui.Form
import com.minerphone.original.ui.HomeScreen
import com.minerphone.original.ui.PoolScreen
import com.minerphone.original.ui.SettingsScreen
import com.minerphone.original.ui.formatRate
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MinerPhoneTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MinerPhoneApp(window = window)
                }
            }
        }
    }
}

private enum class Tab(val title: Int, val icon: Int) {
    HOME(R.string.tab_home, R.drawable.ic_home),
    POOL(R.string.tab_pool, R.drawable.ic_pool),
    SETTINGS(R.string.tab_settings, R.drawable.ic_settings)
}

@Composable
private fun MinerPhoneTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF2DD4BF))
        else -> lightColorScheme(primary = Color(0xFF0F766E))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun MinerPhoneApp(window: android.view.Window) {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val cores = remember { Runtime.getRuntime().availableProcessors() }
    var form by remember {
        val androidId = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ANDROID_ID
        ).orEmpty()
        mutableStateOf(
            Form.from(
                repository.load(),
                "minerphone-r2-" + androidId.takeLast(8).ifBlank { "device" }
            )
        )
    }
    val update: (Form) -> Unit = {
        form = it
        repository.save(it.toSettings(cores))
    }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var dimmed by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(form.keepScreenOn, dimmed) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (form.keepScreenOn || dimmed) window.addFlags(flag) else window.clearFlags(flag)
        window.attributes = window.attributes.apply {
            screenBrightness = if (dimmed) {
                0.01f
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
        onDispose { window.clearFlags(flag) }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var scanMessage by rememberSaveable { mutableStateOf(0) }
    fun applyScan(raw: String?) {
        val address = raw?.let(WalletQrParser::extractWallet)
        if (address != null) {
            update(form.copy(username = address))
            scanMessage = R.string.qr_loaded
        } else {
            scanMessage = R.string.qr_no_address
        }
    }
    val scanner = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // The scanner also keeps the text in preferences, in case the result
        // is lost because this activity was recreated.
        val preferences = context.getSharedPreferences(
            QrScanActivity.PREFS_NAME, Context.MODE_PRIVATE
        )
        val raw = it.data?.getStringExtra(QrScanActivity.EXTRA_TEXT)
            ?: preferences.getString(QrScanActivity.KEY_WALLET_QR_RAW, null)
        preferences.edit().remove(QrScanActivity.KEY_WALLET_QR_RAW).apply()
        if (raw != null) {
            applyScan(raw)
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scanner.launch(Intent(context, QrScanActivity::class.java))
        } else {
            scanMessage = R.string.qr_no_camera
        }
    }

    fun send(action: String) {
        context.startService(Intent(context, MiningService::class.java).setAction(action))
    }

    fun start() {
        val settings = form.toSettings(cores)
        repository.save(settings)
        val intent = MiningService.startIntent(context, settings)
        ContextCompat.startForegroundService(context, intent)
    }

    if (dimmed) {
        DimScreen { dimmed = false }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
                        label = { Text(stringResource(item.title)) }
                    )
                }
            }
        }
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.HOME -> HomeScreen(
                modifier = modifier,
                canStart = form.poolValid,
                onStart = ::start,
                onStop = { send(MiningService.ACTION_STOP) },
                onPause = { send(MiningService.ACTION_PAUSE) },
                onResume = { send(MiningService.ACTION_RESUME) }
            )
            Tab.POOL -> PoolScreen(modifier, form, update, scanMessage) {
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
            Tab.SETTINGS -> SettingsScreen(modifier, form, cores, update) { dimmed = true }
        }
    }
}

/** Black screen that moves its text now and then to avoid burn-in. */
@Composable
private fun DimScreen(onExit: () -> Unit) {
    val status by MiningStateStore.status.collectAsState()
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            step++
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onExit),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.offset(y = ((step % 9) * 40 - 160).dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(formatRate(status.hashesPerSecond), color = Color.Gray)
            Text(stringResource(R.string.dim_hint), color = Color.DarkGray)
        }
    }
}
