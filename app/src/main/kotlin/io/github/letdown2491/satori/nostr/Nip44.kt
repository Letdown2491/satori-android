package io.github.letdown2491.satori.nostr

import org.bouncycastle.crypto.engines.ChaCha7539Engine
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import java.security.SecureRandom
import java.util.Base64

object Nip44 {
    private const val VERSION: Byte = 0x02

    /** Longer messages use a longer length prefix. */
    private const val LONG_MESSAGE = 65536

    /** Far more than relays accept, but small enough for a phone to handle. */
    private const val MAX_PLAINTEXT = 1024 * 1024
    private const val MAX_PAYLOAD = 2 * MAX_PLAINTEXT
    private val random = SecureRandom()
    private val chachaLocal = ThreadLocal.withInitial { ChaCha7539Engine() }

    /**
     * Derive conversation key from privkey + pubkey via ECDH + HKDF.
     * This key is symmetric: same result regardless of who is sender/receiver.
     */
    fun getConversationKey(privkey: ByteArray, pubkey: ByteArray): ByteArray {
        val compressed = Keys.pubkeyToCompressed(pubkey)
        val sharedSecret = Keys.ecdh(privkey, compressed)
        // HKDF-Extract(salt="nip44-v2", ikm=sharedSecret) -> conversation key
        return Hkdf.extract("nip44-v2".toByteArray(Charsets.UTF_8), sharedSecret)
    }

    /**
     * Encrypt plaintext using NIP-44 v2.
     * Returns base64-encoded payload: version(1) || nonce(32) || ciphertext(padded) || hmac(32)
     */
    fun encrypt(plaintext: String, conversationKey: ByteArray): String {
        val plaintextBytes = plaintext.toByteArray(Charsets.UTF_8)
        require(plaintextBytes.size in 1..MAX_PLAINTEXT) { "Message is empty or too long to encrypt" }

        val nonce = ByteArray(32).also { random.nextBytes(it) }
        return encryptWithNonce(plaintextBytes, conversationKey, nonce)
    }

    internal fun encryptWithNonce(plaintextBytes: ByteArray, conversationKey: ByteArray, nonce: ByteArray): String {
        val padded = pad(plaintextBytes)

        // Derive per-message keys: chacha_key(32) + chacha_nonce(12) + hmac_key(32) = 76 bytes
        val messageKeys = deriveMessageKeys(conversationKey, nonce)
        val chachaKey = messageKeys.copyOfRange(0, 32)
        val chaChaNonce = messageKeys.copyOfRange(32, 44)
        val hmacKey = messageKeys.copyOfRange(44, 76)

        // ChaCha20 encrypt
        val ciphertext = chacha20Encrypt(chachaKey, chaChaNonce, padded)

        // HMAC-SHA256 over nonce || ciphertext
        val hmacInput = nonce + ciphertext
        val mac = Hkdf.hmacSha256(hmacKey, hmacInput)

        // Assemble payload: version || nonce || ciphertext || hmac
        val payload = byteArrayOf(VERSION) + nonce + ciphertext + mac
        return Base64.getEncoder().encodeToString(payload)
    }

    /**
     * Decrypt NIP-44 v2 payload.
     * Input: base64-encoded payload.
     */
    fun decrypt(payload: String, conversationKey: ByteArray): String {
        require(payload.length <= MAX_PAYLOAD) { "Payload too long" }
        // Allows line breaks, which some apps add
        val data = Base64.getMimeDecoder().decode(payload)
        require(data.size >= 99) { "Payload too short" } // 1 + 32 + 32(min padded) + 2(len prefix) + 32

        val version = data[0]
        require(version == VERSION) { "Unsupported NIP-44 version: $version" }

        val nonce = data.copyOfRange(1, 33)
        val ciphertext = data.copyOfRange(33, data.size - 32)
        val mac = data.copyOfRange(data.size - 32, data.size)

        // Derive per-message keys
        val messageKeys = deriveMessageKeys(conversationKey, nonce)
        val chachaKey = messageKeys.copyOfRange(0, 32)
        val chaChaNonce = messageKeys.copyOfRange(32, 44)
        val hmacKey = messageKeys.copyOfRange(44, 76)

        // Verify HMAC before decryption (encrypt-then-MAC)
        val expectedMac = Hkdf.hmacSha256(hmacKey, nonce + ciphertext)
        require(constantTimeEquals(mac, expectedMac)) { "HMAC verification failed" }

        // Decrypt
        val padded = chacha20Encrypt(chachaKey, chaChaNonce, ciphertext)
        return unpad(padded)
    }

    // --- Padding ---

    internal fun pad(plaintext: ByteArray): ByteArray {
        val len = plaintext.size
        require(len in 1..MAX_PLAINTEXT)
        val prefix = java.nio.ByteBuffer.allocate(if (len < LONG_MESSAGE) 2 else 6)
        if (len < LONG_MESSAGE) prefix.putShort(len.toShort()) else prefix.putShort(0).putInt(len)
        val result = prefix.array().copyOf(prefix.capacity() + calcPaddedLen(len))
        System.arraycopy(plaintext, 0, result, prefix.capacity(), len)
        // remaining bytes are already 0
        return result
    }

    internal fun unpad(padded: ByteArray): String {
        require(padded.size >= 2) { "Padded data too short" }
        val shortLen = ((padded[0].toInt() and 0xFF) shl 8) or (padded[1].toInt() and 0xFF)
        val start = if (shortLen == 0) 6 else 2
        require(padded.size > start) { "Padded data too short" }
        val len = if (shortLen == 0) java.nio.ByteBuffer.wrap(padded).getInt(2) else shortLen
        require(shortLen != 0 || len >= LONG_MESSAGE) { "Invalid padding length: $len" }
        require(len <= padded.size - start) { "Invalid padding length: $len" }
        val expectedPaddedLen = calcPaddedLen(len)
        require(padded.size == start + expectedPaddedLen) { "Invalid padded size" }
        // Verify zero padding
        for (i in (start + len) until padded.size) {
            require(padded[i] == 0.toByte()) { "Non-zero padding byte" }
        }
        return String(padded, start, len, Charsets.UTF_8)
    }

    internal fun calcPaddedLen(unpaddedLen: Int): Int {
        if (unpaddedLen <= 32) return 32
        val nextPow2 = Integer.highestOneBit(unpaddedLen - 1) shl 1
        val chunk = maxOf(32, nextPow2 / 8)
        return ((unpaddedLen + chunk - 1) / chunk) * chunk
    }

    private fun deriveMessageKeys(conversationKey: ByteArray, nonce: ByteArray): ByteArray {
        // HKDF-Expand(prk=conversationKey, info=nonce, len=76)
        return Hkdf.expand(conversationKey, nonce, 76)
    }

    // --- Crypto Primitives ---

    private fun chacha20Encrypt(key: ByteArray, nonce: ByteArray, input: ByteArray): ByteArray {
        val engine = checkNotNull(chachaLocal.get())
        engine.init(true, ParametersWithIV(KeyParameter(key), nonce))
        val output = ByteArray(input.size)
        engine.processBytes(input, 0, input.size, output, 0)
        return output
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var result = 0
        for (i in a.indices) {
            result = result or (a[i].toInt() xor b[i].toInt())
        }
        return result == 0
    }
}
