/*
 * Avvio dell'app: archivio, e dopo ogni salvataggio aggiornamento di widget, riquadri rapidi e orologio.
 */
package org.horizon.workspace.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.Store

class HzApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = this
        Store.init(this)
        Store.onSave = { changed(this) }
    }

    companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        lateinit var appContext: Context
        private var pending: Job? = null

        /** Dopo un salvataggio: widget, riquadri e orologio (raggruppati, al massimo uno ogni 300 ms). */
        fun changed(ctx: Context) {
            val app = ctx.applicationContext
            synchronized(this) {
                pending?.cancel()
                pending = scope.launch {
                    delay(300)
                    try { ProfileWidget().updateAll(app) } catch (e: Exception) {}
                    try { ActionWidget().updateAll(app) } catch (e: Exception) {}
                    for (c in listOf(QsTile1::class.java, QsTile2::class.java, QsTile3::class.java)) {
                        try { TileService.requestListeningState(app, ComponentName(app, c)) } catch (e: Exception) {}
                    }
                    WearSync.push(app, Store.data)
                }
            }
        }

        /** Nome del dispositivo mostrato sul PC (quello scelto nell'app, altrimenti quello di Android). */
        fun deviceName(ctx: Context): String {
            val saved = Store.data.deviceName.trim()
            if (saved.isNotEmpty()) return saved
            val sys = try { Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME) } catch (e: Exception) { null }
            return sys?.takeIf { it.isNotBlank() } ?: Build.MODEL
        }
    }
}
