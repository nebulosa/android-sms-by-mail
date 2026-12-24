# Design

## Which SIM

What an app without special privileges can read on Android 15, with `READ_PHONE_STATE`:

| Value | Readable | Use here |
|---|---|---|
| Subscription id | yes, also in the SMS broadcast | **the identity of the SIM** |
| Carrier code (MCC+MNC) | yes | second check |
| Name, carrier name, slot | yes | shown to people, never used to decide |
| ICC id, EID, card id | no: empty since Android 10 ([SubscriptionInfo]) | |
| Own phone number | with another permission, and often empty | not requested |

The system keeps a table of every SIM it has seen, with the ICC id as key, and gives each one a
subscription id (`SubscriptionManagerService.updateSubscription` in AOSP 15). So:

- **SIM taken out:** its id is no longer active. Its rule stays, asleep; the screen says so.
- **Another SIM in the same slot:** new ICC id, new subscription id, no rule. Nothing is
  forwarded, and the screen, a notification and the counters say so.
- **The first SIM back, in any slot:** the same row, the same id. It works again by itself.
- **Factory reset, another phone:** the app and its rules are gone too. It has no backup.
- **The phone's telephony storage erased** ("clear data" on a system app): the ids start again
  from 1 while the rules stay, so an old rule could meet a different SIM. That is what the
  carrier code is for: a rule made for another carrier does not match. Two SIMs of the *same*
  carrier cannot be told apart after that; assign them again.

An SMS whose subscription id is missing is treated as coming from an unassigned SIM. A message of
an unassigned SIM is counted and nothing of it is stored, so assigning the SIM later does not
forward what came before. A message already queued keeps the addresses it had when it arrived.

## Life of a message

1. The system starts the app with `SMS_RECEIVED`, one of the broadcasts a manifest receiver may
   still get. All the parts of a long SMS come in one broadcast.
2. The receiver writes one file (temporary file, fsync, rename, fsync of the folder) and returns.
3. A pass sends everything that is due over one connection. After each accepted mail the file is
   rewritten before the next one starts. When every address has it, the text is erased; the rest
   stays for 7 days, as history and to recognise a repeated broadcast.
4. A failed connection waits 30 s, 1, 2, 5, 10, 20, then 30 min. A mail the server refuses waits
   on its own, up to 6 h, and holds back no other. Nothing is ever given up.

Until the phone is unlocked after a reboot, Android itself holds incoming SMS and announces them
afterwards.

**The one possible duplicate.** If the connection dies between the end of a mail and the server's
answer, nobody can know whether it was taken. The app sends it again: a repeat is better than a
loss. The `Message-ID` is the same, which lets some receivers drop the copy, but Amazon SES
replaces that header with its own.

**What the phone did not tell.** `Missed` compares the inbox with what came, by SIM, sender and time.
The query names the SIMs that are on, and a text is read only when its message is missing. A SIM
counts from the moment it was switched on: nothing older is sent, nor what came while it was off. What
came in the last 30 seconds is left for the next look. After a long time off it goes back to the last
look, 14 days at most; older ones are counted and the screen says how many. A message found this way
goes to the addresses of its own SIM, and its mail says "SENT LATE", with the hour it really came: an
old code must not look new. If the broadcast comes after all, it is recognised.

**The possible losses.** SMS that arrive while the app is stopped, if it may not look in the inbox,
or when the disk is full. They are still in the phone's messaging app.

## Screens

`Setup` decides which question of the first run is next, from what is already answered, so the app
can be closed in the middle. `Health` decides the strip on top of the list: what stops everything
comes before what only delays it, and red means that a person is needed. Both are plain Java, with
tests.

- Green is earned, by each SIM on its own: an SMS of it reached the app with none of its screens open.
  Until then the strip says that it is not checked, and when one had to be found in the inbox it says
  that the phone stopped the app. It names the SIM, so one that works does not hide one that does not.
- The managers of makers that are known are offered with a button. The app sees that one is there, not
  how it is set, and says so. Nothing depends on it.
- No screen is ever offered to a password manager, neither what is typed (`Field`) nor what is
  chosen (`Unfilled`): the phone is often someone else's.
