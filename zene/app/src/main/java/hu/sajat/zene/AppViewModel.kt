package hu.sajat.zene

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val spotify = SpotifyController(app)
    private val store = PlaylistStore(app)

    val lists = MutableStateFlow(store.all())
    val spotifyLists = MutableStateFlow<List<Item>>(emptyList())
    val loggedIn = MutableStateFlow(false)
    val tab = MutableStateFlow(0)
    val tiktokUrl = MutableStateFlow("https://www.tiktok.com/")
    val nowType = MutableStateFlow("spotify")
    val nowTitle = MutableStateFlow<String?>(null)
    val backgroundOn = MutableStateFlow(false)
    var evalJs: ((String) -> Unit)? = null

    private var queue = emptyList<Item>()
    private var qi = -1

    init { spotify.onEnded = { next() } }

    fun onToken(token: String) {
        loggedIn.value = true
        spotify.connect()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val c = URL("https://api.spotify.com/v1/me/playlists?limit=50").openConnection() as HttpURLConnection
                c.setRequestProperty("Authorization", "Bearer $token")
                val items = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("items")
                spotifyLists.value = (0 until items.length()).map {
                    val o = items.getJSONObject(it); Item("spotify", o.getString("uri"), o.getString("name"))
                }
            }
        }
    }

    private fun refresh() { lists.value = store.all() }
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
