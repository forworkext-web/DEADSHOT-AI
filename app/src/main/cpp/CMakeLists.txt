cmake_minimum_required(VERSION 3.31.6)

project("ai-chat" VERSION 1.0.0 LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT ANDROID)
    message(FATAL_ERROR "The DEADSHOT local inference library must be cross-compiled with the Android NDK.")
endif()

if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Unsupported DEADSHOT local inference ABI: ${ANDROID_ABI}. This build targets arm64-v8a only.")
endif()

# The active reconstructed app builds from the repository root, while the
# legacy recovery path builds from .ci/incoming/<project>. The pinned source is
# prepared once at repository-root/.ci/llama.cpp; resolve it from either layout.
set(LLAMA_SRC_CANDIDATES
    "${CMAKE_CURRENT_LIST_DIR}/../../../../.ci/llama.cpp"
    "${CMAKE_CURRENT_LIST_DIR}/../../../../llama.cpp"
    "${CMAKE_CURRENT_LIST_DIR}/../../../../../../llama.cpp"
)
set(LLAMA_SRC "")
foreach(candidate IN LISTS LLAMA_SRC_CANDIDATES)
    if(EXISTS "${candidate}/CMakeLists.txt")
        get_filename_component(LLAMA_SRC "${candidate}" REALPATH)
        break()
    endif()
endforeach()
if(LLAMA_SRC STREQUAL "")
    message(FATAL_ERROR
        "Pinned llama.cpp source was not prepared. Searched repository-root .ci/llama.cpp, repository-root llama.cpp, and the legacy project-relative fallback."
    )
endif()

set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(GGML_SYSTEM_ARCH "ARM")
set(GGML_OPENMP OFF)

add_subdirectory("${LLAMA_SRC}" "${CMAKE_CURRENT_BINARY_DIR}/build-llama")

add_library(ai-chat SHARED ai_chat.cpp)

target_compile_definitions(ai-chat PRIVATE
    GGML_SYSTEM_ARCH=${GGML_SYSTEM_ARCH}
    GGML_CPU_KLEIDIAI=$<BOOL:${GGML_CPU_KLEIDIAI}>
    GGML_OPENMP=$<BOOL:${GGML_OPENMP}>
)

target_include_directories(ai-chat PRIVATE
    "${LLAMA_SRC}"
    "${LLAMA_SRC}/common"
    "${LLAMA_SRC}/include"
    "${LLAMA_SRC}/ggml/include"
    "${LLAMA_SRC}/ggml/src"
)

target_link_libraries(ai-chat PRIVATE
    llama
    llama-common
    android
    log
)


# GPL-3.0-or-later eSpeak NG Bengali/multilingual phonemizer.
# Source is fetched at the exact 1.52.0 commit by android-build.yml. We build
# the library from corresponding source rather than shipping an opaque .so.
set(ESPEAK_SRC_CANDIDATES
    "${CMAKE_CURRENT_LIST_DIR}/../../../../.ci/espeak-ng"
)
set(ESPEAK_SRC "")
foreach(candidate IN LISTS ESPEAK_SRC_CANDIDATES)
    if(EXISTS "${candidate}/CMakeLists.txt")
        get_filename_component(ESPEAK_SRC "${candidate}" REALPATH)
        break()
    endif()
endforeach()
if(ESPEAK_SRC STREQUAL "")
    message(FATAL_ERROR "Pinned eSpeak NG 1.52.0 source is missing; CI must prepare .ci/espeak-ng.")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(ENABLE_TESTS OFF CACHE BOOL "" FORCE)
# eSpeak's data compiler must run on the host, not the Android target.
# The CI workflow builds a native host executable and this directory lets
# upstream CMake use it while compiling the arm64 shared library.
set(ESPEAK_HOST_COMPILER
    "${CMAKE_CURRENT_LIST_DIR}/../../../../.ci/espeak-ng-native/src/espeak-ng"
)
get_filename_component(ESPEAK_HOST_COMPILER "${ESPEAK_HOST_COMPILER}" REALPATH)
if(NOT EXISTS "${ESPEAK_HOST_COMPILER}")
    message(FATAL_ERROR
        "The pinned host-native eSpeak compiler is missing: ${ESPEAK_HOST_COMPILER}. "
        "Build .ci/espeak-ng-native/src/espeak-ng before configuring the Android target."
    )
