cmake_minimum_required(VERSION 3.22.1)
project(clamshell C ASM)
set(CMAKE_C_FLAGS_RELWITHDEBINFO "-O2 -DNDEBUG") # what Gradle uses for a release
set(CMAKE_C_FLAGS_DEBUG "-O2 -DNDEBUG")
add_compile_options(-w)
add_compile_options(-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.) # else the name of this PC's user is in the APK

# Opens a terminal and starts a program in it; from termux-app
add_library(termux SHARED termux.c)

# proot, a program that shows other programs their files under another path. Android only unpacks files named lib*.so.
file(GLOB_RECURSE PROOT_FILES CONFIGURE_DEPENDS proot/*.c)
list(FILTER PROOT_FILES EXCLUDE REGEX "/loader/")
add_executable(libproot.so ${PROOT_FILES} talloc/talloc.c)
target_include_directories(libproot.so PRIVATE proot config talloc)
target_compile_definitions(libproot.so PRIVATE _FILE_OFFSET_BITS=64 _GNU_SOURCE PROOT_UNBUNDLE_LOADER="/nowhere")
target_link_options(libproot.so PRIVATE -Wl,-z,noexecstack)

# What proot starts first in every program, at an address of its own
add_executable(libloader.so proot/loader/loader.c proot/loader/assembly.S)
target_include_directories(libloader.so PRIVATE proot config)
target_compile_definitions(libloader.so PRIVATE _GNU_SOURCE)
target_compile_options(libloader.so PRIVATE -fPIC -ffreestanding -fno-stack-protector -U_FORTIFY_SOURCE)
target_link_options(libloader.so PRIVATE -static -nostdlib -Wl,--build-id=none,-Ttext=0x20000000,--rosegment,-z,noexecstack)