- The list shows who wrote, where it went and when. It never shows what the message said.
- Off means that nothing of a SIM leaves the phone. Switched on, it asks for whom, with the known
  addresses on offer. If it guessed, switching a SIM off and on could send its codes to someone else.
- The mail server is tried before it is saved: connection, certificate, user, password and sender,
  without sending anything. It can be saved untried, for a server that is down today.
- The name is in `res/values/brand.xml` and the icon in `res/drawable/ic_launcher_*.xml`, and nowhere
  else. The texts say `{app}`.
- A text that is missing in one language, or left in the other one, fails a test.

- `Trouble` puts what is wrong into words, once for the strip and once for the notification. It is
  said on the phone only: the app sends a mail for an SMS, or for the test someone asks for, and for
  nothing else.

## What keeps it running

Android starts an app for an SMS even when no process of it is alive. Some makers add a manager of
their own that does not let it: MediaTek's DuraSpeed writes "suppress to start process of
staticReceiver" and drops the broadcast, battery exemption or not. No app can see or change that. So
the app does not count on being started:

1. **It stays alive.** `KeepService` is a foreground service of the type `remoteMessaging`, which has
   no time limit and may start at boot. It listens for the SMS itself, holds no lock on the processor
   and does nothing in between. MediaTek's manager refuses the receiver of the manifest even while the
   process lives, so nothing depends on that one: the service has a receiver of its own and also
   watches the inbox, and either is enough. Told by both, a message is still sent once.
2. **It comes back.** Every row below starts it again.
3. **It compares.** Each pass looks at the phone's inbox, if the person allowed it, and sends what
   the app was never told about.

| Trigger | Why |
|---|---|
| The SMS itself | Starts the app where the maker lets it. The mail goes out right there, with the seconds of network that come with the broadcast |
| Android, for a sticky service | Restarts it after a kill |
| Job on the inbox | Android's own scheduler watches it and starts the app some seconds after an SMS was written down |
| Send job, expedited, with network | Starts when there is network; also runs in Doze |
| Alarm, every 5 minutes at most (15 without the battery exemption) | The time of a retry; also in Doze. The one thing that passes when MediaTek's manager refuses the rest, so it is set before anything else |
| Second alarm, half a minute ahead | Only where that manager is, with the battery exemption and a SIM on. The service puts it off every 20 seconds while it lives, so it rings only when the process was ended, by a phone short of memory for one: back in 10 to 30 seconds with the screen on. It never wakes a phone, and Android holds such alarms back while the screen is off: there the other one may come first. After a crash it is taken away |
| Hourly job | In case the alarms were lost |
| Boot and update receiver | Alarms do not survive a restart |

**Before the first unlock.** After a restart Android opens none of the app's files until someone
unlocks the phone, and announces no SMS: it keeps them in the table `sms/raw`, which an app with
leave to read SMS can see. It is not a documented interface, so a maker can close it. If the person
switches "Send before the PIN" on, the app looks at it every ten seconds until the unlock, asking
only for the SIMs that are on. What sending needs (server, SIMs, addresses, the names of the messages
it already handled) is copied to the storage that needs no PIN, sealed with the same Keystore key as
the settings; that key never needed the PIN. A text is never written there. After the unlock
Android announces the same messages with the same bytes, so they are known by name and not sent
again. Switching it off wipes the copy. It is off by default because it moves the guard of the mail
password from the PIN to the chip.

With it off nothing of the app runs before the unlock, so there is one gap. Android hands over the
messages that waited, once, and forgets them. If the phone refuses to tell the app just then, the app
finds them in the inbox; but if the messaging app is killed before it wrote one down (seen on a slow
emulator), that one is nowhere. Closing it would need a service before the unlock for everybody who
said no to exactly that.

**What remains impossible.** When a maker kills the process and closes every one of these doors, or
someone force-stops the app, nothing of it runs until it is opened or, unless it was force-stopped,
the phone restarts. What came meanwhile is then sent late, not lost, if the app may look in the
inbox. Without that permission it is lost for the app, and nothing can tell.

**Apps nobody opens.** Android sorts apps by use. For one in the last group it runs no
jobs at all (seen on Android 15). An SMS still goes out then, because that needs no job, but a retry
could wait for long. The battery exemption takes the app out of that sorting, so the screen insists on it. It also
points to "pause app activity if unused", which takes permissions away from such apps.

