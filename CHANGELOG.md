# Changelog

Notable changes to Satori for Android. Versions 1.2.5 and earlier were released as Dark Wisp.

## [Unreleased]

## [1.11.1] - 2026-12-25

Fixes for Scruple eCash zaps. If you use the Scruple wallet, please update.

### Security
- **Your zaps can't be blocked.** Someone could copy a zap sent to you, add to it, and send it on. Satori then couldn't collect the real one. It now refuses such copies.
- **The real sender gets the credit.** If someone else's copy of a zap was collected first, the real sender never showed up. Now they do, and the copy's message isn't shown.
- **Made-up zaps can't push out real ones.** Satori looks further back for zaps that came while it was closed, and collects them in the order they came.

### Fixed
- One mint that doesn't answer no longer holds up zaps from your other mints.
- Before you send a Scruple zap, Satori checks with enough of the recipient's relays that their wallet is still the right one.
- If Satori can't find out where someone reads their zaps, it keeps your zap and tries again, instead of counting it as delivered.
- When your phone's storage is full, a zap that was delivered no longer looks like it failed.

## [1.11.0] - 2026-12-25

Satori has a new zap sheet, and you can zap with Scruple eCash.

### Added
- **Scruple eCash:** a small wallet inside Satori for zaps in Scruple (XSL). Create one, or import the 24 words of a wallet you have, including one from Scroop. You can use it next to your Lightning wallet, add XSL to it, send XSL out again, and share eCash as text. Scruple eCash is experimental and a mint holds the balance, so keep only what you can afford to lose.
- **Get zapped in Scruple:** turn this on and people can zap you even while you're offline. Satori collects the zaps when you open it and shows them in Notifications. If another app already set this up with a different wallet, Satori asks before replacing it.

### Changed
- **The zap sheet** has a tab for each way to pay someone: Lightning, Scruple, and Other for the rest, such as Bitcoin or Monero. It only shows the ones they take. The amount is a large number you can tap to change, and your saved amounts are one tap away. To change those, tap the pencil. Instant zaps and the button to copy someone's Lightning address are still there.
- **The wallet screen** has a tab each for Lightning and Scruple.
- Tap the balance in the zap sheet to open that wallet.
- **The last 24 hours** at the top of Notifications shows Scruple zaps on their own line, because sats and grains can't be added up.
- The side menu says Wallet and no longer shows a balance.

