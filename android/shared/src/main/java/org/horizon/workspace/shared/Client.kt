/*
 * Collegamento con il PC (agente di Horizon Workspace) e con il server di Horizon Account,
 * come apple/Shared/Client.swift.
 *
 * Ogni richiesta al PC è firmata (HMAC-SHA256). Prima si prova in rete locale (indirizzi del PC); se il PC
 * non risponde e c'è Horizon Account, la stessa richiesta firmata passa dal server, che la consegna al PC.
 */
package org.horizon.workspace.shared

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HZError(val code: String, message: String, val status: Int = 0) : Exception(message) {
    companion object {
        fun unreachable() = HZError("unreachable", "Il PC non risponde. È acceso e nella stessa rete?")
        fun notPaired() = HZError("not_paired", "Questo PC non è abbinato")
        fun bad() = HZError("bad_response", "Risposta non valida dal PC")
        fun denied() = HZError("denied", "Il PC ha rifiutato l'abbinamento")
        fun pcProof() = HZError("pc_proof", "Il PC non conosce il codice: abbinamento interrotto")
        fun timeout() = HZError("timeout", "Nessuna risposta: approva l'abbinamento sul PC entro 3 minuti")
    }
}

/** Testo di errore leggibile, con l'iniziale maiuscola */
val Throwable.text: String get() = (message ?: "Errore").replaceFirstChar { it.uppercase() }

private class Http(val status: Int, val body: ByteArray)

private fun http(url: String, method: String, body: ByteArray?, headers: Map<String, String>,
                 connectMs: Int, readMs: Int): Http {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.useCaches = false
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null && body.isNotEmpty()) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body) }
        }
        val st = c.responseCode
        val b = (if (st >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        return Http(st, b)
    } finally {
        c.disconnect()
    }
}

private fun obj(b: ByteArray): JsonObject? = try { HzJson.parseToJsonElement(b.decodeToString()).jsonObject } catch (e: Exception) { null }

private fun apiError(status: Int, body: ByteArray): HZError {
    val o = obj(body)
    val code = (o?.get("error") as? JsonPrimitive)?.contentOrNull ?: "http_$status"
    val msg = (o?.get("message") as? JsonPrimitive)?.contentOrNull ?: code
    return HZError(code, msg.replaceFirstChar { it.uppercase() }, status)
}

fun hostPart(h: String) = if (h.contains(":")) "[$h]" else h

object PCClient {
    /** Richiesta firmata al PC. Restituisce il corpo e l'indirizzo che ha risposto (null = tramite server). */
    suspend fun send(pc: PCRecord, method: String, path: String, json: JsonElement? = null,
                     account: AccountSession?): Pair<ByteArray, String?> = withContext(Dispatchers.IO) {
        val auth = pc.auth ?: pc.account ?: throw HZError.notPaired()
        val body = json?.toString()?.toByteArray() ?: ByteArray(0)
        val headers = Crypto.headers(auth, method, path, body)
        var last: Exception = HZError.unreachable()
        for (host in pc.addresses.take(4)) {
            try {
                val r = http("http://${hostPart(host)}:${pc.port}$path", method, body, headers, 2500, 4000)
                if (r.status != 200) throw apiError(r.status, r.body)
                return@withContext r.body to host
            } catch (e: HZError) {
                throw e            // il PC ha risposto con un errore: inutile riprovare altrove
            } catch (e: Exception) {
                last = e
            }
        }
        val acc = pc.account
        if (acc?.accountPcId != null && account != null) {
            return@withContext Account.relay(account, acc.accountPcId, method, path, headers, body) to null
        }
        if (last is IOException) throw HZError.unreachable()
        throw last
    }

    suspend fun catalog(pc: PCRecord, account: AccountSession?): Pair<Catalog, String?> {
        val (d, host) = send(pc, "GET", "/v1/catalog", account = account)
        return try { HzJson.decodeFromString(Catalog.serializer(), d.decodeToString()) to host } catch (e: Exception) { throw HZError.bad() }
    }

    suspend fun status(pc: PCRecord, account: AccountSession?): PCStatus {
        val (d, _) = send(pc, "GET", "/v1/status", account = account)
        return try { HzJson.decodeFromString(PCStatus.serializer(), d.decodeToString()) } catch (e: Exception) { throw HZError.bad() }
    }

