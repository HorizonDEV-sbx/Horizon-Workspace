/*
 * App dell'orologio: le azioni del profilo attivo, il cambio profilo e il cambio PC.
 */
package org.horizon.workspace.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.Button as HzButton
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.LastResult
import org.horizon.workspace.shared.Store

val Accent = Color(HZ.ACCENT)
val Danger = Color(0xFFFF6B6B)

class MainActivity : ComponentActivity() {
    private var pendingConfirm = mutableStateOf<HzButton?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        handle(intent)
        setContent {
            MaterialTheme(colorScheme = ColorScheme(primary = Accent, primaryContainer = Color(0xFF4A1C5A),
                                                    onPrimaryContainer = Color(0xFFF6D9FF))) {
                WatchApp(pendingConfirm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Dalla Tile: azione che chiede conferma. */
    private fun handle(i: Intent?) {
        val pc = i?.getStringExtra("pc") ?: return
        val action = i.getStringExtra("action") ?: return
        val p = Store.data.pcs.firstOrNull { it.id == pc } ?: return
        val a = p.action(action)
        pendingConfirm.value = HzButton(pc, action, a?.label ?: action, a?.symbol ?: "questionmark", true)
    }
}

@Composable
fun WatchApp(confirmState: androidx.compose.runtime.MutableState<HzButton?>) {
    val ctx = LocalContext.current
    val data by Store.flow.collectAsState()
    val nav = rememberSwipeDismissableNavController()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<LastResult?>(null) }
    LaunchedEffect(Unit) { Phone.pull(ctx) }
    LaunchedEffect(confirmState.value) { if (confirmState.value != null) nav.navigate("confirm") }
    LaunchedEffect(message) { if (message != null) { delay(2500); message = null } }

    fun run(b: HzButton) {
        if (b.confirm && confirmState.value == null) { confirmState.value = b; return }
        scope.launch {
            busy = b.action
            message = Phone.run(ctx, b.pcId, b.action)
            busy = null
            WearApp.refreshTile(ctx)
        }
    }

    AppScaffold {
        SwipeDismissableNavHost(nav, startDestination = "home") {
            composable("home") {
                val state = rememberTransformingLazyColumnState()
                val pc = data.selected
                val profile = pc?.activeProfile
                ScreenScaffold(scrollState = state) { pad ->
                    TransformingLazyColumn(state = state, contentPadding = pad,
                                           verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item {
                            ListHeader { Text(profile?.name ?: "Horizon", textAlign = TextAlign.Center) }
                        }
                        message?.let { m ->
                            item { Text(m.text, color = if (m.ok) Accent else Danger, textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) }
                        }
                        if (pc == null) {
                            item { Text("Apri Horizon Workspace sul telefono e aggiungi un PC.", textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.bodySmall) }
                        } else if (profile == null) {
                            item { Text("Nessun profilo su ${pc.name}", textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
                        } else {
                            profile.items.map { pc.display(it) }.forEach { b ->
                                item {
                                    FilledTonalButton(onClick = { run(b) }, modifier = Modifier.fillMaxWidth(),
                                        colors = if (b.confirm) ButtonDefaults.filledTonalButtonColors(contentColor = Danger, iconColor = Danger)
                                                 else ButtonDefaults.filledTonalButtonColors(iconColor = Accent),
                                        icon = {
                                            if (busy == b.action) CircularProgressIndicator(Modifier.size(24.dp))
                                            else Icon(HzIcons.vector(b.symbol), b.label)
                                        },
                                        label = { Text(b.label, maxLines = 2) })
                                }
                            }
                        }
                        if (pc?.catalog != null && pc.catalog!!.profiles.size > 1) item {
                            Button(onClick = { nav.navigate("profiles") }, modifier = Modifier.fillMaxWidth(),
                                   icon = { Icon(HzIcons.vector("square.grid.2x2.fill"), null) },
                                   label = { Text("Profili") })
                        }
                        if (data.pcs.size > 1) item {
                            Button(onClick = { nav.navigate("pcs") }, modifier = Modifier.fillMaxWidth(),
                                   icon = { Icon(HzIcons.vector("desktopcomputer"), null) },
                                   label = { Text(pc?.name ?: "PC") })
                        }
                    }
                }
            }
            composable("profiles") {
                val state = rememberTransformingLazyColumnState()
                val pc = data.selected
                ScreenScaffold(scrollState = state) { pad ->
                    TransformingLazyColumn(state = state, contentPadding = pad) {
                        item { ListHeader { Text("Profili") } }
                        pc?.catalog?.profiles?.forEach { p ->
                            item {
                                Button(onClick = {
                                    scope.launch {
                                        val r = Phone.setProfile(ctx, pc.id, p.id)
                                        if (!r.ok) message = r
                                        WearApp.refreshTile(ctx)
                                    }
                                    nav.popBackStack()
                                }, modifier = Modifier.fillMaxWidth(),
                                    colors = if (p.id == pc.activeProfile?.id) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                                    icon = { Icon(HzIcons.vector(p.symbol ?: "square.grid.2x2.fill"), null) },
                                    label = { Text(p.name) })
                            }
                        }
                    }
                }
            }
            composable("pcs") {
                val state = rememberTransformingLazyColumnState()
                ScreenScaffold(scrollState = state) { pad ->
                    TransformingLazyColumn(state = state, contentPadding = pad) {
                        item { ListHeader { Text("PC") } }
                        data.pcs.forEach { p ->
                            item {
                                Button(onClick = { Store.select(p.id); nav.popBackStack() }, modifier = Modifier.fillMaxWidth(),
                                       colors = if (p.id == data.selected?.id) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                                       label = { Text(p.name) })
                            }
                        }
                    }
                }
            }
            composable("confirm") {
                val b = confirmState.value
                val state = rememberTransformingLazyColumnState()
                ScreenScaffold(scrollState = state) { pad ->
                    TransformingLazyColumn(state = state, contentPadding = pad, horizontalAlignment = Alignment.CenterHorizontally) {
                        item { ListHeader { Text("${b?.label ?: ""}?") } }
                        item { Text("Su ${data.pcs.firstOrNull { it.id == b?.pcId }?.name ?: "PC"}", style = MaterialTheme.typography.bodySmall) }
                        item {
                            Button(onClick = {
                                nav.popBackStack()
                                b?.let { run(it) }
                                confirmState.value = null
                            }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Color.Black),
                                label = { Text(b?.label ?: "OK") })
                        }
                        item {
                            FilledTonalButton(onClick = { confirmState.value = null; nav.popBackStack() },
                                              modifier = Modifier.fillMaxWidth(), label = { Text("Annulla") })
                        }
                    }
                }
            }
        }
    }
}
