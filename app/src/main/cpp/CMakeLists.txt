cmake_minimum_required(VERSION 3.22.1)
project(reelcap_whisper C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(WHISPER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp)

# whisper.cpp / ggml configuration: static, CPU only, no examples.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)   # ggml's own thread pool; avoids shipping libomp
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)   # cross compiling: never use -mcpu=native
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

# Baseline ISA for maximum device coverage (minSdk 26 still includes Cortex-A53 phones).
# arm64-v8a always has NEON (ASIMD); armeabi-v7a needs it enabled explicitly.
if (ANDROID_ABI STREQUAL "armeabi-v7a")
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -mfpu=neon-vfpv4 -mfloat-abi=softfp")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -mfpu=neon-vfpv4 -mfloat-abi=softfp")
endif ()

# Whisper is unusably slow without optimisation, so debug APKs get optimised native code too.
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG")
set(CMAKE_C_FLAGS_RELEASE "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG")

add_subdirectory(${WHISPER_DIR} whisper-build EXCLUDE_FROM_ALL)

add_library(reelcap_whisper SHARED whisper_jni.cpp)
target_include_directories(reelcap_whisper PRIVATE ${WHISPER_DIR}/include ${WHISPER_DIR}/ggml/include)
target_compile_options(reelcap_whisper PRIVATE -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(reelcap_whisper PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
find_library(LOG_LIB log)
target_link_libraries(reelcap_whisper PRIVATE whisper ${LOG_LIB} android)


# Keep ggml's symbols private to the JNI library.
target_link_options(reelcap_whisper PRIVATE -Wl,--exclude-libs,ALL)
# Only the JNI entry points stay visible: whisper and ggml functions are hidden from anyone listing the library.
target_link_options(reelcap_whisper PRIVATE -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
set_target_properties(reelcap_whisper PROPERTIES LINK_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