    suspend fun run(pc: PCRecord, action: String, account: AccountSession?): String {
        val (d, _) = send(pc, "POST", "/v1/run", buildJsonObject { put("action", action) }, account)
        return (obj(d)?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Fatto"
    }

    suspend fun setActive(pc: PCRecord, profile: String, account: AccountSession?) {
        send(pc, "POST", "/v1/profile", buildJsonObject { put("id", profile) }, account)
    }

    suspend fun saveProfiles(pc: PCRecord, profiles: List<Profile>, active: String?, account: AccountSession?): Catalog {
        val body = buildJsonObject {
            put("profiles", HzJson.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(Profile.serializer()), profiles))
            if (active != null) put("active_profile", active)
        }
        val (d, _) = send(pc, "PUT", "/v1/profiles", body, account)
        return try { HzJson.decodeFromString(Catalog.serializer(), d.decodeToString()) } catch (e: Exception) { throw HZError.bad() }
    }

    // ---------- abbinamento con il codice ----------

    @Serializable
    data class Info(val app: String, val id: String, val name: String, val port: Int, val version: String? = null)

    suspend fun info(host: String, port: Int): Info = withContext(Dispatchers.IO) {
        val r = try { http("http://${hostPart(host)}:$port/v1/info", "GET", null, emptyMap(), 2500, 4000) } catch (e: Exception) { throw HZError.unreachable() }
        val i = try { HzJson.decodeFromString(Info.serializer(), r.body.decodeToString()) } catch (e: Exception) { throw HZError.bad() }
        if (i.app != "horizon-workspace") throw HZError.bad()
        i
    }

    /** Abbinamento: X25519 + prova HMAC con il codice, poi attesa dell'approvazione sul PC. */
    suspend fun pair(host: String, port: Int, code: String, deviceName: String, kind: String,
                     waiting: suspend () -> Unit): PCRecord = withContext(Dispatchers.IO) {
        val codeB = code.toByteArray()
        val (priv, pub) = Crypto.keypair()
        val proof = Crypto.mac(codeB, "hzw-pair-1".toByteArray() + pub)
        val base = "http://${hostPart(host)}:$port"
        val req = buildJsonObject {
            put("name", deviceName); put("kind", kind)
            put("pub", Crypto.b64(pub)); put("proof", Crypto.b64(proof))
        }.toString().toByteArray()
        val r = try { http("$base/v1/pair", "POST", req, emptyMap(), 2500, 6000) } catch (e: Exception) { throw HZError.unreachable() }
        if (r.status != 200) throw apiError(r.status, r.body)
        val o = obj(r.body) ?: throw HZError.bad()
        val request = o["request"]?.jsonPrimitive?.contentOrNull ?: throw HZError.bad()
        val pcPub = o["pub"]?.jsonPrimitive?.contentOrNull?.let { Crypto.unb64(it) } ?: throw HZError.bad()
        val pcProof = o["proof"]?.jsonPrimitive?.contentOrNull?.let { Crypto.unb64(it) } ?: throw HZError.bad()
        val pcInfo = o["pc"]?.let { HzJson.decodeFromJsonElement(PCInfo.serializer(), it) } ?: throw HZError.bad()
        if (!Crypto.mac(codeB, "hzw-pair-pc-1".toByteArray() + pcPub + pub).contentEquals(pcProof)) throw HZError.pcProof()
        val shared = Crypto.sharedSecret(priv, pcPub)
        val key = Crypto.hkdf(shared, codeB, "hzw-key-1".toByteArray() + pub + pcPub)
        waiting()
        val deadline = System.currentTimeMillis() + 180_000
        while (System.currentTimeMillis() < deadline) {
            delay(1200)
            val s = try { obj(http("$base/v1/pair/$request", "GET", null, emptyMap(), 2500, 4000).body) } catch (e: Exception) { null } ?: continue
            val st = s["status"]?.jsonPrimitive?.contentOrNull
            if (st == "denied") throw HZError.denied()
            val dev = s["device"]?.jsonPrimitive?.contentOrNull
            if (st == "approved" && dev != null) {
                var pc = PCRecord(pcInfo.id, pcInfo.name, listOf(host), port, auth = PCAuth.code(dev, Crypto.b64(key)))
                try { pc = pc.copy(catalog = catalog(pc, null).first, updated = System.currentTimeMillis()) } catch (e: Exception) {}
                return@withContext pc
            }
        }
        throw HZError.timeout()
    }
}

// ---------- Horizon Account ----------

