cmake_minimum_required(VERSION 3.16)
project(KaziumCEF)

set(CMAKE_CXX_STANDARD 17)

add_executable(kazium_cef
    src/main.cc
    src/browser_host.cc
)
