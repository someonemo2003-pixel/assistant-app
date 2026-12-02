package com.myassistant.app.modules

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Modules are trusted only if the list of modules (index.json) is signed with the owner's key (ECDSA P-256,
 * SHA-256), and every file matches the SHA-256 written in that signed list. The private key lives only as a
 * GitHub secret; the GitHub workflow signs. Pure JVM (unit-tested).
 */
object ModuleSignature {
    /** Public key of the module signing key (X.509 DER, base64). */
    const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEmFNBN+6Z+zKbM/v/ReGrv9gXCkWJsHWMOqYeBLYmlmkw6VB4208dPV8L5cyDJF2qGq+uqOsR9kvbyV6ecWB8rA=="

    fun verify(data: ByteArray, signatureBase64: String, publicKeyBase64: String = PUBLIC_KEY): Boolean = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64.trim())))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(data)
            verify(Base64.getDecoder().decode(signatureBase64.trim()))
        }
    }.getOrDefault(false)

    fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}
