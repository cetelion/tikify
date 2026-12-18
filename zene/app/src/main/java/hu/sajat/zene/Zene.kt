package hu.sajat.zene

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// ===== Config =====
object Config {
    // Spotify Developer Dashboardról: https://developer.spotify.com/dashboard
    const val CLIENT_ID = "4f570ebc72f6470e921d27c81ca24576"
    const val REDIRECT = "zeneapp://callback"
    val TIKTOK_PACKAGES = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
}

// ===== Js =====
object Js {
    /** Háttérbarát oldal + "töltsd le az appot" bannerek/felugrók elrejtése + videó vége esemény */
    const val BG = """(function(){if(window.__z)return;window.__z=1;
try{var st=document.createElement('style');st.textContent='[class*="AppBanner"],[class*="app-banner"],[class*="DownloadApp"],[class*="DivBannerContainer"],[class*="smart-banner"],[class*="OpenApp"],[class*="open-app"],[class*="GetApp"],[data-e2e*="banner"],a[href*="apps.apple.com"],a[href*="play.google.com"],a[href*="onelink"]{display:none!important}';(document.head||document.documentElement).appendChild(st)}catch(e){}
try{Object.defineProperty(document,'hidden',{get:function(){return false}});
Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});}catch(e){}
document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation()},true);
setInterval(function(){
document.querySelectorAll('video').forEach(function(v){v.loop=false;
if(!v.__z){v.__z=1;v.addEventListener('ended',function(){ZeneBridge.ended()})}});
document.querySelectorAll('[role="dialog"]').forEach(function(d){var t=(d.innerText||'').toLowerCase();
if(t.length<500&&(t.indexOf('get the app')>=0||t.indexOf('download tiktok')>=0||t.indexOf('open tiktok')>=0||t.indexOf('get tiktok')>=0)){d.style.display='none'}});
},1000);})();"""

    /** A képernyő közepén lévő videó hangjának neve és linkje */
    const val INFO = """(function(){
function pick(sel){var best=null,bd=1e9;[].slice.call(document.querySelectorAll(sel)).forEach(function(a){
var r=a.getBoundingClientRect();if(r.width>0){var d=Math.abs((r.top+r.bottom)/2-innerHeight/2);if(d<bd){bd=d;best=a}}});return best}
var m=pick('a[href*="/music/"]'),v=pick('a[href*="/video/"]');
var link=location.href.indexOf('/video/')>0?location.href:(v?v.href:location.href);
return JSON.stringify({sound:m?m.innerText:(document.title||''),link:link})})()"""

    const val PAUSE = "document.querySelectorAll('video').forEach(function(v){v.pause()})"
    const val TOGGLE = "document.querySelectorAll('video').forEach(function(v){v.paused?v.play():v.pause()})"
}

// ===== Store =====
data class Item(val type: String, val uri: String, val title: String) // type: "spotify" | "tiktok"

class PlaylistStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("lists", Context.MODE_PRIVATE)

    fun all(): Map<String, List<Item>> {
        val o = JSONObject(sp.getString("d", "{}")!!)
        return o.keys().asSequence().associateWith { k ->
            val a = o.getJSONArray(k)
            (0 until a.length()).map { i ->
                a.getJSONObject(i).let { Item(it.getString("t"), it.getString("u"), it.getString("n")) }
            }
        }
    }

    private fun save(m: Map<String, List<Item>>) {
        val o = JSONObject()
        m.forEach { (k, v) ->
            o.put(k, JSONArray(v.map { JSONObject().put("t", it.type).put("u", it.uri).put("n", it.title) }))
        }
        sp.edit().putString("d", o.toString()).apply()
    }

    fun create(name: String) { val m = all().toMutableMap(); m.putIfAbsent(name, emptyList()); save(m) }
    fun add(name: String, item: Item) { val m = all().toMutableMap(); m[name] = (m[name] ?: emptyList()) + item; save(m) }
    fun remove(name: String, idx: Int) {
        val m = all().toMutableMap(); m[name] = m[name].orEmpty().filterIndexed { i, _ -> i != idx }; save(m)
    }
    fun delete(name: String) { val m = all().toMutableMap(); m.remove(name); save(m) }
}

