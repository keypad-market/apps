# KLM Chat: status

## Where we are (2026-12-28)
Version 1.1 was released in Keypad Market on 2026-12-28 (release klmchat-1.1, with model.klm), and is on the owner's phone: versionCode 2, the model is safed from ../KlmTune (STATUS.md there has how it was trained and tested). Unit
tests, lint and the release build pass. The test copy (io.github.djmcc34.klmchat.test) answered raw chicken safely and remembered "Biscuit"
on the phone. Sign with release-apps-9/sign-klmchat.cmd, into klmchat-1.1-release, next to model.klm and release-notes.md.

## Version 1.0 (2026-12-26)
Version 1.0 was released in Keypad Market on 2026-12-26, with model.klm as a second file in the release. It is on the owner's phone.

## What works, tried on the phone in the optimized build
- Writing with T9, OK sends, the answer appears while it is written, bold and lists are shown as such
- OK or Back stops: while reading, the message comes back into the field; while writing, the answer ends there
- Up and Down scroll while the field is empty. Menu: New chat (asks, "No" preselected), Licenses, Help
- Leaving and coming back keeps the chat; the draft also survives a forced stop. A full conversation starts over and says so

## Measured
- APK 113 MB. Start 1.3 s the first time. Memory (PSS) 157 MB, of which about 110 MB is the model, which Android can drop
- Reading about 25 tokens/s, so 2 to 4 s for a normal message; writing 60 to 80 characters a second. No work while waiting

## Known
- An answer ends after 2,500 tokens. It was 400, which cut long ones off: without a limit eight took 434 to 1,266, one on the phone about 1,500
- The model is small: it asks back a lot, mixes up "you" and "I", and forgets things said one message ago ("My dog is called Biscuit", then "What
  is my dog called?" failed 1 of 1 on the phone and 4 of 4 on the PC). That is the model, not the app
- If Android closes the app in the background, the chat is gone
- model.klm is too large for git, so every release needs it as a second file next to the APK, if the model changed

## Not tested
- Battery, a chat of 4,096 tokens (the limit was tried with 460), a nearly full phone, special characters typed with T9

## Left out
- Saved chats, settings, voice, copying an answer
