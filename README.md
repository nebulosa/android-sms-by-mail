<div align="center">

<img src="docs/images/icon.svg" width="112" alt="The icon of SMS by Mail: a red backpack with a message on it">

# SMS by Mail

**Your SMS, in your inbox.**<br>
An Android app that forwards the SIMs you choose, through your own mail server.

[Download](https://github.com/nebulosa/android-sms-by-mail/releases/latest) ·
[Set up](docs/setup.md) ·
[Privacy](docs/privacy.md) ·
[Design](docs/design.md)

<p><picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.webp">
  <img src="docs/images/hero-light.webp" width="760" alt="Three screens: the list of SMS sent today under a green strip that says everything works, the two SIMs with one switched on, and the mail that arrives">
</picture></p>

</div>

> [!CAUTION]
> **If someone else asked you to install this, do not.** Whoever gets your SMS can use your codes to
> enter your accounts. Use it on your own phone, or with the permission of everyone whose SIM is in it.

The SIM you need is often in a phone you do not have with you: in a drawer, or in another country.
SMS by Mail sends what arrives there to your mail. There is no server of ours in between, no account,
no ads and no analytics.

## Features

- **You choose the SIM.** The others are never forwarded, even if you swap slots.
- **Nothing is lost in silence.** Each SMS is saved first, and tried again until your server takes it.
- **It keeps running.** It comes back after a restart, and on phones that like to stop apps.
- **It tells you when something is wrong.** The strip turns green only after a real SMS got through.
- **Private by design.** Always over TLS. The text is erased from the phone once it is sent.
- **English and Spanish**, light and dark.

## Install

You need Android 14 or newer, and a mail account that can send through SMTP.

1. On the phone, download `sms-by-mail.apk` from the
   [latest release](https://github.com/nebulosa/android-sms-by-mail/releases/latest) and open it.
2. Allow the install when Android asks. Play Protect may warn that the app can read SMS. It is right
   to ask: go on only if you are the one who wants it.
3. Android blocks the SMS permission for apps installed from a file. To lift that, open **App info**,
   tap the three dots, then **Allow restricted settings**. The app shows you the way.

<details>
<summary>Check the signature first</summary>

On a computer with the Android SDK:

```sh
apksigner verify --print-certs sms-by-mail.apk
```

The SHA-256 of the certificate must be
`d924cb1d34a56b08b79750a200a58d0ff46d41c89c0ed95805d5e6685f7ab1e6`.

</details>

## First use

Open the app and follow its five steps: permissions, mail server, SIMs, a test mail and a real SMS.
Many mail services want a separate password for apps, so have that one ready.

Setting it up for someone else, or from a computer? See the [setup guide](docs/setup.md).

## Good to know

- RCS chats of Google Messages go too; MMS [do not](docs/design.md#rcs-and-mms).
- After a restart, SMS go out once the phone is unlocked. [You can change that](docs/setup.md#after-a-restart).
- If you force-stop the app, it stays stopped until you open it again.
- It is not on Google Play, and has no Gmail button. [Here is why](docs/why-smtp.md).

## Build

No Gradle, only Docker and a key of your own. The [build guide](docs/build.md) covers the key and the tests.

```sh
app/release.sh
```

## License

[WTFPL](LICENSE), version 2: do what you want with it.