// ===== SpotifyController =====
/** A lejátszást a Spotify app végzi (App Remote), ezért háttérben is megy, és Premiummal teljes értékű. */
class SpotifyController(private val ctx: Context) {
    private var remote: SpotifyAppRemote? = null
    val connected = MutableStateFlow(false)
    val track = MutableStateFlow<String?>(null)
    val paused = MutableStateFlow(true)
    val error = MutableStateFlow<String?>(null)
    /** null = még nem tudjuk; true = Premium (kérésre lejátszás); false = Free */
    val premium = MutableStateFlow<Boolean?>(null)

    /** A sorból indított szám URI-ja; ha a Spotify másik számra lép, a szám véget ért → onEnded */
    var expected: String? = null
    var onEnded: (() -> Unit)? = null
    private var last: String? = null

    private fun explain(t: Throwable): String = when (t.javaClass.simpleName) {
        "CouldNotFindSpotifyApp" -> "A Spotify app nincs telepítve a telefonon."
        "NotLoggedInException" -> "Jelentkezz be a Spotify appba, majd koppints az Újra gombra."
        "AuthenticationFailedException" -> "Hitelesítési hiba: ellenőrizd a Spotify Dashboardon a package nevet (hu.sajat.zene), az SHA1-et, a redirect URI-t (zeneapp://callback), és hogy az Android SDK be van jelölve."
        "UserNotAuthorizedException" -> "Engedélyezned kell az appot a Spotify felugró ablakában."
        "OfflineModeException" -> "A Spotify offline módban van."
        "UnsupportedFeatureVersionException" -> "Frissítsd a Spotify appot."
        else -> t.javaClass.simpleName + ": " + (t.message ?: "ismeretlen hiba")
    }

    fun connect(context: Context = ctx) {
        connected.value = false
        error.value = null
        val params = ConnectionParams.Builder(Config.CLIENT_ID)
            .setRedirectUri(Config.REDIRECT).showAuthView(true).build()
        SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
            override fun onConnected(r: SpotifyAppRemote) {
                remote = r; connected.value = true; error.value = null
                r.userApi.capabilities.setResultCallback { c -> premium.value = c.canPlayOnDemand }
                r.playerApi.subscribeToPlayerState().setEventCallback { s ->
                    track.value = s.track?.let { "${it.name} – ${it.artist.name}" }
                    paused.value = s.isPaused
                    val u = s.track?.uri
                    val e = expected
                    if (e != null && last == e && u != null && u != e) { expected = null; last = u; onEnded?.invoke() }
                    else last = u
                }
            }
            override fun onFailure(t: Throwable) { connected.value = false; error.value = explain(t) }
        })
    }

    fun play(uri: String) { remote?.playerApi?.play(uri) }
    fun pause() { remote?.playerApi?.pause() }
    fun toggle() { if (paused.value) remote?.playerApi?.resume() else remote?.playerApi?.pause() }
    fun skipNext() { remote?.playerApi?.skipNext() }
    fun skipPrev() { remote?.playerApi?.skipPrevious() }
    fun disconnect() { remote?.let { SpotifyAppRemote.disconnect(it) }; remote = null; connected.value = false }
}

