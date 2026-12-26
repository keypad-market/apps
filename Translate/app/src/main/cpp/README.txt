The translation engine, built from source for the phone's processor (32-bit ARM).

slimt/     https://github.com/DavidVentura/slimt at fdc0f98, a fork of jerinphilip/slimt. GPL 2 or later, see slimt/COPYRIGHT.
           With ruy and cpuinfo (Google and others) and sentencepiece (Google) as they came with it, each with its LICENSE.
bindings/  slimt_wrapper.cpp from https://github.com/DavidVentura/slimt-sys at 06e2c00 (MIT, says its Cargo.toml).
generated/ Two headers that slimt's own build makes.
Ours:      CMakeLists.txt and jni.cpp.

Only the files that a build for this phone reads were copied; none was changed. For a newer version: build slimt-sys/bindings with the
NDK's CMake and Ninja, and copy what "ninja -t deps" lists.
