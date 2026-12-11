/*
 * Le azioni del PC usano i nomi dei simboli SF di Apple (per iPhone e Watch). Qui li traduciamo nelle
 * icone Material, e per widget, riquadri rapidi e Tile di Wear OS le disegniamo in un'immagine.
 */
package org.horizon.workspace.shared

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath

object HzIcons {
    private val map: Map<String, ImageVector> = mapOf(
        "playpause.fill" to Icons.Filled.PlayArrow,
        "play.fill" to Icons.Filled.PlayArrow,
        "pause.fill" to Icons.Filled.Pause,
        "backward.fill" to Icons.Filled.SkipPrevious,
        "forward.fill" to Icons.Filled.SkipNext,
        "speaker.wave.1.fill" to Icons.Filled.VolumeDown,
        "speaker.wave.3.fill" to Icons.Filled.VolumeUp,
        "speaker.slash.fill" to Icons.Filled.VolumeOff,
        "gamecontroller.fill" to Icons.Filled.SportsEsports,
        "gamecontroller" to Icons.Filled.SportsEsports,
        "tv.fill" to Icons.Filled.Tv,
        "rectangle.on.rectangle" to Icons.Filled.CastConnected,
        "lock.fill" to Icons.Filled.Lock,
        "moon.fill" to Icons.Filled.DarkMode,
        "arrow.clockwise" to Icons.Filled.RestartAlt,
        "power" to Icons.Filled.PowerSettingsNew,
        "app.fill" to Icons.Filled.Apps,
        "desktopcomputer" to Icons.Filled.Computer,
        "music.note" to Icons.Filled.MusicNote,
        "star.fill" to Icons.Filled.Star,
        "briefcase.fill" to Icons.Filled.Work,
        "headphones" to Icons.Filled.Headphones,
        "film.fill" to Icons.Filled.Movie,
        "house.fill" to Icons.Filled.Home,
        "bolt.fill" to Icons.Filled.Bolt,
        "sparkles" to Icons.Filled.AutoAwesome,
        "square.grid.2x2.fill" to Icons.Filled.GridView,
        "questionmark" to Icons.Filled.QuestionMark,
    )

    /** Simboli che si possono scegliere per un profilo (come sull'iPhone) */
    val profileSymbols = listOf("star.fill", "gamecontroller.fill", "music.note", "desktopcomputer", "tv.fill", "moon.fill",
                                "briefcase.fill", "headphones", "film.fill", "house.fill", "bolt.fill", "sparkles")

    fun vector(symbol: String?): ImageVector = map[symbol ?: ""] ?: if (symbol?.startsWith("app") == true) Icons.Filled.Apps else Icons.Filled.Circle

    private val cache = HashMap<String, Bitmap>()

    /** L'icona disegnata in un'immagine quadrata di [size] pixel, del colore [color] (ARGB). */
    fun bitmap(symbol: String?, size: Int, color: Int): Bitmap = synchronized(cache) {
        cache.getOrPut("$symbol/$size/$color") {
            val v = vector(symbol)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.concat(Matrix().apply { setScale(size / v.viewportWidth, size / v.viewportHeight) })
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
            fun draw(n: VectorNode) {
                when (n) {
                    is VectorPath -> c.drawPath(n.pathData.toPath().asAndroidPath(), paint)
                    is VectorGroup -> n.forEach { draw(it) }
                }
            }
            draw(v.root)
            bmp
        }
    }
}