// ===== AppViewModel =====
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val spotify = SpotifyController(app)
    private val store = PlaylistStore(app)
    private val prefs = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val lists = MutableStateFlow(store.all())
    val spotifyLists = MutableStateFlow<List<Item>>(emptyList())
    val spotifyListError = MutableStateFlow<String?>(null)
    val spotifyHint = MutableStateFlow<String?>(null)
    val spotifyFailed = MutableStateFlow(false)
    val loggedIn = MutableStateFlow(false)
    val tab = MutableStateFlow(0)
    /** A rejtett TikTok-lejátszó címe (üres oldal, amíg nem játszunk le TikTok-elemet) */
    val tiktokUrl = MutableStateFlow("about:blank")
    val tiktokLoggedIn = MutableStateFlow(false)
    val onboarding = MutableStateFlow(true)
    val nowType = MutableStateFlow("spotify")
    val nowTitle = MutableStateFlow<String?>(null)
    val backgroundOn = MutableStateFlow(false)
    var evalJs: ((String) -> Unit)? = null

    private var queue = emptyList<Item>()
    private var qi = -1

    init {
        spotify.onEnded = { next() }
        tiktokLoggedIn.value = prefs.getBoolean("tt_ok", false)
    }

    // --- belépések
    fun confirmTikTok() { prefs.edit().putBoolean("tt_ok", true).apply(); tiktokLoggedIn.value = true; checkDone() }
    /** A Spotify kihagyható (pl. ha a fejlesztői app tulajdonosának nincs Premiumja), de a TikTok megerősítése kell */
    fun skipSpotify() { if (tiktokLoggedIn.value) onboarding.value = false }
    private fun checkDone() { if (loggedIn.value && tiktokLoggedIn.value) onboarding.value = false }

    fun connectSpotify(ctx: Context) {
        spotifyHint.value = null
        spotify.connect(ctx)
        viewModelScope.launch {
            delay(12000)
            if (!spotify.connected.value && spotify.error.value == null)
                spotifyHint.value = "Még nem jött válasz a Spotify apptól. Nyisd meg a Spotify appot, jelentkezz be, majd koppints az Újra gombra."
        }
    }

    fun onToken(token: String, ctx: Context) {
        loggedIn.value = true
        spotifyFailed.value = false
        checkDone()
        connectSpotify(ctx)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val c = URL("https://api.spotify.com/v1/me/playlists?limit=50").openConnection() as HttpURLConnection
                c.setRequestProperty("Authorization", "Bearer $token")
                if (c.responseCode != 200) {
                    val body = c.errorStream?.bufferedReader()?.readText().orEmpty()
                    val msg = runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault(body.take(120))
                    val extra = if (c.responseCode == 403)
                        " – A Spotify fejlesztői appot Premium fiók tulajdonolja-e, és fel van-e véve ez a fiók a Dashboard User Management részén?" else ""
                    spotifyListError.value = "Spotify listák (${c.responseCode}): $msg$extra"
                    return@launch
                }
                val items = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("items")
                spotifyListError.value = null
                spotifyLists.value = (0 until items.length()).map {
                    val o = items.getJSONObject(it); Item("spotify", o.getString("uri"), o.getString("name"))
                }
            } catch (e: Exception) { spotifyListError.value = "Spotify listák: ${e.message}" }
        }
    }

    // --- listák
    private fun refresh() { lists.value = store.all() }
    fun reloadLists() = refresh()
    fun createList(n: String) { store.create(n); refresh() }
    fun addToList(n: String, i: Item) { store.add(n, i); refresh() }
    fun removeFromList(n: String, idx: Int) { store.remove(n, idx); refresh() }
    fun deleteList(n: String) { store.delete(n); refresh() }

    // --- lejátszás
    fun playFrom(name: String, idx: Int) {
        queue = lists.value[name].orEmpty()
        if (idx !in queue.indices) return
        qi = idx
        backgroundOn.value = queue.any { it.type == "tiktok" }
        play(queue[idx])
    }
    fun playList(name: String) = playFrom(name, 0)

    /** Önálló elem (pl. Spotify-lista), nem sor része */
    fun playSingle(item: Item) { queue = emptyList(); qi = -1; backgroundOn.value = false; play(item) }

    private fun play(item: Item) {
        nowType.value = item.type
        nowTitle.value = item.title
        if (item.type == "spotify") {
            evalJs?.invoke(Js.PAUSE)
            spotify.expected = if (item.uri.startsWith("spotify:track:")) item.uri else null
            spotify.play(item.uri)
        } else {
            spotify.expected = null
            spotify.pause()
            tiktokUrl.value = item.uri
        }
    }

    fun next() { if (queue.isEmpty()) { spotify.skipNext(); return }; qi = (qi + 1) % queue.size; play(queue[qi]) }
    fun prev() { if (queue.isEmpty()) { spotify.skipPrev(); return }; qi = (qi - 1 + queue.size) % queue.size; play(queue[qi]) }
    fun toggle() { if (nowType.value == "tiktok") evalJs?.invoke(Js.TOGGLE) else spotify.toggle() }
    fun onTikTokEnded() { if (nowType.value == "tiktok") next() }

    override fun onCleared() { spotify.disconnect() }
}

// ===== KeepAliveService =====
/** Előtér-szolgáltatás: életben tartja az appot és a CPU-t, amíg a TikTok-hang szól kikapcsolt képernyővel. */
class KeepAliveService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("zene", "Lejátszás", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "zene").setContentTitle("Zene – lejátszás folyamatban")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(open).build()
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(1, n)
        if (lock == null) lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zene:play").apply { acquire() }
        return START_STICKY
    }

    override fun onDestroy() { lock?.release(); lock = null }
}