object Account {
    @Serializable data class Lan(val addresses: List<String>? = null, val port: Int? = null)

    data class AccountPC(val id: String, val name: String, val online: Boolean, val catalog: Catalog?,
                         val lan: Lan?, val lanKey: String?, val deviceId: String?)

    suspend fun call(server: String, method: String, path: String, token: String? = null,
                     json: JsonElement? = null): ByteArray = withContext(Dispatchers.IO) {
        val base = server.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) throw HZError("bad_server", "Indirizzo del server non valido")
        val h = if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()
        val r = try { http(base + path, method, json?.toString()?.toByteArray(), h + ("Content-Type" to "application/json"), 8000, 30000) }
                catch (e: Exception) { throw HZError("server_unreachable", "Server di Horizon Account non raggiungibile") }
        if (r.status !in 200..299) throw apiError(r.status, r.body)
        r.body
    }

    suspend fun login(server: String, email: String, password: String, register: Boolean,
                      deviceName: String, kind: String): AccountSession {
        if (register) call(server, "POST", "/v1/auth/register", json = buildJsonObject { put("email", email); put("password", password) })
        val d = call(server, "POST", "/v1/auth/login", json = buildJsonObject {
            put("email", email); put("password", password)
            put("device", buildJsonObject { put("name", deviceName); put("kind", kind) })
        })
        val o = obj(d) ?: throw HZError.bad()
        val token = o["token"]?.jsonPrimitive?.contentOrNull ?: throw HZError.bad()
        val dev = o["device_id"]?.jsonPrimitive?.contentOrNull ?: throw HZError.bad()
        return AccountSession(server.trim().trimEnd('/'), email.trim().lowercase(), token, dev)
    }

    suspend fun logout(s: AccountSession) {
        try { call(s.server, "POST", "/v1/auth/logout", s.token, JsonObject(emptyMap())) } catch (e: Exception) {}
    }

    suspend fun pcs(s: AccountSession): List<AccountPC> {
        val o = obj(call(s.server, "GET", "/v1/pcs", s.token)) ?: throw HZError.bad()
        val list = o["pcs"] as? JsonArray ?: throw HZError.bad()
        return list.mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val id = p["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            AccountPC(
                id, p["name"]?.jsonPrimitive?.contentOrNull ?: "PC",
                p["online"]?.jsonPrimitive?.booleanOrNull ?: false,
                try { p["catalog"]?.let { HzJson.decodeFromJsonElement(Catalog.serializer(), it) } } catch (x: Exception) { null },   // {} per un PC appena registrato
                try { p["lan"]?.let { HzJson.decodeFromJsonElement(Lan.serializer(), it) } } catch (x: Exception) { null },
                (p["lan_key"] as? JsonPrimitive)?.contentOrNull,
                (p["device_id"] as? JsonPrimitive)?.contentOrNull)
        }
    }

    /** Inoltra una richiesta già firmata al PC tramite il server e ne aspetta la risposta. */
    suspend fun relay(s: AccountSession, pcId: String, method: String, path: String,
                      headers: Map<String, String>, body: ByteArray): ByteArray {
        val sub = obj(call(s.server, "POST", "/v1/pcs/$pcId/commands", s.token, buildJsonObject {
            put("request", buildJsonObject {
                put("method", method); put("path", path)
                put("headers", JsonObject(headers.mapValues { JsonPrimitive(it.value) }))
                put("body", Crypto.b64(body))
            })
        })) ?: throw HZError.bad()
        val cid = sub["command_id"]?.jsonPrimitive?.contentOrNull ?: throw HZError.bad()
        repeat(3) {
            val o = obj(call(s.server, "GET", "/v1/commands/$cid?wait=12", s.token)) ?: throw HZError.bad()
            val st = o["status"]?.jsonPrimitive?.contentOrNull
            if (st == "timeout") return@repeat
            val res = o["result"] as? JsonObject
            if (st == "done" && res != null) {
                val code = res["status"]?.jsonPrimitive?.intOrNull ?: 500
                val b = (res["body"] ?: JsonObject(emptyMap())).toString().toByteArray()
                if (code != 200) throw apiError(code, b)
                return b
            }
        }
        throw HZError("pc_offline", "Il PC è spento o non collegato a Internet")
    }

    /** Aggiunge o aggiorna nell'archivio i PC dell'account. */
    fun merge(list: List<AccountPC>, d: StoreData): StoreData {
        val s = d.account ?: return d
        val pcs = d.pcs.toMutableList()
        for (apc in list) {
            val key = apc.lanKey ?: continue
            val auth = PCAuth.account(apc.id, apc.deviceId ?: s.deviceId, key)
            val localId = apc.catalog?.pc?.id ?: "acct-${apc.id}"
            val i = pcs.indexOfFirst { it.id == localId }
            if (i >= 0) {
                val old = pcs[i]
                val addrs = old.addresses + (apc.lan?.addresses ?: emptyList()).filter { it !in old.addresses }
                val cat = if (apc.catalog != null && apc.catalog.revision >= (old.catalog?.revision ?: 0)) apc.catalog else old.catalog
                pcs[i] = old.copy(account = auth, name = apc.name, addresses = addrs, catalog = cat)
            } else {
                pcs += PCRecord(localId, apc.name, apc.lan?.addresses ?: emptyList(), apc.lan?.port ?: HZ.DEFAULT_PORT,
                                auth = null, account = auth, catalog = apc.catalog, updated = System.currentTimeMillis())
            }
        }
        // i PC tolti dall'account perdono l'accesso tramite account
        val ids = list.map { it.id }.toSet()
        val out = pcs.map { if (it.account?.accountPcId != null && it.account.accountPcId !in ids) it.copy(account = null) else it }
            .filter { it.auth != null || it.account != null }
        val sel = if (d.selectedPC == null || out.none { it.id == d.selectedPC }) out.firstOrNull()?.id else d.selectedPC
        return d.copy(pcs = out, selectedPC = sel)
    }
}

