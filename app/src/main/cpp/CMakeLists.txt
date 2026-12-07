cmake_minimum_required(VERSION 3.22)
project(inkdjvu CXX)

# DjVuLibre (GPL-2.0-or-later). Full library: ddjvuapi references the editor and encoders.
file(GLOB DJVU_SRC ${CMAKE_CURRENT_SOURCE_DIR}/djvulibre/*.cpp)

add_library(inkdjvu SHARED djvu_jni.cpp ${DJVU_SRC})
target_include_directories(inkdjvu PRIVATE djvulibre)
target_compile_definitions(inkdjvu PRIVATE HAVE_CONFIG_H=1)
target_compile_options(inkdjvu PRIVATE -O2 -fexceptions -frtti -Wno-everything)
target_link_libraries(inkdjvu PRIVATE jnigraphics log)
target_link_options(inkdjvu PRIVATE "-Wl,-z,max-page-size=16384")
