# NIP-46: Remote Signing

**Depends on:** NIP-01, NIP-44
**Kind:** 24133 (ephemeral)

A remote signer, or bunker, keeps the user's private key and signs over relays. Last checked against the official NIP's July 15, 2026 version (`f0af2048`).

## In Satori

| File | What it does |
|---|---|
| `nostr/Nip46.kt` | Links and messages |
| `nostr/BunkerSigner.kt` | `BunkerClient` (sign-in, requests and replies) and `BunkerSigner` |
| `relay/BunkerRelays.kt` | Relay connections and relay sign-in |
| `repo/AccountStore.kt` | Each account's saved connection |

Satori supports `bunker://` links, but not `nostrconnect://`.

## Signing in

1. Read `bunker://<signer-pubkey>?relay=<url>&secret=<optional>`. The signer's key may not be the user's key.
2. Create a new client key for this connection.
3. Send `connect` with `[signer-pubkey, secret, permissions, metadata]`. Use `""` for a missing secret, because order matters. Metadata is a JSON string with `name`, `url` and `image`.
4. Accept only `"ack"` or the same secret. A secret works once, so never save it or connect with it again.
5. Send `switch_relays`. If it returns a list, save it and use it right away. `BunkerSigner` also asks after its first successful request each time it's created.
6. Send `get_public_key` to learn the user's key, then save the account.

## Rules

- Listen before sending, because replies are ephemeral.
- Check each reply's kind, author, `p` tag and signature. Match it to its request by ID.
- Check signed events with `checkSignedEvent` and encrypted text with `checkEncrypted`.
- If `result` is `auth_url`, `error` is a web page. Only allow HTTPS, ask before opening it, and keep waiting for a reply with the same ID.
- If a relay needs sign-in, use the client key, never the user's.
- Errors have no codes. A refusal becomes `SignerRejectedException`. If `nip44_decrypt` fails, it only counts as declined if the error text says so, because the message could just be damaged.
- `SignerUnavailableException.sent` is false if no relay took the request. If it's true, don't ask again automatically, because the user could see the same request twice.
- On logout, delete the client key first, then send `logout`. The signer may not support it.
