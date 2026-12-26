cmake_minimum_required(VERSION 3.22.1)
project(freedoom C)
file(GLOB DOOM_SOURCES doom/*.c)
add_library(freedoom SHARED ${DOOM_SOURCES} android.c sound.c)
target_include_directories(freedoom PRIVATE doom)
target_compile_definitions(freedoom PRIVATE DOOMGENERIC_RESX=320 DOOMGENERIC_RESY=200 FEATURE_SOUND NORMALUNIX LINUX _DEFAULT_SOURCE)
# Plain exit() tears down locks that the sound and screen threads still use.
target_compile_definitions(freedoom PRIVATE exit=_exit)
# The engine is 1993 C; its own warnings are not ours to fix.
target_compile_options(freedoom PRIVATE -O2 -w -fsigned-char -fno-strict-aliasing -fwrapv -Wno-implicit-function-declaration -Wno-int-conversion)
# Else the name of this PC's user is in the APK.
target_compile_options(freedoom PRIVATE -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.)
target_link_libraries(freedoom android log aaudio)
