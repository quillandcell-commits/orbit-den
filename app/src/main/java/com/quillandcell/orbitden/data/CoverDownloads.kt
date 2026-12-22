package com.quillandcell.orbitden.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import com.quillandcell.orbitden.data.db.GameWithDiscs
import com.quillandcell.orbitden.domain.CoverIndex
import com.quillandcell.orbitden.domain.LaunchPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional box art from the public libretro-thumbnails collection on GitHub. This is the ONLY code in the
 * app that uses the network, and only after the player said yes. A request is a plain HTTPS image request:
 * the picture's file name (the game's name) is in the address and nothing else is sent. Which picture
 * belongs to a game is worked out on the phone from a list that comes with the app ([CoverIndex]).
 */
class CoverDownloads(context: Context, private val library: LibraryRepository, private val scope: CoroutineScope) {
    data class State(
        val asked: Boolean = false, val enabled: Boolean = false, val wifiOnly: Boolean = true,
        val running: Boolean = false, val done: Int = 0, val total: Int = 0,
        val waitingForWifi: Boolean = false, val message: String? = null,
    )

    private enum class Got { OK, MISSING, OFFLINE, SLOW_DOWN }

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("covers", Context.MODE_PRIVATE)
    private val net = app.getSystemService(ConnectivityManager::class.java)
    private val identity = DiscIdentity(app)
    private val missFile = File(app.filesDir, "cover_misses.txt")     // games with no picture: not looked up again
    private val lock = Mutex()
    @Volatile private var job: Job? = null
    @Volatile private var again = false
    @Volatile private var connection: HttpURLConnection? = null
    private var waiter: ConnectivityManager.NetworkCallback? = null
    /** Set while a game is on screen: covers wait, so they never cost a game any speed. */
    @Volatile var gameOnScreen = false

    private val _state = MutableStateFlow(State(prefs.getBoolean("asked", false), prefs.getBoolean("enabled", false), prefs.getBoolean("wifi_only", true)))
    val state: StateFlow<State> = _state.asStateFlow()

