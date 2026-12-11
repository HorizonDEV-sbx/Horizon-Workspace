/*
 * Widget della schermata Home (Jetpack Glance), come i widget dell'iPhone:
 * - Profilo: le azioni del profilo attivo del PC scelto; tocca il nome per passare al profilo successivo.
 * - Azione: un solo pulsante, scelto quando aggiungi il widget.
 * I pulsanti eseguono l'azione sul PC senza aprire l'app; quelli che chiedono conferma (spegni, riavvia,
 * sospendi) aprono l'app, che chiede conferma.
 */
package org.horizon.workspace.app

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import org.horizon.workspace.shared.Actions
import org.horizon.workspace.shared.Button
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.PCRecord
import org.horizon.workspace.shared.Store

private val PC = ActionParameters.Key<String>("pc")
private val ACTION = ActionParameters.Key<String>("action")
private val PROFILE = ActionParameters.Key<String>("profile")

private val accent = Color(HZ.ACCENT)
private val bg = ColorProvider(day = Color(0xFFF7F2FA), night = Color(0xFF1E1A22))
private val tileBg = ColorProvider(day = Color(0x29CC4DF0), night = Color(0x33CC4DF0))
private val dangerBg = ColorProvider(day = Color(0x26E53935), night = Color(0x33E53935))
private val fg = ColorProvider(day = Color(0xFF1D1B20), night = Color(0xFFECE6F0))
private val fg2 = ColorProvider(day = Color(0xFF6B6475), night = Color(0xFFB3ABBD))

/** Esegue l'azione sul PC (dal widget) e aggiorna i widget con il risultato. */
class RunActionCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Store.init(context)
        val pc = parameters[PC] ?: return
        val action = parameters[ACTION] ?: return
        Actions.run(pc, action)
    }
}

/** Passa al profilo successivo. */
class NextProfileCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Store.init(context)
        val pc = parameters[PC] ?: return
        val profile = parameters[PROFILE] ?: return
        Actions.setProfile(pc, profile)
    }
}

/** L'app, che chiede conferma prima di eseguire l'azione. */
fun confirmIntent(ctx: Context, b: Button): Intent =
    Intent(ctx, MainActivity::class.java)
        .setAction("org.horizon.workspace.RUN")
        .putExtra("pc", b.pcId).putExtra("action", b.action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

@Composable
private fun ActionTile(b: Button, modifier: GlanceModifier, showLabel: Boolean) {
    val ctx = LocalContext.current
    val click = if (b.confirm) actionStartActivity(confirmIntent(ctx, b))
                else actionRunCallback<RunActionCallback>(actionParametersOf(PC to b.pcId, ACTION to b.action))
    val danger = b.confirm
    Box(modifier.background(if (danger) dangerBg else tileBg).cornerRadius(14.dp).clickable(click),
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(HzIcons.bitmap(b.symbol, 72, if (danger) 0xFFE53935.toInt() else HZ.ACCENT.toInt())),
                  contentDescription = b.label, modifier = GlanceModifier.size(22.dp))
            if (showLabel) Text(b.label, maxLines = 1,
                                style = TextStyle(color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
private fun Empty(text: String) {
    Box(GlanceModifier.fillMaxSize().background(bg).padding(10.dp)
            .clickable(actionStartActivity(Intent(LocalContext.current, MainActivity::class.java))),
        contentAlignment = Alignment.Center) {
        Text(text, style = TextStyle(color = fg2, fontSize = 12.sp))
    }
}

class ProfileWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Store.init(context)
        provideContent { GlanceTheme { Content() } }
    }

    @Composable
    private fun Content() {
        // dallo stato dell'archivio: quando cambia, il widget si ridisegna
        val d by Store.flow.collectAsState()
        val pc: PCRecord? = d.selected
        val cat = pc?.catalog
        val profile = pc?.activeProfile
        if (pc == null) return Empty("Apri Horizon Workspace e aggiungi un PC")
        if (cat == null || profile == null) return Empty("Nessun profilo su ${pc.name}")
        val size: DpSize = LocalSize.current
        val cols = ((size.width.value - 8) / 58).toInt().coerceIn(1, 6)
        val rows = ((size.height.value - 34) / 56).toInt().coerceIn(1, 4)
        val buttons = profile.items.map { pc.display(it) }.filter { b -> pc.action(b.action)?.available != false }
            .take(cols * rows)
        val profiles = cat.profiles
        val next = profiles.getOrNull((profiles.indexOfFirst { it.id == profile.id } + 1) % profiles.size.coerceAtLeast(1))
        Column(GlanceModifier.fillMaxSize().background(bg).cornerRadius(20.dp).padding(8.dp)) {
            val head = GlanceModifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp)
            Row(if (next != null && next.id != profile.id)
                    head.clickable(actionRunCallback<NextProfileCallback>(actionParametersOf(PC to pc.id, PROFILE to next.id)))
                else head, verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(HzIcons.bitmap(profile.symbol ?: "square.grid.2x2.fill", 48, HZ.ACCENT.toInt())),
                      contentDescription = null, modifier = GlanceModifier.size(16.dp))
                Spacer(GlanceModifier.width(6.dp))
                Text(profile.name, maxLines = 1, modifier = GlanceModifier.defaultWeight(),
                     style = TextStyle(color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                if (size.width.value >= 200) {      // nei widget stretti c'è posto solo per il nome del profilo
                    val last = d.last
                    val status = if (last != null && System.currentTimeMillis() - last.date < 60_000) last.text else pc.name
                    Text(status, maxLines = 1, style = TextStyle(color = fg2, fontSize = 11.sp))
                }
            }
            if (buttons.isEmpty()) {
                Text("Profilo vuoto", style = TextStyle(color = fg2, fontSize = 12.sp))
            }
            val usedRows = ((buttons.size + cols - 1) / cols).coerceAtLeast(1)
            for (r in 0 until usedRows) {
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    for (c in 0 until cols) {
                        val b = buttons.getOrNull(r * cols + c)
                        val m = GlanceModifier.defaultWeight().fillMaxHeight().padding(3.dp)
                        if (b != null) ActionTile(b, m, showLabel = size.height.value / usedRows > 70 || usedRows == 1)
                        else Spacer(m)
                    }
                }
            }
        }
    }
}

class ProfileWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ProfileWidget()
}

// ---------- widget con una sola azione ----------

val W_PC = stringPreferencesKey("pc")
val W_ACTION = stringPreferencesKey("action")

class ActionWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Store.init(context)
        provideContent {
            val prefs = currentState<Preferences>()
            val pcId = prefs[W_PC]
            val action = prefs[W_ACTION]
            val d by Store.flow.collectAsState()
            val pc = d.pcs.firstOrNull { it.id == pcId }
            if (pc == null || action == null) Empty("Tocca per scegliere")
            else {
                val a = pc.action(action)
                val b = Button(pc.id, action, a?.label ?: action, a?.symbol ?: "questionmark", a?.confirm ?: false)
                Box(GlanceModifier.fillMaxSize().background(bg).cornerRadius(20.dp).padding(4.dp)) {
                    ActionTile(b, GlanceModifier.fillMaxSize(), showLabel = LocalSize.current.height.value > 70)
                }
            }
        }
    }

    companion object {
        suspend fun configure(ctx: Context, id: GlanceId, pc: String, action: String) {
            updateAppWidgetState(ctx, id) { it[W_PC] = pc; it[W_ACTION] = action }
            ActionWidget().updateAll(ctx)
        }
    }
}

class ActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ActionWidget()
}
