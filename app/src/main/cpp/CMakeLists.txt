cmake_minimum_required(VERSION 3.22.1)
project(ghost_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Supply llama.cpp checkout path via -DLLAMA_CPP_DIR=/path/to/llama.cpp
if(DEFINED LLAMA_CPP_DIR AND EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    add_subdirectory(${LLAMA_CPP_DIR} ${CMAKE_BINARY_DIR}/llama_cpp_build)
    set(GHOST_HAS_LLAMA TRUE)
    message(STATUS "GHOST//WORKER: Compiling libghost_llama.so with llama.cpp from ${LLAMA_CPP_DIR}")
else()
    message(FATAL_ERROR "LLAMA_CPP_DIR not provided or missing CMakeLists.txt. Set -PLLAMA_CPP_DIR=/path/to/llama.cpp when building with -PGHOST_BUILD_NATIVE=true.")
    set(GHOST_HAS_LLAMA FALSE)
endif()

add_library(ghost_llama SHARED ghost_llama_jni.cpp)

find_library(log-lib log)

if(GHOST_HAS_LLAMA)
    target_compile_definitions(ghost_llama PRIVATE GHOST_HAS_LLAMA=1)
    target_link_libraries(ghost_llama llama ggml ${log-lib})
else()
    target_compile_definitions(ghost_llama PRIVATE GHOST_HAS_LLAMA=0)
    target_link_libraries(ghost_llama ${log-lib})
endif()
