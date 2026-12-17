package hu.sajat.zene

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import org.json.JSONTokener

@Composable
fun HomeScreen(vm: AppViewModel, onLogin: () -> Unit) {
    val loggedIn by vm.loggedIn.collectAsState()
    val connected by vm.spotify.connected.collectAsState()
    val err by vm.spotify.error.collectAsState()
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Zene", style = MaterialTheme.typography.headlineLarge)
        if (!loggedIn) Button(onLogin) { Text("Bejelentkezés Spotifyba") }
        else Text(if (connected) "Spotify csatlakoztatva ✔" else "Csatlakozás a Spotify apphoz…")
        err?.let { Text("Hiba: $it", color = MaterialTheme.colorScheme.error) }
        Text("A Spotify appnak telepítve és Premium fiókkal bejelentkezve kell lennie a telefonon. " +
            "A TikTok-elemek a TikTok fülön bejelentkezett fiókkal szólnak.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun LibraryScreen(vm: AppViewModel) {
    val lists by vm.lists.collectAsState()
    val spLists by vm.spotifyLists.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    var newDialog by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Saját listák", style = MaterialTheme.typography.titleLarge)
                TextButton({ newDialog = true }) { Text("+ Új lista") }
            }
        }
        lists.forEach { (name, items) ->
            item(key = "h$name") {
                Row(Modifier.fillMaxWidth().clickable { open = if (open == name) null else name }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("$name (${items.size})", Modifier.weight(1f))
                    TextButton({ vm.playList(name) }) { Text("▶ Lejátszás") }
                    TextButton({ vm.deleteList(name) }) { Text("Törlés") }
                }
            }
            if (open == name) items(items.size, key = { "$name#$it" }) { i ->
                val it = items[i]
                Row(Modifier.fillMaxWidth().clickable { vm.playFrom(name, i) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text((if (it.type == "tiktok") "🎵 " else "🟢 ") + it.title, Modifier.weight(1f), maxLines = 1)
                    TextButton({ vm.removeFromList(name, i) }) { Text("✕") }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)); Text("Spotify listáid", style = MaterialTheme.typography.titleLarge) }
        items(spLists) { s ->
            Text(s.title, Modifier.fillMaxWidth().clickable { vm.playSingle(s) }.padding(vertical = 10.dp))
        }
    }
    if (newDialog) NameDialog("Új lista", { newDialog = false }) { vm.createList(it); newDialog = false }
}

@Composable
fun NameDialog(title: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, singleLine = true) },
        confirmButton = { TextButton({ if (t.isNotBlank()) onOk(t.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Mégse") } })
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TikTokScreen(vm: AppViewModel, visible: Boolean, modifier: Modifier) {
    val url by vm.tiktokUrl.collectAsState()
    val lists by vm.lists.collectAsState()
    var web by remember { mutableStateOf<WebView?>(null) }
    var dialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }

    Box(modifier) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(object {
                    @JavascriptInterface fun ended() { Handler(Looper.getMainLooper()).post { vm.onTikTokEnded() } }
                }, "ZeneBridge")
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(v: WebView, u: String?, f: Bitmap?) { v.evaluateJavascript(Js.BG, null) }
                    override fun onPageFinished(v: WebView, u: String?) { v.evaluateJavascript(Js.BG, null) }
                }
                vm.evalJs = { js -> evaluateJavascript(js, null) }
                loadUrl(url); web = this
            }
        }, update = { if (it.url != url && url.isNotEmpty()) it.loadUrl(url) })

        if (visible) FloatingActionButton({
            web?.evaluateJavascript(Js.INFO) { raw ->
                runCatching {
                    val o = JSONObject(JSONTokener(raw).nextValue() as String)
                    title = o.getString("sound").trim(); link = o.getString("link")
                }.onFailure { title = web?.title.orEmpty(); link = web?.url.orEmpty() }
                if (target.isEmpty()) target = lists.keys.firstOrNull() ?: "Kedvencek"
                dialog = true
            }
        }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Default.Add, "Hozzáadás listához") }
    }

    if (visible && dialog) AlertDialog(onDismissRequest = { dialog = false }, title = { Text("Hozzáadás a listához") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Cím (átírható)") })
                OutlinedTextField(link, { link = it }, label = { Text("Videó linkje") })
                OutlinedTextField(target, { target = it }, label = { Text("Lista neve (újat is létrehoz)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton({
                vm.addToList(target.ifBlank { "Kedvencek" }, Item("tiktok", link, title.ifBlank { "TikTok videó" }))
                dialog = false
            }) { Text("Hozzáadás") }
        },
        dismissButton = { TextButton({ dialog = false }) { Text("Mégse") } })
}
