/*
 * Logica dell'app telefono: aggiorna cataloghi e stato dei PC, esegue le azioni, gestisce Horizon Account.
 */
package org.horizon.workspace.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.Account
import org.horizon.workspace.shared.Actions
import org.horizon.workspace.shared.Button
import org.horizon.workspace.shared.LastResult
import org.horizon.workspace.shared.PCClient
import org.horizon.workspace.shared.PCRecord
import org.horizon.workspace.shared.Profile
import org.horizon.workspace.shared.Store
import org.horizon.workspace.shared.text

class AppModel(app: Application) : AndroidViewModel(app) {
    var toast by mutableStateOf<LastResult?>(null)
    var busy by mutableStateOf(setOf<String>())
    var confirm by mutableStateOf<Button?>(null)
    var refreshing by mutableStateOf(false)
    var lastError by mutableStateOf<String?>(null)

    val deviceName: String get() = HzApp.deviceName(getApplication())

    fun refreshAll() = viewModelScope.launch {
        refreshing = true
        lastError = null
        try {
            Actions.syncAccount()?.let { lastError = it }
            val errors = Store.data.pcs.map { pc -> viewModelScope.launch { Actions.refresh(pc.id)?.let { lastError = it } } }
            errors.forEach { it.join() }
        } finally { refreshing = false }
    }

    fun refreshStatus(id: String) = viewModelScope.launch {
        val pc = Store.data.pcs.firstOrNull { it.id == id } ?: return@launch
        val st = try { PCClient.status(pc, Store.data.account) } catch (e: Exception) { return@launch }
        val needCatalog = (st.revision ?: 0) != (pc.catalog?.revision ?: -1)
        Store.updatePC(id) { it.copy(status = st) }
        if (needCatalog) Actions.refresh(id)
    }

    fun tap(b: Button) { if (b.confirm) confirm = b else run(b) }

    fun run(b: Button) = viewModelScope.launch {
        busy = busy + b.action
        val r = try { Actions.run(b.pcId, b.action) } finally { busy = busy - b.action }
        show(r)
        if (r.ok && (b.action.startsWith("media.") || b.action.startsWith("volume."))) {
            delay(400)
            refreshStatus(b.pcId)
        }
    }

    fun setProfile(pcId: String, profile: String) = viewModelScope.launch {
        val r = Actions.setProfile(pcId, profile)
        if (!r.ok) show(r)
    }

    suspend fun saveProfiles(pcId: String, profiles: List<Profile>, active: String? = null): Boolean {
        val pc = Store.data.pcs.firstOrNull { it.id == pcId } ?: return false
        return try {
            val cat = PCClient.saveProfiles(pc, profiles, active, Store.data.account)
            Store.updatePC(pcId) { it.copy(catalog = cat) }
            show(LastResult("Profili salvati sul PC", true, System.currentTimeMillis()))
            true
        } catch (e: Exception) {
            show(LastResult(e.text, false, System.currentTimeMillis()))
            false
        }
    }

    fun show(r: LastResult) {
        toast = r
        viewModelScope.launch {
            delay(2500)
            if (toast?.date == r.date) toast = null
        }
    }

    /** Collegamenti dai widget: azione da confermare. */
    fun openRun(pcId: String, action: String) {
        val pc = Store.data.pcs.firstOrNull { it.id == pcId } ?: return
        Store.select(pcId)
        val a = pc.action(action)
        confirm = Button(pcId, action, a?.label ?: action, a?.symbol ?: "questionmark", true)
    }

    // ---------- Horizon Account ----------

    suspend fun login(server: String, email: String, password: String, register: Boolean) {
        val s = Account.login(server, email, password, register, deviceName, "phone")
        Store.mutate { it.copy(account = s) }
        refreshAll().join()
    }

    fun logout() = viewModelScope.launch {
        val s = Store.data.account ?: return@launch
        Account.logout(s)
        Store.mutate { d ->
            val pcs = d.pcs.map { it.copy(account = null) }.filter { it.auth != null }
            d.copy(account = null, pcs = pcs, selectedPC = if (pcs.any { it.id == d.selectedPC }) d.selectedPC else pcs.firstOrNull()?.id)
        }
    }

    fun syncAccount() = viewModelScope.launch { Actions.syncAccount()?.let { lastError = it } }

    fun forget(pc: PCRecord) { Store.remove(pc.id) }
}
