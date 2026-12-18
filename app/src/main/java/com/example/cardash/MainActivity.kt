package com.example.cardash

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var music: MusicController
    private lateinit var ancs: AncsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Driving mode: fullscreen + screen always on
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        music = MusicController(this)
        ancs = AncsManager(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { App(music, ancs) } }
    }

    override fun onResume() { super.onResume(); music.start() }
    override fun onPause() { super.onPause(); music.stop() }
    override fun onDestroy() { super.onDestroy(); ancs.stop() }
}

enum class Screen { Home, Music, Phone, Maps, Notifs, IPhone }

fun listenerEnabled(ctx: Context) =
    NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

fun launch(ctx: Context, intent: Intent) {
    try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (e: ActivityNotFoundException) { /* app not installed */ }
}

@Composable
fun App(music: MusicController, ancs: AncsManager) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf(Screen.Home) }
    var listenerOk by remember { mutableStateOf(listenerEnabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { listenerOk = listenerEnabled(ctx) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {}
    LaunchedEffect(Unit) {
        permLauncher.launch(
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CALL_LOG
            )
        )
    }
    BackHandler(screen != Screen.Home) { screen = Screen.Home }

    Box(Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
        when (screen) {
            Screen.Home -> Home(listenerOk, music) { screen = it }
            Screen.Music -> Shell("Music", { screen = Screen.Home }) { MusicScreen(music, listenerOk) }
            Screen.Phone -> Shell("Phone", { screen = Screen.Home }) { PhoneScreen() }
            Screen.Maps -> Shell("Maps", { screen = Screen.Home }) { MapsScreen() }
            Screen.Notifs -> Shell("Notifications", { screen = Screen.Home }) { NotifScreen(listenerOk) }
            Screen.IPhone -> Shell("iPhone", { screen = Screen.Home }) { IPhoneScreen(ancs) }
        }
    }
}

// ---------- layout helpers ----------

@Composable
fun Clock() {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
    Text(SimpleDateFormat("h:mm", Locale.getDefault()).format(now), fontSize = 36.sp, color = Color.White)
}

@Composable
fun BigButton(icon: ImageVector, label: String, color: Color = Color(0xFF2C2C2E), onClick: () -> Unit) {
    Column(
        Modifier.background(color, RoundedCornerShape(20.dp)).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(36.dp))
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
fun Shell(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(120.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Clock()
            BigButton(Icons.Default.ArrowBack, "Home", onClick = onBack)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(title, color = Color.White, fontSize = 28.sp)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

// ---------- Home ----------

data class Tile(val name: String, val icon: ImageVector, val color: Color, val go: () -> Unit)

@Composable
fun Home(listenerOk: Boolean, music: MusicController, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val tiles = listOf(
        Tile("Music", Icons.Default.MusicNote, Color(0xFFE91E63)) { go(Screen.Music) },
        Tile("Phone", Icons.Default.Call, Color(0xFF4CAF50)) { go(Screen.Phone) },
        Tile("Maps", Icons.Default.Navigation, Color(0xFF2196F3)) { go(Screen.Maps) },
        Tile("Messages", Icons.Default.Message, Color(0xFF00BCD4)) {
            launch(ctx, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
        },
        Tile("Notifications", Icons.Default.Notifications, Color(0xFFFF9800)) { go(Screen.Notifs) },
        Tile("iPhone", Icons.Default.Bluetooth, Color(0xFF7E57C2)) { go(Screen.IPhone) },
    )
    val np by DashState.nowPlaying.collectAsState()

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(120.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Clock()
            if (!listenerOk) Text("Tap Notifications to enable access", color = Color(0xFFFFB74D), fontSize = 12.sp)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            tiles.chunked(3).forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { t ->
                        Column(
                            Modifier.weight(1f).fillMaxHeight()
                                .background(t.color, RoundedCornerShape(24.dp)).clickable { t.go() },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(t.icon, null, Modifier.size(56.dp), tint = Color.White)
                            Text(t.name, color = Color.White, fontSize = 18.sp)
                        }
                    }
                }
            }
            // Now playing bar
            Row(
                Modifier.fillMaxWidth().height(76.dp)
                    .background(Color(0xFF1C1C1E), RoundedCornerShape(20.dp)).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(np.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(np.artist, color = Color.Gray, fontSize = 13.sp, maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.SkipPrevious, null, tint = Color.White,
                        modifier = Modifier.size(44.dp).clickable { music.previous() })
                    Icon(if (np.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White,
                        modifier = Modifier.size(44.dp).clickable { music.playPause() })
                    Icon(Icons.Default.SkipNext, null, tint = Color.White,
                        modifier = Modifier.size(44.dp).clickable { music.next() })
                }
            }
        }
    }
}

// ---------- Music ----------

@Composable
fun MusicScreen(music: MusicController, listenerOk: Boolean) {
    val ctx = LocalContext.current
    val np by DashState.nowPlaying.collectAsState()
    if (!listenerOk) {
        Text("CarDash needs notification access to control music.", color = Color.White)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { launch(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
            Text("Grant access")
        }
        return
    }
    Spacer(Modifier.weight(1f))
    Text(np.title, color = Color.White, fontSize = 32.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(np.artist, color = Color.Gray, fontSize = 20.sp)
    Spacer(Modifier.height(24.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.SkipPrevious, null, tint = Color.White,
            modifier = Modifier.size(80.dp).clickable { music.previous() })
        Icon(if (np.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White,
            modifier = Modifier.size(96.dp).clickable { music.playPause() })
        Icon(Icons.Default.SkipNext, null, tint = Color.White,
            modifier = Modifier.size(80.dp).clickable { music.next() })
    }
    Spacer(Modifier.weight(1f))
}

// ---------- Phone ----------

data class CallEntry(val name: String, val number: String)

fun loadCalls(ctx: Context): List<CallEntry> = try {
    val args = android.os.Bundle().apply {
        putInt(ContentResolver.QUERY_ARG_LIMIT, 15)
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${CallLog.Calls.DATE} DESC")
    }
    val out = mutableListOf<CallEntry>()
    ctx.contentResolver.query(
        CallLog.Calls.CONTENT_URI,
        arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME), args, null
    )?.use { c ->
        while (c.moveToNext()) {
            val num = c.getString(0) ?: continue
            out += CallEntry(c.getString(1) ?: num, num)
        }
    }
    out.distinctBy { it.number }
} catch (e: SecurityException) { emptyList() }

@Composable
fun PhoneScreen() {
    val ctx = LocalContext.current
    var calls by remember { mutableStateOf(listOf<CallEntry>()) }
    LaunchedEffect(Unit) { calls = withContext(Dispatchers.IO) { loadCalls(ctx) } }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigButton(Icons.Default.Dialpad, "Keypad", Color(0xFF4CAF50)) {
            launch(ctx, Intent(Intent.ACTION_DIAL))
        }
        BigButton(Icons.Default.Contacts, "Contacts") {
            launch(ctx, Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI))
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("Recent", color = Color.Gray)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(calls) { c ->
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(16.dp))
                    .clickable { launch(ctx, Intent(Intent.ACTION_CALL, Uri.parse("tel:${c.number}"))) }
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Call, null, tint = Color(0xFF4CAF50))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(c.name, color = Color.White, fontSize = 20.sp)
                    if (c.name != c.number) Text(c.number, color = Color.Gray, fontSize = 13.sp)
                }
            }
        }
    }
}