endif()
# eSpeak NG 1.52.0's pinned cmake/data.cmake does not yet support
# NativeBuild_DIR: it always executes the Android target binary while
# generating phoneme/dictionary data. Patch only that exact upstream command
# so all generated data is compiled by the verified host-native executable.
set(NATIVEBUILD "${ESPEAK_HOST_COMPILER}" CACHE FILEPATH "Host-native eSpeak NG data compiler" FORCE)
set(ESPEAK_DATA_CMAKE "${ESPEAK_SRC}/cmake/data.cmake")
file(READ "${ESPEAK_DATA_CMAKE}" ESPEAK_DATA_CONTENT)
string(REGEX MATCH "set\\(ESPEAK_RUN_CMD[^)]*\\)" ESPEAK_TARGET_RUN_COMMAND "${ESPEAK_DATA_CONTENT}")
if(ESPEAK_TARGET_RUN_COMMAND STREQUAL "")
    message(FATAL_ERROR
        "Pinned eSpeak NG data.cmake has no audited ESPEAK_RUN_CMD line; refusing an unverified cross-build."
    )
endif()
set(ESPEAK_HOST_RUN_BLOCK
    "if(NATIVEBUILD)\n  set(ESPEAK_RUN_CMD \${ESPEAK_RUN_ENV} \"\${NATIVEBUILD}\")\nelse()\n  set(ESPEAK_RUN_CMD \${ESPEAK_RUN_ENV} \"$<TARGET_FILE:espeak-ng-bin>\")\nendif()"
)
string(REPLACE
    "${ESPEAK_TARGET_RUN_COMMAND}"
    "${ESPEAK_HOST_RUN_BLOCK}"
    ESPEAK_DATA_CONTENT
    "${ESPEAK_DATA_CONTENT}"
)
file(WRITE "${ESPEAK_DATA_CMAKE}" "${ESPEAK_DATA_CONTENT}")
set(COMPILE_INTONATIONS ON CACHE BOOL "" FORCE)
set(USE_ASYNC OFF CACHE BOOL "" FORCE)
set(USE_MBROLA OFF CACHE BOOL "" FORCE)
set(SONIC_SRC "${CMAKE_CURRENT_LIST_DIR}/../../../../.ci/sonic")
get_filename_component(SONIC_SRC "${SONIC_SRC}" REALPATH)
if(NOT EXISTS "${SONIC_SRC}/sonic.c" OR NOT EXISTS "${SONIC_SRC}/sonic.h")
    message(FATAL_ERROR "Pinned offline sonic source is missing from repository-root .ci/sonic.")
endif()
add_library(deadshot_sonic OBJECT "${SONIC_SRC}/sonic.c")
target_include_directories(deadshot_sonic PUBLIC "${SONIC_SRC}")
set_target_properties(deadshot_sonic PROPERTIES POSITION_INDEPENDENT_CODE ON)
set(SONIC_LIB deadshot_sonic CACHE STRING "Locally prepared pinned sonic target" FORCE)
set(SONIC_INC "${SONIC_SRC}" CACHE PATH "Locally prepared pinned sonic headers" FORCE)
set(USE_LIBSONIC ON CACHE BOOL "" FORCE)
set(USE_LIBPCAUDIO OFF CACHE BOOL "" FORCE)
set(USE_SPEECHPLAYER OFF CACHE BOOL "" FORCE)
set(BUILD_NVDA_ADDON OFF CACHE BOOL "" FORCE)
add_subdirectory("${ESPEAK_SRC}" "${CMAKE_CURRENT_BINARY_DIR}/build-espeak-ng" EXCLUDE_FROM_ALL)

add_library(deadshot_espeak SHARED deadshot_espeak.c)
target_include_directories(deadshot_espeak PRIVATE "${ESPEAK_SRC}/src/include")
target_link_libraries(deadshot_espeak PRIVATE espeak-ng log)