// ===== OverlayService =====
/** Mozgatható lebegő gombsor a TikTok app fölött: + Zene, ↩ Vissza, ✕ */
class OverlayService : Service() {
    private var root: View? = null
    private var wm: WindowManager? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("zene_overlay", "Lebegő gombsor", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "zene_overlay")
            .setContentTitle("Zene – lebegő gombsor aktív").setSmallIcon(android.R.drawable.ic_media_play).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(2, n)
        if (root == null) show()
        return START_NOT_STICKY
    }

    private fun button(label: String, onClick: (() -> Unit)?): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    private fun show() {
        val d = resources.displayMetrics.density
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF8B7CFF.toInt(), 0xFFFF7AA8.toInt()))
                .apply { cornerRadius = 40 * d }
            elevation = 8 * d
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (12 * d).toInt(); y = (200 * d).toInt() }

        val handle = button("⋮⋮", null)
        handle.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = sx + (e.rawX - tx).toInt(); lp.y = sy + (e.rawY - ty).toInt()
                        w.updateViewLayout(bar, lp)
                    }
                }
                return true
            }
        })
        bar.addView(handle)
        bar.addView(button("+ Zene") {
            startActivity(Intent(this, AddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        bar.addView(button("↩ Vissza") {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        })
        bar.addView(button("✕") { stopSelf() })
        w.addView(bar, lp)
        wm = w; root = bar
    }

    override fun onDestroy() {
        root?.let { runCatching { wm?.removeView(it) } }
        root = null
    }
}

// ===== AddActivity =====
private val TT_URL = Regex("https?://[^\\s]*tiktok\\.com[^\\s]*")
private val ANY_URL = Regex("https?://[^\\s]+")

/**
 * Átlátszó "zene hozzáadása" ablak a TikTok fölött. Két úton érkezik a videó linkje:
 * a TikTok megosztási listájából (Megosztás → Zene), vagy a vágólapról (Link másolása + lebegő "+ Zene" gomb).
 */
class AddActivity : ComponentActivity() {
    private var link by mutableStateOf("")
    private var title by mutableStateOf("")
    private var clipDone = false

    private fun readClip() {
        if (clipDone) return
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = cm.primaryClip
        val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
        val m = TT_URL.find(txt)
        if (m != null) {
            clipDone = true
            link = m.value
            if (title.isBlank()) title = txt.replace(m.value, "").trim().take(80)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) readClip()
    }

    private fun fetchTitle(url: String): String? = runCatching {
        val c = URL("https://www.tiktok.com/oembed?url=" + URLEncoder.encode(url, "UTF-8")).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        val o = JSONObject(c.inputStream.bufferedReader().readText())
        val a = o.optString("author_name"); val t = o.optString("title")
        listOf(a, t).filter { it.isNotBlank() }.joinToString(" – ").take(90).ifBlank { null }
    }.getOrNull()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_SEND) {
            val t = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val m = TT_URL.find(t) ?: ANY_URL.find(t)
            if (m != null) { link = m.value; title = t.replace(m.value, "").trim().take(80) } else title = t.take(80)
            clipDone = true
        }
        val store = PlaylistStore(this)
        setContent {
            ZeneTheme {
                val names = remember { store.all().keys.toList() }
                var target by remember { mutableStateOf(names.firstOrNull() ?: "Kedvencek") }
                LaunchedEffect(Unit) { delay(400); readClip() }
                LaunchedEffect(link) {
                    if (link.contains("tiktok.com") && title.isBlank()) {
                        val t = withContext(Dispatchers.IO) { fetchTitle(link) }
                        if (t != null && title.isBlank()) title = t
                    }
                }
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text("Zene hozzáadása") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(link, { link = it }, label = { Text("TikTok videó linkje") })
                            OutlinedTextField(title, { title = it }, label = { Text("Cím (átírható)") })
                            OutlinedTextField(target, { target = it }, label = { Text("Lista neve (újat is létrehoz)") }, singleLine = true)
                            names.take(4).forEach { n -> TextButton({ target = n }) { Text(n) } }
                            if (link.isBlank()) Text(
                                "Nincs link. A TikTokban koppints a Megosztás → Link másolása lehetőségre, majd újra a + Zene gombra.",
                                fontSize = 12.sp
                            )
                        }
                    },
                    confirmButton = {
                        TextButton({
                            if (link.isBlank()) {
                                Toast.makeText(this@AddActivity, "Előbb add meg a videó linkjét", Toast.LENGTH_SHORT).show()
                            } else {
                                store.add(target.ifBlank { "Kedvencek" }, Item("tiktok", link.trim(), title.ifBlank { "TikTok videó" }))
                                Toast.makeText(this@AddActivity, "Hozzáadva ✔", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }) { Text("Hozzáadás") }
                    },
                    dismissButton = { TextButton({ finish() }) { Text("Mégse") } }
                )
            }
        }
    }
}

