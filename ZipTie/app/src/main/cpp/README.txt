Third-party code, unchanged, only the files that reading RAR and 7z needs. SHA-256 is of the .tar.gz it came from.

libarchive  3.8.12  https://github.com/libarchive/libarchive/releases   6f7a14d9988277aa115ef9b6c83a4aaae8e0ff0aa5861ed1e743dbd81f4d7454
            config.h was made by its own CMake script for armeabi-v7a, API 30, with zlib, bzip2, liblzma and zstd
xz          5.8.5   https://github.com/tukaani-project/xz/releases      7393bd41ebac79c9817547f27b599a55db5574978f5902453f5a9e6665fec789
            liblzma only; src/common is in xz/sys
zstd        1.6.0   https://github.com/facebook/zstd/releases           2ba599ae2a257976278e7e71e998433a387bfd18aa7b78678229fd5d84f5e9b8
bzip2       1.0.8   https://sourceware.org/pub/bzip2                    ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269

zlib is Android's own. The notices in the app are in ../assets/licenses.txt.
