/*
 * Riquadri delle impostazioni rapide (la tendina delle notifiche): tre posti, ognuno con un'azione del PC
 * scelto nell'app (scheda PC → Riquadri rapidi). Le azioni che chiedono conferma mostrano una finestra.
 */
package org.horizon.workspace.app

import android.app.AlertDialog
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.launch
import org.horizon.workspace.shared.Actions
import org.horizon.workspace.shared.Button
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.Store

/** Il pulsante di un posto: l'azione scelta, altrimenti quella predefinita, sul PC selezionato. */
fun quickButton(slot: Int): Button? {
    val d = Store.data
    val pc = d.selected ?: return null
    val action = d.tiles.getOrNull(slot) ?: HZ.DEFAULT_TILES[slot]
    val a = pc.action(action) ?: return null
    return Button(pc.id, action, a.label, a.symbol, a.confirm)
}

abstract class QsTileBase(private val slot: Int) : TileService() {
    private var result: String? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }

    override fun onStartListening() {
        super.onStartListening()
        Store.reload()
        update()
    }

    private fun update() {
        val t = qsTile ?: return
        val b = quickButton(slot)
        if (b == null) {
            t.label = "Horizon"
            t.state = Tile.STATE_UNAVAILABLE
            t.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        } else {
            t.label = b.label
            t.state = Tile.STATE_INACTIVE
            t.icon = Icon.createWithBitmap(HzIcons.bitmap(b.symbol, 96, 0xFFFFFFFF.toInt()))
        }
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = result ?: Store.data.selected?.name
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val b = quickButton(slot) ?: return
        if (b.confirm) {
            showDialog(AlertDialog.Builder(this)
                .setTitle("${b.label}?")
                .setMessage("Su ${Store.data.selected?.name ?: "PC"}")
                .setPositiveButton(b.label) { _, _ -> run(b) }
                .setNegativeButton("Annulla", null)
                .create())
        } else run(b)
    }

    private fun run(b: Button) {
        qsTile?.let { it.state = Tile.STATE_ACTIVE; it.updateTile() }
        HzApp.scope.launch {
            val r = Actions.run(b.pcId, b.action)
            result = r.text
            update()
        }
    }
}

class QsTile1 : QsTileBase(0)
class QsTile2 : QsTileBase(1)
class QsTile3 : QsTileBase(2)
