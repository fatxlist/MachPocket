#!/bin/bash
# SPDX-License-Identifier: MIT
# Run from the repository root with an ARM64 compiler and its flags.
set -euo pipefail
mkdir -p build/deps
cd build/deps
fetch(){
    if [[ ! -f $1 ]]; then
        curl --retry 3 -fsSL "$2" -o "$1.part"
        echo "$3  $1.part" | sha256sum -c -
        mv "$1.part" "$1"
    fi
    echo "$3  $1" | sha256sum -c -
}
fetch sqlite.zip https://www.sqlite.org/2025/sqlite-amalgamation-3500400.zip 1d3049dd0f830a025a53105fc79fd2ab9431aea99e137809d064d8ee8356b032
fetch z.tar.gz https://github.com/madler/zlib/releases/download/v1.3.1/zlib-1.3.1.tar.gz 9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23
unzip -oq sqlite.zip
tar xzf z.tar.gz
opts=(-Os -fPIC -ffixed-x18 -fvisibility=hidden -fno-stack-protector -ffunction-sections -fdata-sections)
"$@" "${opts[@]}" -DSQLITE_OS_OTHER=1 -DSQLITE_THREADSAFE=0 -DSQLITE_TEMP_STORE=3 \
    -DSQLITE_OMIT_LOAD_EXTENSION -DSQLITE_OMIT_WAL -DSQLITE_OMIT_DEPRECATED -DSQLITE_OMIT_SHARED_CACHE \
    -DSQLITE_OMIT_UTF16 -DSQLITE_OMIT_DESERIALIZE \
    -DSQLITE_MAX_MMAP_SIZE=0 -DSQLITE_DEFAULT_MEMSTATUS=0 -DSQLITE_MAX_LENGTH=16777216 -DSQLITE_MAX_SQL_LENGTH=1048576 \
    -c sqlite-amalgamation-3500400/sqlite3.c -o sqlite.o
"$@" "${opts[@]}" -c zlib-1.3.1/{adler32,compress,crc32,deflate,infback,inffast,inflate,inftrees,trees,uncompr,zutil}.c
