# Satori for Android

Satori is a [Nostr](https://nostr.com) app for Android. It reads posts from the relays people publish to, and sends replies to the relays they read.

Satori continues [Dark Wisp](https://github.com/barrydeen/dark-wisp-android), which is no longer maintained. There's also [Satori for desktop](https://github.com/Letdown2491/satori-desktop).

> **Early development:** there are no Satori releases yet. To try it, [build it yourself](CONTRIBUTING.md#build-the-app).

## Features

- **Posts:** notes, replies, reposts, reactions, custom emoji, polls, pictures, videos and drafts. You can also read articles and watch live streams.
- **Feeds:** follows, lists, hashtags and relays. You can also search for people and posts.
- **Messages:** private messages (NIP-17) and group chats (NIP-29).
- **Zaps:** connect your own Lightning wallet with Nostr Wallet Connect (NWC). Satori doesn't include a wallet.
- **Filtering:** mute people and words, block relays, and filter spam on your phone. You can also limit what you see to your wider social network.
- **Media:** upload to the Blossom servers you choose.
- **Accounts:** switch between several accounts, or post from a temporary anonymous one.

## Getting started

You need Android 8.0 or later on a 64-bit ARM (arm64-v8a) device.

Choose how to sign in:

| Option | What happens |
|---|---|
| **Signer app (recommended)** | A NIP-55 signer such as [Amber](https://github.com/greenart7c3/Amber) keeps your private key. Satori asks it to sign and decrypt. |
| **Private key (`nsec`)** | Satori stores your key, encrypted, on your phone. |
| **Public key (`npub`)** | Read-only. You can browse, but not post or react. |
| **New account** | Satori creates a key. Back it up, because **nobody can recover it for you**. |

## Privacy and safety

- **Your lists:** when you edit your profile, relays or a list, Satori starts from the newest version it finds and changes only what you edited. If it can't check enough relays, it doesn't save.
- **Private messages:** messages are encrypted when sent. Set your DM relays in relay settings so people know where to send messages.
- **Group chats:** messages aren't end-to-end encrypted, so the group's relay can read them.
- **Relay sign-in:** some relays ask you to prove who you are. Satori can answer your own relays automatically. It asks the first time another relay it uses for private messages or group chats needs this.
- **Tor:** a built-in Tor option is available in the menu and before you sign in.
- **Anonymous mode:** Satori posts with a new temporary key. Relays can still see your IP address.
- **Wallet backup:** Satori encrypts your NWC connection and saves it to your relays so you can restore it later. Anyone with your private key can decrypt it, so set a spending limit in your wallet.
- **Crash reports:** these stay on your phone unless you copy and share them.

## Supported NIPs

| NIP | Used for |
|---|---|
| 01, 10, 18, 19, 25 | Posts, replies, reposts, links and reactions |
| 02, 51 | Follows, mutes, bookmarks, pins and other lists |
| 05 | Verified names |
| 09 | Deletion requests |
| 11, 42, 65 | Relay details, relay sign-in and choosing relays |
| 13 | Proof of work |
| 17, 44 | Private messages and encryption |
| 22 | Reading comments (replies are posted as kind 1) |
| 23 | Reading articles |
| 29 | Group chats |
| 30 | Custom emoji |
| 37 | Drafts |
| 47, 57 | Wallet connections and zaps |
| 53 | Live streams and their chat |
| 55 | Android signer apps |
| 68, 71 | Pictures and videos |
| 69 | Zap polls (kind 6969) |
| 78 | Encrypted wallet connection backup |
| 88 | Polls |
| A3 | Payment addresses |

NIP-04 is only used for compatibility with some wallets and for private zaps. Satori doesn't support NIP-04 messages. It also supports Blossom media servers.

## Help and contributing

[Report a bug or suggest a feature](https://github.com/Letdown2491/satori-android/issues). For bugs, include your phone model, Android version and the steps that cause the problem. **Never share your `nsec` or wallet connection string.** Check crash logs for personal details before posting them.

To build Satori or contribute code, see [CONTRIBUTING.md](CONTRIBUTING.md). For recent changes, see the [changelog](CHANGELOG.md).

## License

Satori is available under the [MIT License](LICENSE). It's based on Dark Wisp and Wisp, and the original copyright notice is kept in the license.

The Inter and Source Serif 4 fonts use the SIL Open Font License 1.1. Their licenses are in [`app/src/main/assets/licenses`](app/src/main/assets/licenses) and included in the app.
