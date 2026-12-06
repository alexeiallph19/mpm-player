cmake_minimum_required(VERSION 3.22.1)
project(mpmcolor C)

add_library(mpmcolor SHARED mpm_color_adjust.c)

find_library(log-lib log)
find_library(dl-lib dl)

target_link_libraries(mpmcolor PRIVATE ${log-lib} ${dl-lib})
