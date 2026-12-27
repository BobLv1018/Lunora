package com.lladlam.melox.lan

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

// The existing PIN bootstraps a pair on a trusted LAN. Neither endpoint stores
// the other's PIN or a reusable bearer token. Discovery IDs are never credentials.
internal object LanPairing {
    private const val alias = "lunora.lan.identity.v1"
    private val random = SecureRandom()

    @Synchronized
    fun identity(): KeyPair? = runCatching {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val entry = store.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        if (entry != null) KeyPair(entry.certificate.publicKey, entry.privateKey)
        else KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKeyPair()
    }.getOrNull()

    fun publicKey(pair: KeyPair) = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
    fun nonce() = Base64.encodeToString(ByteArray(32).also(random::nextBytes), Base64.NO_WRAP)

    class Exchange(
        private val client: String, private val server: String,
        private val clientKey: String, private val serverKey: String,
        private val clientNonce: String, private val serverNonce: String,
    ) {
        init {
            require(client.length in 1..128 && server.length in 1..128)
            require(clientKey.length in 1..256 && serverKey.length in 1..256)
            require(clientNonce.length == 44 && serverNonce.length == 44)
        }
        private fun payload(fromServer: Boolean): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                out.writeUTF("Lunora LAN pairing v1")
                out.writeBoolean(fromServer)
                for (field in listOf(client, server, clientKey, serverKey, clientNonce, serverNonce)) out.writeUTF(field)
            }
            return bytes.toByteArray()
        }

        fun sign(keys: KeyPair, fromServer: Boolean): String {
            val signature = Signature.getInstance("SHA256withECDSA").apply {
                initSign(keys.private)
                update(payload(fromServer))
            }
            return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
        }

        fun verify(proof: String, fromServer: Boolean): Boolean = runCatching {
            require(proof.length in 1..192)
            val key = Base64.decode(if (fromServer) serverKey else clientKey, Base64.NO_WRAP)
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(key)))
                update(payload(fromServer))
                verify(Base64.decode(proof, Base64.NO_WRAP))
            }
        }.getOrDefault(false)
    }
}
