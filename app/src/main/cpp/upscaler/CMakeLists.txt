cmake_minimum_required(VERSION 3.22.1)
project(grayjay_upscaler LANGUAGES CXX)

configure_file(
    third_party/litert/build_common/build_config.h.in
    generated/litert/build_common/build_config.h
)

add_library(grayjay_upscaler SHARED LiteRtGpuSession.cpp)
target_compile_features(grayjay_upscaler PRIVATE cxx_std_17)
target_compile_options(grayjay_upscaler PRIVATE -Wall -Wextra -Werror)
target_include_directories(grayjay_upscaler PRIVATE third_party "${CMAKE_CURRENT_BINARY_DIR}/generated")
target_link_libraries(grayjay_upscaler PRIVATE dl EGL GLESv3 log)
target_link_options(grayjay_upscaler PRIVATE "-Wl,-z,max-page-size=16384")