// ===== Theme =====
object Pal {
    val bg = Color(0xFF0D0E13)
    val card = Color(0xFF171A23)
    val card2 = Color(0xFF212636)
    val accent = Color(0xFF8B7CFF)
    val accent2 = Color(0xFFFF7AA8)
    val text2 = Color(0xFF9AA0B4)
    val ok = Color(0xFF5CE0A8)
}

val AccentBrush = Brush.linearGradient(listOf(Pal.accent, Pal.accent2))

@Composable
fun ZeneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Pal.accent, background = Pal.bg, surface = Pal.bg,
            onSurface = Color.White, onBackground = Color.White,
            surfaceVariant = Pal.card, secondaryContainer = Pal.card2
        ),
        content = content
    )
}

private val tilePalettes = listOf(
    listOf(Color(0xFF7C5CFF), Color(0xFF3FA9F5)),
    listOf(Color(0xFFFF7AA8), Color(0xFFFFB86B)),
    listOf(Color(0xFF34D3A0), Color(0xFF2B7FFF)),
    listOf(Color(0xFFFF6B6B), Color(0xFF8B5CF6)),
    listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
    listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6))
)

/** Színes, a névből generált borítócsempe */
@Composable
fun CoverTile(name: String, tileSize: Dp, modifier: Modifier = Modifier) {
    val p = tilePalettes[(name.hashCode() and 0x7fffffff) % tilePalettes.size]
    Box(
        modifier.size(tileSize).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(p)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.take(1).uppercase(), fontSize = (tileSize.value * 0.42f).sp,
            fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.92f)
        )
    }
}

// ===== Screens =====
fun tiktokLaunchIntent(ctx: Context): Intent? =
    Config.TIKTOK_PACKAGES.firstNotNullOfOrNull { ctx.packageManager.getLaunchIntentForPackage(it) }

// ---------- közös elemek ----------

@Composable
private fun SectionTitle(t: String) = Text(t, fontSize = 20.sp, fontWeight = FontWeight.Bold)

@Composable
private fun PlayButton(onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(AccentBrush).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text("▶", color = Color.White, fontSize = 15.sp) }
}

@Composable
private fun TypeBadge(type: String) {
    val tt = type == "tiktok"
    val c = if (tt) Pal.accent2 else Pal.accent
    Text(
        if (tt) "TikTok" else "Spotify", color = c, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun StatusCard(title: String, subtitle: String, ok: Boolean, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.card).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Pal.ok else Pal.accent2))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(subtitle, color = Pal.text2, fontSize = 13.sp)
        }
        if (action != null) Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = Pal.accent)) { Text(action) }
    }
}

private fun spotifySubtitle(loggedIn: Boolean, connected: Boolean, premium: Boolean?, err: String?): String = when {
    !loggedIn -> "Jelentkezz be a lejátszáshoz"
    err != null -> "Nem sikerült csatlakozni"
    !connected -> "Csatlakozás a Spotify apphoz…"
    premium == true -> "Premium ✔ – teljes funkciók"
    premium == false -> "Free fiók – korlátozott lejátszás (véletlen sorrend, reklámok, kevés átugrás)"
    else -> "Csatlakozva"
}

