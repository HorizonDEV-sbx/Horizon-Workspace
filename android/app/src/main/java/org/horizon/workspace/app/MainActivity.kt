/*
 * App telefono di Horizon Workspace: tre schede come sull'iPhone (Comandi, Profili, PC).
 */
package org.horizon.workspace.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.Store

val Accent = Color(HZ.ACCENT)
val Danger = Color(0xFFE53935)
/** La Scaffold ha già tolto lo spazio della barra di stato */
val NoInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)

@Composable
fun HzTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(primary = Accent, secondary = Accent, tertiary = Accent,
                                           primaryContainer = Color(0xFF4A1C5A), onPrimaryContainer = Color(0xFFF6D9FF))
                 else lightColorScheme(primary = Color(0xFFA020C8), secondary = Accent, tertiary = Accent,
                                       primaryContainer = Color(0xFFF6D9FF), onPrimaryContainer = Color(0xFF35003F))
    MaterialTheme(colorScheme = scheme, content = content)
}

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Store.init(this)
        handle(intent)
        setContent { HzTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        Store.reload()
        model.refreshAll()
    }

    private fun handle(i: Intent?) {
        if (i?.action == "org.horizon.workspace.RUN") {
            val pc = i.getStringExtra("pc") ?: return
            val action = i.getStringExtra("action") ?: return
            model.openRun(pc, action)
            i.action = null
        }
    }
}

@Composable
fun Root(model: AppModel) {
    val data by Store.flow.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(if (Store.data.pcs.isEmpty()) 2 else 0) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(model.toast) {
        model.toast?.let { snack.currentSnackbarData?.dismiss(); snack.showSnackbar((if (it.ok) "" else "⚠ ") + it.text) }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.GridView, null) }, label = { Text("Comandi") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.ViewAgenda, null) }, label = { Text("Profili") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Computer, null) }, label = { Text("PC") })
            }
        }
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> CommandsScreen(model, data, m) { tab = 2 }
            1 -> ProfilesScreen(model, data, m)
            else -> PCsScreen(model, data, m)
        }
    }
    model.confirm?.let { b ->
        AlertDialog(
            onDismissRequest = { model.confirm = null },
            title = { Text("${b.label}?") },
            text = { Text("Su ${data.pcs.firstOrNull { it.id == b.pcId }?.name ?: "PC"}") },
            confirmButton = { TextButton({ model.confirm = null; model.run(b) }) { Text(b.label, color = Danger) } },
            dismissButton = { TextButton({ model.confirm = null }) { Text("Annulla") } },
        )
    }
}

/** Spazio tra icona e testo */
@Composable
fun Gap() = androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
