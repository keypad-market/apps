# Mail Slot: status

A simple email app for Gmail and Yahoo on the TCL Flip 2. The request is in ../prompt-email.txt, the rules are in ../NEW-APPS.md.

## Where we are
Steps 1 to 4 are approved. After that the owner asked for sending and opening files: built and approved. On 2026-12-26 the owner asked for a
privacy check and a release in Keypad Market: version 1.0 was released on 2026-12-26.

## What works
- Adding, switching and removing accounts, and changing a password. Passwords are encrypted with Android Keystore
- Inbox, Sent and Trash: newest 25, load older, refresh, unread dots, a mark for files
- Messages as text, links with their real destination, files listed with their size
- Writing and replying, with the original quoted. Drafts save by themselves, on the phone only
- Sending asks first and is never repeated by itself. If the connection is lost at the very end, the message stays in Drafts as
  "NOT SENT?" and can be looked up in Sent
- Deleting asks first, with "No" chosen, and moves to the Trash
- Searching the open folder on the server: names and subjects first, the text too when asked
- Downloading a file to the phone's Downloads, after showing its size. Nothing is left behind when it is stopped or the connection is lost
- Opening a file: PDFs in the app itself (three sizes, pages), pictures, videos, sound and text in the phone's own apps,
  Word (.docx), Excel (.xlsx), CSV and Markdown in Dog Ear. The app asks the phone each time and says so beforehand when nothing can open
  the file: now zip and the old .doc and .xls. That warning goes away by itself once an app for them is installed
- Sending files: Menu, Attach a file, from the gallery, file manager or recorder, up to 17 MB for a message. The draft keeps its own copy,
  which goes away when the message is sent, the draft is deleted or the file is taken out
- The place where a photo was taken is removed from the copy that is sent. For a video that has one, the app warns: it can't take it out
- The timed check, off at first: every 30 or 60 minutes, with a notice. It stops itself after three refused passwords
- Settings: space used, the timed check, Clear cache
- Saved copies: 100 messages per account, 25 MB in all

## Next
- Ideas not asked for: address suggestions, reply all, forward, a spam folder,
  taking a photo from the writing screen, "Share" from the gallery to Mail Slot

## Decided in the plan, unless the owner says otherwise
- Mock-ups: docs/mockups.png. Colors and header/footer bars are Shopping's.
- Sent mail: never upload a copy, on either service (see docs/notes.md). Seen with a real message: Gmail and Yahoo each save exactly one.
- Drafts are kept on the phone only.
- Delete moves to the server's Trash. Nothing is ever deleted for good by the app.
- Opening a message marks it as read on the server.
- PDFs are drawn in a separate process without any rights (Pdf.kt), as they come from strangers.

## Measured (2026-12-25, optimized build)
- APK: 484 KB (step 4: 473 KB, step 3: 452 KB, step 2: 410 KB)
- Sending 17 MB of files: about 36 MB of memory (the debuggable build); it is read from the disk bit by bit
- Data, without encryption: first 25 headers 14 KB, refresh with nothing new 2.3 KB, with 3 new 3.4 KB, load older 12 KB.
  Encryption adds a few KB for each new connection; not measured yet (the phone doesn't let adb refresh its counters).
  Step 3, the debug build: a refresh with nothing new 1.3 KB.

- The timed check with two real accounts over Wi-Fi: about 6 seconds, 0.03 mAh for the processor (10 runs, battery 1850 mAh). The radio
  isn't in that number. Data by calculation: 3 KB of mail talk plus about 7 KB for the encrypted connection, for each account

## Tested
- 51 tests on the PC: messy mail, paging, changes on the server, the cache, losing the connection at each stage of sending, files.
  8 on the phone: certificates, for reading and for sending, and removing the place from a photo
- Privacy (2026-12-26): no address, password or text of a message in the phone's log, the APK or git; a photo with a place arrived without it
  and with the same pixels
- By keys on the phone, mostly in the optimized build: all screens, typing with the T9 keyboard, wrong password, no connection, a server
  that never answers, a dropped connection, closing and reopening
- Files, with the fake mailbox, in the optimized build: a PDF, picture, text file, Word file, a PDF with a password and a broken one;
  attaching from the file manager and the gallery, too big a file, 17 MB sent (identical), the connection lost at 8 MB, Android closing the
  app while a file is chosen
- Real accounts: signing in, reading, sending both ways, one reply, moving one test message to the Trash (Gmail),
  one message to two addresses, searching by sender, subject and text, the timed check
- With Dog Ear 1.0 on the phone (2026-12-26, fake mailbox, optimized build): .docx, .xlsx, .csv, .md and .txt open in it, Back twice returns to
  the message; .doc, .xls and .zip still show the warning

## Not tested with the real accounts
- That the reply reached Yahoo (not in the inbox, so probably in spam too), deleting at Yahoo, and "Look in Sent"

## Not tested at all
- The timed check after a restart of the phone, and how long Android delays it while the phone rests
- Sending files to and downloading them from the real accounts, recording a sound to send, a PDF from real life with pictures or many pages
- A full 25 MB cache on the phone, mobile data instead of Wi-Fi

## Known problems
- A place in a video is only noticed in the form Android phones write it (not the older "loci" form)
- Drafts and saved mail are not encrypted by the app itself. Other apps can't read them; Android encrypts the phone's storage
- Searching the text also finds words in the hidden code of newsletters, so it gives false hits
- The first test message from Gmail to Yahoo landed in Yahoo's spam folder. The app has no spam folder (not in version 1), so
  such mail is only visible in the browser
- Opening a message whose text is over 60,000 characters shows only the start, on purpose
- The T9 keyboard uses Back to erase, so Back leaves the sign-in screen only when the field is empty. Menu, Cancel always works
- Once the connection was found closed after a test and the reason wasn't found. The app reconnects by itself
