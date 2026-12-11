/*
 * Scheda Profili: set di azioni (Gioco, Musica, …). Si salvano sul PC, così valgono anche per l'app del PC,
 * per gli altri telefoni, per l'iPhone, per l'Apple Watch e per l'orologio Wear OS.
 */
package org.horizon.workspace.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.PCRecord
import org.horizon.workspace.shared.Profile
import org.horizon.workspace.shared.ProfileItem
import org.horizon.workspace.shared.StoreData
import java.util.UUID

@Composable
fun ProfilesScreen(model: AppModel, data: StoreData, modifier: Modifier) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var isNew by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pc = data.selected
    val cat = pc?.catalog
    editing?.let { p ->
        if (pc != null) {
            ProfileEditor(model, pc, p, isNew, modifier) { editing = null }
            return
        }
    }
    Column(modifier.fillMaxSize()) {
        PCTitleBar(data, "Profili widget") {
            if (cat != null) IconButton({
                isNew = true
                editing = Profile("p-" + UUID.randomUUID().toString().take(8), "Nuovo profilo", "star.fill", emptyList())
            }, enabled = cat.profiles.size < 12) { Icon(Icons.Filled.Add, "Nuovo profilo") }
        }
        if (pc == null || cat == null) {
            EmptyState("Nessun PC", "Aggiungi un PC nella scheda PC.")
            return
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(cat.profiles, key = { _, p -> p.id }) { i, p ->
                var menu by remember { mutableStateOf(false) }
                ListItem(
                    modifier = Modifier.clickable { isNew = false; editing = p },
                    leadingContent = { Icon(HzIcons.vector(p.symbol ?: "square.grid.2x2.fill"), null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text("${p.items.size} azioni" + if (p.id == cat.active_profile) " · attivo" else "") },
                    trailingContent = {
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Altro") }
                            DropdownMenu(menu, { menu = false }) {
                                if (p.id != cat.active_profile) DropdownMenuItem({ Text("Attiva") }, { menu = false; model.setProfile(pc.id, p.id) })
                                if (i > 0) DropdownMenuItem({ Text("Sposta su") }, {
                                    menu = false
                                    val ps = cat.profiles.toMutableList(); ps.add(i - 1, ps.removeAt(i))
                                    scope.launch { model.saveProfiles(pc.id, ps) }
                                })
                                if (i < cat.profiles.size - 1) DropdownMenuItem({ Text("Sposta giù") }, {
                                    menu = false
                                    val ps = cat.profiles.toMutableList(); ps.add(i + 1, ps.removeAt(i))
                                    scope.launch { model.saveProfiles(pc.id, ps) }
                                })
                                DropdownMenuItem({ Text("Elimina", color = Danger) }, {
                                    menu = false
                                    scope.launch { model.saveProfiles(pc.id, cat.profiles.filter { it.id != p.id }) }
                                })
                            }
                        }
                    },
                )
            }
            item {
                Text("Il profilo attivo è quello che vedi nei widget e sull'orologio. Lo cambi da qui, dalla scheda Comandi, " +
                     "dal widget, dall'orologio o dall'app Horizon Workspace sul PC.",
                     Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditor(model: AppModel, pc: PCRecord, start: Profile, isNew: Boolean, modifier: Modifier, close: () -> Unit) {
    var profile by remember { mutableStateOf(start) }
    var picking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler { close() }
    Column(modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = NoInsets,
            title = { Text(if (isNew) "Nuovo profilo" else profile.name) },
            navigationIcon = { IconButton(close) { Icon(Icons.Filled.Close, "Annulla") } },
            actions = {
                TextButton(enabled = !saving && profile.name.isNotBlank(), onClick = {
                    saving = true
                    val ps = (pc.catalog?.profiles ?: emptyList()).toMutableList()
                    val i = ps.indexOfFirst { it.id == profile.id }
                    if (i >= 0) ps[i] = profile.copy(name = profile.name.trim()) else ps += profile.copy(name = profile.name.trim())
                    scope.launch {
                        if (model.saveProfiles(pc.id, ps)) close()
                        saving = false
                    }
                }) { Text("Salva") }
            },
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(profile.name, { profile = profile.copy(name = it.take(40)) }, Modifier.fillMaxWidth(),
                                  label = { Text("Nome del profilo") }, singleLine = true)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(HzIcons.profileSymbols) { s ->
                        Box(Modifier.size(44.dp).background(
                                if (profile.symbol == s) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                                .clickable { profile = profile.copy(symbol = s) }, contentAlignment = Alignment.Center) {
                            Icon(HzIcons.vector(s), null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            item { Text("Azioni", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
            itemsIndexed(profile.items, key = { _, it -> it.action }) { i, it ->
                val a = pc.action(it.action)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(HzIcons.vector(it.symbol ?: a?.symbol), null, tint = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(it.label ?: "", { v ->
                        profile = profile.copy(items = profile.items.toMutableList().also { l -> l[i] = it.copy(label = v.take(30).ifEmpty { null }) })
                    }, Modifier.weight(1f).padding(horizontal = 8.dp), placeholder = { Text(a?.label ?: it.action) }, singleLine = true)
                    IconButton({ profile = profile.copy(items = profile.items.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }) },
                               enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, "Su") }
                    IconButton({ profile = profile.copy(items = profile.items.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }) },
                               enabled = i < profile.items.size - 1) { Icon(Icons.Filled.ArrowDownward, "Giù") }
                    IconButton({ profile = profile.copy(items = profile.items.filterIndexed { j, _ -> j != i }) }) {
                        Icon(Icons.Filled.Delete, "Togli", tint = Danger)
                    }
                }
            }
            item {
                TextButton({ picking = true }, enabled = profile.items.size < 16) {
                    Icon(Icons.Filled.AddCircle, null); Gap(); Text("Aggiungi azione")
                }
                Text("Scrivi un nome per cambiare l'etichetta nei widget. I widget piccoli mostrano le prime azioni, quelli grandi fino a 12.",
                     style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (picking) ActionPicker(pc, profile.items.map { it.action }.toSet(), { picking = false }) {
        profile = profile.copy(items = profile.items + ProfileItem(it))
    }
}

/** Finestra per scegliere un'azione pubblicata dal PC. */
@Composable
fun ActionPicker(pc: PCRecord, exclude: Set<String>, close: () -> Unit, pick: (String) -> Unit) {
    val actions = (pc.catalog?.actions ?: emptyList()).filter { it.id !in exclude && it.available != false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Aggiungi azione") },
        text = {
            if (actions.isEmpty()) Text("Sul PC, in Horizon Workspace, scegli quali app, giochi e comandi pubblicare.")
            else LazyColumn {
                actions.groupBy { it.group }.toSortedMap().forEach { (g, list) ->
                    item { Text(g, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) }
                    items(list, key = { it.id }) { a ->
                        Row(Modifier.fillMaxWidth().clickable { pick(a.id); close() }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(HzIcons.vector(a.symbol), null, tint = MaterialTheme.colorScheme.primary)
                            Gap(); Text(a.label)
                        }
                    }
                    item { HorizontalDivider() }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Chiudi") } },
    )
}
