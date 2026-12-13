cmake_minimum_required(VERSION 3.22.1)
project(daymark LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set_property(GLOBAL PROPERTY JOB_POOLS compile_pool=2 link_pool=1)
set(CMAKE_JOB_POOL_COMPILE compile_pool)
set(CMAKE_JOB_POOL_LINK link_pool)

get_filename_component(DAYMARK_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(LLAMA_DIR "${DAYMARK_ROOT}/.deps/llama.cpp")
if(NOT EXISTS "${LLAMA_DIR}/include/llama.h")
    message(FATAL_ERROR "Run python tools/prepare.py from the Daymark root first.")
endif()

# The verified source archive has no Git metadata of its own.
file(READ "${LLAMA_DIR}/.daymark-revision" LLAMA_BUILD_COMMIT)
set(LLAMA_BUILD_NUMBER 0)
set(GIT_EXE OFF)

# Keep the watch build self-contained on both ARM ABIs.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

# Apply to upstream too. Its assertion text includes __FILE__ even in stripped libraries.
add_compile_options(
    "-ffile-prefix-map=${DAYMARK_ROOT}=."
    "-ffile-prefix-map=${CMAKE_BINARY_DIR}=./out"
    "-ffile-prefix-map=${CMAKE_ANDROID_NDK}=./ndk"
    "-fdebug-compilation-dir=."
)

# A debug APK must still decode at a usable speed.
add_compile_options("$<$<CONFIG:Debug>:-O3>" "$<$<CONFIG:Debug>:-gline-tables-only>")

add_subdirectory("${LLAMA_DIR}" upstream EXCLUDE_FROM_ALL)
add_library(daymark SHARED daymark.cpp)
target_link_libraries(daymark PRIVATE llama log android)
target_link_options(daymark PRIVATE "-Wl,--exclude-libs,ALL" "-Wl,-z,max-page-size=16384")
target_compile_options(daymark PRIVATE -Wall -Wextra -Werror)
