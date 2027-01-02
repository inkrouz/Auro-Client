cmake_minimum_required(VERSION 3.22)
project(levi LANGUAGES CXX)

set(CMAKE_BUILD_TYPE RelWithDebInfo CACHE STRING "Build type" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "Build shared libraries" FORCE)

if(ANDROID)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    add_link_options("-Wl,-z,max-page-size=16384")
endif()

add_subdirectory(preloader)
add_subdirectory(libHttpClient/Build/libHttpClient.Android)
add_subdirectory(worldtools)

add_library(discord_partner_sdk SHARED discord_stub.cpp)

add_library(aurohooks SHARED aurohooks.cpp)
target_link_libraries(aurohooks preloader log)
