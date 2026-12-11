/*
 * Scheda Comandi: il profilo attivo come griglia di pulsanti, il cambio profilo, cosa suona e tutte le azioni.
 */
package org.horizon.workspace.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.horizon.workspace.shared.Button as HzButton
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.StoreData

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PCTitleBar(data: StoreData, title: String, actions: @Composable () -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    TopAppBar(
        windowInsets = NoInsets,
        title = {
            Column(Modifier.clickable(enabled = data.pcs.size > 1) { open = true }) {
                Text(title, fontWeight = FontWeight.Bold)
                data.selected?.let { pc ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pc.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (data.pcs.size > 1) Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                DropdownMenu(open, { open = false }) {
                    data.pcs.forEach { pc ->
                        DropdownMenuItem({ Text(pc.name) }, { open = false; org.horizon.workspace.shared.Store.select(pc.id) },
                                         leadingIcon = { Icon(Icons.Filled.Computer, null) })
                    }
                }
            }
        },
        actions = { actions() },
    )
}

@Composable
fun ActionCell(b: HzButton, busy: Boolean, onTap: () -> Unit) {
    val danger = b.confirm
    Surface(
        onClick = onTap,
        shape = RoundedCornerShape(18.dp),
        color = if (danger) Danger.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().aspectRatio(1.15f),
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(HzIcons.vector(b.symbol), b.label, tint = if (danger) Danger else MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(6.dp))
            Text(b.label, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center,
                 overflow = TextOverflow.Ellipsis, color = if (danger) Danger else MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.Computer, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

@Composable
fun CommandsScreen(model: AppModel, data: StoreData, modifier: Modifier, goToPCs: () -> Unit) {
    Column(modifier.fillMaxSize()) {
        PCTitleBar(data, "Comandi") {
            if (model.refreshing) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            IconButton({ model.refreshAll() }) { Icon(Icons.Filled.Refresh, "Aggiorna") }
        }
        val pc = data.selected
        if (pc == null) {
            EmptyState("Nessun PC", "Sul PC con Horizon OS apri Horizon Workspace, poi aggiungi il PC nella scheda PC.") {
                Button(goToPCs) { Text("Aggiungi un PC") }
            }
            return
        }
        val cat = pc.catalog
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
                   verticalArrangement = Arrangement.spacedBy(12.dp)) {
            model.lastError?.let { e ->
                item { Card(colors = CardDefaults.cardColors(containerColor = Danger.copy(alpha = 0.12f))) {
                    Text(e, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) } }
            }
            pc.status?.playing?.takeIf { it.title.isNotBlank() }?.let { np ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HzIcons.vector("music.note"), null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(np.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                if (np.artist.isNotBlank()) Text(np.artist, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                            }
                            pc.status?.volume?.let { v -> Text(if (v.muted) "muto" else "${v.level}%", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
            }
            if (cat == null) {
                item { Text("Il PC non ha ancora risposto. Controlla che sia acceso e premi Aggiorna.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                return@LazyColumn
            }
            if (cat.profiles.size > 1) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(cat.profiles, key = { it.id }) { p ->
                            FilterChip(selected = p.id == pc.activeProfile?.id, onClick = { model.setProfile(pc.id, p.id) },
                                       label = { Text(p.name) },
                                       leadingIcon = { Icon(HzIcons.vector(p.symbol ?: "square.grid.2x2.fill"), null, Modifier.size(18.dp)) })
                        }
                    }
                }
            }
            val profile = pc.activeProfile
            if (profile == null) {
                item { Text("Nessun profilo. Crea un profilo nella scheda Profili o sul PC.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                val buttons = profile.items.map { pc.display(it) }
                buttons.chunked(3).forEach { row ->
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { b -> Box(Modifier.weight(1f)) { ActionCell(b, b.action in model.busy) { model.tap(b) } } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            val groups = cat.actions.filter { it.available != false }.groupBy { it.group }
            item { Text("Tutte le azioni", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
            groups.toSortedMap().forEach { (g, list) ->
                item { Text(g, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(list, key = { "all:" + it.id }) { a ->
                    val b = HzButton(pc.id, a.id, a.label, a.symbol, a.confirm)
                    Surface(onClick = { model.tap(b) }, shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                        ListItem(headlineContent = { Text(a.label, color = if (a.confirm) Danger else MaterialTheme.colorScheme.onSurface) },
                                 leadingContent = { Icon(HzIcons.vector(a.symbol), null, tint = if (a.confirm) Danger else MaterialTheme.colorScheme.primary) },
                                 trailingContent = { if (a.id in model.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) })
                    }
                }
            }
        }
    }
}
