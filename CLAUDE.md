# Working on Satori for Android

Read [CONTRIBUTING.md](CONTRIBUTING.md) first for build commands, code layout and code rules. [README.md](README.md) covers features, privacy and supported NIPs. This file only adds what those don't cover.

## Rules

- **Don't make release builds unless the maintainer asks.**
- Test signing and publishing with a throwaway account.
- The app ID is `io.github.letdown2491.satori.android`, and the Kotlin package is `io.github.letdown2491.satori`. Don't rename IDs, saved data keys or Nostr d-tags as part of another change.
- Keep docs short and clear, and don't use em or en dashes.

## How it works

- **Data:** most state is in memory. ObjectBox saves selected events, decrypted DMs and group data. Settings use SharedPreferences. Private keys, bunker connections and NWC connections use EncryptedSharedPreferences. Scruple wallets are encrypted files in `filesDir/scruple/<pubkey>`, and stay there after signing out.
- **Relays:** `RelayPool` manages connections and has separate limits for regular, DM and temporary relays. A relay has one connection however many uses it has: `share` adds a use and `release` takes one away. `FeedLoad` is one load of Home: `FeedPages` works out what to ask next when a relay cuts its answer short, and `FeedCoverage` keeps how far each relay got, so the next load carries on from there. `OutboxRouter` chooses relays using NIP-65. `RelayScoreBoard` compares relays by author coverage.
- **Background:** `Foreground.app`, set by `MainActivity`, says whether the app is in front. `RelayLifecycleManager` follows it: in the background the pool keeps only DM, notification and group subscriptions, and reconnects on return. Timed work that only matters on screen should use `Foreground.app.everyWhileInFront()`. The 3-minute DM and notification refresh does run in the background, so don't add other requests to it.
- **Events:** `EventRouter` handles incoming events. Don't make it wait for a signer, because the user may take a while to respond.
- **Signing:** `LocalSigner` uses a key saved on the phone. `RemoteSigner` uses a NIP-55 app, first in the background through ContentResolver, then by opening the app through `SignerIntentBridge`. `BunkerSigner` uses a NIP-46 remote signer. Check every signer reply before using it.
- **Bunkers:** `BunkerClient` matches replies to requests, and `BunkerRelays` manages its own relay connections, separate from `RelayPool`. They only use the connection's own key. Never save or log the link's secret. See `.claude/nips/46-remote-signing.md`.
- **Accounts:** a switch stops `FeedViewModel.accountWork` and waits for it to finish before changing keys. If a signer may reply late, call `ensureActive()` before sending or saving anything.
- **New post:** `PostPublisher` handles publishing, the undo countdown and which post is on screen. `ComposeViewModel` copies everything a post needs when Publish is tapped.
- **Scruple eCash:** `ScrupleRepository` holds each account's wallet and is the only code that touches the SDK. Get it from `ScrupleRepository.shared`: two would overwrite each other's wallet file and lose money. Save a token as soon as the SDK returns it, because the SDK then forgets it. `ScrupleZaps` sends zaps (kind 9322) and publishes how to zap you (kind 10022). `IncomingScrupleZaps` finds zaps sent to you and claims them while the app is in front. Anyone can send made-up ones, so never let them push out one that wasn't tried. The SDK is built by `tools/build-scruple-sdk.sh`. See `.claude/nips/scruple-zaps.md`.
- **Feed filters:** posts loaded by one filter don't appear in another until it has loaded back to the same date. See `FeedGaps.kt`.
- **Edits:** `ReplaceableEventEditor` gets the newest event from enough relays, applies the edit, signs it, then checks for newer changes before publishing. Use `RelayPool.publishNow()` there, not `send()`, because `send()` can queue an event and publish it later.
- **Encryption:** secp256k1 signs events. NIP-44 uses ECDH, HKDF, ChaCha20 and HMAC-SHA256.

## Also useful

- The shared design for Android and desktop (colors, type, words and components) is [`docs/design.md` in satori-desktop](https://github.com/Letdown2491/satori-desktop/blob/main/docs/design.md). Change it there first, then here.
- `.claude/nips/` has short NIP notes. Check the code to see what's implemented, and the official NIPs for exact rules.
- Screens and navigation are set up in `Navigation.kt`.
- Default relays and indexers are in `relay/RelayConfig.kt`.
- R8 rules are in `app/proguard-rules.pro`. Check them when adding a library that uses reflection or JNI.
- `androidx.appcompat` must stay a direct dependency because `LocaleRepository` uses it.
