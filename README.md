# CINM Enhance

Android video enhancement using traditional computer vision. Processing is designed to run locally on-device; no AI models or cloud processing.

## Current milestone
- Kotlin Android application shell
- C++ native library connected through JNI
- MediaCodec integration planned next
- OpenCV integration after the first native build is verified

## Requirements
- Android Studio and JDK 17
- Android SDK Platform 35
- Android NDK 27.2.12479018
- CMake 3.22.1 or newer

## Build
Open this repository in Android Studio, allow Gradle sync, then build the `:app` module. The Gradle wrapper will be added during build setup.

## Engineering principles
1. Preserve the original input file.
2. Process video as a bounded stream; never load an entire video into RAM.
3. Keep analysis separate from enhancement.
4. Measure quality and temporal stability, not sharpness alone.
5. Never claim to restore information absent from the source.
6. Make CPU processing the reliable baseline; add GPU paths only after correctness tests.

See [architecture](documentation/architecture.md), [algorithms](documentation/algorithms.md), and [performance](documentation/performance.md).
