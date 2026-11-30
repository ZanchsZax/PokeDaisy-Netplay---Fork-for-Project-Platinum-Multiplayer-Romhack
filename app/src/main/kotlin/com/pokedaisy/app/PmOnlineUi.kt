package com.pokedaisy.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Project PM online play, over the game: the entry pill (a DS game is running), the status banner
 * while a session is live, and the host/join/session dialogs. Ported from the melonDS-android
 * pm-online fork's PMOnlineController into PokeDaisy's Compose tree.
 *
 * @param enabled true while a DS game is loaded; the pill is hidden otherwise (the bridge is a
 * Project-PM romhack feature, never offered on GBA/GB).
 */
@Composable
fun PmOnlineLayer(enabled: Boolean) {
    var status by remember { mutableStateOf(PmOnline.getStatus()) }
    var dialog by remember { mutableStateOf<PmDialog>(PmDialog.None) }

    LaunchedEffect(Unit) {
        while (isActive) {
            status = PmOnline.getStatus()
            delay(1000)
        }
    }

    if (enabled) {
        // The entry pill, top center (the fps counter lives top-left and the game's own chrome top-right).
        // Retracted: a see-through circle with a white globe, GREEN while hosting/connected, the plain
        // dark circle otherwise. A tap expands it to the session line ("Online · room ABC12 · 2 player(s)"),
        // which retreats to the globe after a moment; a tap on the expanded pill opens the dialog (the
        // session when a game is on, the host/join menu otherwise).
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            var expanded by remember { mutableStateOf(false) }
            LaunchedEffect(expanded) {
                if (expanded) { delay(4000); expanded = false }
            }
            val connected = status.roomCode.isNotEmpty() && (status.connectedLinks > 0 || status.isHost)
            Surface(
                onClick = {
                    if (expanded) {
                        expanded = false
                        dialog = if (status.isActive) PmDialog.Session else PmDialog.Menu
                    } else expanded = true
                },
                shape = RoundedCornerShape(50),
                color = when {
                    connected -> Color(0xCC2FA24C)
                    expanded -> Color(0xCC202020)
                    else -> Color(0x66101010)
                },
                contentColor = Color.White,
                modifier = Modifier.padding(top = 8.dp).animateContentSize(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.padding(4.dp).size(22.dp)
                            .drawBehind {
                                val stroke = size.minDimension * 0.1f
                                val r = (size.minDimension - 2 * stroke) / 2f
                                val cx = size.width / 2
                                val cy = size.height / 2
                                drawCircle(Color.White, r, Offset(cx, cy), style = Stroke(stroke))
                                drawOval(Color.White, topLeft = Offset(cx - r * 0.55f, cy - r), size = Size(r * 1.1f, 2 * r), style = Stroke(stroke))
                                val halfChord = sqrt(max(0f, r * r - (r / 2) * (r / 2)))
                                drawLine(Color.White, Offset(cx - halfChord, cy - r / 2), Offset(cx + halfChord, cy - r / 2), strokeWidth = stroke)
                                drawLine(Color.White, Offset(cx - halfChord, cy + r / 2), Offset(cx + halfChord, cy + r / 2), strokeWidth = stroke)
                            },
                    )
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn() + expandHorizontally(),
                        exit = fadeOut() + shrinkHorizontally(),
                    ) {
                        Text(
                            if (connected) describeBanner(status) else "Online",
                            fontSize = 12.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        PmDialog.None -> {}
        PmDialog.Menu -> PmMenuDialog(
            onDismiss = { dialog = PmDialog.None },
            onHost = { dialog = PmDialog.Host },
            onJoin = { dialog = PmDialog.Join },
        )
        PmDialog.Host -> PmHostDialog(
            onDismiss = { dialog = PmDialog.None },
            onDone = { dialog = PmDialog.None },
        )
        PmDialog.Join -> PmJoinDialog(
            onDismiss = { dialog = PmDialog.None },
            onDone = { dialog = PmDialog.None },
        )
        PmDialog.Session -> PmSessionDialog(
            status = status,
            onDismiss = { dialog = PmDialog.None },
        )
        is PmDialog.None -> {}
    }
}

private sealed interface PmDialog {
    data object None : PmDialog
    data object Menu : PmDialog
    data object Host : PmDialog
    data object Join : PmDialog
    data object Session : PmDialog
}

/** "Online · room ABC12 · 2 player(s)" while linked up, the bridge's state line while connecting. */
private fun describeBanner(s: PmOnline.Status): String = when {
    s.roomCode.isNotEmpty() && (s.connectedLinks > 0 || s.isHost) -> {
        // The roster keeps names of players who left, so count live links instead
        val players = if (s.isHost) s.connectedLinks + 1 else s.players.size.coerceAtLeast(2)
        "Online · room ${s.roomCode} · $players player(s)"
    }
    else -> "Online · ${s.message}"
}

@Composable
private fun PmMenuDialog(onDismiss: () -> Unit, onHost: () -> Unit, onJoin: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Online play (Project PM)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onHost, modifier = Modifier.fillMaxWidth()) { Text("Host online game") }
                OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth()) { Text("Join online game") }
                Text(
                    "Every player must use exactly the same ROM file. In game: Bag → Key Items → Wireless Play " +
                        "to see each other, Options → MULTIPLAYER → CO-OP: ON for co-op battles.",
                    fontSize = 12.sp,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PmHostDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("pm_online", android.content.Context.MODE_PRIVATE)
    }
    var name by remember { mutableStateOf(prefs.getString("name", null) ?: android.os.Build.MODEL.ifEmpty { "Android" }) }
    var relay by remember { mutableStateOf(prefs.getString("relay", null) ?: PmOnline.defaultRelay) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Host online game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("You get a 5 character room code to share with the other players. No port forwarding needed.")
                PmField("Player name", name, false) { name = it }
                PmField("Relay server", relay, true) { relay = it }
                error?.let { Text(it, color = Color(0xFFF85149), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val started = PmOnline.host(relay.ifEmpty { PmOnline.defaultRelay }, name)
                    prefs.edit().putString("name", name.trim()).apply()
                    if (relay == PmOnline.defaultRelay) prefs.edit().remove("relay").apply()
                    else prefs.edit().putString("relay", relay.trim()).apply()
                    busy = false
                    onDone()
                    if (!started) error = "Could not find the relay server $relay"
                }
            }) { Text(if (busy) "Connecting…" else "Host") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PmJoinDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("pm_online", android.content.Context.MODE_PRIVATE)
    }
    var name by remember { mutableStateOf(prefs.getString("name", null) ?: android.os.Build.MODEL.ifEmpty { "Android" }) }
    var relay by remember { mutableStateOf(prefs.getString("relay", null) ?: PmOnline.defaultRelay) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join online game") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter the 5 character room code shown on the host's screen. Use the same relay as the host.")
                PmField("Player name", name, false) { name = it }
                PmField("Room code", code, false) { code = it.uppercase().take(5) }
                PmField("Relay server", relay, true) { relay = it }
                error?.let { Text(it, color = Color(0xFFF85149), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                if (code.length != 5) {
                    error = "Room codes are 5 characters long"
                    return@Button
                }
                busy = true
                scope.launch {
                    val started = PmOnline.join(relay.ifEmpty { PmOnline.defaultRelay }, code, name)
                    prefs.edit().putString("name", name.trim()).apply()
                    if (relay == PmOnline.defaultRelay) prefs.edit().remove("relay").apply()
                    else prefs.edit().putString("relay", relay.trim()).apply()
                    busy = false
                    onDone()
                    if (!started) error = "Could not find the relay server $relay"
                }
            }) { Text(if (busy) "Connecting…" else "Join") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PmField(label: String, value: String, url: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PmSessionDialog(status: PmOnline.Status, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Online play (Project PM)", textAlign = TextAlign.Start) },
        text = {
            Column {
                Text(if (status.isHost) "You are hosting this game." else "You joined this game.")
                if (status.roomCode.isNotEmpty()) Text("Room code: ${status.roomCode}")
                if (status.message.isNotEmpty()) Text("State: ${status.message}")
                Text("Relay: ${status.server}")
                if (status.players.isNotEmpty()) {
                    Text("")
                    Text("Players:")
                    status.players.forEach {
                        val me = if (it.role == status.myRole) " (you)" else ""
                        val ping = if (it.role == 1) "" else " · ${it.pingMs} ms"
                        Text("  P${it.role} ${it.name}$me$ping")
                    }
                }
                if (status.debug.isNotEmpty()) {
                    Text("")
                    Text("Diagnostics:", fontSize = 12.sp)
                    Text(status.debug, fontSize = 10.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            Row {
                if (status.roomCode.isNotEmpty()) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("Project PM room code", status.roomCode)
                        )
                    }) { Text("Copy code") }
                }
                TextButton(onClick = {
                    PmOnline.stop()
                    onDismiss()
                }) { Text("Leave game") }
            }
        },
    )
}
