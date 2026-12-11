/*
 * Telefono → orologio Wear OS: manda all'orologio i PC abbinati (con le chiavi) e la sessione di Horizon
 * Account con il Data Layer di Wear OS (canale cifrato tra telefono e orologio abbinati). Se l'orologio non
 * riesce a raggiungere il PC da solo, chiede al telefono di eseguire l'azione (WearService).
 * Senza Google Play Services (o senza orologio) non fa nulla.
 */
package org.horizon.workspace.app

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.horizon.workspace.shared.Actions
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzJson
import org.horizon.workspace.shared.LastResult
import org.horizon.workspace.shared.Store
import org.horizon.workspace.shared.StoreData

object WearSync {
    private var lastSent: String? = null

    suspend fun push(ctx: Context, d: StoreData, force: Boolean = false) {
        val json = Store.encode(d.copy(last = null, tiles = listOf(null, null, null)))
        if (!force && json == lastSent) return
        try {
            val req = PutDataMapRequest.create(HZ.WEAR_STORE).apply {
                dataMap.putByteArray("store", json.toByteArray())
                if (force) dataMap.putLong("t", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(ctx).putDataItem(req).await()
            lastSent = json
        } catch (e: Exception) {
            // niente Play Services o nessun orologio
        }
    }
}

/** Richieste dall'orologio: esegui un'azione, cambia profilo, rimanda i dati. */
class WearService : WearableListenerService() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }

    override fun onRequest(nodeId: String, path: String, data: ByteArray): Task<ByteArray>? {
        val tcs = TaskCompletionSource<ByteArray>()
        HzApp.scope.launch {
            val o = try { HzJson.parseToJsonElement(data.decodeToString()).jsonObject } catch (e: Exception) { null }
            val pc = o?.get("pc")?.jsonPrimitive?.contentOrNull
            val r: LastResult = when {
                path == HZ.WEAR_RUN && pc != null ->
                    Actions.run(pc, o["action"]?.jsonPrimitive?.contentOrNull ?: "")
                path == HZ.WEAR_PROFILE && pc != null ->
                    Actions.setProfile(pc, o["profile"]?.jsonPrimitive?.contentOrNull ?: "")
                else -> {
                    WearSync.push(this@WearService, Store.data, force = true)
                    LastResult("ok", true, System.currentTimeMillis())
                }
            }
            tcs.setResult(HzJson.encodeToString(LastResult.serializer(), r).toByteArray())
        }
        return tcs.task
    }
}
