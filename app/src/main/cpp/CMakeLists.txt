cmake_minimum_required(VERSION 3.22.1)
project(jj_vlc_diagnostics LANGUAGES C)

add_library(jj_vlc_diagnostics SHARED vlc_diagnostics.c)
target_compile_features(jj_vlc_diagnostics PRIVATE c_std_11)
target_compile_options(jj_vlc_diagnostics PRIVATE -Wall -Wextra -Werror)
target_link_options(jj_vlc_diagnostics PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
)
target_link_libraries(jj_vlc_diagnostics PRIVATE dl log)

find_package(lib_ass REQUIRED CONFIG)
add_library(jj_libass SHARED libass_renderer.c)
target_compile_features(jj_libass PRIVATE c_std_11)
target_compile_options(jj_libass PRIVATE -Wall -Wextra -Werror)
target_link_options(jj_libass PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
target_link_libraries(jj_libass PRIVATE lib_ass::ass log jnigraphics)
