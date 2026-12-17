package hu.sajat.zene

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm by viewModels<AppViewModel>()

    private val authLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val resp = AuthorizationClient.getResponse(r.resultCode, r.data)
        if (resp.type == AuthorizationResponse.Type.TOKEN) vm.onToken(resp.accessToken)
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun login() {
        val req = AuthorizationRequest.Builder(Config.CLIENT_ID, AuthorizationResponse.Type.TOKEN, Config.REDIRECT)
            .setScopes(arrayOf("playlist-read-private", "user-library-read")).build()
        authLauncher.launch(AuthorizationClient.createLoginActivityIntent(this, req))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        lifecycleScope.launch {
            vm.backgroundOn.collect { on ->
                val i = Intent(this@MainActivity, KeepAliveService::class.java)
                if (on) startForegroundService(i) else stopService(i)
            }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF1DB954), background = Color(0xFF121212), surface = Color(0xFF181818))) {
                Root(vm, ::login)
            }
        }
    }
}

@Composable
fun Root(vm: AppViewModel, onLogin: () -> Unit) {
    val tab by vm.tab.collectAsState()
    Scaffold(bottomBar = {
        Column {
            MiniPlayer(vm)
            NavigationBar {
                NavigationBarItem(tab == 0, { vm.tab.value = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Kezdőlap") })
                NavigationBarItem(tab == 1, { vm.tab.value = 1 }, { Icon(Icons.Default.Menu, null) }, label = { Text("Könyvtár") })
                NavigationBarItem(tab == 2, { vm.tab.value = 2 }, { Icon(Icons.Default.Star, null) }, label = { Text("TikTok") })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // A TikTok WebView mindig él (a többi fül alatt rejtve), így a háttérben is tud szólni
            TikTokScreen(vm, visible = tab == 2, modifier = if (tab == 2) Modifier.fillMaxSize() else Modifier.size(240.dp))
            if (tab != 2) Surface(Modifier.fillMaxSize()) {
                if (tab == 0) HomeScreen(vm, onLogin) else LibraryScreen(vm)
            }
        }
    }
}

@Composable
fun MiniPlayer(vm: AppViewModel) {
    val type by vm.nowType.collectAsState()
    val title by vm.nowTitle.collectAsState()
    val sTrack by vm.spotify.track.collectAsState()
    val paused by vm.spotify.paused.collectAsState()
    val shown = if (type == "tiktok") title else (sTrack ?: title)
    if (shown == null) return
    Surface(tonalElevation = 4.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (type == "tiktok") "🎵 " else "") + shown, Modifier.weight(1f), maxLines = 1)
            TextButton({ vm.prev() }) { Text("⏮") }
            TextButton({ vm.toggle() }) { Text(if (type == "tiktok") "⏯" else if (paused) "▶" else "⏸") }
            TextButton({ vm.next() }) { Text("⏭") }
        }
    }
}
