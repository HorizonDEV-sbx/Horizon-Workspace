/*
 * Horizon Workspace per Wear OS. I dati (PC e chiavi) arrivano dal telefono con il Data Layer.
 * L'orologio prova a parlare con il PC da solo (Wi-Fi, o Horizon Account se ha Internet); se non ci
 * riesce, chiede al telefono di eseguire l'azione.
 */
package org.horizon.workspace.wear

import android.app.Application
import android.content.Context
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.horizon.workspace.shared.Actions
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzJson
import org.horizon.workspace.shared.LastResult
import org.horizon.workspace.shared.Store
import org.horizon.workspace.shared.StoreData

class WearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Store.onSave = { refreshTile(this) }
    }

    companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        fun refreshTile(ctx: Context) {
            try { TileService.getUpdater(ctx).requestUpdate(ProfileTile::class.java) } catch (e: Exception) {}
        }
    }
}

/** Unisce i dati arrivati dal telefono a quelli dell'orologio (che tiene il suo ultimo risultato e il PC scelto). */
fun applyFromPhone(bytes: ByteArray) {
    val incoming = try { HzJson.decodeFromString(StoreData.serializer(), bytes.decodeToString()) } catch (e: Exception) { return }
    Store.mutate { old ->
        val sel = old.selectedPC?.takeIf { id -> incoming.pcs.any { it.id == id } } ?: incoming.selectedPC
        incoming.copy(last = old.last, selectedPC = sel)
    }
}

/** I dati del telefono sono cambiati. */
class DataService : WearableListenerService() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) {
            if (e.type == DataEvent.TYPE_CHANGED && e.dataItem.uri.path == HZ.WEAR_STORE) {
                DataMapItem.fromDataItem(e.dataItem).dataMap.getByteArray("store")?.let { applyFromPhone(it) }
            }
        }
    }
}

object Phone {
    /** Legge i dati più recenti dal Data Layer (all'apertura dell'app) e chiede al telefono di rimandarli. */
    suspend fun pull(ctx: Context) {
        try {
            val items = Wearable.getDataClient(ctx).dataItems.await()
            try {
                for (it in items) if (it.uri.path == HZ.WEAR_STORE)
                    DataMapItem.fromDataItem(it).dataMap.getByteArray("store")?.let { b -> applyFromPhone(b) }
            } finally { items.release() }
        } catch (e: Exception) {}
        ask(ctx, HZ.WEAR_SYNC, ByteArray(0))
    }

    /** Richiesta al telefono; null se il telefono non è raggiungibile. */
    suspend fun ask(ctx: Context, path: String, data: ByteArray): LastResult? = try {
        withTimeout(25_000) {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            val node = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: return@withTimeout null
            val r = Wearable.getMessageClient(ctx).sendRequest(node.id, path, data).await()
            HzJson.decodeFromString(LastResult.serializer(), r.decodeToString())
        }
    } catch (e: Exception) { null }

    suspend fun run(ctx: Context, pc: String, action: String): LastResult {
        val r = Actions.run(pc, action)
        if (r.ok) return r
        val via = ask(ctx, HZ.WEAR_RUN, buildJsonObject { put("pc", pc); put("action", action) }.toString().toByteArray())
        return via?.also { Store.setLast(it) } ?: r
    }

    suspend fun setProfile(ctx: Context, pc: String, profile: String): LastResult {
        val r = Actions.setProfile(pc, profile)
        if (r.ok) return r
        val via = ask(ctx, HZ.WEAR_PROFILE, buildJsonObject { put("pc", pc); put("profile", profile) }.toString().toByteArray())
            ?: return r
        if (via.ok) Store.updatePC(pc) { p -> p.copy(catalog = p.catalog?.let { c -> c.copy(active_profile = profile, revision = c.revision + 1) }) }
        Store.setLast(via)
        return via
    }
}
