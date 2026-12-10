package io.github.letdown2491.satori.nostr

import java.net.URLEncoder

/**
 * NIP-A3: payto: Payment Targets (RFC-8905).
 *
 * Kind 10133 is a replaceable event whose ["payto", "<type>", "<authority>"] tags
 * declare payment addresses (bitcoin, monero, venmo, ...) for the author.
 * Clients assemble payto://<type>/<authority> URIs from each tag.
 */
object NipA3 {
    const val KIND = 10133
    const val TAG_NAME = "payto"

    data class PaymentTarget(val type: String, val authority: String)

    data class TargetStyle(val displayName: String, val ticker: String?)

    /**
     * Types the UI styles and offers as quick-pick chips, in menu order: the Bitcoin
     * family, other coins roughly by size, then payment apps A to Z. It mixes the
     * NIP-A3 "Commonly Used Tags" with our own additions, which the spec allows
     * since unrecognized types stay valid and fall back to payto://.
     * Display names and tickers are ours — the spec prescribes no stylization.
     * Visual marks live in PaymentTargetGlyph, not here (protocol layer stays UI-free).
     */
    val RECOGNIZED: Map<String, TargetStyle> = mapOf(
        "lightning" to TargetStyle("Lightning", null),
        "bitcoin" to TargetStyle("Bitcoin", "BTC"),
        "bip352" to TargetStyle("Silent Payments", null),
        "bip353" to TargetStyle("DNS Address", null),
        "monero" to TargetStyle("Monero", "XMR"),
        "ethereum" to TargetStyle("Ethereum", "ETH"),
        "solana" to TargetStyle("Solana", "SOL"),
        "litecoin" to TargetStyle("Litecoin", "LTC"),
        "zcash" to TargetStyle("Zcash", "ZEC"),
        "bitcoincash" to TargetStyle("Bitcoin Cash", "BCH"),
        "dash" to TargetStyle("Dash", "DASH"),
        "nano" to TargetStyle("Nano", "XNO"),
        "scruple" to TargetStyle("Scruple", "XSL"),
        "cashme" to TargetStyle("Cash App", null),
        "paypal" to TargetStyle("PayPal", null),
        "revolut" to TargetStyle("Revolut", null),
        "venmo" to TargetStyle("Venmo", null)
    )

    private val TYPE_REGEX = Regex("^[a-z0-9-]+$")

    /**
     * Types with a widely supported native Android URI scheme; preferred over payto://.
     * Scruple is left out until an Android wallet registers `scruple:`.
     */
    private val NATIVE_SCHEMES = mapOf(
        "bitcoin" to "bitcoin:",
        "bitcoincash" to "bitcoincash:",
        "dash" to "dash:",
        "ethereum" to "ethereum:",
        "lightning" to "lightning:",
        "litecoin" to "litecoin:",
        "monero" to "monero:",
        "nano" to "nano:",
        "solana" to "solana:",
        "zcash" to "zcash:"
    )

    /** Lowercased, trimmed type, or null if it isn't a valid payto type. */
    fun normalizeType(raw: String): String? {
        val type = raw.trim().lowercase()
        return if (TYPE_REGEX.matches(type)) type else null
    }

    fun isValidAuthority(authority: String): Boolean =
        authority.isNotBlank() && authority.none { it.isWhitespace() || it.isISOControl() }

    fun parse(event: NostrEvent): List<PaymentTarget> {
        if (event.kind != KIND) return emptyList()
        return event.tags.mapNotNull { tag ->
            // Elements past index 2 are reserved for future RFC-8905 features; ignore them.
            if (tag.size < 3 || tag[0] != TAG_NAME) return@mapNotNull null
            val type = normalizeType(tag[1]) ?: return@mapNotNull null
            val authority = tag[2]
            if (!isValidAuthority(authority)) return@mapNotNull null
            PaymentTarget(type, authority)
        }.distinct()
    }

    fun buildTags(targets: List<PaymentTarget>): List<List<String>> =
        targets.map { listOf(TAG_NAME, it.type, it.authority) }

    fun assemblePaytoUri(target: PaymentTarget): String {
        val encoded = URLEncoder.encode(target.authority, "UTF-8").replace("+", "%20")
        return "payto://${target.type}/$encoded"
    }

    /**
     * URI for launching a wallet app: native scheme (bitcoin:, monero:, ...) for
     * recognized types since almost no Android wallet handles payto://, else payto://.
     */
    fun nativeUri(target: PaymentTarget): String =
        NATIVE_SCHEMES[target.type]?.let { it + target.authority } ?: assemblePaytoUri(target)

