package com.quillandcell.orbitden.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher

/**
 * Opens a system file picker (Storage Access Framework). Some stripped-down Android builds
 * (Retroid, Odin, Fire tablets with DocumentsUI removed) have no picker at all, and a plain
 * launch() would crash the app there; tell the player instead.
 */
fun <I> ActivityResultLauncher<I>.launchSafely(context: Context, input: I) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "This device has no file picker, so Orbit Den can't open files here. " +
            "Installing a Files app (e.g. \"Files by Google\") usually adds one.", Toast.LENGTH_LONG).show()
    }
}
