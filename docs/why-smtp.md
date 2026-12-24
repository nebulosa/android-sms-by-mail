# Why no Gmail button and no Play Store

The code for a "send with my Google account" button was written, and it worked against a test server.
To let people use it, Google asks for:

- [a home page on a domain you have proved is yours, a privacy policy on that same domain, a written
  reason for the permission and a video of the app using it](https://support.google.com/cloud/answer/13464321);
- until all that is approved, [a warning screen and at most 100 users in the life of the
  project](https://support.google.com/cloud/answer/15549945), or a testing mode where the permission of
  each user ends after 7 days.

Google Play asks for:

- [12 people testing the app for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465),
  for personal accounts created since November 13, 2023;
- [a declaration to be allowed to receive SMS](https://support.google.com/googleplay/android-developer/answer/10208820),
  which is for the phone's messaging app. The rest need an exception, granted or not in a review.

Each of these has its reasons. Together they are out of proportion for a small free app that sends your
own messages to yourself. So: SMTP, and an APK. Whoever wants to do the paperwork is welcome to fork it.
