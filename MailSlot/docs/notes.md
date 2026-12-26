# Notes

## Angus Mail (checked 2026-12-25)
- `org.eclipse.angus:angus-mail:2.0.5` is the newest stable version (2.1.0-M1 is a preview). Android API 19 and up. The jar is 501 KB.
- License: EPL 2.0, or GPL 2 with the Classpath exception. No SASL on Android.
- Exclude `META-INF/LICENSE.md` and `META-INF/NOTICE.md` in `packaging`, as Angus's Android page picks one of each.
- https://eclipse-ee4j.github.io/angus-mail/Android, https://repo1.maven.org/maven2/org/eclipse/angus/angus-mail/

R8 removes classes that Angus loads by name ("NoSuchProviderException: imap"). These rules work on the phone:
```
# Angus Mail finds these by name at run time, so R8 can't see that they are used.
-keep class org.eclipse.angus.mail.imap.IMAPStore { <init>(...); }
-keep class org.eclipse.angus.mail.imap.IMAPSSLStore { <init>(...); }
-keep class org.eclipse.angus.mail.imap.IMAPProvider { <init>(); }
-keep class org.eclipse.angus.mail.imap.IMAPSSLProvider { <init>(); }
-keep class org.eclipse.angus.mail.smtp.SMTPTransport { <init>(...); }
-keep class org.eclipse.angus.mail.smtp.SMTPSSLTransport { <init>(...); }
-keep class org.eclipse.angus.mail.smtp.SMTPProvider { <init>(); }
-keep class org.eclipse.angus.mail.smtp.SMTPSSLProvider { <init>(); }
-keep class org.eclipse.angus.mail.util.MailStreamProvider { <init>(); }
-keep class org.eclipse.angus.mail.handlers.** { <init>(); }
-keep class org.eclipse.angus.activation.*ProviderImpl { <init>(); }
-dontwarn java.awt.**
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.callback.**
```

**Angus does not check the server's name on Android.** `ssl.checkserveridentity` asks for "LDAPS", which Android ignores, so any valid
certificate passes. Set `mail.<protocol>.ssl.hostnameverifier` to a verifier that uses HttpsURLConnection's (Server.kt), for smtps too.

**Sending** (SMTPTransport, read in the source of 2.0.5): the final "." goes out only after the whole message was written. So a failure
before the end of writeTo surely means not sent; after it, only an answer from 400 to 599 does, and anything else means "maybe".

Angus reads its `mail.mime.*` switches once, when its classes are first used: call beForgiving() before anything else.

An empty address in a header (`From: <>`) makes Angus lose the whole header summary; Server.kt then reads the raw header.
Asking `store.isConnected` while a folder is open makes a second connection.

**Searching:** don't use Folder.search. When a server refuses, Angus downloads the whole folder and searches it itself (Server.find uses
doCommand). Ask one simple
question at a time: Yahoo answers "OR FROM x SUBJECT x" with every message that has any of the words anywhere. BODY also matches the hidden HTML code at both Gmail and Yahoo, so nearly every newsletter has "mail" and "slot" in it.

## Gmail (checked 2026-12-25)
- App passwords: https://myaccount.google.com/apppasswords. Needs 2-Step Verification. Missing with security keys only, work or school
  accounts, Advanced Protection. Changing the Google password cancels them. Shown only once.
  https://support.google.com/accounts/answer/185833
- IMAP is always on since January 2025. https://support.google.com/mail/answer/7126229
- Mail sent over SMTP is copied to Sent by the server: don't save a copy. Mail moved to Trash is deleted for good after 30 days.
  https://support.google.com/mail/answer/78892

## Yahoo (checked 2026-12-25)
- imap.mail.yahoo.com 993, smtp.mail.yahoo.com 465, both SSL. https://help.yahoo.com/kb/SLN4075.html
- App passwords: Account Security > External connections. Not available for all accounts; use a browser signed in to Yahoo for several days,
  not incognito. Changing the Yahoo password does NOT cancel them. https://help.yahoo.com/kb/SLN15241.html
- Sent mail is saved by the server. Not in Yahoo's help; reported by users and by the Mailspring developers.
  https://github.com/Foundry376/Mailspring-Sync/pull/150

## Files (checked 2026-12-25)
- Gmail and Yahoo both allow 25 MB for a message; packed for mailing a file grows by 37%, so 17 MB of files is safe.
  https://support.google.com/mail/answer/6584, https://help.yahoo.com/kb/sln5673.html
- The phone itself has no app for PDF, Word or zip; Dog Ear opens PDF, .docx, .xlsx, .csv, .md and .txt since 2026-12-26. Mail Slot finds such
  apps by itself if they accept ACTION_VIEW with a content:// address and the file's type (for zip: application/zip).
- For PDFs, Google advises to use PdfRenderer in an isolated process for files from strangers; that works on
  Android 11. A SecurityException means that the PDF has a password. https://developer.android.com/reference/android/graphics/pdf/PdfRenderer
- Android's own ExifInterface (no library) can remove the GPS tags of JPG, PNG and WebP without touching the pixels; videos can only be read
  (MediaMetadataRetriever). https://developer.android.com/reference/android/media/ExifInterface
- ACTION_GET_CONTENT: gallery, recorder, file manager and music picker answer, all with content:// addresses. There is no OPEN_DOCUMENT.
  Always wrap it in createChooser: the phone's plain chooser remembers the last app and offers "Always".

## The phone's keyboard (Traditional T9)
- It uses Back to erase, and says it is 8 pixels shorter than it is (Form.kt).
- `adb shell input text` goes through it: digits and "@" come out as letters. Use `input keyevent --longpress` for digits and
  keyevent 77 for "@", and check the field before going on.

## Fake mail server for tests
- `com.icegreen:greenmail-standalone:2.1.18`: `java -Dgreenmail.setup.test.all -Dgreenmail.users=test:pw@localhost
  -Dgreenmail.users.login=email -jar greenmail.jar` gives SMTP 3025/3465 and IMAP 3143/3993. Reach it with `adb reverse`.
- Its SEARCH FROM and TO only match a complete address; real servers also match names and parts.
