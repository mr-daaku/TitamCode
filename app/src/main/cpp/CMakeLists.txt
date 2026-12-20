cmake_minimum_required(VERSION 3.22.1)
project(titanpty C)

add_library(titanpty SHARED titanpty.c)

target_compile_options(titanpty PRIVATE -Wall -Wextra -O2)

# Android 15+ / Google Play 16 KB page-size ELF alignment requirement (F7).
target_link_options(titanpty PRIVATE "-Wl,-z,max-page-size=16384")

find_library(log-lib log)
target_link_libraries(titanpty ${log-lib})