    fun answerPrompt(yes: Boolean) { prefs.edit().putBoolean("asked", true).apply(); _state.update { it.copy(asked = true) }; setEnabled(yes) }

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean("enabled", on).putBoolean("asked", true).apply()
        _state.update { it.copy(enabled = on, asked = true, waitingForWifi = false) }
        if (on) start() else {
            job?.cancel(); stopWaiting()
            connection?.let { c -> scope.launch(Dispatchers.IO) { runCatching { c.disconnect() } } }   // hang up now, not after the picture
        }
    }

    fun setWifiOnly(on: Boolean) {
        prefs.edit().putBoolean("wifi_only", on).apply()
        _state.update { it.copy(wifiOnly = on) }
        stopWaiting()   // it was waiting for the other kind of connection
        start()
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** Looks for missing covers in the background. Does nothing when there is nothing to do. */
    @Synchronized fun start() {
        if (!_state.value.enabled) return
        if (job?.isActive == true) { again = true; return }   // the library grew meanwhile: one more round
        job = scope.launch(Dispatchers.IO) { do { again = false; run(manual = false) } while (again) }
    }

    /** "Refresh covers": the player's own pictures again, then every game still without one. */
    @Synchronized fun refresh() {
        val old = job
        job = scope.launch(Dispatchers.IO) {
            old?.cancel(); old?.join()
            library.rescanAll()
            if (!_state.value.enabled) { say("Your own cover pictures are up to date. Downloading covers is off in Settings."); return@launch }
            missFile.delete()
            run(manual = true)
        }
    }

    suspend fun forgetMiss(groupKey: String) = withContext(Dispatchers.IO) {
        val left = misses() - LaunchPlan.gameKey(groupKey)
        missFile.writeText(left.joinToString("\n"))
    }

    fun cacheBytes(): Long = library.downloadedCovers().sumOf { it.length() }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        job?.cancel(); job?.join()
        library.clearDownloadedCovers()
        missFile.delete()
        Unit
    }

    private fun misses(): Set<String> = if (missFile.isFile) missFile.readLines().filter { it.isNotEmpty() }.toSet() else emptySet()
    private fun say(m: String) = _state.update { it.copy(message = m) }

    private suspend fun run(manual: Boolean) = lock.withLock {
        library.scanning.first { !it }     // the player's own pictures come first
        val misses = misses().toMutableSet()
        val todo = library.gamesWithoutCover().filter { LaunchPlan.gameKey(it.game.groupKey) !in misses }
        if (todo.isEmpty()) { if (manual) say("Every game already has a cover."); return@withLock }
        var got = 0; var none = 0
        var stopped: String? = null
        _state.update { it.copy(running = true, done = 0, total = todo.size, waitingForWifi = false) }
        try {
            val index = app.assets.open("cover_index.tsv").bufferedReader().useLines { CoverIndex(it) }
            for ((i, g) in todo.withIndex()) {
                _state.update { it.copy(done = i) }
                var picture: String?
                do { while (gameOnScreen) delay(2000); picture = match(index, g) } while (picture == null && gameOnScreen)
                if (picture == null) { misses += LaunchPlan.gameKey(g.game.groupKey); none++; continue }
                if (!mayDownload()) { waitForNetwork(); stopped = if (_state.value.wifiOnly) "Covers will download when you're on Wi-Fi." else "Covers will download when you're online."; break }
                when (fetch(picture, g)) {
                    Got.OK -> got++
                    Got.MISSING -> { misses += LaunchPlan.gameKey(g.game.groupKey); none++ }
                    Got.OFFLINE -> { waitForNetwork(); stopped = "Couldn't reach the cover collection. Orbit Den will try again later."; break }
                    Got.SLOW_DOWN -> { stopped = "The cover collection is busy. The rest will download next time you open Orbit Den."; break }
                }
                delay(150)   // be a polite guest
            }
        } finally {
            missFile.writeText(misses.joinToString("\n"))
            _state.update { it.copy(running = false, done = 0, total = 0) }
        }
        when {
            stopped != null -> if (manual) say(stopped)
            got > 0 -> say("Added $got cover${if (got == 1) "" else "s"}.")
            manual -> say("No new covers found for ${if (none == 1) "1 game" else "$none games"}. You can set your own with a long press.")
        }
    }

    private fun match(index: CoverIndex, g: GameWithDiscs): String? {
        val first = g.orderedDiscs.firstOrNull() ?: return null
        val names = (listOf(g.game.title) + g.orderedDiscs.map { it.fileName }).distinct()
        val header = identity.header(g.game.folderId, first)
        return index.find(header, names)
            ?: identity.trackSum(g.game.folderId, first, index::knowsTrackSize) { job?.isCancelled == true || gameOnScreen }
                ?.let { (size, crc) -> index.findBySum(size, crc) }
    }

    private fun mayDownload(): Boolean {
        val c = net.getNetworkCapabilities(net.activeNetwork ?: return false) ?: return false
        return c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (!_state.value.wifiOnly || c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }

    private suspend fun fetch(picture: String, g: GameWithDiscs): Got {
        repeat(2) { attempt ->
            val c = URL(BASE + Uri.encode(picture) + ".png").openConnection() as HttpURLConnection
            try {
                connection = c
                c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.instanceFollowRedirects = false
                c.useCaches = false
                c.setRequestProperty("User-Agent", "OrbitDen")   // Android's default names the phone model: don't send that
                when (c.responseCode) {
                    200 -> {
                        val bytes = readLimited(c)
                        currentCoroutineContext().ensureActive()   // switched off meanwhile: keep nothing
                        val bmp = decode(bytes) ?: return Got.MISSING
                        return if (library.setDownloadedCover(g.game.id, bmp)) Got.OK else Got.MISSING
                    }
                    403, 429 -> return Got.SLOW_DOWN
                    in 500..599 -> if (attempt == 1) return Got.SLOW_DOWN
                    else -> return Got.MISSING
                }
            } catch (e: IOException) {
                if (attempt == 1) return Got.OFFLINE
            } finally { connection = null; c.disconnect() }
            currentCoroutineContext().ensureActive()
            delay(1500)
        }
        return Got.OFFLINE
    }

    private fun readLimited(c: HttpURLConnection): ByteArray = c.inputStream.use { s ->
        val out = ByteArrayOutputStream()
        val b = ByteArray(16 * 1024)
        while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > MAX_BYTES) throw IOException("too big") }
        out.toByteArray()
    }

    private fun decode(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= 480 && o.outHeight / (s * 2) >= 480) s *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    /** Carries on by itself as soon as a suitable connection appears (while the app is open). */
    @Synchronized private fun waitForNetwork() {
        if (!_state.value.enabled) return
        _state.update { it.copy(waitingForWifi = true) }
        if (waiter != null) return
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply {
            if (_state.value.wifiOnly) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.build()
        val since = android.os.SystemClock.elapsedRealtime()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    // A network that was there all along but didn't work: not again straight away.
                    delay(if (android.os.SystemClock.elapsedRealtime() - since < 2000) 60_000 else 3000)
                    stopWaiting(); job?.join(); start()
                }
            }
        }
        waiter = cb
        runCatching { net.registerNetworkCallback(request, cb) }.onFailure { waiter = null }
    }

    @Synchronized private fun stopWaiting() {
        waiter?.let { runCatching { net.unregisterNetworkCallback(it) } }
        waiter = null
        _state.update { it.copy(waitingForWifi = false) }
    }

    private companion object {
        const val BASE = "https://raw.githubusercontent.com/libretro-thumbnails/Sega_-_Saturn/master/Named_Boxarts/"
        const val MAX_BYTES = 12 * 1024 * 1024
    }
}