// ---------- Maps ----------

@Composable
fun MapsScreen() {
    val ctx = LocalContext.current
    var dest by remember { mutableStateOf("") }
    OutlinedTextField(
        value = dest, onValueChange = { dest = it },
        label = { Text("Where to?") }, singleLine = true, modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigButton(Icons.Default.Navigation, "Google Maps", Color(0xFF2196F3)) {
            if (dest.isNotBlank())
                launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(dest)}")))
            else launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
        }
        BigButton(Icons.Default.Navigation, "Waze", Color(0xFF00BCD4)) {
            launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("waze://?q=${Uri.encode(dest)}&navigate=yes")))
        }
    }
}

// ---------- Notifications ----------

@Composable
fun NotifScreen(listenerOk: Boolean) {
    val ctx = LocalContext.current
    val phone by DashState.notifications.collectAsState()
    val iphone by DashState.iphoneNotifications.collectAsState()
    if (!listenerOk) {
        Text("Notification access is off.", color = Color.White)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { launch(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
            Text("Grant access")
        }
    }
    val all = iphone.map { it.copy(app = "iPhone · ${it.app}") } + phone
    if (all.isEmpty()) Text("No notifications", color = Color.Gray)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(all) { n ->
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(16.dp)).padding(16.dp)
            ) {
                Text(n.app, color = Color(0xFFFF9800), fontSize = 12.sp)
                Text(n.title, color = Color.White, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.text, color = Color.Gray, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------- iPhone link (ANCS) ----------

@Composable
fun IPhoneScreen(ancs: AncsManager) {
    val ctx = LocalContext.current
    val status by DashState.iphoneStatus.collectAsState()
    Text(status, color = Color.White, fontSize = 20.sp)
    Spacer(Modifier.height(12.dp))
    Text(
        "1. Tap Start.\n" +
        "2. On the iPhone: Settings → Bluetooth → pick this phone and pair.\n" +
        "3. Tap (i) next to it and turn on Show Notifications.",
        color = Color.Gray, fontSize = 14.sp
    )
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigButton(Icons.Default.Bluetooth, "Start", Color(0xFF7E57C2)) { ancs.start() }
        BigButton(Icons.Default.Close, "Stop") { ancs.stop() }
        BigButton(Icons.Default.Settings, "BT settings") {
            launch(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }
}
