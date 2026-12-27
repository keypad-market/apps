# Clamshell: status

## Where we are
Version 1.1: setting up ssh and git can be tried again, and "not now" can be seen. 1.0 published 2026-12-26. The name: a flip phone is a clamshell, and a terminal runs a shell.

## Choices
- Packages: the first of the three ways, Termux's own packages with proot, because it works well: unchanged packages, apt, nothing to rebuild
- The Linux tools are downloaded on request (31 MB, one fixed archive checked by SHA-256), not in the APK: the APK stays small and the GPL sources stay with
  Termux, who publish both. Without them there is Android's own shell
- License GPL 3, which follows from termux-app; its emulator is reused unchanged, the screen and keys are new
- targetSdk 29, as Zip Tie: only so can the shell reach Download and the like, after a normal pop-up. It doesn't matter for running programs
- One session. More are possible with tmux (apt install tmux)
- # opens the commands and * the extra keys, since both are needed all the time; holding # changes abc, ABC, 123
- Back erases, as on the phone's keyboard. Leaving is holding Back, so no session ends by accident
- Snippets are commands of one's own (My own): any text can be kept there
- The second question for risky commands comes when they are picked; the command line itself is never watched
- SSH hosts are kept in a file for ssh, so scp, sftp and git know them too. There is no field for passwords
- A command that looks as if it holds a password isn't saved, nor put in bash's history. It is a guess by its form
- If ssh and git fail to arrive (the network breaks during that step), Menu offers setting up again, and only they are fetched. "Not now" is also in the
  Menu of the setup screen; in 1.0 the text was too long, and its last line, "Back: not now", was off the screen
- Letter size 10 to start with: 40 letters in a line

## Measured on the phone (optimized)
- APK 0.35 MB. With the Linux tools, ssh and git about 200 MB on the phone; setting up took a bit over a minute on Wi-Fi
- Memory 29 MB, the shell and proot a few more. Opens in 0.45 s
- An idle open session used no processor time in 20 s. No wake lock: when the phone sleeps, programs can pause
- A program starts in about 0.15 s; apt update 12 s
- In the background: one service with a notification, only while a session is open

## Tested
- Unit tests: typing, key pages reach every ASCII character, quoting, blanks, every line of the command list, secrets, hosts, unpacking, and downloads that
  break off, go on, or bring the wrong file
- Quoting of 22 awkward values in bash and in Android's sh; what bash leaves out of its history
- The ready-made commands that need nobody were run on the phone, except those that would change something for good
- By keys: setting up, stopping and going on, force-stop while unpacking; nano, vi, less, top, git; ^C while text pours in; Tab; picking with files, folders and
  hosts; own commands, favorites, last used; sizes; copy and paste; phone's files; leaving and returning; ending with a job still running (nothing stays)
- SSH with a server in Docker: password, key, ssh-copy-id, scp

## Not tested, or weak
- Setting up over mobile data or with a bad connection on the phone itself (only in unit tests)
- Upgrading all packages, big ones such as python, and git with a real server
- Battery over hours; long downloads with the phone closed
- Termux's helper programs for its own app (termux-open, termux-wake-lock) don't work
- If Termux takes the archive away from GitHub, setting up needs a new version of this app

## Store text
A real terminal for the keypad: bash, ssh, git and thousands of Termux packages, with ready-made commands to pick by number.
Category: Tools

## Release notes 1.1
If ssh and git don't arrive, Menu, Set up Linux tools gets just them again. The setup screen shows how to skip it: Back, or Menu, Not now.

## Release notes 1.0
A terminal made for number keys. # opens ready-made commands, * the keys your phone doesn't have. Set up the Linux tools (31 MB) for bash, ssh, git, nano and apt.
Uses parts of Termux; not an official Termux app.
