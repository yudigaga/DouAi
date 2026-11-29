cmake_minimum_required(VERSION 3.22.1)
project(douai_comment_audio C)

add_library(douai_comment_audio SHARED comment_audio.c)
target_compile_options(douai_comment_audio PRIVATE -Wall -Wextra -fvisibility=hidden)
target_link_options(douai_comment_audio PRIVATE -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384)
