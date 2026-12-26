# Scruple zaps (draft)

Zaps in Scruple eCash, from the proposal in [nips#2579](https://github.com/nostr-protocol/nips/pull/2579), which Scroop also uses. The code is in `nostr/NipScruple.kt`. Amounts are in grains: 1 XSL is 100,000,000 grains.

## Kind 10022: how someone takes zaps

Replaceable. Without a `pubkey` tag and a `mint` tag, don't offer Scruple.

| Tag | Meaning |
|---|---|
| `["pubkey", <key>]` | Their wallet's key, 166 hex characters. Not their Nostr key |
| `["pubkey_prev", <key>]` | Keys they used before, which may still have zaps waiting |
| `["mint", <id>, <url>]` | A mint they use |
| `["relay", <url>]` | Where to send their zaps |

Older profiles say the same in kind 0, as `scruple_pk` and `scruple_mints` (`fed_id` and `url`). Satori reads this but doesn't write it.

## Kind 9322: a zap

| Tag | Meaning |
|---|---|
| `["scash", <token>]` | The money, locked to the recipient's wallet key |
| `["salt", <hex>]` | Random, used in the context hash |
| `["p", <pubkey>]` | The recipient |
| `["u", <mint id>, <url>]` | The mint the token is from |
| `["amount", <grains>]` | A claim by the sender. Never show it without checking the token |
| `["e", <id>]`, `["a", <address>]`, `["k", <kind>]` | The post, if there is one |

The content is an optional public message.

## What to watch for

- **Anyone can copy a token into their own event.** The sender works a BLAKE3 hash of sender, recipient and post into the token (`contextHash`), so a copy doesn't match. Tokens without a salt can't prove who sent them, so Satori takes the money but names no one and leaves out the message. When the real zap arrives after a copy was claimed, it takes the copy's place.
- **Refuse a token with more than one note.** The SDK knows a token by its first note, so a copy with another note added would keep the real zap from being claimed.
- **A zap counts only once it's claimed.** The amount tag can say anything, and a note with a locktime can be taken back.
- **Never join a mint because an event names it.** A mint holds the money, so the user chooses.
- **The event is the money.** If no relay takes it, keep the signed event and send the same one again. Never make a new token for the same zap.
- Claiming costs the recipient the mint's fee.
