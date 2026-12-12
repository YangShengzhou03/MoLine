cmake_minimum_required(VERSION 3.22.1)
project(leafcad_dwg C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# LibreDWG：vendor 在 third_party/libredwg，静态库离线构建（见 ADR-002）
add_subdirectory(third_party/libredwg libredwg)

# JNI 薄层：符号用 JNIEXPORT 显式导出，避免继承 -fvisibility=hidden
add_library(leafcad_dwg SHARED
    dwg_jni_bridge.cpp
)

find_library(log-lib log)
target_include_directories(leafcad_dwg PRIVATE
    third_party/libredwg/src
    ${CMAKE_CURRENT_BINARY_DIR}/libredwg/src
)
target_link_libraries(leafcad_dwg redwg ${log-lib})
