# Set up

## On the phone

The app asks five things: the permissions, the mail server, the SIMs, whether the test mail came, and a
real SMS.

The server is tried before it is saved. The app says what is wrong: the name, the port, the certificate,
the password or the sender. The user and the sender are apart because many services have users that are
not an address.

| Before the steps | Step 2: the mail server |
|---|---|
| <img src="screenshots/before-you-start.webp" width="260" alt="What the app does with the SMS, and a warning if someone asked you to install it"> | <img src="screenshots/server.webp" width="260" alt="The form of the mail server: name, security, port, user, password and sender"> |

## For someone else

Send them this text. They copy it and tap **Paste all**. What is not in it stays as it was.

```
smtp.host=mail.example.com
smtp.port=465
smtp.security=tls
smtp.user=...
smtp.password=...
from=courier@example.com
contacts=one@example.com,two@example.com
mail.subject=SMS from {sender} - {date}
```

- `smtp.security` is `tls` (465) or `starttls` (587). There is no unencrypted option.
- `contacts` are the addresses offered for a SIM. They and the subject are optional.
- `rcs.blocked=12345,ads@example.com`, if you add it, names senders whose RCS chats are not forwarded. Blocked
  SMS never reach the app.
- The clipboard is emptied once the password is saved.

## From a computer

For a phone whose screen nobody can touch. Only `adb` gets in. The password goes through a pipe, so it is
in no command line, and no answer has it.

```sh
adb shell dumpsys activity service io.nebulosa.smsbymail      # how it is doing, nothing private
adb shell content write --uri content://io.nebulosa.smsbymail/settings < settings.txt
app() { adb shell "content call --uri content://io.nebulosa.smsbymail $*"; }
app --method server                                           # does the server take them?
app --method sim --arg "'1 on me@example.com'"                # the SIM in slot 1; or '1 off'
app --method sims                                             # which are on
app --method agree                                            # on a new phone: nothing goes out before
```

## After a restart

Android keeps the SMS until someone unlocks the phone, and they go out then. In rare cases one that waited
can be lost: when the phone does not tell the app, and the phone's own messaging app fails too.

**Send before the PIN**, in the settings and off by default, sends them without waiting and covers that.
The price is that the mail password is then guarded by the phone's chip and not by the PIN. More in
[design.md](design.md#what-keeps-it-running).

## Updates

A newer build installs over the old one and keeps the settings and the queue. Android refuses an update
signed by anyone else.
