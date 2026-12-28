cmake_minimum_required(VERSION 3.22.1)
project(motty C)

# Built by native/build-libghostty-vt.sh, which CI runs before Gradle.
set(GHOSTTY_VT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../native/out/libghostty-vt")
set(GHOSTTY_VT_ARCHIVE "${GHOSTTY_VT_DIR}/${ANDROID_ABI}/libghostty-vt.a")
if(NOT EXISTS "${GHOSTTY_VT_ARCHIVE}")
    message(FATAL_ERROR "Missing ${GHOSTTY_VT_ARCHIVE}. Run native/build-libghostty-vt.sh first.")
endif()

add_library(ghostty-vt STATIC IMPORTED)
set_target_properties(ghostty-vt PROPERTIES
    IMPORTED_LOCATION "${GHOSTTY_VT_ARCHIVE}"
    INTERFACE_INCLUDE_DIRECTORIES "${GHOSTTY_VT_DIR}/include"
    INTERFACE_COMPILE_DEFINITIONS GHOSTTY_STATIC)

add_library(motty SHARED motty_jni.c)
target_compile_options(motty PRIVATE -Wall -Wextra -Werror=implicit-function-declaration)
target_link_libraries(motty PRIVATE ghostty-vt log)
target_link_options(motty PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
