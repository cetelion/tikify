package hu.sajat.zene

import android.content.Context
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlinx.coroutines.flow.MutableStateFlow

/** A lejátszást a Spotify app végzi (App Remote), ezért háttérben is megy, és Premiummal teljes értékű. */
class SpotifyController(private val ctx: Context) {
    private var remote: SpotifyAppRemote? = null
    val connected = MutableStateFlow(false)
    val track = MutableStateFlow<String?>(null)
    val paused = MutableStateFlow(true)
    val error = MutableStateFlow<String?>(null)

    /** A sorból indított szám URI-ja; ha a Spotify másik számra lép, a szám véget ért → onEnded */
    var expected: String? = null
    var onEnded: (() -> Unit)? = null
    private var last: String? = null

    fun connect() {
        val params = ConnectionParams.Builder(Config.CLIENT_ID)
            .setRedirectUri(Config.REDIRECT).showAuthView(true).build()
        SpotifyAppRemote.connect(ctx, params, object : Connector.ConnectionListener {
            override fun onConnected(r: SpotifyAppRemote) {
                remote = r; connected.value = true; error.value = null
                r.playerApi.subscribeToPlayerState().setEventCallback { s ->
                    track.value = s.track?.let { "${it.name} – ${it.artist.name}" }
                    paused.value = s.isPaused
                    val u = s.track?.uri
                    val e = expected
                    if (e != null && last == e && u != null && u != e) { expected = null; last = u; onEnded?.invoke() }
                    else last = u
                }
            }
            override fun onFailure(t: Throwable) { connected.value = false; error.value = t.message }
        })
    }

    fun play(uri: String) { remote?.playerApi?.play(uri) }
    fun pause() { remote?.playerApi?.pause() }
    fun toggle() { if (paused.value) remote?.playerApi?.resume() else remote?.playerApi?.pause() }
    fun skipNext() { remote?.playerApi?.skipNext() }
    fun skipPrev() { remote?.playerApi?.skipPrevious() }
    fun disconnect() { remote?.let { SpotifyAppRemote.disconnect(it) }; remote = null; connected.value = false }
}
