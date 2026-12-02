package io.github.letdown2491.satori.nostr

object Bolt11 {
    private val bech32Charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val hrpRegex = Regex("""^ln[a-z]+?(?:(\d+)([munp]?))?$""")

    data class DecodedInvoice(
        /** The exact amount, or null if the invoice has none. */
        val amountMsats: Long?,
        val paymentHash: String?,
        val description: String?,
        /** Hex SHA-256 of the description, for invoices that commit to one by hash (tag `h`). */
        val descriptionHash: String? = null,
        val expiry: Long,
        val timestamp: Long
    ) {
        /** Whole sats, rounded down. Use [amountMsats] to compare amounts. */
        val amountSats: Long? = amountMsats?.let { it / 1000 }

        fun isExpired(nowSecs: Long = System.currentTimeMillis() / 1000): Boolean =
            nowSecs > timestamp + expiry
    }

    /** Why an invoice can't be paid for a requested amount. */
    enum class Problem { INVALID, EXPIRED, NO_AMOUNT, WRONG_AMOUNT }

    /**
     * Checks an invoice from a Lightning server before paying it: it must decode with a valid
     * checksum, not be expired, and ask for exactly [expectedMsats]. Returns null if it's fine.
     */
    fun checkPayable(
        invoice: String,
        expectedMsats: Long,
        nowSecs: Long = System.currentTimeMillis() / 1000
    ): Problem? {
        val decoded = decode(invoice) ?: return Problem.INVALID
        if (decoded.isExpired(nowSecs)) return Problem.EXPIRED
        val amount = decoded.amountMsats ?: return Problem.NO_AMOUNT
        if (amount != expectedMsats) return Problem.WRONG_AMOUNT
        return null
    }

    fun decode(invoice: String): DecodedInvoice? {
        val lower = invoice.lowercase().removePrefix("lightning:")
        val pos = lower.lastIndexOf('1')
        if (pos < 1) return null

        val hrp = lower.substring(0, pos)
        val dataStr = lower.substring(pos + 1)
        if (dataStr.length < 7 + 104 + 6) return null // timestamp(7) + signature(104) + checksum(6)
        val hrpMatch = hrpRegex.matchEntire(hrp) ?: return null

        // Decode bech32 data characters to 5-bit values
        val data5 = IntArray(dataStr.length)
        for (i in dataStr.indices) {
            val idx = bech32Charset.indexOf(dataStr[i])
            if (idx < 0) return null
            data5[i] = idx
        }

        if (!Nip19.verifyChecksum(hrp, data5)) return null

        // Remove 6-char bech32 checksum from end
        val dataLen = data5.size - 6

        val amountMsats = if (hrpMatch.groupValues[1].isEmpty()) null
            else parseAmountMsats(hrpMatch.groupValues[1], hrpMatch.groupValues[2]) ?: return null

        // Timestamp: first 7 x 5-bit values = 35-bit big-endian unix timestamp
        var timestamp = 0L
        for (i in 0 until 7) {
            timestamp = (timestamp shl 5) or data5[i].toLong()
        }

        // Parse tagged fields (between timestamp and signature)
        val sigStart = dataLen - 104
        var offset = 7
        var paymentHash: String? = null
        var description: String? = null
        var descriptionHash: String? = null
        var expiry = 3600L // default 1 hour

        while (offset < sigStart) {
            if (offset + 3 > sigStart) break
            val tag = data5[offset]
            val dataLength = (data5[offset + 1] shl 5) or data5[offset + 2]
            offset += 3

            if (offset + dataLength > sigStart) break

            when (tag) {
                1 -> { // payment hash: 52 x 5-bit = 260 bits = 32 bytes + 4 padding bits
                    if (dataLength == 52) {
                        paymentHash = convert5to8(data5, offset, dataLength)?.toHex()
                    }
                }
                13 -> { // description: variable length UTF-8
                    val bytes = convert5to8(data5, offset, dataLength)
                    if (bytes != null) {
                        description = String(bytes, Charsets.UTF_8)
                    }
                }
                23 -> { // description hash: 32 bytes, like the payment hash
                    if (dataLength == 52) {
                        descriptionHash = convert5to8(data5, offset, dataLength)?.toHex()
                    }
                }
                6 -> { // expiry: variable length integer
                    var exp = 0L
                    for (i in 0 until dataLength) {
                        exp = (exp shl 5) or data5[offset + i].toLong()
                    }
                    expiry = exp
                }
            }
            offset += dataLength
        }

        return DecodedInvoice(
            amountMsats = amountMsats,
            paymentHash = paymentHash,
            description = description,
            descriptionHash = descriptionHash,
            expiry = expiry,
            timestamp = timestamp
        )
    }

    /**
     * The amount in millisats, or null if it's invalid. BOLT 11 amounts are in bitcoin, scaled by
     * the multiplier, and a pico-bitcoin amount must be a whole number of millisats.
     */
    private fun parseAmountMsats(digits: String, multiplier: String): Long? {
        if (digits.startsWith("0")) return null
        val amount = digits.toLongOrNull() ?: return null
        return try {
            when (multiplier) {
                "" -> Math.multiplyExact(amount, 100_000_000_000L)
                "m" -> Math.multiplyExact(amount, 100_000_000L)
                "u" -> Math.multiplyExact(amount, 100_000L)
                "n" -> Math.multiplyExact(amount, 100L)
                "p" -> if (amount % 10 == 0L) amount / 10 else null
                else -> null
            }
        } catch (_: ArithmeticException) {
            null
        }
    }

    /** Convert 5-bit values to 8-bit byte array (bech32 to bytes) */
    private fun convert5to8(data: IntArray, offset: Int, length: Int): ByteArray? {
        var acc = 0
        var bits = 0
        val result = mutableListOf<Byte>()
        for (i in 0 until length) {
            acc = (acc shl 5) or data[offset + i]
            bits += 5
            while (bits >= 8) {
                bits -= 8
                result.add(((acc shr bits) and 0xFF).toByte())
            }
        }
        return result.toByteArray()
    }
}
