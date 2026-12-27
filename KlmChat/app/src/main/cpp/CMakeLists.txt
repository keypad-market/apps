cmake_minimum_required(VERSION 3.22.1)
project(klmchat CXX)
set(CMAKE_CXX_FLAGS_RELWITHDEBINFO "-Ofast -DNDEBUG") # what Gradle uses for a release
set(CMAKE_CXX_FLAGS_DEBUG "-Ofast -DNDEBUG") # unoptimized it is too slow to try anything
add_library(klmchat SHARED jni.cpp)
target_compile_features(klmchat PRIVATE cxx_std_17)
target_compile_options(klmchat PRIVATE -Wall -Wno-deprecated -Wno-deprecated-ofast -ffunction-sections -fdata-sections -fvisibility=hidden)
target_compile_options(klmchat PRIVATE -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.) # else the name of this PC's user is in the APK
target_link_options(klmchat PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
