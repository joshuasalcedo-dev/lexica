cmake_minimum_required(VERSION 3.16)
project(lexica-keyhook C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT WIN32)
    message(FATAL_ERROR "lexica-keyhook targets Windows only. See the README for why.")
endif()

add_executable(keyhook keyhook.c)

# winhttp = HTTP client; user32 = WH_KEYBOARD_LL + clipboard listener; ole32 + oleaut32 = UIA COM.
target_link_libraries(keyhook PRIVATE winhttp user32 ole32 oleaut32 uuid)

# Release builds: no console-subsystem optimisation; we want stdout for logs.
target_compile_definitions(keyhook PRIVATE
    WIN32_LEAN_AND_MEAN
    _CRT_SECURE_NO_WARNINGS
    UNICODE _UNICODE
)