// ---------- operazioni usate da app, widget, riquadri e orologio ----------

object Actions {
    /** Esegue un'azione e aggiorna l'archivio (ultimo risultato). */
    suspend fun run(pcId: String, action: String): LastResult {
        val d = Store.data
        val pc = d.pcs.firstOrNull { it.id == pcId } ?: return save(LastResult("PC non trovato", false, now()))
        return try {
            val msg = PCClient.run(pc, action, d.account)
            save(LastResult(msg, true, now()))
        } catch (e: Exception) {
            save(LastResult(e.text, false, now()))
        }
    }

    suspend fun setProfile(pcId: String, profile: String): LastResult {
        val d = Store.data
        val pc = d.pcs.firstOrNull { it.id == pcId } ?: return save(LastResult("PC non trovato", false, now()))
        return try {
            PCClient.setActive(pc, profile, d.account)
            Store.updatePC(pcId) { p ->
                // come fa il PC: la revisione sale, così una copia più vecchia non vince
                p.copy(catalog = p.catalog?.copy(active_profile = profile, revision = p.catalog.revision + 1),
                       updated = now())
            }
            val name = pc.catalog?.profiles?.firstOrNull { it.id == profile }?.name ?: profile
            save(LastResult("Profilo $name", true, now()))
        } catch (e: Exception) {
            save(LastResult(e.text, false, now()))
        }
    }

    /** Aggiorna catalogo e stato di un PC; null se tutto bene, altrimenti l'errore. */
    suspend fun refresh(pcId: String): String? {
        val d = Store.data
        val pc = d.pcs.firstOrNull { it.id == pcId } ?: return null
        return try {
            val (cat, host) = PCClient.catalog(pc, d.account)
            val st = try { PCClient.status(pc, d.account) } catch (e: Exception) { null }
            Store.updatePC(pcId) { p ->
                var addrs = p.addresses
                if (host != null && addrs.indexOf(host) > 0) addrs = listOf(host) + addrs.filter { it != host }
                p.copy(catalog = cat, name = cat.pc.name, status = st ?: p.status, updated = now(), addresses = addrs)
            }
            null
        } catch (e: Exception) {
            "${pc.name}: ${e.text}"
        }
    }

    /** Aggiorna i PC dell'account; null se tutto bene. */
    suspend fun syncAccount(): String? {
        val s = Store.data.account ?: return null
        return try {
            val list = Account.pcs(s)
            Store.mutate { Account.merge(list, it) }
            null
        } catch (e: HZError) {
            if (e.code == "unauthorized") {
                Store.mutate { it.copy(account = null) }
                "Accesso a Horizon Account scaduto: accedi di nuovo"
            } else e.text
        }
    }

    private fun save(r: LastResult): LastResult { Store.setLast(r); return r }
    fun now() = System.currentTimeMillis()
}