    fun displayName(type: String): String =
        RECOGNIZED[type]?.displayName ?: type.replaceFirstChar { it.uppercase() }

    fun ticker(type: String): String? = RECOGNIZED[type]?.ticker

    /** Result of decoding a scanned QR payload. [type] is null when the payload
     *  carried no scheme, in which case only the address could be recovered. */
    data class ScanResult(val type: String?, val authority: String)

    /** scheme (without ":") -> payto type, derived from [NATIVE_SCHEMES]. */
    private val SCHEME_TO_TYPE: Map<String, String> =
        NATIVE_SCHEMES.entries.associate { (type, scheme) -> scheme.removeSuffix(":") to type }

    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** Schemes that are never payment types. Scanning a website or profile QR by
     *  mistake should surface the raw payload, not invent a "https"/"nostr" type. */
    private val NON_PAYMENT_SCHEMES = setOf("http", "https", "nostr", "mailto", "tel", "sms", "geo")

    /**
     * Bitcoin has several address formats that all travel under the `bitcoin:`
     * scheme (or bare), so the scheme alone can't tell them apart. Recognize the
     * ones with unambiguous shapes:
     *  - BIP-352 silent payments are bech32m with an `sp` HRP (`tsp` on testnet)
     *  - BIP-353 DNS instructions are a ₿-prefixed name, e.g. ₿alice@example.com
     */
    private const val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    /**
     * A silent payments address is bech32m over two 33-byte keys, so it runs ~110
     * characters of bech32 charset. Checking shape and length — not just the "sp1"
     * prefix — keeps a base58 address from another chain that happens to begin
     * "sp1" from being misread as one.
     */
    private fun isSilentPaymentAddress(authority: String): Boolean {
        val lower = authority.trim().lowercase()
        val body = when {
            lower.startsWith("tsp1") -> lower.removePrefix("tsp1")
            lower.startsWith("sp1") -> lower.removePrefix("sp1")
            else -> return false
        }
        return body.length >= 60 && body.all { it in BECH32_CHARSET }
    }

    private fun bitcoinFormatFor(authority: String): String? {
        val a = authority.trim()
        return when {
            isSilentPaymentAddress(a) -> "bip352"
            a.startsWith("\u20BF") && '@' in a -> "bip353"
            else -> null
        }
    }

    /**
     * True for Bitcoin test network addresses, which can't receive real BTC:
     * bech32 `tb1`/`bcrt1`, silent payments `tsp1`, and base58 addresses that
     * start with m, n or 2.
     */
    fun isBitcoinTestnetAddress(authority: String): Boolean {
        val a = authority.trim()
        val lower = a.lowercase()
        if (lower.startsWith("tb1") || lower.startsWith("bcrt1") || lower.startsWith("tsp1")) return true
        return a.length in 26..35 && a.first() in "mn2" && a.all { it in BASE58_CHARSET }
    }

    private const val BASE58_CHARSET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    /**
     * Wallets often put bech32 addresses in capitals because uppercase makes a
     * smaller QR code. Bech32 ignores case, so store them lowercase like wallets
     * show them. Other addresses keep their case, since base58 depends on it.
     */
    private fun lowercaseBech32(authority: String): String {
        if (authority.any { it.isLowerCase() }) return authority
        val lower = authority.lowercase()
        val bech32 = listOf("bc1", "tb1", "bcrt1", "sp1", "tsp1").any { lower.startsWith(it) }
        return if (bech32) lower else authority
    }

    enum class ScrupleNetwork { MAINNET, TESTNET, DEVNET }

    private val SCRUPLE_LEGACY_REGEX = Regex("^xsl[12]:[0-9a-fA-F]{64}$")

