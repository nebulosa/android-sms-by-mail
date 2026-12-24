# What it does with your messages

- **It reads the SMS that arrive.** If you say yes, it also looks in the inbox for one that the phone
  did not tell it about, and for RCS chats. It asks only for the SIMs that are on, and only from when you switched them on.
- **A SIM that is on:** its SMS go by mail, over TLS, through your server to your addresses, and to
  nobody else.
- **A SIM that is off:** the app keeps only that something came. Nothing of the message is stored.
- **On the phone:** a message stays until it is sent. Then its text is erased. Who wrote, where it went
  and when stay for 7 days.
- **The settings are encrypted** with a key held by the Android Keystore. The mail password is never
  shown again.
- **The log** holds no texts, senders or passwords.
- **Android's backups** get nothing.
- **Uninstalling** erases it all.

The app sends a mail for an SMS or an RCS chat, or for a test you ask for, and for nothing else.

What each permission is for is in [design.md](design.md#permissions).
