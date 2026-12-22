package com.quillandcell.orbitden.ui.player

import com.quillandcell.orbitden.data.db.CheatEntity
import android.os.SystemClock
import android.view.InputEvent
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.orbitden.OrbitDenApp
import com.quillandcell.orbitden.core.EmulatorException
import com.quillandcell.orbitden.core.EmulatorSession
import com.quillandcell.orbitden.core.Cartridge
import com.quillandcell.orbitden.core.ConsoleRegion
import com.quillandcell.orbitden.core.PadType
import com.quillandcell.orbitden.core.Resolution
import com.quillandcell.orbitden.core.ShaderPreset
import com.quillandcell.orbitden.core.AspectMode
import com.quillandcell.orbitden.input.Hotkey
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.quillandcell.orbitden.billing.Entitlements
import com.quillandcell.orbitden.data.SaveStateRepository
import com.quillandcell.orbitden.domain.StateDisc
import com.quillandcell.orbitden.data.db.SaveStateEntity
import com.quillandcell.orbitden.data.db.GameSettingsEntity
import com.quillandcell.orbitden.input.ConnectedPad
import com.quillandcell.orbitden.input.AutoResume
import com.quillandcell.orbitden.input.ControlGroup
import com.quillandcell.orbitden.input.ExtraButton
import com.quillandcell.orbitden.input.Controls
import com.quillandcell.orbitden.input.GamepadInput
import com.quillandcell.orbitden.input.InputMixer
import com.quillandcell.orbitden.input.PadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUiState(
    val title: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val running: Boolean = false,
    val menuOpen: Boolean = false,
    val editingLayout: Boolean = false,
    val discCount: Int = 1,
    val currentDisc: Int = 0,   // 0-based
    val fps: Float = 0f,
    val padType: PadType = PadType.STANDARD,
    val pads: List<ConnectedPad> = emptyList(),
    val touchOverride: Boolean? = null,   // null = automatic (hide while a controller is connected)
    val message: String? = null,
    // ---- Phase 4 ----
    val statesOpen: Boolean = false,
    val states: List<SaveStateEntity> = emptyList(),
    val resumePrompt: SaveStateEntity? = null,   // auto-save found at launch: continue or start over?
    val resumeSilently: Boolean = false,          // Settings > Auto-resume = Always: no dialog, just continue
    val canUndoLoad: Boolean = false,
    val busy: Boolean = false,                   // saving/loading a state
    val fastForward: Boolean = false,
    val rewinding: Boolean = false,
    val resolution: Resolution = Resolution.ORIGINAL,
    val shader: ShaderPreset = ShaderPreset.NONE,
    val isPro: Boolean = true,
    // ---- v1.1 ----
    val cheatsOpen: Boolean = false,
    val cheats: List<CheatEntity> = emptyList(),
    val cheatsSupported: Boolean = true,
    val multitap: Boolean = false,
    val frameSkip: Boolean = true,
    val rbgCompute: Boolean = false,
    val cartridge: Cartridge = Cartridge.AUTO,
    val region: ConsoleRegion = ConsoleRegion.AUTO,
    val rotation: Int = 0,          // quarter turns clockwise
    val needsRestart: Boolean = false,
    val unzipping: Float? = null,   // first launch of a zipped game: 0..1
)

