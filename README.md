<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="96" alt="Satori icon">
</p>

<h1 align="center">Satori for Android</h1>

<p align="center"><strong>Nostr, with clarity.</strong></p>

Satori is a calm, open-source [Nostr](https://nostr.com) app for Android. Like and repost counts stay out of the way until you ask for them, spam is filtered on your phone, and your private key can stay in a signer app or bunker. It's also on [desktop](https://github.com/Letdown2491/satori-desktop).

<p align="center">
  <img src="docs/screenshots/login.png" width="24%" alt="The sign-in page, with a field for an npub or bunker link and a button to sign in with a signer app">
  <img src="docs/screenshots/timeline.png" width="24%" alt="The Home feed, with the New post button in the center of the bottom bar">
  <img src="docs/screenshots/thread.png" width="24%" alt="A thread with a post, a reply and a box for writing your own reply">
  <img src="docs/screenshots/wallet.png" width="24%" alt="The Wallet screen, with a tab each for Lightning and Scruple and a button to connect a Lightning wallet">
</p>

> **[Download the latest version](https://github.com/Letdown2491/satori-android/releases/latest)** for 64-bit ARM phones with Android 8 or later. Satori is still in early development. You can also [build it yourself](CONTRIBUTING.md#build-the-app).

## Features

- **Posts:** notes, replies, reposts, reactions, custom emoji, polls, pictures, videos and drafts. You can also read articles and watch live streams.
- **Relays:** Satori reads posts from the relays people publish to, and sends replies to the relays they read.
- **Feeds:** follows, lists, hashtags and relays. On Home, you can show only notes, articles, photos, videos or polls, except in relay feeds. You can also search for people and posts.
- **Attestations:** what people claim about a post or a person, as Attestr publishes them, shown as their claim with where they sit in your network. A profile says who in your network vouches for someone, and you can vouch for people yourself, withdraw it, or say their key was compromised.
- **Messages:** private messages (NIP-17) and group chats (NIP-29).
- **Zaps:** connect your own Lightning wallet with Nostr Wallet Connect (NWC), or zap with Scruple eCash from a small wallet inside Satori. Create one, or import the 24 words of one you have. You can also pay the other addresses people list, such as Bitcoin or Monero.
- **Filtering:** mute people and words, block relays, and filter spam on your phone. Replies and notifications from outside your network start folded, and you can also limit what you see to your wider social network.
- **Media:** upload to the Blossom servers you choose. Pictures and MP4 and MOV videos lose their location and other private details first.
- **Accounts:** switch between several accounts, or post from a temporary anonymous one.
- **Appearance:** light and dark colors, and a choice of themes. Satori is available in 11 languages.

## Getting started

You need Android 8.0 or later on a 64-bit ARM (arm64-v8a) device.

Choose how to sign in:

| Option | What happens |
|---|---|
| **Signer app (recommended)** | A NIP-55 signer such as [Amber](https://github.com/greenart7c3/Amber) keeps your private key. Satori asks it to sign and decrypt. |
| **Bunker link (`bunker://`)** | A NIP-46 remote signer, or bunker, keeps your private key and signs over relays. Paste the link it gives you. Links often work only once. |
| **Public key (`npub`)** | Read-only. You can browse, but not post or react. |
| **New account** | Satori creates a private key (`nsec`) and stores it, encrypted, on your phone. Back it up, because **nobody can recover it for you**. |

**You can't sign in with an `nsec`.** Logging out deletes the key saved on your phone. Before you log out of an account you created in Satori, add its key to a signer app or bunker so you can sign in again. You can copy the key from **Keys** in the menu.

## Privacy and safety

- **Your lists:** when you edit your profile, relays or a list, Satori starts from the newest version it finds and changes only what you edited. If it can't check enough relays, it doesn't save.
- **Private messages:** messages are encrypted when sent, and show as sent once a relay has accepted them. Set your DM relays in relay settings so people know where to send messages.
- **Group chats:** messages aren't end-to-end encrypted, so the group's relay can read them.
- **Relay sign-in:** some relays ask you to prove who you are. Satori can answer your own relays automatically. It asks the first time another relay it uses for private messages or group chats needs this.
- **Bunkers:** requests are encrypted, and each connection uses its own key. Satori saves that key encrypted and deletes it when you log out. It never saves the link's secret. If your bunker needs approval on a web page, Satori asks before opening it. That page opens in your browser, so it doesn't use Satori's Tor connection.
- **Tor:** a built-in Tor option is available in the menu and before you sign in.
- **Anonymous mode:** Satori uses a new temporary key, and your account's relay, media server and payment address settings are hidden. Relays can still see your IP address. Satori doesn't use your wallets, so you can't send zaps from it.
- **Wallet backup:** Satori encrypts your NWC connection and saves it to your relays so you can restore it later. Anyone with your private key can decrypt it, so set a spending limit in your wallet.
- **Scruple eCash:** this is experimental, so keep only what you can afford to lose.
  - A mint holds your balance. The one Satori starts with, `scruple.grownostr.org`, is run by 5 operators, and 4 have to agree on every payment.
  - Your 24 words are the only way to get the balance back if you lose your phone. They stay on it, encrypted, and so does the wallet when you sign out. Use them in one app at a time: with two apps spending from them, money can get lost.
  - A zap's message and amount are public, and so is your name unless you send it anonymously.
  - Scruple can't connect through Tor yet, so it's paused while Tor is on.
- **Crash reports:** these stay on your phone unless you copy and share them.

## Supported NIPs

<details>
<summary>Show all supported NIPs</summary>

| NIP | Used for |
|---|---|
| 01, 10, 18, 19, 25 | Posts, replies, reposts, links and reactions |
| 02, 51 | Follows, mutes, bookmarks, pins and other lists |
| 05 | Verified names |
| 09 | Deletion requests |
| 11, 42, 65 | Relay details, relay sign-in and choosing relays |
| 13 | Proof of work |
| 17, 44 | Private messages and encryption |
| 22 | Comments on photos, videos, articles and other posts |
| 23 | Reading articles |
| 29 | Group chats |
| 30 | Custom emoji |
| 37 | Drafts |
| 46 | Remote signers (bunkers) |
| 47, 57 | Wallet connections and zaps |
| 53 | Live streams and their chat |
| 55 | Android signer apps |
| 68, 71 | Pictures and videos |
| 69 | Zap polls (kind 6969) |
| 78 | Encrypted wallet connection backup |
| 88 | Polls |
| A3 | Payment addresses |
| B7 | Finding pictures on other Blossom servers |

Scruple zaps (kinds 9322 and 10022) follow a [proposed NIP](https://github.com/nostr-protocol/nips/pull/2579) and also work with Scroop.

Attestations (kind 31871) follow Attestr's draft Attestation NIP. Satori writes only vouches for a person.

NIP-04 is only used for compatibility with some wallets and for private zaps. Satori doesn't support NIP-04 messages. It also supports Blossom media servers.

</details>

## Help and contributing

[Report a bug or suggest a feature](https://github.com/Letdown2491/satori-android/issues). For bugs, include your phone model, Android version and the steps that cause the problem. **Never share your `nsec`, bunker link or wallet connection string.** Check crash logs for personal details before posting them.

To build Satori or contribute code, see [CONTRIBUTING.md](CONTRIBUTING.md). For recent changes, see the [changelog](CHANGELOG.md).

## License

Satori is available under the [MIT License](LICENSE). It continues [Dark Wisp](https://github.com/barrydeen/dark-wisp-android), which is no longer maintained and was based on Wisp. The original copyright notice is kept in the license.

The Inter and Source Serif 4 fonts use the SIL Open Font License 1.1. Their licenses are in [`app/src/main/assets/licenses`](app/src/main/assets/licenses) and included in the app.
