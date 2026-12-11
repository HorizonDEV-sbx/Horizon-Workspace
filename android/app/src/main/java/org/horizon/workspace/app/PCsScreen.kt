/*
 * Scheda PC: i PC abbinati, l'abbinamento con il codice di 6 cifre, Horizon Account, il nome del telefono
 * e i riquadri delle impostazioni rapide.
 */
package org.horizon.workspace.app

import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.Discovery
import org.horizon.workspace.shared.FoundPC
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.PCClient
import org.horizon.workspace.shared.Store
import org.horizon.workspace.shared.StoreData
import org.horizon.workspace.shared.text

@Composable
private fun Header(t: String) =
    Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
         modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))

@Composable
private fun Footer(t: String) =
    Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
         modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PCsScreen(model: AppModel, data: StoreData, modifier: Modifier) {
    var adding by remember { mutableStateOf(false) }
    var pickingSlot by remember { mutableStateOf<Int?>(null) }
    val ctx = LocalContext.current
    if (adding) { AddPCScreen(model, modifier) { adding = false }; return }
    Column(modifier.fillMaxSize()) {
        TopAppBar(title = { Text("PC", fontWeight = FontWeight.Bold) }, windowInsets = NoInsets)
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Header("I tuoi PC") }
            items(data.pcs, key = { it.id }) { pc ->
                var menu by remember { mutableStateOf(false) }
                ListItem(
                    modifier = Modifier.clickable { Store.select(pc.id) },
                    leadingContent = { RadioButton(pc.id == data.selected?.id, { Store.select(pc.id) }) },
                    headlineContent = { Text(pc.name) },
                    supportingContent = {
                        val via = listOfNotNull(if (pc.auth != null) "codice" else null, if (pc.account != null) "Horizon Account" else null)
                        Text((pc.addresses.firstOrNull()?.let { "$it · " } ?: "") + "abbinato con " + via.joinToString(" e "))
                    },
                    trailingContent = {
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Altro") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Dimentica", color = Danger) }, { menu = false; model.forget(pc) })
                            }
                        }
                    },
                )
            }
            item {
                TextButton({ adding = true }, Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.Filled.AddCircle, null); Gap(); Text("Aggiungi un PC con il codice")
                }
            }

            item { Header("Horizon Account") }
            item { AccountSection(model, data) }

            item { Header("Nome di questo telefono") }
            item {
                var name by remember { mutableStateOf(data.deviceName) }
                OutlinedTextField(name, { name = it.take(40); Store.mutate(notify = false) { d -> d.copy(deviceName = name) } },
                                  Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                                  placeholder = { Text(model.deviceName) })
                Footer("Lo vedi sul PC quando approvi il dispositivo.")
            }

            item { Header("Riquadri rapidi") }
            items(3) { slot ->
                val b = quickButton(slot)
                ListItem(
                    modifier = Modifier.clickable(enabled = data.selected?.catalog != null) { pickingSlot = slot },
                    leadingContent = { Icon(HzIcons.vector(b?.symbol ?: "square.grid.2x2.fill"), null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(b?.label ?: "Nessuna azione") },
                    supportingContent = { Text("Riquadro Horizon ${slot + 1}") },
                    trailingContent = {
                        if (Build.VERSION.SDK_INT >= 33) TextButton({ addTile(ctx, slot) }) { Text("Aggiungi") }
                    },
                )
            }
            item { Footer("Pulsanti nella tendina delle impostazioni rapide, per il PC selezionato. Tocca per scegliere l'azione; " +
                          "se il tuo Android non ha «Aggiungi», modifica la tendina e trascina i riquadri Horizon.") }

            item {
                Text("Horizon Workspace ${BuildConfigInfo.version} per Android", style = MaterialTheme.typography.labelSmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
    }
    pickingSlot?.let { slot ->
        data.selected?.let { pc ->
            ActionPicker(pc, emptySet(), { pickingSlot = null }) { action ->
                Store.mutate { d -> d.copy(tiles = d.tiles.toMutableList().also { while (it.size < 3) it += null; it[slot] = action }) }
            }
        }
    }
}

object BuildConfigInfo {
    val version: String get() = try {
        val ctx = HzApp.appContext
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }
}

private fun addTile(ctx: android.content.Context, slot: Int) {
    if (Build.VERSION.SDK_INT < 33) return
    val cls = listOf(QsTile1::class.java, QsTile2::class.java, QsTile3::class.java)[slot]
    val b = quickButton(slot)
    val sbm = ctx.getSystemService(StatusBarManager::class.java)
    sbm.requestAddTileService(ComponentName(ctx, cls), b?.label ?: "Horizon ${slot + 1}",
        AndroidIcon.createWithResource(ctx, R.drawable.ic_tile), ctx.mainExecutor) { }
}

@Composable
fun AccountSection(model: AppModel, data: StoreData) {
    val s = data.account
    val scope = rememberCoroutineScope()
    if (s != null) {
        ListItem(leadingContent = { Icon(Icons.Filled.Cloud, null, tint = MaterialTheme.colorScheme.primary) },
                 headlineContent = { Text(s.email) }, supportingContent = { Text(s.server) })
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ model.syncAccount() }) { Text("Aggiorna i PC") }
            TextButton({ model.logout() }) { Text("Esci", color = Danger) }
        }
        Footer("Ogni PC chiede una volta di approvare questo telefono (notifica sul PC o app Horizon Workspace).")
        return
    }
    var server by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Footer("Con Horizon Account i tuoi PC compaiono da soli e puoi comandarli anche fuori casa. Senza account funziona solo nella stessa rete Wi-Fi.")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(!register, { register = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Accedi") }
            SegmentedButton(register, { register = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Crea account") }
        }
        OutlinedTextField(server, { server = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                          label = { Text("Server") }, placeholder = { Text("https://…") },
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(email, { email = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("E-mail") },
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") },
                          visualTransformation = PasswordVisualTransformation(),
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
        Button(enabled = !busy && server.isNotBlank() && email.contains("@") && password.length >= (if (register) 8 else 1), onClick = {
            busy = true; error = null
            scope.launch {
                try { model.login(server, email, password, register); password = "" }
                catch (e: Exception) { error = e.text }
                busy = false
            }
        }) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(if (register) "Crea account e accedi" else "Accedi")
        }
        Footer("L'indirizzo del tuo server Horizon Account: lo stesso che usi sul PC (Impostazioni → Horizon Account).")
    }
}

/** Aggiunta di un PC: ricerca in rete, oppure indirizzo scritto a mano, poi codice di 6 cifre. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPCScreen(model: AppModel, modifier: Modifier, close: () -> Unit) {
    var found by remember { mutableStateOf<List<FoundPC>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<FoundPC?>(null) }
    var manual by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf("") }      // "", "pairing", "waiting"
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler { if (target != null && phase == "") target = null else close() }
    fun search() = scope.launch { searching = true; found = Discovery.scan(); searching = false }
    LaunchedEffect(Unit) { search() }
    Column(modifier.fillMaxSize()) {
        TopAppBar(title = { Text(target?.name ?: "Aggiungi un PC") }, windowInsets = NoInsets,
                  navigationIcon = { IconButton(close) { Icon(Icons.Filled.Close, "Annulla") } })
        val t = target
        if (t == null) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item { Footer("Sul PC apri Horizon Workspace e premi «Abbina un dispositivo». Poi scegli qui il PC e scrivi il codice di 6 cifre che compare.") }
                item { Header("PC nella rete") }
                items(found, key = { it.id }) { f ->
                    ListItem(modifier = Modifier.clickable { target = f; code = ""; error = null },
                             leadingContent = { Icon(Icons.Filled.Computer, null, tint = MaterialTheme.colorScheme.primary) },
                             headlineContent = { Text(f.name) }, supportingContent = { Text(f.addr) })
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (searching) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Gap(); Text("Cerco…") }
                        else TextButton({ search() }) { Icon(Icons.Filled.Wifi, null); Gap(); Text("Cerca di nuovo") }
                    }
                    if (!searching && found.isEmpty()) Footer("Nessun PC trovato. Il telefono deve essere nella stessa rete Wi-Fi del PC.")
                }
                item { Header("Oppure scrivi l'indirizzo") }
                item {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(manual, { manual = it.trim() }, Modifier.weight(1f), singleLine = true,
                                          placeholder = { Text("192.168.1.20") },
                                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        TextButton(enabled = manual.isNotEmpty() && phase == "", onClick = {
                            val (host, port) = splitHostPort(manual)
                            phase = "pairing"; error = null
                            scope.launch {
                                try { val i = PCClient.info(host, port); code = ""; target = FoundPC(host, i.id, i.name, i.port) }
                                catch (e: Exception) { error = e.text }
                                phase = ""
                            }
                        }) { Text("Continua") }
                    }
                    error?.let { Text(it, color = Danger, modifier = Modifier.padding(16.dp)) }
                }
            }
        } else {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sul PC apri Horizon Workspace e premi «Abbina un dispositivo». Scrivi qui il codice di 6 cifre che compare.")
                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), singleLine = true,
                                  label = { Text("Codice") }, enabled = phase == "",
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                when (phase) {
                    "waiting" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Gap(); Text("Approva «${model.deviceName}» sul PC…")
                    }
                    "pairing" -> CircularProgressIndicator(Modifier.size(24.dp))
                    else -> Button(enabled = code.length == 6, onClick = {
                        phase = "pairing"; error = null
                        scope.launch {
                            try {
                                val pc = PCClient.pair(t.addr, t.port, code, model.deviceName, "phone") { phase = "waiting" }
                                // se il PC c'è già (per esempio tramite account), tieni anche quell'accesso
                                val old = Store.data.pcs.firstOrNull { it.id == pc.id }
                                Store.upsert(if (old != null) pc.copy(account = old.account,
                                    addresses = (pc.addresses + old.addresses).distinct()) else pc)
                                Store.select(pc.id)
                                model.show(org.horizon.workspace.shared.LastResult("${pc.name} abbinato", true, System.currentTimeMillis()))
                                close()
                            } catch (e: Exception) { error = e.text }
                            phase = ""
                        }
                    }) { Text("Abbina") }
                }
                error?.let { Text(it, color = Danger) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

fun splitHostPort(s: String): Pair<String, Int> {
    val t = s.removePrefix("http://").trimEnd('/')
    if (t.startsWith("[")) {
        val end = t.indexOf(']')
        val port = t.substring(end + 1).removePrefix(":").toIntOrNull() ?: HZ.DEFAULT_PORT
        return t.substring(1, end) to port
    }
    if (t.count { it == ':' } == 1) {
        val (h, p) = t.split(":")
        return h to (p.toIntOrNull() ?: HZ.DEFAULT_PORT)
    }
    return t to HZ.DEFAULT_PORT
}
