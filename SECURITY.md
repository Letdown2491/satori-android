# Security Policy

## Reporting a vulnerability

Please report it privately, not in a public issue: open the Security tab of this repository, go to Advisories and choose **Report a vulnerability**. Include the Satori version, your Android version and phone, and the shortest steps that show the problem. You should hear back within a few days.

Never include your own private key, wallet words or connection secrets. A throwaway account is enough to show a problem.

## In scope

- **Keys and signing:** leaks of a private key, a bunker connection or its secret, or getting Satori to sign something the user didn't ask for.
- **Wallets and zaps:** anything that loses, steals or hides money in the Scruple wallet or a zap, or leaks its 24 words, eCash tokens or the Lightning (NWC) connection.
- **Private messages:** leaks of decrypted messages or group data.
- **Tor:** traffic that goes around Tor while it's on.
- **Content from others:** posts, links, media or relay data that can run code, reach private addresses or send the user's data somewhere.

## Out of scope

- Problems in relays, mints, wallets or signer apps themselves. Please report those to the people who make them.
- Attacks that need a rooted phone, or one that's already unlocked in someone else's hands.
