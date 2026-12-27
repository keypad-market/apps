What is here and where it is from

termux.c        opens a terminal and starts a program in it. termux-app 0.118.3, terminal-emulator/src/main/jni (Apache 2.0). Unchanged.
proot/          Termux's proot, https://github.com/termux/proot, commit 60df4f2af2497ca365502827ac1b43cbc459380c, folder src and COPYING
                (GPL 2 or later). Left out: GNUmakefile and the two .check_ files, which CMakeLists.txt and config/build.h replace.
talloc/         talloc.c and talloc.h of talloc 2.4.3, https://www.samba.org/ftp/talloc (LGPL 3 or later). Unchanged.
config/         ours: what proot's and talloc's own build scripts would have written.

Also unchanged from termux-app 0.118.3, in ../java/com/termux: terminal-emulator (all) and TerminalRenderer.java of terminal-view.
