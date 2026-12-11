/*
 * Archivio di Horizon Workspace: un file JSON nella memoria privata dell'app (PC, chiavi, account).
 * Lo usano l'app, i widget, i riquadri rapidi e, sull'orologio, l'app Wear OS (che lo riceve dal telefono).
 * Il backup automatico di Android è spento nel manifest: le chiavi non lasciano il dispositivo.
 */
package org.horizon.workspace.shared

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

object Store {
    private val lock = Any()
    private lateinit var file: File
    private val _data = MutableStateFlow(StoreData())
    val data: StoreData get() = _data.value
    val flow: StateFlow<StoreData> get() = _data
    /** chiamato dopo ogni salvataggio (widget, riquadri, orologio) */
    var onSave: ((StoreData) -> Unit)? = null

    fun init(ctx: Context) {
        synchronized(lock) {
            if (::file.isInitialized) return
            file = File(ctx.applicationContext.filesDir, "store.json")
            _data.value = read()
        }
    }

    private fun read(): StoreData = try {
        if (file.exists()) HzJson.decodeFromString(StoreData.serializer(), file.readText()) else StoreData()
    } catch (e: Exception) { StoreData() }

    fun reload() = synchronized(lock) { _data.value = read() }

    fun encode(d: StoreData): String = HzJson.encodeToString(StoreData.serializer(), d)

    fun mutate(notify: Boolean = true, f: (StoreData) -> StoreData): StoreData {
        val d: StoreData
        synchronized(lock) {
            d = f(read())
            val tmp = File(file.parentFile, "store.json.tmp")
            tmp.writeText(encode(d))
            tmp.renameTo(file)
            _data.value = d
        }
        if (notify) onSave?.invoke(d)
        return d
    }

    fun replace(d: StoreData) = mutate { d }

    fun updatePC(id: String, f: (PCRecord) -> PCRecord) =
        mutate { d -> d.copy(pcs = d.pcs.map { if (it.id == id) f(it) else it }) }

    fun upsert(pc: PCRecord) = mutate { d ->
        val i = d.pcs.indexOfFirst { it.id == pc.id }
        val pcs = if (i >= 0) d.pcs.toMutableList().also { it[i] = pc } else d.pcs + pc
        d.copy(pcs = pcs, selectedPC = d.selectedPC ?: pc.id)
    }

    fun remove(id: String) = mutate { d ->
        val pcs = d.pcs.filter { it.id != id }
        d.copy(pcs = pcs, selectedPC = if (d.selectedPC == id) pcs.firstOrNull()?.id else d.selectedPC)
    }

    fun select(id: String) = mutate { it.copy(selectedPC = id) }

    fun setLast(r: LastResult) = mutate { it.copy(last = r) }
}
