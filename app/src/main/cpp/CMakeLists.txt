cmake_minimum_required(VERSION 3.22.1)
project(ghost_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Supply llama.cpp checkout path via -DLLAMA_CPP_DIR=/path/to/llama.cpp
if(DEFINED LLAMA_CPP_DIR AND EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    # Strict CPU-only backend (zero GPU/Vulkan/OpenCL/BLAS/OpenMP/SVE surprises on Android arm64-v8a)
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
    set(GGML_METAL OFF CACHE BOOL "" FORCE)
    set(GGML_BLAS OFF CACHE BOOL "" FORCE)
    set(GGML_CUDA OFF CACHE BOOL "" FORCE)
    set(GGML_HIP OFF CACHE BOOL "" FORCE)
    set(GGML_SYCL OFF CACHE BOOL "" FORCE)
    set(GGML_RPC OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

    # Conservative ARMv8.2-a+dotprod baseline for Snapdragon 7s Gen 3 (no SVE/SVE2, no i8mm unless proven).
    if(NOT DEFINED GGML_CPU_ARM_ARCH OR "${GGML_CPU_ARM_ARCH}" STREQUAL "")
        set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod" CACHE STRING "" FORCE)
    else()
        set(GGML_CPU_ARM_ARCH "${GGML_CPU_ARM_ARCH}" CACHE STRING "" FORCE)
    endif()

    # Capture bundled llama.cpp tag/ref, commit SHA, and date for on-device diagnostics
    if(NOT DEFINED GHOST_LLAMA_REF OR "${GHOST_LLAMA_REF}" STREQUAL "")
        set(GHOST_LLAMA_REF "unknown")
    endif()
    set(GHOST_LLAMA_COMMIT "unknown")
    set(GHOST_LLAMA_DATE "unknown")
    find_package(Git QUIET)
    if(GIT_FOUND)
        execute_process(
            COMMAND "${GIT_EXECUTABLE}" -C "${LLAMA_CPP_DIR}" rev-parse --short HEAD
            OUTPUT_VARIABLE GHOST_LLAMA_COMMIT
            OUTPUT_STRIP_TRAILING_WHITESPACE
            ERROR_QUIET
        )
        execute_process(
            COMMAND "${GIT_EXECUTABLE}" -C "${LLAMA_CPP_DIR}" show -s --format=%cs HEAD
            OUTPUT_VARIABLE GHOST_LLAMA_DATE
            OUTPUT_STRIP_TRAILING_WHITESPACE
            ERROR_QUIET
        )
        if("${GHOST_LLAMA_REF}" STREQUAL "unknown")
            execute_process(
                COMMAND "${GIT_EXECUTABLE}" -C "${LLAMA_CPP_DIR}" describe --tags --exact-match
                OUTPUT_VARIABLE GHOST_LLAMA_REF
                OUTPUT_STRIP_TRAILING_WHITESPACE
                ERROR_QUIET
            )
        endif()
    endif()
    if(NOT GHOST_LLAMA_COMMIT)
        set(GHOST_LLAMA_COMMIT "unknown")
    endif()
    if(NOT GHOST_LLAMA_DATE)
        set(GHOST_LLAMA_DATE "unknown")
    endif()
    if(NOT GHOST_LLAMA_REF)
        set(GHOST_LLAMA_REF "${GHOST_LLAMA_COMMIT}")
    endif()

    add_subdirectory(${LLAMA_CPP_DIR} ${CMAKE_BINARY_DIR}/llama_cpp_build)
    set(GHOST_HAS_LLAMA TRUE)
    message(STATUS "GHOST//WORKER: llama.cpp ref=${GHOST_LLAMA_REF} commit=${GHOST_LLAMA_COMMIT} (${GHOST_LLAMA_DATE})")
    message(STATUS "GHOST//WORKER: GGML_NATIVE=OFF GGML_CPU_ARM_ARCH=${GGML_CPU_ARM_ARCH} CPU-only (VULKAN=OFF OPENCL=OFF BLAS=OFF OPENMP=OFF)")
    message(STATUS "GHOST//WORKER: CMAKE_C_FLAGS=${CMAKE_C_FLAGS} CMAKE_CXX_FLAGS=${CMAKE_CXX_FLAGS}")
else()
    set(GHOST_LLAMA_REF "none")
    set(GHOST_LLAMA_COMMIT "none")
    set(GHOST_LLAMA_DATE "none")
    set(GGML_CPU_ARM_ARCH "none")
    message(FATAL_ERROR "LLAMA_CPP_DIR not provided or missing CMakeLists.txt. Set -PLLAMA_CPP_DIR=/path/to/llama.cpp when building with -PGHOST_BUILD_NATIVE=true.")
    set(GHOST_HAS_LLAMA FALSE)
endif()

add_library(ghost_llama SHARED ghost_llama_jni.cpp)

find_library(log-lib log)

if(GHOST_HAS_LLAMA)
    target_compile_definitions(ghost_llama PRIVATE
        GHOST_HAS_LLAMA=1
        GHOST_LLAMA_REF=\"${GHOST_LLAMA_REF}\"
        GHOST_LLAMA_COMMIT=\"${GHOST_LLAMA_COMMIT}\"
        GHOST_LLAMA_DATE=\"${GHOST_LLAMA_DATE}\"
        GHOST_ARM_ARCH=\"${GGML_CPU_ARM_ARCH}\"
    )
    target_link_libraries(ghost_llama llama ggml ${log-lib})
else()
    target_compile_definitions(ghost_llama PRIVATE
        GHOST_HAS_LLAMA=0
        GHOST_LLAMA_REF=\"none\"
        GHOST_LLAMA_COMMIT=\"none\"
        GHOST_LLAMA_DATE=\"none\"
        GHOST_ARM_ARCH=\"none\"
    )
    target_link_libraries(ghost_llama ${log-lib})
endif()
