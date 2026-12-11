/*
 * Scelta dell'azione per il widget «Azione» (quando lo aggiungi alla schermata Home o lo riconfiguri).
 */
package org.horizon.workspace.app

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.Store

class ActionWidgetConfig : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val choices = Store.data.pcs.flatMap { pc -> (pc.catalog?.actions ?: emptyList()).filter { it.available != false }.map { pc to it } }
        val many = Store.data.pcs.size > 1
        setContent {
            HzTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("Scegli l'azione") }) }) { pad ->
                    if (choices.isEmpty()) Text("Apri Horizon Workspace e aggiungi un PC.", Modifier.padding(pad).padding(16.dp))
                    else LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                        items(choices, key = { (pc, a) -> pc.id + "/" + a.id }) { (pc, a) ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    lifecycleScope.launch {
                                        val gid = GlanceAppWidgetManager(this@ActionWidgetConfig).getGlanceIdBy(widgetId)
                                        ActionWidget.configure(this@ActionWidgetConfig, gid, pc.id, a.id)
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                                        finish()
                                    }
                                },
                                leadingContent = { Icon(HzIcons.vector(a.symbol), null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(a.label) },
                                supportingContent = { Text(if (many) "${a.group} · ${pc.name}" else a.group) },
                            )
                        }
                    }
                }
            }
        }
    }
}
