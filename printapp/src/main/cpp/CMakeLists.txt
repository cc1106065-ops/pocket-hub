cmake_minimum_required(VERSION 3.18.1)
project("gutenbridge")

add_library(
    gutenbridge
    SHARED
    guten_jni.c
)

find_library(log-lib log)
find_library(dl-lib dl)

target_link_libraries(
    gutenbridge
    ${log-lib}
    ${dl-lib}
)
