# Nostr protocol guide for Satori

## Local NIP Reference

Condensed NIP summaries are in `.claude/nips/`. Read these instead of
fetching specs from the web.

```
.claude/nips/README.md              # Index, event kind table, dependency map
.claude/nips/01-basic-protocol.md   # Event structure, filters, messages
.claude/nips/02-follow-list.md      # Kind 3 contact list
.claude/nips/04-encrypted-dm-legacy.md  # Kind 4 (DEPRECATED)
.claude/nips/05-dns-verification.md # NIP-05 identifiers
.claude/nips/09-event-deletion.md   # Kind 5 deletion
.claude/nips/10-reply-threading.md  # E-tag markers, threading
.claude/nips/11-relay-info.md       # Relay information document
.claude/nips/17-private-dm.md       # Gift-wrapped DMs (kinds 14/13/1059)
.claude/nips/19-bech32-encoding.md  # npub/nsec/note/nprofile/nevent
.claude/nips/25-reactions.md        # Kind 7 reactions
.claude/nips/42-authentication.md   # Kind 22242 challenge-response
.claude/nips/44-versioned-encryption.md  # XChaCha20 + HMAC encryption
.claude/nips/46-remote-signing.md       # Remote signers (bunkers)
.claude/nips/51-lists.md            # Kinds 10000-30030 lists
.claude/nips/57-zaps.md             # Lightning zaps (kinds 9734/9735)
.claude/nips/65-relay-list-metadata.md   # Kind 10002, outbox model
```

**Usage:** When implementing a Nostr feature, read the relevant NIP file(s) first.
Check `.claude/nips/README.md` for the dependency map to see what other NIPs
are prerequisites.

## Quick Reference: Event Kinds

| Kind | Name | NIP |
|------|------|-----|
| 0 | Profile Metadata | 01 |
| 1 | Short Text Note | 01 |
| 3 | Follow List | 02 |
| 4 | Encrypted DM (deprecated) | 04 |
| 5 | Deletion | 09 |
| 7 | Reaction | 25 |
| 13 | Seal | 17 |
| 14 | Chat Message | 17 |
| 1059 | Gift Wrap | 17 |
| 9734 | Zap Request | 57 |
| 9735 | Zap Receipt | 57 |
| 10000 | Mute List | 51 |
| 10002 | Relay List | 65 |
| 10050 | DM Relay List | 51 |
| 22242 | Auth | 42 |
| 30000+ | Param. Replaceable Lists | 51 |

## Quick Reference: Client Messages

```
["EVENT", <event-object>]                 # Publish
["REQ", <sub-id>, <filter>, ...]          # Subscribe
["CLOSE", <sub-id>]                       # Unsubscribe
["AUTH", <auth-event>]                    # NIP-42 auth response
```

## Quick Reference: Relay Messages

```
["EVENT", <sub-id>, <event-object>]       # Matching event
["EOSE", <sub-id>]                        # End of stored events
["OK", <event-id>, <bool>, <message>]     # Event acceptance
["NOTICE", <message>]                     # Human-readable message
["AUTH", <challenge>]                     # NIP-42 auth challenge
```

## Quick Reference: Tag Formats

```
["e", <event-id>, <relay-url>, <marker>]  # Event ref (root/reply/mention)
["p", <pubkey>, <relay-url>]              # Pubkey ref
["a", "<kind>:<pubkey>:<d>", <relay>]     # Replaceable event ref
["d", <identifier>]                       # Param. replaceable identifier
["q", <event-id>, <relay-url>]            # Quote
["t", <topic>]                            # Hashtag
["k", <kind-number>]                      # Kind reference
["r", <relay-url>, <read|write>]          # Relay (NIP-65)
```

## In the Satori code

See [CONTRIBUTING.md](../../CONTRIBUTING.md) for the folders and code rules, and [CLAUDE.md](../../CLAUDE.md) for how relays, signing and edits work.

## Common tasks

### Publish a new event

1. Put the event kind and tag helpers in the matching `nostr/NipXX.kt` file.
2. Sign it with the account's `NostrSigner`, and handle declined requests. Only use `NostrEvent.create()` with a private key for temporary keys.
3. Send it to the right relays. For replies and reactions, use `OutboxRouter` to reach the other person's read relays.

### Fetch events

1. Create a `Filter` and a clear subscription ID.
2. Use `OutboxRouter` to fetch by author. Otherwise, choose the relays and send the request through `RelayPool`.
3. Read `relayPool.events` or `relayPool.relayEvents`, and watch `eoseSignals`. A timeout or closed subscription doesn't prove there are no events.

### Handling Replaceable Events

- Kind 0, 3, 10000-19999: Keep only latest per pubkey
- Kind 30000-39999: Keep only latest per pubkey + d-tag
- Edit them with `ReplaceableEventEditor`, usually through `ReplaceableEventSaver`. CONTRIBUTING.md lists the exceptions.

### Cryptographic Operations

- Key generation: `Keys.generate()` -> `Keypair(privkey, pubkey)`
- Signing: `Keys.sign(privkey, sha256Hash)` -> 64-byte Schnorr sig
- Library: `fr.acinq.secp256k1.Secp256k1` (JNI Android)
- Public keys: x-only format (32 bytes, no prefix)

### Serialization

- Library: `kotlinx.serialization.json`
- Event JSON: `NostrEvent.toJson()` / `NostrEvent.fromJson()`
- Custom: `LongAsStringSerializer` for timestamps
- Hex: `ByteArray.toHex()` / `String.hexToByteArray()`

## NIP Dependency Map

```
NIP-01 (base protocol)
├── NIP-02 (follow list)
├── NIP-05 (DNS verification)
├── NIP-09 (deletion)
├── NIP-10 (threading)
├── NIP-11 (relay info)
├── NIP-19 (bech32)
├── NIP-25 (reactions)
├── NIP-42 (auth)
├── NIP-51 (lists)
├── NIP-65 (relay list metadata)
├── NIP-44 (encryption)
│   └── NIP-17 (private DMs)
└── NIP-57 (zaps)
```