class PlayerViewModel(
    private val app: OrbitDenApp,
    private val gameId: Long,
    /** Home's Resume button: continue from the auto-save without asking, whatever the Settings choice. */
    private val resumeRequested: Boolean = false,
) : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    val controls: StateFlow<Controls> = app.controls.state

    // Main-thread confined (UI callbacks, input events, and the coroutines below all run on Main).
    private var session: EmulatorSession? = null
    private var surface: Surface? = null
    private var visible = true
    @Volatile private var closed = false   // also polled from the unzip thread
    private var playStartedAt = 0L          // 0 = not counting (loading, background, or exited)
    private var tickJob: Job? = null
    private var groupKey = ""
    private var cheatJob: Job? = null

    private val mixer = InputMixer { port, s -> push(port, s) }
    private val gamepads = GamepadInput(app, onState = { port, s -> mixer.setPhysical(port, s) }, onMenu = ::toggleMenu,
        onHotkey = ::onHotkey, mapping = { controls.value })

    // ---- audio focus + "becoming noisy" (headphones / Bluetooth disconnected) -------------
    private val audio = app.getSystemService(AudioManager::class.java)
    private var focusLost = false
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build())
        .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, Handler(Looper.getMainLooper()))
        .build()
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.running && !_state.value.menuOpen) {
                openMenu()   // pause instead of blasting the game out of the phone speaker
                say("Paused — audio output changed")
            }
        }
    }

    init {
        ContextCompat.registerReceiver(app, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        gamepads.start()
        viewModelScope.launch { gamepads.pads.collect { p -> _state.update { it.copy(pads = p) } } }
        viewModelScope.launch { app.saveStates.observe(gameId).collect { l -> _state.update { it.copy(states = l) } } }
        viewModelScope.launch { Entitlements.isPro.collect { p -> _state.update { it.copy(isPro = p) } } }
        viewModelScope.launch {
            controls.collect { c ->   // global player prefs; applied live
                session?.setRewindEnabled(c.rewind && Entitlements.isPro.value)
                session?.setSmoothing(c.smooth)
                session?.setVolume(c.effectiveVolume)
                session?.setAspectMode(aspectOf(c))
                session?.setFastForwardSpeed(c.ffSpeed)
                mixer.stickAsDpad = c.stickAsDpad && _state.value.padType == PadType.STANDARD
            }
        }
        launchGame()
    }

    /**
     * The native open runs in the APP scope, not viewModelScope: if the user backs out while
     * the game is loading, the open still completes and the session is then closed here,
     * instead of a cancelled coroutine dropping (leaking) an open native session.
     */
    private fun launchGame() = app.appScope.launch(Dispatchers.Main.immediate) {
        try {
            app.db.library().game(gameId)?.let { g -> _state.update { it.copy(title = g.game.title) } }
            val plan = app.library.prepareLaunch(
                gameId,
                onUnzip = { p -> _state.update { it.copy(unzipping = p) } },
                cancelled = { closed },
            ) ?: throw EmulatorException("This game is no longer in your library. Try rescanning.")
            _state.update { it.copy(unzipping = null) }
            val gs = app.db.settings().get(gameId)
            val padType = gs?.controllerType?.let { runCatching { PadType.valueOf(it) }.getOrNull() } ?: PadType.STANDARD
            val c = controls.value
            val resolution = Resolution.of(gs?.resolution) ?: Resolution.of(c.resolution) ?: Resolution.ORIGINAL
            val multitap = gs?.multitap ?: false
            val frameSkip = gs?.frameSkip ?: c.frameSkip
            val rbgCompute = gs?.rbgCompute ?: false
            val cartridge = Cartridge.of(gs?.cartridge)
            val region = ConsoleRegion.of(gs?.region)
            val rotation = (gs?.rotation ?: 0) and 3
            val shader = gs?.shader?.let { runCatching { ShaderPreset.valueOf(it) }.getOrNull() } ?: ShaderPreset.NONE
            groupKey = plan.game.game.groupKey
            if (closed) return@launch
            _state.update { it.copy(title = plan.game.game.title, padType = padType, resolution = resolution, shader = shader,
                frameSkip = frameSkip, rbgCompute = rbgCompute, cartridge = cartridge, region = region, rotation = rotation) }
            mixer.stickAsDpad = c.stickAsDpad && padType == PadType.STANDARD
            val s = EmulatorSession.open(app.paths, plan.corePath, padType = padType,
                options = mapOf(
                    EmulatorSession.OPT_RESOLUTION to resolution.value,
                    EmulatorSession.OPT_RBG_RESOLUTION to if (resolution == Resolution.ORIGINAL) "original" else "2x",
                    EmulatorSession.OPT_RBG_COMPUTE to if (rbgCompute) "enabled" else "disabled",
                    EmulatorSession.OPT_MULTITAP to if (multitap) "enabled" else "disabled",
                    EmulatorSession.OPT_FRAMESKIP to if (frameSkip) "enabled" else "disabled",
                    EmulatorSession.OPT_CART to cartridge.value,
                    EmulatorSession.OPT_REGION to region.value,
                ))
            _state.update { it.copy(multitap = multitap) }
            gamepads.setMaxPorts(if (multitap) EmulatorSession.MAX_PORTS else 2)
            if (closed) { s.closeInBackground(app.appScope); return@launch }
            session = s
            s.setShader(shader)
            s.setRotation(rotation)
            s.setRewindEnabled(controls.value.rewind && Entitlements.isPro.value)
            s.setSmoothing(controls.value.smooth)
            s.setVolume(controls.value.effectiveVolume)
            s.setAspectMode(aspectOf(controls.value))
            s.setFastForwardSpeed(controls.value.ffSpeed)
            // "Continue where you left off?" — hold the game paused until the player chooses
            // (or, per Settings, continue straight away / always boot fresh).
            val resumeMode = controls.value.autoResume
            val auto = if (resumeMode == AutoResume.OFF && !resumeRequested) null else app.saveStates.get(gameId, SaveStateRepository.AUTO_SLOT)
            if (auto != null) _state.update { it.copy(resumePrompt = auto, resumeSilently = resumeRequested || resumeMode == AutoResume.ALWAYS) }
            s.setSurface(surface)
            s.start()
            updatePause()
            if (!visible) s.setPaused(true) else playStartedAt = SystemClock.elapsedRealtime()
            // The core really starts on its own thread (it needs the GPU): wait for its verdict.
            val discs = s.discCount()
            if (s.failed) throw EmulatorException(COULD_NOT_START)
            val current = s.currentDisc()
            if (closed) return@launch
            _state.update { it.copy(loading = false, running = true, discCount = discs, currentDisc = current) }
            startTicker()
            watchCheats()
            if (_state.value.resumeSilently && _state.value.resumePrompt != null) answerResume(true, announce = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {   // EmulatorException, or e.g. SecurityException if a folder grant vanished
            if (!closed) _state.update { it.copy(loading = false, error = friendly(e.message)) }
        }
    }

    private fun friendly(msg: String?): String = when {
        msg == null -> "The game couldn't be started."
        msg.contains("rejected", ignoreCase = true) ->
            "The game couldn't be read. The file may be incomplete, in an unsupported format, or the folder " +
                "permission may have been removed (re-add the folder in Settings)."
        else -> msg
    }

    /** ~25 Hz: turbo, fps readout, and a check that the game is still alive. */
    private fun startTicker() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            var n = 0
            while (isActive) {
                delay(40)
                val s = session ?: break
                mixer.tick()
                if (s.failed) { _state.update { it.copy(error = STOPPED) }; break }
                if (++n % 12 == 0) _state.update { it.copy(fps = s.measuredFps) }
            }
        }
    }

    private fun push(port: Int, s: PadState) {
        val ses = session ?: return
        ses.setButtons(port, s.buttons)
        ses.setAnalog(port, 0, s.lx, s.ly)
        ses.setAnalog(port, 2, s.lt, s.rt)   // analog triggers (3D pad)
    }

    // ---- input entry points -------------------------------------------------------------

    fun onTouchState(s: PadState) = mixer.setTouch(s)
    /** Controller key/motion events while the game is on screen. */
    fun onInputEvent(e: InputEvent): Boolean {
        if (_state.value.menuOpen || _state.value.editingLayout) {
            // let the controller navigate the menu; only MODE/BACK (handled inside) closes it
            return if (e is android.view.KeyEvent && (e.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_MODE ||
                    e.keyCode == android.view.KeyEvent.KEYCODE_BACK)) gamepads.onEvent(e) else false
        }
        return gamepads.onEvent(e)
    }

    // ---- surface / lifecycle -------------------------------------------------------------

    fun onSurface(s: Surface?) {
        surface = s
        session?.setSurface(s)   // null waits until the renderer has let go of the old surface
    }

    fun onVisible(v: Boolean) {
        visible = v
        app.covers.gameOnScreen = v
        val s = session ?: return
        updatePause()
        if (v) {
            if (playStartedAt == 0L) playStartedAt = SystemClock.elapsedRealtime()
        } else {
            recordPlayTime()          // and stop counting while in the background
            gamepads.releaseAll()     // no stuck buttons when we come back
            mixer.releaseAll()
            if (_state.value.rewinding) setRewinding(false)
            autoSaveInBackground(s)
        }
    }

    /**
     * Android may close an app in the background without a word, and exit() never runs then. So the
     * "where you left off" state is written as soon as the game leaves the screen.
     */
    private fun autoSaveInBackground(s: EmulatorSession) {
        val st = _state.value
        if (closed || !st.running || st.resumePrompt != null || s.failed) return
        val key = groupKey
        app.appScope.launch { app.saveStates.save(gameId, key, SaveStateRepository.AUTO_SLOT, st.currentDisc + 1, s) }
    }

    private fun updatePause() {
        val st = _state.value
        val paused = !visible || st.menuOpen || st.editingLayout || st.statesOpen || st.cheatsOpen ||
            st.resumePrompt != null || focusLost
        session?.setPaused(paused)
        if (session != null) {
            if (paused && !focusLost) audio.abandonAudioFocusRequest(focusRequest)
            else if (!paused) {
                requestFocus()
                if (focusLost) session?.setPaused(true)   // e.g. a phone call is active
            }
        }
    }

    private fun requestFocus() {
        val r = audio.requestAudioFocus(focusRequest)
        focusLost = r == AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> { if (focusLost) { focusLost = false; updatePause() } }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { focusLost = true; updatePause() }      // call, alarm
            AudioManager.AUDIOFOCUS_LOSS -> { focusLost = false; if (!_state.value.menuOpen) openMenu() }  // another app took over
            // LOSS_TRANSIENT_CAN_DUCK: keep playing; the system ducks us
        }
    }

    private fun onHotkey(h: Hotkey) {
        if (!_state.value.running || _state.value.menuOpen) return
        when (h) {
            Hotkey.FAST_FORWARD_TOGGLE -> setFastForward(!_state.value.fastForward)
            Hotkey.REWIND_START -> setRewinding(true)
            Hotkey.REWIND_STOP -> if (_state.value.rewinding) setRewinding(false)
            Hotkey.QUICK_SAVE -> quickSave()
            Hotkey.QUICK_LOAD -> quickLoad()
            Hotkey.MENU -> openMenu()
        }
    }

    // ---- menu ----------------------------------------------------------------------------

    fun openMenu() {
        _state.update { it.copy(menuOpen = true) }
        gamepads.releaseAll()
        mixer.releaseAll()
        updatePause()
    }
    fun closeMenu() { _state.update { it.copy(menuOpen = false) }; updatePause() }
    private fun toggleMenu() { if (_state.value.menuOpen) closeMenu() else if (_state.value.running) openMenu() }

    /** 1-tap disc swap: eject, insert disc [index], close tray. Games prompt for it themselves. */
    fun swapDisc(index: Int) = viewModelScope.launch {
        val s = session ?: return@launch
        val ok = s.swapDisc(index)
        _state.update {
            it.copy(currentDisc = if (ok) index else it.currentDisc,
                message = if (ok) "Disc ${index + 1} inserted" else "Couldn't change disc")
        }
        closeMenu()
    }

    fun reset() { session?.reset(); closeMenu() }   // non-blocking

    fun setPadType(t: PadType) {
        session?.setPadType(t)
        _state.update { it.copy(padType = t) }
        mixer.stickAsDpad = controls.value.stickAsDpad && t == PadType.STANDARD
        app.appScope.launch {
            val dao = app.db.settings()
            dao.upsert((dao.get(gameId) ?: GameSettingsEntity(gameId)).copy(controllerType = t.name))
        }
    }

    fun setTouchVisible(show: Boolean) = _state.update { it.copy(touchOverride = show) }
    fun updateControls(t: (Controls) -> Controls) = app.controls.update(t)
    fun previewControls(t: (Controls) -> Controls) = app.controls.preview(t)

    fun startEditLayout() { _state.update { it.copy(menuOpen = false, editingLayout = true) }; updatePause() }
    fun finishEditLayout() {
        app.controls.persist()
        _state.update { it.copy(editingLayout = false) }
        updatePause()
    }
    fun persistControls() = app.controls.persist()
    fun moveGroup(landscape: Boolean, g: ControlGroup, dx: Float, dy: Float) = app.controls.moveGroup(landscape, g, dx, dy)
    fun resetLayout(landscape: Boolean) = app.controls.resetLayout(landscape)

    // ---- cheats (v1.1) ----------------------------------------------------------------------

    /** Keeps the core's cheat list equal to this game's enabled codes, live as they change. */
    private fun watchCheats() {
        cheatJob?.cancel()
        val key = groupKey
        cheatJob = viewModelScope.launch {
            app.cheats.observe(key).collect { list ->
                _state.update { it.copy(cheats = list) }
                val active = list.filter { it.enabled }.map { it.code }
                val s = session ?: return@collect
                val ok = s.setCheats(active)
                if (!ok && active.isNotEmpty()) _state.update { it.copy(cheatsSupported = false) }
            }
        }
    }

    fun openCheats() { _state.update { it.copy(menuOpen = false, cheatsOpen = true) }; updatePause() }
    fun closeCheats() { _state.update { it.copy(cheatsOpen = false) }; updatePause() }

    /** @param onResult null = added, else the reason the code was rejected (shown in the dialog). */
    fun addCheat(description: String, code: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        onResult(app.cheats.add(groupKey, description, code))
    }
    fun updateCheat(c: CheatEntity, description: String, code: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        onResult(app.cheats.update(c, description, code))
    }
    fun toggleCheat(c: CheatEntity, on: Boolean) = viewModelScope.launch { app.cheats.setEnabled(c, on) }
    fun deleteCheat(c: CheatEntity) = viewModelScope.launch { app.cheats.delete(c) }
    fun disableAllCheats() = viewModelScope.launch { app.cheats.disableAll(groupKey) }
    fun importCheats(uri: Uri) = viewModelScope.launch {
        say(app.cheats.importCht(groupKey, uri).fold(
            { r -> buildString {
                append("Imported ${r.added} cheat${if (r.added == 1) "" else "s"} (all off — switch on the ones you want).")
                if (r.duplicates > 0) append(" ${r.duplicates} already in your list.")
                if (r.invalid > 0) append(" ${r.invalid} unreadable.")
            } },
            { it.message ?: "Import failed" },
        ))
    }

    // ---- save states (Phase 4) -------------------------------------------------------------

    fun answerResume(continueGame: Boolean, announce: Boolean = false) = viewModelScope.launch {
        val auto = _state.value.resumePrompt ?: return@launch
        val s = session
        if (continueGame && s != null) {
            val before = _state.value.currentDisc
            val r = loadWithDisc(auto, s)
            if (r != SaveStateRepository.LoadResult.Ok) {
                if (insertDisc(s, before + 1) == true) s.reset()   // boot from the first disc again
                say("Couldn't restore your last session — starting fresh.")
            }
            else if (auto.coreVersion.isNotEmpty() && auto.coreVersion != s.coreVersion) say("Restored (saved with an older emulator version)")
            else if (announce) say("Continuing where you left off")
        }
        _state.update { it.copy(resumePrompt = null, resumeSilently = false) }
        updatePause()
    }

    /** Puts the state's disc in the drive if another one is in. Null = nothing to do, else whether it worked. */
    private suspend fun insertDisc(s: EmulatorSession, disc: Int): Boolean? {
        val index = StateDisc.toInsert(disc, _state.value.currentDisc, _state.value.discCount) ?: return null
        return s.swapDisc(index).also { ok -> if (ok) _state.update { it.copy(currentDisc = index) } }
    }

    /** A state only remembers the console, not which image file is open: the disc goes in first, then the state. */
    private suspend fun loadWithDisc(st: SaveStateEntity, s: EmulatorSession): SaveStateRepository.LoadResult {
        if (!java.io.File(st.statePath).exists()) return SaveStateRepository.LoadResult.Missing
        if (insertDisc(s, st.discNumber) == false) return SaveStateRepository.LoadResult.Failed
        return app.saveStates.load(st, s)
    }

    fun openStates() { _state.update { it.copy(menuOpen = false, statesOpen = true) }; updatePause() }
    fun closeStates() { _state.update { it.copy(statesOpen = false) }; updatePause() }

    /** Free tier: one manual slot; Pro: unlimited. The auto-save never counts. */
    fun canUseSlot(slot: Int) = slot == SaveStateRepository.AUTO_SLOT || _state.value.isPro || slot <= Entitlements.FREE_SLOTS

    fun saveToSlot(slot: Int?) = viewModelScope.launch {
        val s = session ?: return@launch
        val target = slot ?: app.saveStates.nextFreeSlot(gameId).coerceAtLeast(1)
        if (!canUseSlot(target)) { say("More save slots are part of Pro"); return@launch }
        _state.update { it.copy(busy = true) }
        val ok = app.saveStates.save(gameId, groupKey, target, _state.value.currentDisc + 1, s)
        _state.update { it.copy(busy = false) }
        say(if (ok) "Saved to slot $target" else "Couldn't save state")
    }

    fun loadState(st: SaveStateEntity) = viewModelScope.launch {
        val s = session ?: return@launch
        _state.update { it.copy(busy = true) }
        val before = _state.value.currentDisc
        val undo = s.saveState(undoFile.absolutePath)      // the moment before, in case this was a mis-tap
        val r = loadWithDisc(st, s)
        if (r == SaveStateRepository.LoadResult.Ok) undoDisc = before + 1
        else if (r == SaveStateRepository.LoadResult.Failed && undo) {   // half-loaded or wrong disc: back to the game as it was
            insertDisc(s, before + 1)
            s.loadState(undoFile.absolutePath)
        }
        _state.update { it.copy(busy = false, canUndoLoad = r == SaveStateRepository.LoadResult.Ok && undo) }
        when (r) {
            SaveStateRepository.LoadResult.Ok -> {
                val what = if (st.slot == 0) "Loaded auto-save" else "Loaded slot ${st.slot}"
                say(if (st.coreVersion.isNotEmpty() && st.coreVersion != s.coreVersion) "$what (saved with an older emulator version)"
                    else "$what. Not what you wanted? Undo is in the menu.")
                closeStates()
            }
            SaveStateRepository.LoadResult.Missing -> say("That save file is missing")
            SaveStateRepository.LoadResult.Failed -> say("This state couldn't be loaded (made by a different emulator version?)")
        }
    }

    private val undoFile = java.io.File(app.cacheDir, "undo_load.state")
    private var undoDisc = 1

    /** Back to the moment just before the last load. */
    fun undoLoad() = viewModelScope.launch {
        val s = session ?: return@launch
        val ok = _state.value.canUndoLoad && insertDisc(s, undoDisc) != false && s.loadState(undoFile.absolutePath)
        undoFile.delete()
        _state.update { it.copy(canUndoLoad = false) }
        say(if (ok) "Load undone" else "Couldn't undo that load")
    }

    fun deleteState(st: SaveStateEntity) = viewModelScope.launch { app.saveStates.delete(st) }

    /** Menu quick actions: the first manual slot. */
    fun quickSave() = saveToSlot(1)
    fun quickLoad() { _state.value.states.firstOrNull { it.slot == 1 }?.let(::loadState) ?: say("Nothing in slot 1 yet") }

    // ---- speed / video (Phase 4) ------------------------------------------------------------

    fun setFastForward(on: Boolean) {
        if (on && !_state.value.isPro) { say("Fast-forward is part of Pro"); return }
        session?.setFastForward(on)
        _state.update { it.copy(fastForward = on) }
    }

    fun setRewinding(on: Boolean) {
        if (!controls.value.rewind) { if (on) say("Turn on Rewind in the menu first"); return }
        session?.setRewinding(on)
        _state.update { it.copy(rewinding = on) }
    }

    fun setRewindEnabled(on: Boolean) {
        if (on && !_state.value.isPro) { say("Rewind is part of Pro"); return }
        app.controls.update { it.copy(rewind = on) }   // applied live by the collector in init
    }

    fun setResolution(r: Resolution) {
        session?.setResolution(r)
        _state.update { it.copy(resolution = r) }
        saveGameSettings { it.copy(resolution = r.name) }
    }

    fun setFrameSkip(on: Boolean) {
        session?.setOption(EmulatorSession.OPT_FRAMESKIP, if (on) "enabled" else "disabled")
        _state.update { it.copy(frameSkip = on) }
        saveGameSettings { it.copy(frameSkip = on) }
    }

    fun setRbgCompute(on: Boolean) {
        session?.setOption(EmulatorSession.OPT_RBG_COMPUTE, if (on) "enabled" else "disabled")
        _state.update { it.copy(rbgCompute = on) }
        saveGameSettings { it.copy(rbgCompute = on) }
    }

    fun setRotation(turns: Int) {
        session?.setRotation(turns)
        _state.update { it.copy(rotation = turns and 3) }
        saveGameSettings { it.copy(rotation = turns and 3) }
    }

    /** The console looks at its cartridge slot and region only when it is switched on. */
    fun setCartridge(c: Cartridge) {
        if (c == Cartridge.ROM && !app.paths.romCart.exists()) { say("Import your ROM cartridge in Settings first"); return }
        _state.update { it.copy(cartridge = c, needsRestart = true) }
        saveGameSettings { it.copy(cartridge = c.name) }
    }
    fun setRegion(r: ConsoleRegion) {
        _state.update { it.copy(region = r, needsRestart = true) }
        saveGameSettings { it.copy(region = r.name) }
    }

    fun setShader(p: ShaderPreset) {
        if (p != ShaderPreset.NONE && !_state.value.isPro) { say("Shaders are part of Pro"); return }
        session?.setShader(p)
        _state.update { it.copy(shader = p) }
        saveGameSettings { it.copy(shader = p.name) }
    }

    fun setMuted(on: Boolean) = app.controls.update { it.copy(muted = on) }
    fun setSmooth(on: Boolean) = app.controls.update { it.copy(smooth = on) }          // persisted, applied live
    fun setFastForwardSpeed(x: Int) = app.controls.update { it.copy(ffSpeed = x.coerceIn(2, 4)) }   // applied live
    fun setShowFps(on: Boolean) = app.controls.update { it.copy(showFps = on) }
    fun setStickAsDpad(on: Boolean) = app.controls.update { it.copy(stickAsDpad = on) }

    /** Player 1's controller (if any): the in-game Nintendo toggle edits that controller's own profile. */
    fun player1Pad() = _state.value.pads.firstOrNull { it.port == 0 }

    fun setNintendoLayout(on: Boolean) {
        gamepads.releaseAll()
        val pad = player1Pad()
        app.controls.update { c -> c.withMapping(pad?.descriptor, pad?.name, on, c.forDevice(pad?.descriptor).keyMap) }
    }

    /** Six-player adaptor on port 1. Games look for it at boot, so the game restarts. */
    fun setMultitap(on: Boolean) {
        session?.setMultitap(on)
        gamepads.setMaxPorts(if (on) EmulatorSession.MAX_PORTS else 2)
        _state.update { it.copy(multitap = on) }
        saveGameSettings { it.copy(multitap = on) }
        session?.reset()
        closeMenu()
        say(if (on) "Six-player adaptor on. The game restarted so it can see it." else "Six-player adaptor off. The game restarted.")
    }
    fun setExtraButton(b: ExtraButton) = app.controls.update { it.copy(extraButton = b) }
    fun setAspect(m: AspectMode) = app.controls.update { it.copy(aspect = m.name) }

    private fun aspectOf(c: Controls) = runCatching { AspectMode.valueOf(c.aspect) }.getOrDefault(AspectMode.ORIGINAL)

    private fun saveGameSettings(t: (GameSettingsEntity) -> GameSettingsEntity) = app.appScope.launch {
        val dao = app.db.settings()
        dao.upsert(t(dao.get(gameId) ?: GameSettingsEntity(gameId)))
    }

    private fun say(m: String) = _state.update { it.copy(message = m) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun recordPlayTime() {
        if (playStartedAt == 0L) return
        val secs = (SystemClock.elapsedRealtime() - playStartedAt) / 1000
        playStartedAt = 0L
        if (secs > 0) app.appScope.launch { app.library.recordPlay(gameId, secs) }
    }

    /**
     * Leaves the game without blocking on teardown. The only wait is detaching the surface
     * (at most one frame; required so nothing draws after surfaceDestroyed); stopping the
     * thread and unloading the core happen on a background thread.
     */
    fun exit() {
        if (closed) return
        closed = true
        recordPlayTime()
        tickJob?.cancel()
        gamepads.stop()
        runCatching { app.unregisterReceiver(noisyReceiver) }
        audio.abandonAudioFocusRequest(focusRequest)
        val s = session ?: return
        session = null
        s.setSurface(null)
        // Auto-save "where you left off" — unless the player is still on the continue prompt
        // (saving then would overwrite the session they haven't restored yet).
        val autoSave = _state.value.resumePrompt == null && _state.value.running
        val disc = _state.value.currentDisc + 1
        val key = groupKey
        s.closeInBackground(app.appScope) { live ->
            if (autoSave) app.saveStates.save(gameId, key, SaveStateRepository.AUTO_SLOT, disc, live)
            if (autoSave) live.screenshot()?.let { app.library.setAutoCover(gameId, it) }
            undoFile.delete()
            app.autoBackup.onSessionEnded()   // launches separately: never holds up the next game
        }
    }

    override fun onCleared() = exit()

    private companion object {
        const val COULD_NOT_START = "This disc couldn't be started. The file may be damaged or in an unsupported format. If other games " +
            "work, importing your console's BIOS in Settings usually helps."
        const val STOPPED = "The game stopped: the phone's graphics driver was reset. Your in-game saves are safe. Start the game again to continue."
    }
}
