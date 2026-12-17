cmake_minimum_required(VERSION 3.12)
project(KaziumWebKitGTK)

set(CMAKE_CXX_STANDARD 17)

find_package(PkgConfig REQUIRED)
pkg_check_modules(WEBKIT2GTK REQUIRED webkit2gtk-4.0)

include_directories(${WEBKIT2GTK_INCLUDE_DIRS})
link_directories(${WEBKIT2GTK_LIBRARY_DIRS})

add_executable(kazium_webkit src/main.cpp)
target_link_libraries(kazium_webkit ${WEBKIT2GTK_LIBRARIES})