## Permissions

| Permission | For |
|---|---|
| `RECEIVE_SMS` | The messages as they come |
| `READ_SMS` | Only after a yes to its own question: finding in the inbox what the phone did not tell. Android asks nothing more once SMS are allowed, so that question is the choice. It could read every SMS of the phone; the app asks for the ones of the SIMs that are on, from when they were switched on |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_REMOTE_MESSAGING` | Staying alive |
| `POST_NOTIFICATIONS` | Saying on the phone that something is wrong. Without it the screen still does |
| `READ_PHONE_STATE` | Which SIMs are in the phone and their carrier. Without it a SIM is only a number: nobody could tell which one they are assigning, and the carrier check would be blind |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asking for that exemption with one tap |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Sending, and waiting for a network |
| `RECEIVE_BOOT_COMPLETED` | Going on after a reboot |

`targetSdk` is 36 and stays there. On Android 17, apps that target 37 get SMS with a one-time code three
hours late. Codes in the WebOTP or SMS Retriever format are held back for every app on Android 17,
whatever it targets ([behavior changes]); nothing here can avoid that if the phone is updated.

## RCS and MMS

**RCS** messages belong to the messaging app, and Android announces none of them. Google Messages, though,
keeps a copy of each one in Android's own message store, among the MMS, with its SIM and its sender. An app
with `READ_SMS` can read it there. It is not a documented interface: it was found on a phone, and a version
of that app can end it. Other messaging apps may keep theirs elsewhere.

- `Chats` finds the ones that came in since the app first looked, and never an older one. Each has the name
  the network gave it, so one that changes or is written down again is still the same.
- The service is told of changes in the store; the alarms that are there anyway catch what it was not told.
- A row is written before its text, which Android does not tell of. It is looked for again for half a minute, then
  at each alarm, and given up after ten minutes; the others go on meanwhile.
- Only text is sent. A picture or a card gets one line that says so.
- A message that comes both as RCS and as SMS within ten minutes is sent once.
- Android shows its list of blocked numbers to no app of this kind. `rcs.blocked` in the settings has the
  exact senders to leave out: see [setup.md](setup.md#for-someone-else).
- Before the first unlock there is no RCS: the messaging app itself waits for it.

Notifications would be the other way in, and cannot be made right: they do not say the SIM, Android 15 hides
the codes in them ([OTP redaction]), and a muted chat gives none.

**MMS** are not forwarded. It is feasible but not built. The broadcast only carries a download address. The messaging app
downloads the content into the system's storage, where an app with `READ_SMS` can read it, SIM
included. It would need that permission, watching that storage, and mails with attachments.

## Sending

`SmtpTransport` speaks to any server, with TLS from the first byte or STARTTLS. It checks the
certificate against the system's authorities and against the server's name before the password goes
out, and no setting weakens that. A user or password the server refuses for good is told apart from
a server that is down: the first needs a person, and the strip is red. `Transport` is the seam for
another way to send. Why there is no Google account button is in [why-smtp.md](why-smtp.md).

**Would an HTTPS endpoint with a send-only token be better?** Yes as a design, if a server is
already being run:

| | SMTP | Own HTTPS endpoint |
|---|---|---|
| A stolen phone can | send mail as that account | post to the fixed recipients |
| Exact duplicates | cannot be ruled out | dropped by message id |
| Knows a dead phone | no, a person notices the missing mail | yes, it can raise the alarm |
| Costs | nothing to run | a service to write, run and watch, that sees every code |

A credential of its own, limited to one sender and to these recipients, closes most of the first
row. With Amazon SES that is an IAM user whose policy allows `ses:SendRawEmail` with conditions on
`ses:FromAddress` and `ses:Recipients` ([SES policies]). So no server is needed today; the last two rows are the reason to add one
later, and it would be a second `Transport`.

[SubscriptionInfo]: https://developer.android.com/reference/android/telephony/SubscriptionInfo#getIccId()
[behavior changes]: https://developer.android.com/about/versions/17/behavior-changes-all#sms-otp-all-apps
[OTP redaction]: https://developer.android.com/about/versions/15/behavior-changes-all
[SES policies]: https://docs.aws.amazon.com/ses/latest/dg/control-user-access.html
