package com.odiousapps.mx3launcher.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.odiousapps.mx3launcher.R
import com.odiousapps.mx3launcher.data.AppEntry
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppGridScreen(
    apps: List<AppEntry>,
    columns: Int,
    onOpenAppSettings: () -> Unit,
    soundbarWakeEnabled: Boolean,
    soundbarWakeUrl: String,
    soundbarWakeSecret: String,
    soundbarIrCodesToSend: String,
    soundbarCheckCurrent: Boolean,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    // Error message for the blocking dialog below; null means no dialog.
    var pendingWakeFailure by remember { mutableStateOf<String?>(null) }

    // Keyed on `apps` so requesters are re-created (not stale) whenever the
    // list itself changes — install/uninstall, reorder, show/hide.
    val focusRequesters = remember(apps) { List(apps.size) { FocusRequester() } }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBar(onOpenAppSettings = onOpenAppSettings)

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                AppTile(
                    app = app,
                    onClick = {
                        // Waits for the wake result before launching; a failure
                        // shows a blocking dialog and does not launch the app.
                        scope.launch {
                            if (soundbarWakeEnabled && soundbarWakeUrl.isNotBlank()) {
                                val error = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    checkSoundbarWake(
                                        context,
                                        soundbarWakeUrl,
                                        soundbarWakeSecret,
                                        soundbarIrCodesToSend,
                                        soundbarCheckCurrent,
                                    )
                                }
                                if (error != null) {
                                    pendingWakeFailure = error
                                    return@launch
                                }
                            } else if (!soundbarWakeEnabled) {
                                android.util.Log.i(TAG, "Wake skipped: disabled in Settings")
                            } else {
                                android.util.Log.i(TAG, "Wake skipped: enabled but no URL configured")
                            }
                            launchAppIntent(context, app)
                        }
                    },
                    index = index,
                    totalCount = apps.size,
                    columns = columns,
                    focusRequesters = focusRequesters,
                )
            }
        }
    }

    pendingWakeFailure?.let { message ->
        // Dismissing only closes the dialog; it does not launch the app —
        // the person must press the tile again to retry.
        val dismiss = { pendingWakeFailure = null }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = dismiss,
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = dismiss) {
                    androidx.compose.material3.Text(text = stringResource(R.string.ok))
                }
            },
            title = { androidx.compose.material3.Text(text = stringResource(R.string.soundbar_wake_failed_title)) },
            text = { androidx.compose.material3.Text(text = message) },
        )
    }
}