/** A Spotify-hibák látható kiírása (hogy ne csak "Betöltés…" legyen) */
@Composable
private fun SpotifyProblem(vm: AppViewModel) {
    val err by vm.spotify.error.collectAsState()
    val hint by vm.spotifyHint.collectAsState()
    val listErr by vm.spotifyListError.collectAsState()
    val connected by vm.spotify.connected.collectAsState()
    val msg = err ?: (if (!connected) hint else null)
    if (msg != null) Text(msg, color = Pal.accent2, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    listErr?.let { Text(it, color = Pal.accent2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
}

@Composable
private fun PlaylistCard(name: String, count: Int?, onClick: () -> Unit) {
    Column(Modifier.width(130.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        CoverTile(name, 130.dp)
        Text(name, maxLines = 1, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
        Text(if (count != null) "$count elem" else "Spotify", color = Pal.text2, fontSize = 12.sp)
    }
}

// ---------- belépés ----------

@Composable
fun WelcomeScreen(vm: AppViewModel, onLogin: () -> Unit) {
    val ctx = LocalContext.current
    val sp by vm.loggedIn.collectAsState()
    val connected by vm.spotify.connected.collectAsState()
    val premium by vm.spotify.premium.collectAsState()
    val err by vm.spotify.error.collectAsState()
    val tt by vm.tiktokLoggedIn.collectAsState()
    val installed = remember { tiktokLaunchIntent(ctx) != null }
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A1F5C), Pal.bg))).padding(28.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Zene", fontSize = 48.sp, fontWeight = FontWeight.ExtraBold)
        Text("Spotify és TikTok hangok egy helyen, közös listákban.", color = Pal.text2, fontSize = 16.sp)
        Spacer(Modifier.height(28.dp))
        StatusCard(
            "Spotify", spotifySubtitle(sp, connected, premium, err), sp && connected,
            if (sp && connected) null else if (sp) "Újra" else "Belépés", onLogin
        )
        SpotifyProblem(vm)
        Spacer(Modifier.height(12.dp))
        StatusCard(
            "TikTok",
            when {
                tt -> "Megerősítve ✔"
                !installed -> "A TikTok app nincs telepítve a telefonon"
                else -> "Kötelező – nyisd meg a TikTok appot, jelentkezz be, majd erősítsd meg itt"
            },
            tt, if (tt) null else if (installed) "Megnyitás" else "Telepítés"
        ) {
            if (installed) tiktokLaunchIntent(ctx)?.let { ctx.startActivity(it) }
            else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + Config.TIKTOK_PACKAGES[0]))) }
        }
        if (!tt && installed) TextButton({ vm.confirmTikTok() }) { Text("Bejelentkeztem a TikTok appban ✔") }
        if (tt && !(sp && connected)) TextButton({ vm.skipSpotify() }) { Text("Spotify nélkül tovább", color = Pal.text2) }
    }
}

// ---------- kezdőlap ----------

@Composable
fun HomeScreen(vm: AppViewModel, onLogin: () -> Unit) {
    val sp by vm.loggedIn.collectAsState()
    val connected by vm.spotify.connected.collectAsState()
    val premium by vm.spotify.premium.collectAsState()
    val err by vm.spotify.error.collectAsState()
    val listErr by vm.spotifyListError.collectAsState()
    val lists by vm.lists.collectAsState()
    val spLists by vm.spotifyLists.collectAsState()

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Szia 👋", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Text("Mit hallgatunk ma?", color = Pal.text2)
        }
        if (!(sp && connected) || premium == false) item {
            Column {
                StatusCard(
                    "Spotify", spotifySubtitle(sp, connected, premium, err), sp && connected && premium == true,
                    if (sp && connected) null else if (sp) "Újra" else "Belépés", onLogin
                )
                SpotifyProblem(vm)
            }
        }
        item { SectionTitle("Saját listák") }
        item {
            if (lists.isEmpty()) Text("Még nincs listád. A TikTok fülről a + Zene gombbal vagy a Könyvtárban hozhatsz létre.", color = Pal.text2, fontSize = 14.sp)
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(lists.keys.toList()) { n -> PlaylistCard(n, lists[n]?.size ?: 0) { vm.playList(n) } }
            }
        }
        item { SectionTitle("Spotify listáid") }
        item {
            if (spLists.isEmpty()) Text(
                if (!sp) "Belépés után itt jelennek meg." else if (listErr != null) "A listák nem töltődtek be (részletek fent)." else "Betöltés…",
                color = Pal.text2, fontSize = 14.sp
            ) else LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(spLists) { s -> PlaylistCard(s.title, null) { vm.playSingle(s) } }
            }
        }
    }
}

// ---------- könyvtár ----------

