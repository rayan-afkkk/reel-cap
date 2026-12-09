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

# ------------------------------------------------------------------------------------------------
# Smart edit: llama.cpp, built as its own project so its copy of ggml never meets whisper's.
# Its static libraries are linked into a separate JNI library with their symbols kept private.
include(ExternalProject)

set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp)
set(LLAMA_BIN ${CMAKE_CURRENT_BINARY_DIR}/llama-build)
set(LLAMA_LIBS
    ${LLAMA_BIN}/src/libllama.a
    ${LLAMA_BIN}/ggml/src/libggml.a
    ${LLAMA_BIN}/ggml/src/libggml-cpu.a
    ${LLAMA_BIN}/ggml/src/libggml-base.a
)
set(LLAMA_EXTRA_FLAGS "")
if (ANDROID_ABI STREQUAL "armeabi-v7a")
    set(LLAMA_EXTRA_FLAGS "-mfpu=neon-vfpv4 -mfloat-abi=softfp")
endif ()

ExternalProject_Add(llama_ext
    SOURCE_DIR ${LLAMA_DIR}
    BINARY_DIR ${LLAMA_BIN}
    CMAKE_ARGS
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_NDK=${ANDROID_NDK}
        -DANDROID_STL=c++_shared
        -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
        -DCMAKE_BUILD_TYPE=Release
        -DCMAKE_C_FLAGS=${LLAMA_EXTRA_FLAGS}
        -DCMAKE_CXX_FLAGS=${LLAMA_EXTRA_FLAGS}
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        -DBUILD_SHARED_LIBS=OFF
        -DLLAMA_BUILD_COMMON=OFF
        -DLLAMA_BUILD_TESTS=OFF
        -DLLAMA_BUILD_TOOLS=OFF
        -DLLAMA_BUILD_EXAMPLES=OFF
        -DLLAMA_BUILD_SERVER=OFF
        -DLLAMA_BUILD_APP=OFF
        -DLLAMA_OPENSSL=OFF
        -DLLAMA_ALL_WARNINGS=OFF
        -DGGML_OPENMP=OFF
        -DGGML_NATIVE=OFF
        -DGGML_BACKEND_DL=OFF
        -DGGML_LLAMAFILE=ON
    BUILD_COMMAND ${CMAKE_COMMAND} --build ${LLAMA_BIN} --target llama
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS ${LLAMA_LIBS}
)

add_library(reelcap_llama SHARED llama_jni.cpp)
add_dependencies(reelcap_llama llama_ext)
target_include_directories(reelcap_llama PRIVATE ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include)
target_compile_options(reelcap_llama PRIVATE -fvisibility=hidden -ffunction-sections -fdata-sections -Wno-deprecated-declarations)
target_link_options(reelcap_llama PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
target_link_libraries(reelcap_llama PRIVATE ${LLAMA_LIBS} ${LOG_LIB} android m dl)

# Keep whisper's copy of ggml private too, so the two libraries never resolve each other's symbols.
target_link_options(reelcap_whisper PRIVATE -Wl,--exclude-libs,ALL)
