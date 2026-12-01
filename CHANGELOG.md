# Changelog

Notable changes to Satori for Android. Versions 1.2.5 and earlier were released as Dark Wisp.

## [1.3.0] - Unreleased

The first version since Satori took over from Dark Wisp.

### Removed
- Built-in Spark wallet (Breez SDK), including its automatic setup during onboarding. Wallets now connect through NWC only. **Before updating, move any Spark funds or save the recovery phrase**: this version cannot open a Spark wallet.
- Post translation and all Google ML Kit libraries.
- Fiat conversion. The app no longer contacts CoinGecko when it starts, new accounts no longer default to US dollars, and amounts are always shown in sats.
- CLINK offers (`noffer1`) in the wallet, profiles and posts. Lightning addresses and invoices are unaffected.
- Sending crash reports to the original Wisp developer. Crash logs stay on the phone, and the crash dialog can copy them.
- The original developer's relays (`relay.wisp.talk` and `news.utxo.one`), their account and the News section from onboarding. Group chats still use `chat.wisp.talk` as their default relay.
- Everything that used `nostrarchives.com`: Trending feeds and trending posts in For You, live user counts, post scheduling, its indexer relay, and sorting profiles by likes, reposts, zaps or replies. A saved Trending feed opens as For You. **Before updating, cancel any scheduled posts you don't want published**: this version cannot show or cancel them. Drafts are unaffected.

### Changed
- Renamed the app to Satori, with the same icon as Satori for desktop. The launch, sign-in and other app screens use it too. Posts, zaps and wallet backups now use `Satori` as the client name. The new tagline is "Nostr, with clarity."
- Redesigned the app to match Satori for desktop:
  - The new Satori theme, with light and dark colors, is now the default. Themes and accent colors you've already chosen are kept, and the other themes are still available.
  - Text uses Inter, and article titles use Source Serif 4. Both fonts come with the app, so nothing is downloaded.
  - The bottom tabs and post buttons have new icons. Zaps use a bolt unless you chose the Bitcoin icon.
  - Feeds have more space and no lines between posts. Replies can show a line from the original post, unless the post or its thread is muted, or it has a content warning.
  - Counts are no longer shown under posts. Where available, tap the arrow next to the buttons to see reactions, zaps and reposts. Quote now has its own button.
  - Quotes show only the name, time and content. Tap one to open the post and use its buttons.
  - Notifications, New post and the start screen have new layouts. New post has a larger writing area, with Save draft and Publish at the bottom.
  - Screens share the same headers, tabs, text fields and buttons. Panels and borders replace most shadows, tinted boxes and lines between rows.
  - The accent color is mostly used for main buttons, icons, the selected item and the line beside quotes. In the Satori theme, links are underlined instead of colored. Wallet amounts use + and -, and live streams have a green dot.
- The app no longer connects to `premium.primal.net` each time it opens. That connection loaded profiles and pictures for the old start screen.
- **Satori installs as a separate app from Dark Wisp.** The new ID is `io.github.letdown2491.satori.android`. Accounts and settings don't carry over, so **back up any private keys saved in Dark Wisp before removing it**.
- Rewrote the documentation for Satori, corrected outdated details and added a contributing guide.
- QR codes are now scanned on the device with ZXing.
- Search and hashtag feeds use `relay.ditto.pub` by default.
- Onboarding asks new users to follow 5 accounts, or every suggested account if fewer load, so they can't get stuck.
- Onboarding suggests topics from a built-in list, and any other topic can be added.
- The Followers tab gets a limited number of followers from standard relays, so it may not show everyone.

### Fixed
- Editing a profile keeps fields the app does not edit, such as `website`.
- Removed unused wallet backup code that would have overwritten other apps' kind 30078 data. No button called it. Deleting an NWC backup only affects `nwc-wallet-backup`.
- Fixed a freeze that could happen if one relay returned a server error while another was signing in. It was most likely during startup or sign-in.
- New account setup now shows when your follows are being saved, and extra taps no longer start another save. If saving fails, you can try again.
- You can now skip following suggested accounts during new account setup, even if your follow list can't be saved. Skipping doesn't publish a follow list.
- On Android 8, crash logs no longer use a feature that needs Android 9, and animated images use a compatible decoder.
- Quotes inside other quotes, and quotes without post buttons, now hide posts with content warnings until you tap to show them.
- Uploads now follow the Blossom rules for signing in to media servers, with no exceptions for individual servers. Servers that don't follow them may reject uploads. If an upload fails, the error shows each server and what went wrong.
- The app no longer crashes when a message has several images to swipe through. This applies to direct messages and group chats, including messages that quote a gallery post.
- When there's only one new note, the button now says "1 new note".
- Added missing translations in all 10 languages, including the new account and private key warnings.

### Account safety
- Saving a list, your profile or your relays now starts from the newest published version and changes only what you edited. Entries the app doesn't understand are kept, and private entries stay private.
- Nothing is saved unless most of your write relays and most indexer relays answer, or if private entries that need changing can't be decrypted. The app checks again after your signer finishes, in case something changed while it was open.
- The app no longer publishes DM relays on its own. Choose them in relay settings.
- New account setup no longer replaces an existing profile, relay list or follow list.
- An anonymous profile can only be published with the anonymous key.
- Relay and media server changes wait for you to publish them, and only those changes are sent.
- Replies from a signer app are checked before use and can't be given to the wrong request. Waiting for a signer no longer holds up other events.
- Declining a request no longer crashes list saves, deletions, status updates, zaps or replies from Notifications. Declining to decrypt a DM stops further DM requests until you open your DMs again.
- Anonymous mode no longer deletes or replaces your account's saved DMs, follows, mutes and other lists. Lists and groups from an anonymous session are kept only in memory and are gone when it ends. Satori now stops your account's work before entering or leaving anonymous mode, and signing out during a session still clears your account's data.
- Switching accounts stops DM decryption first. A request left open in a signer app can no longer add one account's messages to another, and declining a request no longer pauses decryption for your other accounts. DMs you send while switching stay out of the other account too.
- DMs are refused if the sender named inside isn't the one who sealed them.
- Pressing Back during new account setup now asks first, and only removes that account. It used to erase every saved account and key.
- Signing in with a signer app or npub now asks before deleting that account's saved private key, and lets you copy the key first.
- Phones with a screen lock now always ask for it before showing or copying a private key. Some older Android versions didn't.
- Profile picture downloads, audio and media control artwork now use Tor when it's on. They used to connect directly.
- If a profile picture download fails, the app keeps the old picture and tries again later.

## [v1.2.5] - 2026-09-21
- Bump version to 1.2.5.

## [v1.2.4] - 2026-09-18
- Fix NIP-22 nested dark.

## [v1.2.3] - 2026-09-02
- Bump version to 1.2.3.

## [v1.2.2] - 2026-09-01
- Bump version to 1.2.2.

## [v1.2.1] - 2026-07-23
- Fix blurhash zero-dimension crash.

## [v1.2.0] - 2026-07-20
- nsec paste guard.

## [v1.1.0] - 2026-06-16
- Fix extra translation lint.

## [v1.0.0] - 2026-06-10
- Initial 1.0 release. NIP-A3 payment targets.

## [v0.0.1-alpha] - 2026-06-10
- Rebrand to Dark Wisp (`com.darkwisp.app`).
