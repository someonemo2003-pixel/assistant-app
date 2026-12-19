package com.myassistant.app.telegram

import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The stored form of the TDLib database key K: `version(1) ‖ iv(12) ‖ ciphertext+tag`, sealed with AES-256-GCM by a
 * wrapping key (the Android Keystore key in the app; any AES key in tests). The AAD ties a blob to this app and format,
 * so a blob from another package or version doesn't open.
 */
object TdKeyBlob {
    const val VERSION: Byte = 1
    private const val IV = 12
    private const val TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun aad(packageName: String): ByteArray = "nova-tdlib-v1".toByteArray() + packageName.toByteArray()

    fun seal(wrap: SecretKey, k: ByteArray, aad: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, wrap) // the provider picks a random IV (the Keystore insists on it)
        c.updateAAD(aad)
        val ct = c.doFinal(k)
        val iv = c.iv
        require(iv.size == IV) { "unexpected IV size ${iv.size}" }
        return ByteBuffer.allocate(1 + IV + ct.size).put(VERSION).put(iv).put(ct).array()
    }

    /** K, or an exception when the blob is malformed, from another version, or doesn't authenticate. */
    fun open(wrap: SecretKey, blob: ByteArray, aad: ByteArray): ByteArray {
        require(blob.size > 1 + IV) { "blob too short" }
        require(blob[0] == VERSION) { "unknown blob version ${blob[0]}" }
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, wrap, GCMParameterSpec(TAG_BITS, blob, 1, IV))
        c.updateAAD(aad)
        return c.doFinal(blob, 1 + IV, blob.size - 1 - IV)
    }
}
