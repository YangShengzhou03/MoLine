cmake_minimum_required(VERSION 3.22.1)
project(oda_safe LANGUAGES CXX)

add_library(oda_safe SHARED oda_safe.cpp)

find_library(log-lib log)
target_link_libraries(oda_safe ${log-lib} dl)
# 外壳层不生成异常与 unwind 信息：内核静态链接了自己的 libc++，两套 unwinder 无法跨库协作
target_compile_options(oda_safe PRIVATE
        -fno-exceptions -fno-unwind-tables -fno-asynchronous-unwind-tables)