    private fun bech32Polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) if (((top ushr i) and 1) != 0) chk = chk xor gen[i]
        }
        return chk
    }

    private fun isBech32mChecksumValid(hrp: String, data: IntArray): Boolean {
        val expanded = hrp.map { it.code ushr 5 } + 0 + hrp.map { it.code and 31 }
        return bech32Polymod((expanded + data.toList()).toIntArray()) == 0x2bc830a3
    }

    /**
     * The network of a Scruple address, or null when it isn't one. Bech32m
     * addresses carry a version (1 or 2), a 32-byte hash and a checksum, so a
     * typo is caught here. The legacy `xsl1:<hex>` and `xsl2:<hex>` forms name
     * no network and are only used on mainnet.
     */
    fun scrupleNetwork(address: String): ScrupleNetwork? {
        val a = address.trim()
        if (SCRUPLE_LEGACY_REGEX.matches(a)) return ScrupleNetwork.MAINNET
        if (a.any { it.isLowerCase() } && a.any { it.isUpperCase() }) return null
        val lower = a.lowercase()
        val sep = lower.lastIndexOf('1')
        if (sep < 0) return null
        val network = when (lower.substring(0, sep)) {
            "xsl" -> ScrupleNetwork.MAINNET
            "txsl" -> ScrupleNetwork.TESTNET
            "dxsl" -> ScrupleNetwork.DEVNET
            else -> return null
        }
        val dataPart = lower.substring(sep + 1)
        // Version, 52 words of hash, 6 of checksum.
        if (dataPart.length != 59) return null
        val values = IntArray(dataPart.length) { BECH32_CHARSET.indexOf(dataPart[it]) }
        if (values.any { it < 0 }) return null
        if (values[0] != 1 && values[0] != 2) return null
        if (!isBech32mChecksumValid(lower.substring(0, sep), values)) return null
        // 52 words carry 260 bits for a 256-bit hash; the last 4 must be zero padding.
        if ((values[52] and 0x0f) != 0) return null
        return network
    }

    /**
     * BOLT11 invoices expire and LNURL is a callback, not an address, so neither
     * belongs in a replaceable target list. A BIP-21 unified QR carries an invoice
     * alongside the on-chain address, which makes this easy to scan by accident.
     */
    fun isReusableLightningTarget(authority: String): Boolean {
        val a = authority.trim().lowercase()
        return !a.startsWith("lnbc") && !a.startsWith("lntb") &&
            !a.startsWith("lnbcrt") && !a.startsWith("lnurl")
    }

    /**
     * Decode a scanned QR payload into a type + address.
     *
     * Handles `payto://<type>/<address>` (RFC-8905), native wallet schemes
     * (`bitcoin:`, `monero:`, ...) and bare addresses. Query strings such as
     * `?amount=` are dropped, since a payment target stores only the address.
     */
    /** Only overrides an unset or plain-bitcoin type; an explicit type is respected. */
    private fun refineType(type: String?, authority: String): String? =
        if (type == null || type == "bitcoin") bitcoinFormatFor(authority) ?: type else type

    fun parseScannedUri(raw: String): ScanResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ScanResult(null, "")

        // A Scruple address, checked first because the legacy xsl1:<hex> form
        // would otherwise read as an "xsl1" URI scheme. Bech32m QR codes are often
        // uppercase, so those are stored lowercase like the wallet shows them.
        val scrupleCandidate = trimmed.substringBefore('?')
        if (scrupleNetwork(scrupleCandidate) != null) {
            val address = if (':' in scrupleCandidate) scrupleCandidate else scrupleCandidate.lowercase()
            return ScanResult("scruple", address)
        }

        // payto://<type>/<address>
        val paytoPrefix = "payto://"
        if (trimmed.regionMatches(0, paytoPrefix, 0, paytoPrefix.length, ignoreCase = true)) {
            val rest = trimmed.substring(paytoPrefix.length).substringBefore('?').substringBefore('#')
            val type = normalizeType(rest.substringBefore('/'))
            val authority = rest.substringAfter('/', "").let {
                try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Exception) { it }
            }
            val address = lowercaseBech32(authority)
            return ScanResult(refineType(type, address), address)
        }

        val match = SCHEME_REGEX.find(trimmed)
        if (match != null) {
            val scheme = match.groupValues[1].lowercase()
            // Strip an authority-style "//" prefix, then any query/fragment.
            val body = match.groupValues[2]
                .removePrefix("//")
                .substringBefore('?')
                .substringBefore('#')
            if (scheme in NON_PAYMENT_SCHEMES) return ScanResult(null, trimmed)
            val type = SCHEME_TO_TYPE[scheme] ?: normalizeType(scheme)
            val address = lowercaseBech32(body)
            return ScanResult(refineType(type, address), address)
        }

        // Bare address — the caller keeps whichever type is already selected,
        // unless the address shape itself identifies a Bitcoin format.
        val bare = lowercaseBech32(trimmed.substringBefore('?'))
        return ScanResult(refineType(null, bare), bare)
    }
}