@Composable
fun LibraryScreen(vm: AppViewModel) {
    val lists by vm.lists.collectAsState()
    val spLists by vm.spotifyLists.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    var newDialog by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Könyvtár", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Button({ newDialog = true }, colors = ButtonDefaults.buttonColors(containerColor = Pal.accent)) { Text("+ Új lista") }
            }
        }
        lists.forEach { (name, entries) ->
            item(key = "c$name") {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.card)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { open = if (open == name) null else name }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverTile(name, 52.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("${entries.size} elem", color = Pal.text2, fontSize = 13.sp)
                        }
                        PlayButton { vm.playList(name) }
                    }
                    if (open == name) {
                        entries.forEachIndexed { i, entry ->
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.playFrom(name, i) }.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TypeBadge(entry.type)
                                Spacer(Modifier.width(10.dp))
                                Text(entry.title, Modifier.weight(1f), maxLines = 1, fontSize = 14.sp)
                                TextButton({ vm.removeFromList(name, i) }) { Text("✕", color = Pal.text2) }
                            }
                        }
                        TextButton({ vm.deleteList(name) }, Modifier.padding(horizontal = 8.dp)) { Text("Lista törlése", color = Pal.accent2) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)); SectionTitle("Spotify listáid") }
        items(spLists) { s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.playSingle(s) }.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverTile(s.title, 44.dp)
                Spacer(Modifier.width(12.dp))
                Text(s.title, maxLines = 1)
            }
        }
    }
    if (newDialog) NameDialog("Új lista", { newDialog = false }) { vm.createList(it); newDialog = false }
}

@Composable
fun NameDialog(title: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(t, { t = it }, singleLine = true) },
        confirmButton = { TextButton({ if (t.isNotBlank()) onOk(t.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Mégse") } }
    )
}

// ---------- TikTok ----------

/** A TikTok fül: megnyitja a valódi TikTok appot, a lebegő gombsorral */
@Composable
fun TikTokTab(onOpen: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("TikTok", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text("A valódi TikTok app nyílik meg, rajta egy mozgatható gombsorral.", color = Pal.text2)
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(AccentBrush).padding(20.dp)) {
                Text("Nézz TikTokot, mentsd a hangokat", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(14.dp))
                Button(onOpen, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Pal.bg)) { Text("TikTok megnyitása") }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.card).padding(16.dp)) {
                Text("Így mentesz egy videót a listába", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "1. A TikTokban koppints a Megosztás → Link másolása lehetőségre.\n" +
                        "2. Koppints a lebegő „+ Zene” gombra, és válaszd ki a listát.\n" +
                        "3. A „↩ Vissza” gomb visszahoz ide. A ⋮⋮ fogantyúval mozgathatod a gombsort.\n\n" +
                        "Gyorsabb út: Megosztás → Zene (az app megjelenik a TikTok megosztási listájában, a link magától bekerül).",
                    color = Pal.text2, fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
                Text("Első alkalommal a Megjelenítés más alkalmazások fölött engedélyt kell megadnod.", color = Pal.text2, fontSize = 12.sp)
            }
        }
    }
}

/** Rejtett lejátszó: a mentett TikTok-videók hangját ez játssza le (a felületen nem látszik) */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TikTokPlayer(vm: AppViewModel, modifier: Modifier) {
    val url by vm.tiktokUrl.collectAsState()
    AndroidView(modifier = modifier, factory = { ctx ->
        WebView(ctx).apply {
            setBackgroundColor(0xFF0D0E13.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(object {
                @JavascriptInterface fun ended() { Handler(Looper.getMainLooper()).post { vm.onTikTokEnded() } }
            }, "ZeneBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val u = r.url
                    val sch = u.scheme ?: return false
                    if (sch != "http" && sch != "https") return true
                    val h = u.host.orEmpty()
                    return h.contains("play.google.com") || h.contains("apps.apple.com") || h.contains("onelink.me") || h.contains("app.adjust.com")
                }
                override fun onPageStarted(v: WebView, u: String?, f: Bitmap?) { v.evaluateJavascript(Js.BG, null) }
                override fun onPageFinished(v: WebView, u: String?) { v.evaluateJavascript(Js.BG, null) }
            }
            vm.evalJs = { js -> evaluateJavascript(js, null) }
            loadUrl(url)
        }
    }, update = { if (it.url != url && url.isNotEmpty()) it.loadUrl(url) })
}

// ===== MainActivity =====
class MainActivity : ComponentActivity() {
    private val vm by viewModels<AppViewModel>()

