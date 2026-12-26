cmake_minimum_required(VERSION 3.22.1)
project(translate C CXX)
# Only the files the engine needs are here, see README.txt. The options are those of slimt's own build for this processor.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_FLAGS_RELWITHDEBINFO "-O3 -DNDEBUG") # what Gradle uses for a release
set(CMAKE_CXX_FLAGS_RELWITHDEBINFO "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG") # unoptimized it is too slow to try anything
add_compile_options(-ffunction-sections -fdata-sections -fvisibility=hidden -w)
add_compile_options(-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.) # else the name of this PC's user is in the APK
set(SPM slimt/3rd-party/sentencepiece)
set(RUY slimt/3rd-party/ruy)
set(CPU ${RUY}/third_party/cpuinfo)

file(GLOB_RECURSE CPU_FILES ${CPU}/*.c)
add_library(cpuinfo STATIC ${CPU_FILES})
set_target_properties(cpuinfo PROPERTIES C_STANDARD 99 C_EXTENSIONS ON)
target_include_directories(cpuinfo PUBLIC ${CPU}/include PRIVATE ${CPU}/src ${CPU}/deps/clog/include)
target_compile_definitions(cpuinfo PRIVATE _GNU_SOURCE=1 CLOG_LOG_TO_STDIO=0 CPUINFO_LOG_LEVEL=2)

file(GLOB_RECURSE RUY_FILES ${RUY}/ruy/*.cc)
add_library(ruy STATIC ${RUY_FILES})
target_compile_features(ruy PRIVATE cxx_std_14)
target_include_directories(ruy PUBLIC ${RUY})
target_compile_definitions(ruy PUBLIC CPUINFO_SUPPORTED_PLATFORM=1)
target_link_libraries(ruy PUBLIC cpuinfo)

file(GLOB_RECURSE SPM_FILES ${SPM}/*.cc)
add_library(sentencepiece STATIC ${SPM_FILES})
target_compile_features(sentencepiece PRIVATE cxx_std_17)
target_include_directories(sentencepiece PUBLIC generated ${SPM} ${SPM}/src ${SPM}/src/builtin_pb ${SPM}/third_party ${SPM}/third_party/protobuf-lite)
target_compile_definitions(sentencepiece PRIVATE _USE_INTERNAL_STRING_VIEW HAVE_PTHREAD=1)

file(GLOB SLIMT_FILES slimt/slimt/*.cc)
add_library(translate SHARED jni.cpp bindings/slimt_wrapper.cpp ${SLIMT_FILES})
target_compile_features(translate PRIVATE cxx_std_20)
target_include_directories(translate PRIVATE slimt generated)
target_compile_definitions(translate PRIVATE SLIMT_HAS_RUY)
target_link_libraries(translate PRIVATE ruy sentencepiece log)
target_link_options(translate PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
