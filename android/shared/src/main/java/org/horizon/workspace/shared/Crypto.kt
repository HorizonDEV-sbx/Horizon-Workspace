/*
 * Crittografia di Horizon Workspace (come Horizon-OS apps/workspace/hwcrypto.py e CryptoKit sull'iPhone):
 * - X25519 (RFC 7748) per l'abbinamento con il codice: le chiavi segrete non passano mai in rete;
 * - HKDF-SHA256 per ricavare la chiave del dispositivo;
 * - firma delle richieste: HMAC-SHA256 su "METODO\npercorso\nora\nnonce\nsha256(corpo)".
 */
package org.horizon.workspace.shared

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object Crypto {
    private val P: BigInteger = BigInteger.TWO.pow(255) - BigInteger.valueOf(19)
    private val A24 = BigInteger.valueOf(121665)
    private val rnd = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    private fun le(b: ByteArray) = BigInteger(1, b.reversedArray())

    private fun toLe(x: BigInteger): ByteArray {
        val be = x.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
        val out = ByteArray(32)
        for (i in be.indices) out[i] = be[be.size - 1 - i]
        return out
    }

    /**
     * Moltiplicazione scalare su Curve25519 (scala di Montgomery, RFC 7748). Usata solo durante
     * l'abbinamento, una volta per PC.
     */
    fun x25519(k: ByteArray, u: ByteArray): ByteArray {
        require(k.size == 32 && u.size == 32) { "chiavi X25519 di 32 byte" }
        val kk = k.copyOf()
        kk[0] = (kk[0].toInt() and 248).toByte()
        kk[31] = ((kk[31].toInt() and 127) or 64).toByte()
        val n = le(kk)
        val uu = u.copyOf(); uu[31] = (uu[31].toInt() and 127).toByte()
        val x1 = le(uu)
        var x2 = BigInteger.ONE; var z2 = BigInteger.ZERO; var x3 = x1; var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val kt = if (n.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap == 1) { val a = x2; x2 = x3; x3 = a; val b = z2; z2 = z3; z3 = b }
            swap = kt
            val a = (x2 + z2).mod(P); val aa = (a * a).mod(P)
            val b = (x2 - z2).mod(P); val bb = (b * b).mod(P)
            val e = (aa - bb).mod(P)
            val c = (x3 + z3).mod(P); val d = (x3 - z3).mod(P)
            val da = (d * a).mod(P); val cb = (c * b).mod(P)
            x3 = (da + cb).pow(2).mod(P)
            z3 = (x1 * (da - cb).pow(2)).mod(P)
            x2 = (aa * bb).mod(P)
            z2 = (e * (aa + A24 * e)).mod(P)
        }
        if (swap == 1) { val a = x2; x2 = x3; x3 = a; val b = z2; z2 = z3; z3 = b }
        return toLe((x2 * z2.modPow(P - BigInteger.TWO, P)).mod(P))
    }

    fun keypair(): Pair<ByteArray, ByteArray> {
        val priv = random(32)
        val nine = ByteArray(32).also { it[0] = 9 }
        return priv to x25519(priv, nine)
    }

    fun sharedSecret(priv: ByteArray, peerPub: ByteArray): ByteArray {
        val s = x25519(priv, peerPub)
        require(s.any { it != 0.toByte() }) { "chiave pubblica non valida" }
        return s
    }

    fun mac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = mac(salt, ikm)
        var out = ByteArray(0); var t = ByteArray(0); var i = 1
        while (out.size < length) {
            t = mac(prk, t + info + byteArrayOf(i.toByte()))
            out += t; i++
        }
        return out.copyOf(length)
    }

    fun sha256Hex(b: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.DEFAULT)

    fun sign(key: ByteArray, method: String, path: String, ts: String, nonce: String, body: ByteArray): String =
        b64(mac(key, "${method.uppercase()}\n$path\n$ts\n$nonce\n${sha256Hex(body)}".toByteArray()))

    fun headers(auth: PCAuth, method: String, path: String, body: ByteArray): Map<String, String> {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val nonce = random(12).joinToString("") { "%02x".format(it) }
        return mapOf("X-HW-Device" to auth.headerDevice, "X-HW-Time" to ts, "X-HW-Nonce" to nonce,
                     "X-HW-Sig" to sign(auth.keyBytes, method, path, ts, nonce, body))
    }
}