    private val authLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val resp = AuthorizationClient.getResponse(r.resultCode, r.data)
        if (resp.type == AuthorizationResponse.Type.TOKEN) vm.onToken(resp.accessToken, this)
        else {
            vm.spotifyFailed.value = true
            vm.spotify.error.value = "Spotify belépés sikertelen (${resp.type})" + (resp.error?.let { ": $it" } ?: "")
        }
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun login() {
        if (vm.loggedIn.value) { vm.connectSpotify(this); return }
        val req = AuthorizationRequest.Builder(Config.CLIENT_ID, AuthorizationResponse.Type.TOKEN, Config.REDIRECT)
            .setScopes(arrayOf("playlist-read-private", "user-library-read")).build()
        authLauncher.launch(AuthorizationClient.createLoginActivityIntent(this, req))
    }

    /** Megnyitja a valódi TikTok appot, és elindítja a lebegő gombsort */
    private fun openTikTok() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Engedélyezd a „Megjelenítés más alkalmazások fölött” opciót, majd koppints újra a TikTok fülre.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val launch = tiktokLaunchIntent(this)
        if (launch == null) {
            Toast.makeText(this, "A TikTok app nincs telepítve.", Toast.LENGTH_LONG).show()
            return
        }
        startForegroundService(Intent(this, OverlayService::class.java))
        startActivity(launch)
    }

    override fun onResume() {
        super.onResume()
        stopService(Intent(this, OverlayService::class.java)) // az appban nincs szükség a lebegő gombsorra
        vm.reloadLists()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0D0E13.toInt()
        window.navigationBarColor = 0xFF171A23.toInt()
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        lifecycleScope.launch {
            vm.backgroundOn.collect { on ->
                val i = Intent(this@MainActivity, KeepAliveService::class.java)
                if (on) startForegroundService(i) else stopService(i)
            }
        }
        setContent { ZeneTheme { Root(vm, ::login, ::openTikTok) } }
    }
}

@Composable
fun Root(vm: AppViewModel, onLogin: () -> Unit, onOpenTikTok: () -> Unit) {
    val tab by vm.tab.collectAsState()
    val onb by vm.onboarding.collectAsState()

    Scaffold(containerColor = Pal.bg, bottomBar = {
        if (!onb) Column {
            MiniPlayer(vm)
            NavigationBar(containerColor = Pal.card) {
                val colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Pal.accent, selectedTextColor = Pal.accent, indicatorColor = Pal.card2,
                    unselectedIconColor = Pal.text2, unselectedTextColor = Pal.text2
                )
                NavigationBarItem(tab == 0, { vm.tab.value = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Kezdőlap") }, colors = colors)
                NavigationBarItem(tab == 1, { vm.tab.value = 1 }, { Icon(Icons.Default.Menu, null) }, label = { Text("Könyvtár") }, colors = colors)
                NavigationBarItem(tab == 2, { vm.tab.value = 2; onOpenTikTok() }, { Icon(Icons.Default.Star, null) }, label = { Text("TikTok") }, colors = colors)
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // Rejtett TikTok-lejátszó: a háttérben ez játssza a mentett TikTok-hangokat
            TikTokPlayer(vm, Modifier.size(240.dp))
            Surface(Modifier.fillMaxSize(), color = Pal.bg) {
                when {
                    onb -> WelcomeScreen(vm, onLogin)
                    tab == 0 -> HomeScreen(vm, onLogin)
                    tab == 1 -> LibraryScreen(vm)
                    else -> TikTokTab(onOpenTikTok)
                }
            }
        }
    }
}

@Composable
private fun Ctl(label: String, onClick: () -> Unit) {
    Text(label, fontSize = 22.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onClick).padding(8.dp))
}

@Composable
fun MiniPlayer(vm: AppViewModel) {
    val type by vm.nowType.collectAsState()
    val title by vm.nowTitle.collectAsState()
    val sTrack by vm.spotify.track.collectAsState()
    val paused by vm.spotify.paused.collectAsState()
    val shown = if (type == "tiktok") title else (sTrack ?: title)
    if (shown == null) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp)).background(Pal.card2).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverTile(shown, 42.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(shown, maxLines = 1, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(if (type == "tiktok") "TikTok hang" else "Spotify", color = Pal.text2, fontSize = 12.sp)
        }
        Ctl("⏮") { vm.prev() }
        Ctl(if (type == "tiktok") "⏯" else if (paused) "▶" else "⏸") { vm.toggle() }
        Ctl("⏭") { vm.next() }
    }
}
