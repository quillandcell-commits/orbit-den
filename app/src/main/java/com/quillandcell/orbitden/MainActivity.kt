package com.quillandcell.orbitden

import com.quillandcell.orbitden.core.ExternalLaunch
import android.content.Intent
import android.content.res.Configuration
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.quillandcell.orbitden.input.GamepadRouter
import com.quillandcell.orbitden.ui.AppRoot
import com.quillandcell.orbitden.ui.theme.OrbitDenTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()   // draw behind system bars; screens apply WindowInsets themselves
        super.onCreate(savedInstanceState)
        setContent { OrbitDenTheme { AppRoot() } }
        if (savedInstanceState == null) ExternalLaunch.fromIntent(intent)?.let { ExternalLaunch.pending.value = it }
    }

    // Dark mode switched while we're open: the clock and battery icons must change colour with the app.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    // A frontend (ES-DE, Daijisho...) starting another game while we're open.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ExternalLaunch.fromIntent(intent)?.let { ExternalLaunch.pending.value = it }
    }

    // Controllers: while a game is on screen, GamepadRouter hands these to it first.
    // ComponentActivity marks dispatchKeyEvent @RestrictTo; overriding it is the documented way to
    // see controller keys before focus handling, so the lint check doesn't apply here.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        GamepadRouter.dispatch(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        GamepadRouter.dispatch(ev) || super.dispatchGenericMotionEvent(ev)
}