@Composable
private fun AppTile(
    app: AppEntry,
    onClick: () -> Unit,
    index: Int,
    totalCount: Int,
    columns: Int,
    focusRequesters: List<FocusRequester>,
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val column = index % columns
    val rowStart = index - column
    // A partial final row may not end at column (columns - 1).
    val rowEnd = minOf(rowStart + columns - 1, totalCount - 1)
    val isLastInRow = index == rowEnd

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequesters[index])
            // Only fires while this tile holds D-pad focus, so it naturally
            // scopes to the focused tile with no extra tracking state needed.
            .onKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false

                val isMenuPress = keyEvent.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU
                if (isMenuPress) {
                    openAppInfo(context, app.packageName)
                    return@onKeyEvent true
                }

                // Compose doesn't wrap D-pad focus at grid edges on its own;
                // redirect Left/Right at row ends to the opposite edge of the
                // same row instead.
                val keyCode = keyEvent.nativeKeyEvent.keyCode
                val isLeftAtStart = keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && column == 0
                val isRightAtEnd = keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && isLastInRow
                if (isLeftAtStart) {
                    focusRequesters[rowEnd].requestFocus()
                    return@onKeyEvent true
                }
                if (isRightAtEnd) {
                    focusRequesters[rowStart].requestFocus()
                    return@onKeyEvent true
                }

                false
            },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val bitmap = remember(app.packageName) { app.icon.toImageBitmapSafely() }

            // Square backdrop spanning the tile's full width; one subtle tint
            // works in both themes without needing per-theme colours. The
            // icon fills this backdrop rather than a fixed size, so it scales
            // with the tile instead of leaving a mostly-empty box around it.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                // ContentScale.Fit preserves aspect ratio and centers by default.
                Image(
                    bitmap = bitmap,
                    contentDescription = app.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Text(text = app.label, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * Preserves the drawable's natural aspect ratio (a fixed square would squish
 * non-square icons); falls back to a fixed size only when the intrinsic size
 * is invalid (some adaptive icons report -1, which toBitmap() throws on).
 */
internal fun Drawable.toImageBitmapSafely(): ImageBitmap {
    val hasValidIntrinsicSize = intrinsicWidth > 0 && intrinsicHeight > 0
    return if (hasValidIntrinsicSize) {
        toBitmap().asImageBitmap()
    } else {
        toBitmap(108, 108).asImageBitmap()
    }
}

private fun launchAppIntent(context: Context, app: AppEntry) {
    val intent = Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
        component = ComponentName(app.packageName, app.activityClassName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        // App may have been uninstalled since the grid loaded — fail quietly
        // rather than crash the launcher and take the whole home screen down.
    }
}

private const val TAG = "SoundbarWake"

// Hardware limitation, not a bug: the soundbar auto-enters standby with no
// disable option, and an AudioManager volume nudge doesn't wake it. Instead
// this calls a server-side script (URL/secret from Settings) that checks a
// power-monitoring smart socket and sends a Zigbee IR power-toggle only if
// the soundbar is actually in standby (it's a toggle, not "on", so firing it
// blindly could turn an already-on soundbar off). Blocking (awaited via
// Dispatchers.IO) so the caller can decide whether to show a dialog or
// launch; returns null on success, else a failure message.
private fun checkSoundbarWake(
    context: Context,
    url: String,
    secret: String,
    irCodesToSend: String,
    checkCurrent: Boolean,
): String? {
    // wake_soundbar.php now reads ir_codes_to_send and check_current from the
    // request instead of defaulting them server-side, so both must always be
    // sent alongside the key. wake_soundbar.php compares check_current against
    // the literal string "true", not a loosely-typed boolean.
    val params = mutableListOf<String>()
    if (secret.isNotBlank()) {
        params += "key=" + java.net.URLEncoder.encode(secret, "UTF-8")
    }
    if (irCodesToSend.isNotBlank()) {
        params += "ir_codes_to_send=" + java.net.URLEncoder.encode(irCodesToSend, "UTF-8")
    }
    params += "check_current=" + if (checkCurrent) "true" else "false"
    val fullUrl = if (params.isEmpty()) {
        url
    } else {
        val separator = if (url.contains("?")) "&" else "?"
        "$url$separator${params.joinToString("&")}"
    }

    return try {
        val connection = java.net.URL(fullUrl).openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 4000
        connection.readTimeout = 4000
        connection.requestMethod = "GET"

        // Must check the response code before reading a stream —
        // .inputStream throws for non-2xx (error bodies come from .errorStream).
        val responseCode = connection.responseCode
        val result = if (responseCode in 200..299) {
            // Drain the body so the connection can be reused; contents unneeded.
            connection.inputStream.use { val _ = it.readBytes() }
            android.util.Log.i(TAG, "Wake request to $url succeeded ($responseCode)")
            null
        } else {
            // wake_soundbar.php returns a JSON error body, more useful than
            // the bare status code; truncated in case something else is at
            // this URL and returns something huge/malformed.
            val errorBody = connection.errorStream
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?.trim()
                ?.take(500)
                .orEmpty()
            // Logs the plain url, not fullUrl, to avoid leaking the secret
            // (appended as ?key=...) into logcat.
            val logSuffix = if (errorBody.isNotEmpty()) ": $errorBody" else ""
            android.util.Log.w(TAG, "Wake failed for $url — server returned $responseCode$logSuffix")
            if (errorBody.isNotEmpty()) {
                context.getString(R.string.soundbar_wake_server_returned_with_body, responseCode, errorBody)
            } else {
                context.getString(R.string.soundbar_wake_server_returned, responseCode)
            }
        }
        connection.disconnect()
        result
    } catch (e: Exception) {
        android.util.Log.w(TAG, "Wake failed for $url", e)
        e.message ?: e.javaClass.simpleName
    }
}

/**
 * Opens Android's App Info page for the package — the usual "long-press an
 * icon" destination, reached here via Menu on the focused tile since long-press
 * has no D-pad equivalent.
 */
private fun openAppInfo(context: Context, packageName: String) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        // Same reasoning as launchAppIntent() — fail quietly.
    }
}
