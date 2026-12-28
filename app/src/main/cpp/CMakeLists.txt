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
# Qwen 3 1.7B is intentionally text-only. Keep libmtmd out of the mobile binary.
set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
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

# RNNoise is pinned by the manual CI dependency-preparation step. The BSD-3-Clause
# source and model archive are kept outside the app source tree and checksum-verified.
set(RNNOISE_SRC_CANDIDATES
    "${CMAKE_CURRENT_LIST_DIR}/../../../../.ci/rnnoise"
    "${CMAKE_CURRENT_LIST_DIR}/../../../../rnnoise"
    "${CMAKE_CURRENT_LIST_DIR}/../../../../../../rnnoise"
)
set(RNNOISE_SRC "")
foreach(candidate IN LISTS RNNOISE_SRC_CANDIDATES)
    if(EXISTS "${candidate}/src/denoise.c" AND
       EXISTS "${candidate}/src/rnnoise_data.c" AND
       EXISTS "${candidate}/src/rnnoise_data.h" AND
       EXISTS "${candidate}/include/rnnoise.h")
        get_filename_component(RNNOISE_SRC "${candidate}" REALPATH)
        break()
    endif()
endforeach()
if(RNNOISE_SRC STREQUAL "")
    message(FATAL_ERROR
        "Pinned RNNoise source/model were not prepared. Expected .ci/rnnoise with src/rnnoise_data.c."
    )
endif()

add_library(rnnoise STATIC
    "${RNNOISE_SRC}/src/denoise.c"
    "${RNNOISE_SRC}/src/rnn.c"
    "${RNNOISE_SRC}/src/pitch.c"
    "${RNNOISE_SRC}/src/kiss_fft.c"
    "${RNNOISE_SRC}/src/celt_lpc.c"
    "${RNNOISE_SRC}/src/nnet.c"
    "${RNNOISE_SRC}/src/nnet_default.c"
    "${RNNOISE_SRC}/src/parse_lpcnet_weights.c"
    "${RNNOISE_SRC}/src/rnnoise_data.c"
    "${RNNOISE_SRC}/src/rnnoise_tables.c"
)
target_include_directories(rnnoise PUBLIC
    "${RNNOISE_SRC}/include"
    "${RNNOISE_SRC}/src"
)
set_target_properties(rnnoise PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_compile_options(rnnoise PRIVATE -O3 -fno-strict-aliasing)

add_library(ai-chat SHARED ai_chat.cpp rnnoise_jni.cpp)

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
    rnnoise
    android
    log
    m
)
