cmake_minimum_required(VERSION 3.22.1)
project(mtinject C)

add_library(mtinject SHARED mtinject.c)
find_library(LOG_LIB log)
target_link_libraries(mtinject ${LOG_LIB})