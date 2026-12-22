#!/bin/bash
# SPDX-License-Identifier: MIT
set -eu
python3 tests/mesa/adapter.py
gcc -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" build/mesa.c -ldl -o build/mesa.so
javac -d build/tests build/GLES30.java src/FrameClock.java src/FrameStream.java tests/mesa/Replay.java
EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 MESA_SHADER_CACHE_DISABLE=true java -cp build/tests dev.machpocket.Replay
