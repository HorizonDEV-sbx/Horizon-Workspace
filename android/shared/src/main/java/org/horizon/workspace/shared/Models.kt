/*
 * Dati di Horizon Workspace condivisi da app Android, widget, riquadri rapidi e Wear OS.
 * Il formato del catalogo è quello dell'agente del PC (Horizon-OS apps/workspace/agent.py), lo stesso
 * delle app Apple (apple/Shared/Models.swift).
 */
package org.horizon.workspace.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val HzJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

@Serializable
data class ActionInfo(val id: String, val label: String, val symbol: String = "questionmark",
                      val group: String = "", val confirm: Boolean = false, val available: Boolean? = null)

@Serializable
data class ProfileItem(val action: String, val label: String? = null, val symbol: String? = null)

@Serializable
data class Profile(val id: String, val name: String, val symbol: String? = null, val items: List<ProfileItem> = emptyList())

@Serializable
data class PCInfo(val id: String, val name: String, val version: String? = null)

@Serializable
data class Catalog(val pc: PCInfo, val revision: Int = 0, val actions: List<ActionInfo> = emptyList(),
                   val profiles: List<Profile> = emptyList(), val active_profile: String = "")

@Serializable
data class NowPlaying(val status: String = "", val artist: String = "", val title: String = "")

@Serializable
data class VolumeInfo(val level: Int = 0, val muted: Boolean = false)

@Serializable
data class PCStatus(val playing: NowPlaying? = null, val volume: VolumeInfo? = null,
                    val active_profile: String? = null, val revision: Int? = null)

/** Come il dispositivo firma le richieste per un PC: abbinato con il codice o tramite Horizon Account. */
@Serializable
data class PCAuth(val kind: String, val deviceId: String, val key: String, val accountPcId: String? = null) {
    val headerDevice: String get() = if (kind == "account") "acct:$deviceId" else deviceId
    val keyBytes: ByteArray get() = Crypto.unb64(key)

    companion object {
        fun code(deviceId: String, key: String) = PCAuth("code", deviceId, key)
        fun account(accountPcId: String, deviceId: String, key: String) = PCAuth("account", deviceId, key, accountPcId)
    }
}

@Serializable
data class PCRecord(
    val id: String,
    val name: String,
    val addresses: List<String> = emptyList(),
    val port: Int = HZ.DEFAULT_PORT,
    val auth: PCAuth? = null,
    val account: PCAuth? = null,
    val catalog: Catalog? = null,
    val status: PCStatus? = null,
    val updated: Long = 0,
) {
    val activeProfile: Profile?
        get() = catalog?.let { c -> c.profiles.firstOrNull { it.id == c.active_profile } ?: c.profiles.firstOrNull() }

    fun action(id: String): ActionInfo? = catalog?.actions?.firstOrNull { it.id == id }

    /** Etichetta, simbolo e conferma di un elemento di profilo (quelli scelti sul telefono vincono). */
    fun display(item: ProfileItem): Button {
        val a = action(item.action)
        return Button(id, item.action, item.label ?: a?.label ?: item.action,
                      item.symbol ?: a?.symbol ?: "questionmark", a?.confirm ?: false)
    }
}

/** Un pulsante pronto da mostrare (app, widget, riquadri, orologio). */
@Serializable
data class Button(val pcId: String, val action: String, val label: String, val symbol: String, val confirm: Boolean)

@Serializable
data class AccountSession(val server: String, val email: String, val token: String, val deviceId: String)

@Serializable
data class LastResult(val text: String, val ok: Boolean, val date: Long)

@Serializable
data class StoreData(
    val pcs: List<PCRecord> = emptyList(),
    val selectedPC: String? = null,
    val account: AccountSession? = null,
    val last: LastResult? = null,
    val deviceName: String = "",
    /** riquadri delle impostazioni rapide: azione per ogni posto (null = azione predefinita) */
    val tiles: List<String?> = listOf(null, null, null),
) {
    val selected: PCRecord? get() = pcs.firstOrNull { it.id == selectedPC } ?: pcs.firstOrNull()
}

object HZ {
    const val DEFAULT_PORT = 47810
    const val DISCOVERY_PORT = 47811
    const val ACCENT = 0xFFCC4DF0
    /** Azioni predefinite dei riquadri rapidi, se il PC le pubblica */
    val DEFAULT_TILES = listOf("media.playpause", "system.lock", "volume.mute")
    // percorsi del Data Layer (telefono ↔ Wear OS)
    const val WEAR_STORE = "/hzw/store"
    const val WEAR_RUN = "/hzw/run"
    const val WEAR_PROFILE = "/hzw/profile"
    const val WEAR_SYNC = "/hzw/sync"
}
