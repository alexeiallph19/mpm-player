cmake_minimum_required(VERSION 3.22.1)
project(mpmplayer LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
add_library(mpmplayer SHARED mpm_jni.cpp)
target_include_directories(mpmplayer PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/libmpv/include
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/ffmpeg/include
)
find_library(log-lib log)
find_library(android-lib android)
find_library(egl-lib EGL)
find_library(gles-lib GLESv2)
target_link_libraries(mpmplayer
    ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libmpv.so
    ${log-lib} ${android-lib} ${egl-lib} ${gles-lib}
)
