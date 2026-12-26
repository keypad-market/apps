cmake_minimum_required(VERSION 3.22.1)
project(ziptie C)

# Only what reading RAR and 7z needs. Where these files come from: README.txt
file(GLOB SOURCES libarchive/*.c xz/*/*.c zstd/*/*.c bzip2/*.c)
add_library(ziptie SHARED unpack.c ${SOURCES})
target_include_directories(ziptie PRIVATE libarchive xz/api xz/common xz/lz xz/lzma xz/delta xz/simple xz/check
        xz/rangecoder xz/sys zstd bzip2)
target_compile_definitions(ziptie PRIVATE HAVE_CONFIG_H __LIBARCHIVE_BUILD _FILE_OFFSET_BITS=64 _GNU_SOURCE
        LZMA_API_STATIC TUKLIB_SYMBOL_PREFIX=lzma_ TUKLIB_FAST_UNALIGNED_ACCESS MYTHREAD_POSIX
        HAVE___BUILTIN_BSWAPXX HAVE___BUILTIN_ASSUME_ALIGNED HAVE__BOOL HAVE_STDBOOL_H HAVE_STDINT_H HAVE_INTTYPES_H
        HAVE_CHECK_CRC32 HAVE_DECODERS HAVE_DECODER_LZMA1 HAVE_DECODER_LZMA2 HAVE_DECODER_X86 HAVE_DECODER_ARM
        HAVE_DECODER_ARM64 HAVE_DECODER_ARMTHUMB HAVE_DECODER_POWERPC HAVE_DECODER_IA64 HAVE_DECODER_SPARC
        HAVE_DECODER_RISCV HAVE_DECODER_DELTA)
target_compile_options(ziptie PRIVATE -Os -w -ffunction-sections -fdata-sections -fvisibility=hidden)
target_link_options(ziptie PRIVATE -Wl,--gc-sections)
target_link_libraries(ziptie z)
