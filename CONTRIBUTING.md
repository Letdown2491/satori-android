# Contributing to Satori

Thanks for helping! For larger changes, please [open an issue](https://github.com/Letdown2491/satori-android/issues) first.

## Build the app

You need JDK 21 and Android SDK 37 (platform 37.2). Use a 64-bit ARM (arm64-v8a) phone or emulator.

```bash
git clone https://github.com/Letdown2491/satori-android.git
cd satori-android
tools/build-scruple-sdk.sh
./gradlew assembleDebug
```

`tools/build-scruple-sdk.sh` builds the Scruple eCash library, which isn't published anywhere yet. You only need to run it once, and again when the version it names changes. It needs Rust with the `aarch64-linux-android` target, a C compiler, the Android NDK, and JDK 17 as `JAVA_HOME`. The app itself builds with JDK 21.

The APK is saved as `app/build/outputs/apk/debug/app-debug.apk`.

| Task | Command |
|---|---|
| Install on a connected device | `./gradlew installDebug` |
| Run unit tests | `./gradlew testDebugUnitTest` |
| Run lint | `./gradlew lintDebug` |

The debug app uses the ID `io.github.letdown2491.satori.android.debug` and keeps its data separate from other versions. Debug builds are slower. To test performance, use `./gradlew assembleStaging`, which is optimized like a release but signed with your debug key.

Only maintainers make releases. They set the `RELEASE_*` signing values from `app/build.gradle.kts`, run `./gradlew assembleRelease`, then check the APK with `tools/audit-apk.sh <apk>`.

## How the code is organized

The code is in `app/src/main/kotlin/io/github/letdown2491/satori/`.

| Folder | Contents |
|---|---|
| `ui/` | Compose screens and components |
| `viewmodel/` | Screen state and actions |
| `repo/` | Data, caches and settings |
| `nostr/` | Nostr events, NIPs and signers |
| `relay/` | Relay connections, relay selection and Tor |
| `db/` | Data saved with ObjectBox |
| `ml/` | Spam checks: lookalike letters and repeated messages |
| `util/` | Shared helpers |

## Code rules

- Build the app's UI with Compose.
- Use `StateFlow` for UI state and `SharedFlow` for relay events.
- Put protocol code in the matching `nostr/NipXX.kt` file, and keep UI code out of it.
- Use `Dispatchers.Default` for CPU-heavy work and `Dispatchers.IO` for network and disk work.
- Use `NostrSigner` for anything the user signs, encrypts or decrypts, so it works with signer apps and bunkers. Handle declined requests and `SignerUnavailableException`.
- **Upload only what `CleanMedia.of` returns.** It removes the place, time and device from pictures and videos, or refuses the file. WebM and MKV videos are the exception and go unchanged. `VideoCleaner` and `PictureCleaner` are ports of `strip.rs` in satori-desktop, so change both together.
- **Use the right key.** In anonymous mode, the current key isn't the account's:
  - To sign, decrypt or request data from relays, use `keyRepo.identity` or `FeedViewModel.getUserPubkey()`.
  - To open the account's saved data, use `keyRepo.getPubkeyHex()`.
- Use `FeedViewModel.accountWork` or `ReplaceableEventSaver` for work that sends or saves something for an account, so it stops when the account changes. Let `CancellationException` through.
- Never save decrypted private posts with `EventPersistence`. All accounts share that database.
- **Send private messages with `RelayPool.deliver`.** It returns the relays that accepted the message. `send` and the other `sendTo` functions may only have queued it, so don't tell the user it was sent.
- **Hold `RelayPool`'s `connections` lock to add, share or remove a relay.** Take it before a relay's own locks, never after, and end a request on one relay with `closeOn`, which also forgets it.
- **Edit published profiles, relays and lists with `ReplaceableEventEditor`**, usually through `ReplaceableEventSaver`. Change only what the user edited. Never rebuild a list from what's on screen or saved on the phone, because that can erase data. Status, drafts, the NWC backup and anonymous profiles are the only exceptions, because each replaces its whole content by design.
- **Change money only through `ScrupleRepository`.** It saves a record before it asks the mint for anything, so a payment that's cut off can be finished or undone. Never join a mint because someone else's event names it, and never log words, tokens or addresses.
- Never bulk-delete kind 30078 events. Other apps use them too. Satori's wallet backup uses the d-tag `nwc-wallet-backup`.

## Send a change

1. Fork the repository and create a branch, such as `fix/relay-timeout`.
2. Make one focused change. Add tests if it changes behavior, and update the docs and changelog if needed.
3. Run the tests and lint. Try app changes on a device, using a **throwaway account** for anything that signs or publishes.
4. Use a short commit message, such as `fix: handle relay timeout`.
5. Open a pull request against `main`. Explain what changed, why and how you tested it. GitHub builds the app and runs lint and the unit tests, unless you only changed documentation.