### Fixed
- **Saving with a signer app:** approving a change in your signer app could end in "Not saved. Couldn't load the latest version from enough relays", because Satori reconnects to your relays when you come back. It now asks them again.
- **Zapping a live stream:** the button could miss that a zap was on its way or sent, because a stream's details change all the time. It now follows the stream itself.
- **The last 24 hours** in Notifications left out sats zapped to your profile, your live streams and your private messages. They count now.
- **Home:** it could keep downloading older posts for a while after you left the app. It now stops, and carries on where it was when you come back. A relay with a lot of posts is no longer asked for the same ones on every load (#87).

### Good to know
- Scruple can't connect through Tor yet, so it's paused while Tor is on.
- You can only zap people who use a mint that's in your wallet. Satori never adds a mint by itself.
- You see the Scruple zaps you send and receive, but not the ones other people send each other.
- If none of someone's relays take your Scruple zap, Satori sends it to public ones and keeps trying theirs for a week. The zap says so in your wallet.
- Scruple zaps aren't available in private messages, private replies, zap polls or anonymous mode.

## [1.10.0] - 2026-12-24

Satori removes private details from your photos and videos before uploading them, and stops losing posts and private messages.

### Security
- Pictures and videos lose their private details before they're uploaded. Phones record where and when a photo or video was taken, and on what device. Satori used to send that along with every video, and with pictures added in group chats, in replies from Notifications, as group pictures, as custom emoji, or as your profile picture during sign-up. Pictures in posts, private messages and your profile already lost it, unless the phone couldn't read the file. If Satori can't remove the details, the file isn't uploaded and it says so. Notes a camera writes into the video picture itself aren't looked at, and WebM and MKV videos aren't cleaned yet, so they still go up as they are. Files you've already uploaded don't change.

### Changed
- Pictures and GIFs added in group chats and in replies from Notifications are now made smaller first, as in posts.
- If you've chosen media servers, uploads only go to those. Before, a file that all of them refused was sent to Primal's server. Primal is now only used when you haven't chosen any, or in anonymous mode.

### Fixed
- **Private messages you send:** a message only shows as sent once a relay has accepted it. Before, it could show as sent while Satori was still waiting to connect, and never arrive. If no relay accepts it, Satori says so and keeps the text so you can try again. This also covers files, and private replies and messages sent from Notifications ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **Private messages you receive:** if one of your DM relays was down while another answered, messages that were only on the first could be missed. Satori now keeps track of each DM relay on its own. It also asks only your DM relays for your messages, unless you haven't chosen any ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **Missing posts on Home:** Satori now connects to the relay it chose for someone before asking for their posts, instead of skipping it. It also remembers how far it got on each relay, so posts on a slow relay aren't skipped next time. When a relay cuts a long answer short, Satori asks it for the rest ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **Dropped relays:** one server error no longer removes your own relay for a day. Satori keeps trying it, less often after each failure. Relays you didn't choose that can't be reached give up their place for an hour. When a relay closes the connection politely, Satori now notices and reconnects ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **One relay for several uses:** a relay you use for posts, private messages and groups now has one connection. Before, choosing a relay for private messages when you already used it for posts could stop Satori reading posts and replies from it. Read and write changes in relay settings also apply right away ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **Relay sign-in:** Satori now waits for a relay to accept the sign-in, then asks again for whatever it had refused or left unanswered. If several relays ask you at once, each one gets its turn ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **Busy relays:** nothing is dropped any more when a relay sends faster than Satori can read, or when many requests are waiting for a relay to connect ([#28](https://github.com/Letdown2491/satori-android/issues/28)).
- **`blossom:` links:** when the servers a link names don't have the file, Satori now looks on the media servers of the people the link names, then on yours. Videos and audio behind these links now play and can be saved. If a server stops working, Satori tries another, and a saved file is checked to be the one the link names ([#85](https://github.com/Letdown2491/satori-android/issues/85)).
- Uploads work again on media servers that can't read the sign-in format the Blossom rules ask for, such as Hanami. Satori now sends the older format most servers read, and tries the other one if it's refused. Pictures still can't be uploaded to Primal's server, which refuses them for another reason.
- When an upload fails, the error includes the reason the server gave. A file too large for the phone to handle gets its own message instead of closing the app.
- An upload that's called off, for example by switching accounts, now stops straight away. A big video on a slow connection has half an hour to finish instead of five minutes.
- **Replies from Notifications:** what you typed stays until the message is sent, even if you leave the screen, so you can try again if it fails.
- **Anonymous mode:** looking for a `blossom:` file no longer asks your account's own media servers.

## [1.9.0] - 2026-12-19

Satori puts Home's post types in tabs you can swipe between, and does much less in the background.

### Changed
- Home's post types are now tabs under the header: All, Posts, Articles, Photos, Videos and Polls. They replace the small filter button, so you can see which type you're reading and switch with one tap, or by swiping the timeline left or right. Swiping left on Polls goes round to All, and on All, swiping right still opens the side menu. The tabs scroll away as you read and come back when you scroll up. Relay feeds can't be filtered yet, so they have no tabs.
- Satori does less in the background, which matters when Tor or audio keeps it running (#43). It closes idle temporary relays and stops feeds, threads and profiles from loading, keeping only DMs, notifications and group chats up to date. An edit you made just before leaving, such as a follow or a mute, still finishes. Looking for missing profiles, checking relay lists, refreshing the Community and Relay health screens, and updating the audio player's position all wait until you're back. If the network changes while Satori is in the background, it reconnects when you return, not straight away.
- The Tor notification now shows only Tor's status, not live traffic. It used to update about 35 times a minute in the background, and each update kept the phone awake (#43).

### Fixed
- Satori now knows it's in the background even when it was started with the phone locked. Before, it could keep acting as if it were on screen, playing in-app sounds and keeping every relay busy (#43).
- A `blossom:` picture now shows the copy Satori checked, as pictures found on other servers already did. Before, Satori checked one download and then showed a second one it hadn't checked, so a server could send a different picture to the screen. Each picture is also downloaded once instead of twice, and `blossom:` pictures now have the same 20 MB limit as other checked pictures. At most five of the servers a link names are tried (#83).
- Checked picture copies now use at most 200 MB of the cache. Before, only their number was limited, so large pictures could take far more. Scrolling past one also stops its download.

## [1.8.1] - 2026-12-17

Satori no longer lets spam from strangers fill your notifications.

### Fixed
- Replies, mentions, quotes, likes and reposts from people outside your network no longer fill Notifications. They wait behind one "from outside your network" row, without an unread dot or a sound, as desktop holds them back. Tap the row to see them. Zaps and group chats always show, and the Settings, Safety switch that folds these replies in threads covers this too (#63).
- The reply count under a post leaves out replies that start folded, so it matches the open thread, as on desktop (#63).

## [1.8.0] - 2026-12-16

Satori now shows attestations, loads whole conversations under photos, videos and articles, and finds pictures whose Blossom server is gone. It targets Android 17 and uses less memory in long sessions.

### Added
- Attestations (kind 31871, as Attestr and others publish them) show as cards: the status in words and a shield (Valid, Invalid, Revoked or Verifying), "Bob's claim. Satori hasn't checked it." with where Bob sits in your network (nothing for people you follow), the dates it's valid between, the post it's about, and Bob's reason. Satori checks nothing itself, and the card says so.
- Vouch for someone from a profile's ⋮ menu, with an optional reason. Later you can withdraw the vouch, or say their key was compromised, which asks you to confirm first because apps like Nevermore warn that person's followers. Each one replaces the last, so everyone who saw your vouch sees the change, and the profile shows your current word on them first. Vouches follow the draft Attestation NIP, so Attestr, Amethyst, Ditto, Feather and Nevermore read them. A vouch only counts as sent once a relay confirms it; otherwise Satori says it didn't go through.
- Settings, Interface can also use Attestr's relay, which collects attestations from public relays: profiles look there too and your vouches go there as well. It's off by default, since each profile you open would tell that relay whose attestations you're looking at.
- A profile shows what people say about that person, under the header: "2 people in your network vouch for Alice", up to three of their attestations, and the rest behind "3 more from others". It counts people, not attestations, and only appears when someone has said something. It finds attestations about the person, their profile and their recent posts, and newer versions of each, so a withdrawal that names nothing still replaces what it withdraws. It asks the relays the profile already uses.
- Attestr links and `nostr:` links to an attestation open in Satori, and Satori never opens the website. Satori keeps at most 300 attestations on your phone.
- A picture whose Blossom server is down, or has dropped the file, is looked for on the poster's other media servers (NIP-B7, #82). Satori checks that each copy is the same file before showing it, and tries at most five servers.

### Changed
- Threads under photos, videos, articles and other posts now load the whole conversation, as desktop does: comments that name the post by address, and replies that only name the comment they answer (#75). Opening a reply to a comment now shows the post it's about.
- A reply to a photo, video, article or comment is now a comment (NIP-22), as on desktop, so every app shows it in the same conversation. Replies to notes are unchanged (#75).
- Feeds show at most a 3:4 portrait of a very tall picture: its top, a fade, and how much is hidden. Tap it to see all of it. The opened post and articles show pictures whole (#71).
- Spam replies are now caught from the reply itself, as on desktop: words spelled with lookalike letters, the same message from many accounts, and one account sending the same long message again and again. The on-device spam model is gone, which makes the app about 2 MB smaller and starts it faster, and new bot accounts are caught on their first reply (#63).
- In threads and article comments, a reply from someone fewer than 10 of the people you follow also follow starts folded, below the others, as on desktop. Tap it to read it. Satori works out your network in the background from your follows' follow lists, without opening the Extended network feed, and Settings, Safety can turn it off (#63).
- Satori now targets Android 17. On Android 17, a local relay on another device asks for permission to reach your local network, and the Local tab says so if it's refused (#73).
- Satori keeps at most 15,000 posts in memory, and live stream and group chats keep their newest 500 messages, so long sessions use less memory. Your own posts and what your feed shows always stay (#41).

### Fixed
- **Comment drafts:** a saved reply to a photo, video, article or comment now goes out as a comment when you finish it, even if the post it answers isn't loaded. Before, it could go out as a plain note reply, so other apps might not show it in the conversation.
- **Signing in on a new install:** tapping Sign in on a fresh install no longer skips straight to an empty loading screen that never finishes. It now asks about Tor, then opens the sign-in page. This had been broken since 1.6.0.
- An article or attestation that names a post no longer says "Replying to", and opening one shows it rather than the thread of the post it names.
- Coming back to a live stream, from a profile or after turning the phone, now shows its chat again and keeps it updating. Before, the chat stayed empty.
- Two group messages arriving at once no longer lose one of them.
- Article comments are now checked against the article, so a relay that ignores the search can't slip in unrelated posts.

## [1.7.0] - 2026-12-11

Satori now shows its text in your language across the whole app, and feeds show one version of each edited article.

### Added
- Articles and profiles now show the "Back to top" button that threads have, while you scroll up. Tap it to jump to the top. On a profile it sits below the tabs, so it never covers them. Its label is translated, and now reads "Back to top".

### Fixed
- Satori now shows its text in your language across the whole app. Error messages, upload progress, empty screens, button labels, screen reader descriptions, notifications, repost labels, the zap receipt details, emoji categories, dates, times, file sizes and zap invoice errors were still in English. The translations are machine-made and haven't been checked by native speakers yet, so corrections are welcome.
- Browsing a single relay no longer shows posts with words or hashtags you've muted, and muting a word now clears it from a relay you're browsing too.
- An edited article no longer shows twice in your feeds, relay feeds or on a profile. Satori shows the newest version in the place the first one held, so an edit never moves what you're reading.

## [1.6.1] - 2026-12-10

Satori now recognizes Scruple payment targets, and checks payment addresses more carefully.

### Added
- Scruple (XSL) is now one of the payment target types you can pick, with its own icon. Satori checks Scruple addresses for typos, and scanning a Scruple address QR code picks the type for you. "Open in wallet" isn't offered yet, because no Android wallet handles Scruple links, but the QR code and Copy work.

### Fixed
- Satori no longer lets you publish a Bitcoin, silent payments or Scruple address from a test network, since those can't receive real coins.
- A Lightning payment target with the same address as your zap address no longer shows twice on your profile.
- Lightning no longer shows the ticker "LBTC", which belongs to Liquid Bitcoin.
- Bitcoin addresses scanned from an uppercase QR code are now saved in lowercase, as wallets show them.

## [1.6.0] - 2026-12-06

Satori for Android now looks and reads like Satori for desktop, shows reply counts, asks about Tor during setup, and runs on updated libraries.

### Added
- Satori now asks whether to use Tor when you create an account or sign in, before it connects to anything, and explains what Tor does and doesn't cover. If you choose Tor, it waits until Tor is ready. If Tor can't connect, you can try again or choose to continue without it, and Satori never falls back to a direct connection by itself. You're asked once on each phone, and people who are already signed in aren't asked.
- Reply counts are back beside the Reply button, on posts, galleries and articles. They count direct replies only, and leave out replies that are muted, likely spam or deleted, using the same rules as threads. Counts change straight away when you mute someone or turn the spam filter on or off.
- You can now start a new message with anyone, not only people you follow. Search by name, or paste an npub, nprofile, public key or NIP-05 address. Satori says when a key isn't valid or no one is found at an address.

### Fixed
- Choosing a language in Interface settings now changes it straight away, instead of after restarting the app.
- Nothing from the app is copied to a new phone during a device-to-device transfer. Android 12 and later ignored the app's no-backup setting for transfers, and the database holds decrypted messages.
- Counts read correctly for 1 in every language, such as "Published to 1 relay" and "1 hidden reply".
- Adding a relay in Relay settings could do nothing at all. Satori now says why an address can't be added, adds wss:// when it's missing, and keeps what you typed. A relay that's already in the list no longer starts unpublished changes.
- Unpublished changes to a relay list could hide your published list, even after a restart, with no way out. Relay settings now say when there are unpublished changes, and Discard changes shows the published list again.
- Picking a large file, or one stored in the cloud, to upload could freeze the app while it was read. Files are now read in the background everywhere you can upload. Failed uploads in group chats, group pictures, custom emoji and replies from Notifications now say why, instead of doing nothing.
- Group chats with more than 200 saved messages showed their oldest messages after a restart instead of their newest. Satori now loads the newest 200 and keeps up to 1,000 for each group on your phone. New group messages could also fail to save when a relay sent older ones again, and a message read or changed twice in quick succession could stop a batch of direct messages from being saved.
- A repost cancelled before it started, for example by switching accounts right after tapping Repost, could leave that post unable to be reposted until the app restarted.

### Security

- Relay addresses from posts, links and other people's relay lists can no longer make Satori connect over plain `ws://`. Only your own local relay can use it.
- Satori now checks that wallet replies and the wallet's info event are signed by your wallet, and keeps NIP-44 once your wallet offers it, so a relay can't fake a reply or force weaker encryption.
- Turning Tor on or off now stops every request already prepared, so none can go out directly during the switch.
- Only Satori, the system and apps you've allowed to control media can connect to Satori's media player.

### Changed
- On Home, the post type filter now sits beside the feed picker in the middle of the header, so what you're reading is in one place and your avatar is alone on the left. On relay feeds the filter is greyed out instead of disappearing.
- The post menu follows the shared design: Copy text, Copy post ID, Copy link, Share and Copy JSON come first, then Mute thread, Mute author and Follow. Add to list stays under the post.
- Replies in feeds say "Replying to Alice and 2 others", without the arrow or a line from the parent post. Reply notifications say "On your post" or "On Alice's post".
- The smallest labels are 12sp instead of 11sp, and the live badge uses the shared live green.
- Labels now use sentence case, notes are called posts, and Log in and Logout are now Sign in and Sign out, matching Satori for desktop. The onboarding progress and the social graph's error messages are now translated.
- Updated the libraries the app is built with, including Tor 0.4.9, OkHttp 5, Media3, CameraX and Compose. The app now targets Android 16.
- Accounts signed in with only a public key no longer show buttons they can't use. New post, Messages, Drafts, the buttons under posts, Follow, and the post menu's mute, list, pin and delete items are hidden. Anything that still needs a signature now says the account can only browse, instead of doing nothing or saying "Not logged in". Anon mode has its own key, so it isn't affected.
- The side menu, opened from your avatar on Home, now matches Satori for desktop: Profile, Bookmarks, Lists, Drafts, Wallet and Relays, then Settings, Switch account, Tor and Sign out. Feeds, Search and Messages left the menu, since they're already in the bottom bar, and Bookmarks no longer hides inside Lists.
- Long posts show about 12 lines, fading out, with a Show more button that opens them in place. Their pictures, videos, link previews and quotes still show below the text. Before, only posts without media were shortened, and only once they filled most of the screen. The post you open in a thread always shows in full.
- Settings is now its own screen instead of a long list that expanded in the menu. It's grouped as Account, Feed, Relays, Wallet, Appearance and About, and the app's version is under About.

## [1.5.2] - 2026-12-03

Notifications are back after a restart, and Satori now catches more spam on your phone, including from brand-new accounts.

### Fixed
- After the app restarted, Notifications could show only the newest few items and miss most of the last day's likes, replies and reposts. Since 1.5.0, Satori asked relays only for notifications newer than the last one it had seen, but reloaded few of the older ones from the phone. The first request after a restart now fetches your recent notifications again, and later ones still ask only for what's new.
- Follow and Unfollow seemed to do nothing for a few seconds, because the button only changed once the new follow list was published. It now changes as soon as you tap it, and goes back if saving fails.

### Added
- The spam filter now catches notes that disguise words with lookalike letters from other alphabets, such as "Free ЅΟL" written with Cyrillic and Greek letters. Text written in other languages isn't affected.
- The spam filter also catches the same message sent from three or more accounts, even when each copy has a different link code or a few changed letters.
- Both checks work from a single note, so they catch brand-new spam accounts. They cover notifications, thread replies, hashtag feeds and search, for people you don't follow.

### Changed
- Muted words now also match words spelled with lookalike letters. A muted single word only matches whole words, so muting "sol" no longer hides "solution". Muted phrases still match anywhere in a note.

## [1.5.1] - 2026-12-02

### Fixed
- After signing in, the Follows feed could stay empty and relay settings could show Satori's default relays until the app was restarted. The same could happen after adding or switching accounts, with some screens still using the previous account. This came from a change in 1.5.0 that kept the signed-in account in memory, which has been undone.

## [1.5.0] - 2026-12-02

A performance release. Satori uses far less data and battery while it's open, and much less CPU when you come back to it.

### Fixed
- Satori used far too much data and battery while open. Every 3 minutes, and after every reconnect, it downloaded your whole message history, your last 300 notifications and an hour of live chat again. It now asks only for what's new. In a test on one phone, data used while idle on Home fell by about 83%, from about 325 MB an hour to about 55 MB.
- Loading reply, like and zap counts opened connections to hundreds of relays, then kept closing and reopening them. It now uses relays that are already open, plus at most 10 more.
- Quoted notes could stay on "Loading note..." until the app was reopened. Satori now waits for every relay it asked, including the one the quote points to, and tries once more after 30 seconds.
- Coming back to Satori after a short break used several cores for a few seconds. The CPU used in the first 30 seconds fell from 23 to 35 seconds to 4 to 6 in a test on one phone.

### Changed
- Loading notifications and checking replies for spam do less work: the notification list is rebuilt less often during large loads and no longer holds up new notifications, spam checks find an author's notes without scanning every saved post, and the signed-in account's public key is kept in memory instead of being decrypted for each event. This was undone in 1.5.1.

## [1.4.0] - 2026-12-01

### Removed
- The For You feed. It showed the same posts as Extended, plus a one-time fetch of posts with hashtags you follow. Use the Hashtags feed for those. A saved For You feed now opens as Follows.

### Changed
- Follows is now the default Home feed. In anonymous mode, until you follow someone, it shows posts from everyone.
- Repost and Quote are back in one menu under the Repost button, so each post has five buttons instead of six. If you've already reposted a post, the menu offers Undo repost.

### Security
- Lightning invoices are checked before they're paid, including their amount and expiry.
- Reposted posts and zap receipts are checked before they're shown, so they can't claim to come from someone else.
- Posts and messages can no longer make Satori load addresses on your own network or over plain HTTP, and pictures in DMs wait until you tap them. Images and link previews from HTTP or local addresses no longer load.
- Satori limits how much data it reads from relays' and websites' servers.
- The private key screen is hidden from screenshots and the recent apps view.
- Anonymous mode never sends your account's public key to relays, even in requests that were already queued.
- The DM debug window is gone, and the copies of messages it saved are cleared.
- Only the diagnostic log can be shared from Satori's files.
- Decrypted pictures from DMs are cleared from memory when you switch accounts.

### Fixed
- Adding another account no longer restarts the current one, and the new account's requests start when setup finishes. Group chats now work for a new account without a restart.
- Switching accounts or using anonymous mode no longer forgets which posts you deleted.
- Opening a `nostr:` link while Satori is open no longer starts a second copy of the app.
- Repost and Quote now work on the Bookmarks and bookmark set screens.
- Reposts, undoing a repost, reactions, deletions and poll votes now show a message when the signer declines or can't be reached, or when no relay is connected. Before, nothing happened.
- Lightning address lookups and invoices give up after 30 seconds instead of waiting forever.
- Following someone for the first time now asks before creating a follow list on every screen, not just the feed.
- If another app already made the same change to a list, Satori now shows the up-to-date list instead of an older copy.
- After signing in, Back on the feed no longer returns to the start screen, and Back closes the side menu first.

## [1.3.0] - 2026-11-30

The first version since Satori took over from Dark Wisp.

### Removed
- Built-in Spark wallet (Breez SDK), including its automatic setup during onboarding. Wallets now connect through NWC only. **Before updating, move any Spark funds or save the recovery phrase**: this version cannot open a Spark wallet.
- Post translation and all Google ML Kit libraries.
- Fiat conversion. The app no longer contacts CoinGecko when it starts, new accounts no longer default to US dollars, and amounts are always shown in sats.
- CLINK offers (`noffer1`) in the wallet, profiles and posts. Lightning addresses and invoices are unaffected.
- Sending crash reports to the original Wisp developer. Crash logs stay on the phone, and the crash dialog can copy them.
- The original developer's relays (`relay.wisp.talk` and `news.utxo.one`), their account and the News section from onboarding. Group chats still use `chat.wisp.talk` as their default relay.
- Everything that used `nostrarchives.com`: Trending feeds and trending posts in For You, live user counts, post scheduling, its indexer relay, and sorting profiles by likes, reposts, zaps or replies. A saved Trending feed opens as For You. **Before updating, cancel any scheduled posts you don't want published**: this version cannot show or cancel them. Drafts are unaffected.

- Signing in with a private key (`nsec`). Use a signer app or a bunker link instead. Accounts already signed in this way still work, and you can still create new ones. **If you log out, you can't sign in again with your `nsec`, so first back it up and add it to a signer app or bunker.**
- The online count on Home.
- A hidden test crash in the side menu.

### Added
- Sign in with a remote signer by pasting its `bunker://` link (NIP-46). Satori tells the signer its name, website and icon, switches relays when the signer asks, and can open its approval page after checking with you. Logging out ends the connection.
- Articles now have their own option in the Home feed filter.
- Support for NIP-44 messages of 64 KB or more, up to 1 MB. Relays may have lower limits.

### Changed
- The Home feed filter is now a dropdown: Everything, Notes, Articles, Photos, Videos and Polls. Photos and videos are now separate. Notes includes quotes and reposted notes, but no longer includes articles. Articles, Photos, Videos and Polls also load older posts when you choose them. The filter is hidden on relay feeds, where it never worked.
- Going back during the undo countdown now stops the post and keeps your text. Go back again to leave. If a post fails after you leave the page, you'll see a message.
- Renamed the app to Satori, with the same icon as Satori for desktop. The launch, sign-in and other app screens use it too. Posts, zaps and wallet backups now use `Satori` as the client name. The new tagline is "Nostr, with clarity."
- Redesigned the app to match Satori for desktop:
  - The new Satori theme, with light and dark colors, is now the default. Themes and accent colors you've already chosen are kept, and the other themes are still available.
  - Text uses Inter, and article titles use Source Serif 4. Both fonts come with the app, so nothing is downloaded.
  - The bottom tabs and post buttons have new icons. Zaps use a bolt unless you chose the Bitcoin icon.
  - The bottom tabs are now Home, Search, Notifications and Messages, with a New post button in the center. It replaces the floating button on Home, always starts a new post, and the tabs are hidden while you write.
  - Wallet has moved from the bottom tabs to the side menu, including for watch-only accounts. It's hidden there in anonymous mode.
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
- Wallet now opens on its main page and has a back button there. The phone's Back button goes back through Wallet's pages before leaving it.
- Starting a new post while another is publishing no longer erases your text, changes its settings or closes the wrong screen.
- With proof of work on, a quick reply from Notifications no longer cancels a post that's still being worked on. Posts now wait their turn, and Cancel only stops the one in progress.
- Group chats now load after you add an account by creating a new one. Before, you had to restart the app.
- Drafts no longer show the previous account's drafts after you switch accounts.
- With one filter selected, loading older posts no longer makes other filters skip posts.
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
- Your connected wallet is disconnected in anonymous mode, so it can't be used for zaps or invoices. Wallet services could see those payments before.
- Anonymous mode now uses its temporary key, instead of your account's, for requests such as feeds, DMs, notifications, groups and profiles. It uses default relays and doesn't use your saved media servers. Relays, Media servers and Payment addresses are hidden because they could publish your account's settings under the temporary key.
- Switching accounts now stops posts, private replies, and messages and reactions sent from Notifications. It also stops profile, relay and media server saves, and draft changes. Nothing that's still waiting for a signer is sent or added to the next account.
- Private replies and reactions are no longer saved in storage shared by all your accounts. Ones saved by older versions are ignored. They load again from your relays.
- DMs are refused if the sender named inside isn't the one who sealed them.
- Pressing Back during new account setup now asks first, and only removes that account. It used to erase every saved account and key.
- Pasting an `nsec` on the sign-in page is now blocked, as it is elsewhere in the app.
- The log out message and Keys page now explain how to keep access to an account whose key is saved on the phone. Accounts that use a signer or are read-only no longer get the log out warning about backing up a key.
- If a bunker can't be reached or doesn't reply, encrypted DMs stay in the queue until you open your DMs again.
- Signing in with a signer app, bunker or npub now asks before deleting that account's saved private key, and lets you copy the key first.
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
