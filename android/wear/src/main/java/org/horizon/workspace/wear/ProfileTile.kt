/*
 * Tile di Wear OS: fino a 4 azioni del profilo attivo. Toccando un pulsante la Tile si ricarica con l'id
 * del pulsante, e qui eseguiamo l'azione (sul PC o tramite il telefono) prima di ridisegnarla con l'esito.
 * Le azioni che chiedono conferma aprono l'app.
 */
package org.horizon.workspace.wear

import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import org.horizon.workspace.shared.Button
import org.horizon.workspace.shared.HZ
import org.horizon.workspace.shared.HzIcons
import org.horizon.workspace.shared.Store
import java.io.ByteArrayOutputStream

class ProfileTile : TileService() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }

    private fun buttons(): List<Button> {
        val pc = Store.data.selected ?: return emptyList()
        val p = pc.activeProfile ?: return emptyList()
        return p.items.map { pc.display(it) }.filter { pc.action(it.action)?.available != false }.take(4)
    }

    private fun version(): String = buttons().joinToString(",") { it.symbol + (if (it.confirm) "!" else "") }.hashCode().toString()

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        SuspendToFutureAdapter.launchFuture {
            Store.reload()
            val clicked = requestParams.currentState.lastClickableId
            if (clicked.startsWith("run:")) {
                val pc = Store.data.selected
                if (pc != null) Phone.run(this@ProfileTile, pc.id, clicked.removePrefix("run:"))
            }
            TileBuilders.Tile.Builder()
                .setResourcesVersion(version())
                .setFreshnessIntervalMillis(30 * 60_000L)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout()))
                .build()
        }

    private fun text(s: String, size: Float, color: Int): LayoutElementBuilders.Text =
        LayoutElementBuilders.Text.Builder().setText(s).setMaxLines(1)
            .setFontStyle(LayoutElementBuilders.FontStyle.Builder().setSize(androidx.wear.protolayout.DimensionBuilders.sp(size))
                .setColor(argb(color)).build())
            .build()

    private fun layout(): LayoutElementBuilders.LayoutElement {
        val d = Store.data
        val pc = d.selected
        val profile = pc?.activeProfile
        val col = LayoutElementBuilders.Column.Builder().setWidth(expand()).setHeight(wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        col.addContent(text(profile?.name ?: "Horizon", 14f, HZ.ACCENT.toInt()))
        col.addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(6f)).build())
        val bs = buttons()
        if (bs.isEmpty()) {
            col.addContent(text(if (pc == null) "Apri l'app sul telefono" else "Nessuna azione", 12f, 0xFFCCCCCC.toInt()))
        }
        for (row in bs.chunked(2)) {
            val r = LayoutElementBuilders.Row.Builder().setWidth(wrap()).setHeight(wrap())
            row.forEachIndexed { i, b ->
                if (i > 0) r.addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(8f)).build())
                r.addContent(button(b))
            }
            col.addContent(r.build())
            col.addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(8f)).build())
        }
        val last = d.last
        val status = if (last != null && System.currentTimeMillis() - last.date < 120_000) last.text else pc?.name ?: ""
        if (status.isNotEmpty()) col.addContent(text(status, 11f, if (last?.ok == false && status == last.text) 0xFFFF6B6B.toInt() else 0xFFBBBBBB.toInt()))
        return LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(col.build()).build()
    }

    private fun button(b: Button): LayoutElementBuilders.LayoutElement {
        val click = if (b.confirm) {
            ModifiersBuilders.Clickable.Builder().setId("open:${b.action}").setOnClick(
                ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder().setPackageName(packageName)
                        .setClassName(MainActivity::class.java.name)
                        .addKeyToExtraMapping("pc", ActionBuilders.stringExtra(b.pcId))
                        .addKeyToExtraMapping("action", ActionBuilders.stringExtra(b.action))
                        .build()).build()).build()
        } else {
            ModifiersBuilders.Clickable.Builder().setId("run:${b.action}")
                .setOnClick(ActionBuilders.LoadAction.Builder().build()).build()
        }
        val bg = if (b.confirm) 0x40FF6B6B else 0x40CC4DF0
        return LayoutElementBuilders.Box.Builder().setWidth(dp(52f)).setHeight(dp(52f))
            .setModifiers(ModifiersBuilders.Modifiers.Builder()
                .setClickable(click)
                .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(b.label).build())
                .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(bg))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(26f)).build()).build())
                .build())
            .addContent(LayoutElementBuilders.Image.Builder().setResourceId(resId(b)).setWidth(dp(24f)).setHeight(dp(24f)).build())
            .build()
    }

    private fun resId(b: Button) = "ic_" + b.symbol.replace('.', '_') + if (b.confirm) "_r" else ""

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        SuspendToFutureAdapter.launchFuture {
            Store.reload()
            val res = ResourceBuilders.Resources.Builder().setVersion(requestParams.version)
            for (b in buttons().distinctBy { resId(it) }) {
                val bmp = HzIcons.bitmap(b.symbol, 48, if (b.confirm) 0xFFFF6B6B.toInt() else 0xFFFFFFFF.toInt())
                val png = ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                res.addIdToImageMapping(resId(b), ResourceBuilders.ImageResource.Builder()
                    .setInlineResource(ResourceBuilders.InlineImageResource.Builder().setData(png)
                        .setWidthPx(48).setHeightPx(48).setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED).build())
                    .build())
            }
            res.build()
        }
}
