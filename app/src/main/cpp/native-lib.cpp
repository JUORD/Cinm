#include <jni.h>
#include <algorithm>
#include <cmath>
#include <climits>
#include <string>
#include <vector>

extern "C"
JNIEXPORT jstring JNICALL
Java_com_cinm_enhance_MainActivity_nativeGetEngineStatus(
    JNIEnv* env,
    jobject /* thiz */
) {
    const std::string status =
        "Native C++ engine: loaded\n"
        "Processing mode: traditional computer vision\n"
        "Execution: on-device";
    return env->NewStringUTF(status.c_str());
}

extern "C"
JNIEXPORT jdoubleArray JNICALL
Java_com_cinm_enhance_NativeFrameAnalyzer_analyzeLuma(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray lumaArray,
    jint width,
    jint height
) {
    if (lumaArray == nullptr || width < 3 || height < 3) {
        return nullptr;
    }

    const jsize length = env->GetArrayLength(lumaArray);
    const jlong expected = static_cast<jlong>(width) * height;
    if (expected != length) {
        return nullptr;
    }

    std::vector<jbyte> pixels(static_cast<size_t>(length));
    env->GetByteArrayRegion(lumaArray, 0, length, pixels.data());
    if (env->ExceptionCheck()) {
        return nullptr;
    }

    const auto at = [&](int x, int y) -> double {
        const size_t index = static_cast<size_t>(y) *
                             static_cast<size_t>(width) +
                             static_cast<size_t>(x);
        return static_cast<double>(
            static_cast<unsigned char>(pixels[index])
        );
    };

    double sum = 0.0;
    for (const jbyte value : pixels) {
        sum += static_cast<double>(static_cast<unsigned char>(value));
    }
    const double mean = sum / static_cast<double>(length);

    double laplacianSum = 0.0;
    double laplacianSquaredSum = 0.0;
    double gradientSum = 0.0;
    long count = 0;

    for (int y = 1; y < height - 1; ++y) {
        for (int x = 1; x < width - 1; ++x) {
            const double center = at(x, y);
            const double laplacian =
                4.0 * center -
                at(x - 1, y) -
                at(x + 1, y) -
                at(x, y - 1) -
                at(x, y + 1);

            const double gx = at(x + 1, y) - at(x - 1, y);
            const double gy = at(x, y + 1) - at(x, y - 1);
            const double gradient = std::sqrt(gx * gx + gy * gy);

            laplacianSum += laplacian;
            laplacianSquaredSum += laplacian * laplacian;
            gradientSum += gradient;
            ++count;
        }
    }

    const double divisor = count > 0 ? static_cast<double>(count) : 1.0;
    const double laplacianMean = laplacianSum / divisor;
    const double laplacianVariance =
        std::max(0.0, laplacianSquaredSum / divisor -
                          laplacianMean * laplacianMean);
    const double meanGradient = gradientSum / divisor;

    const jdouble values[3] = {mean, laplacianVariance, meanGradient};
    jdoubleArray result = env->NewDoubleArray(3);
    if (result == nullptr) {
        return nullptr;
    }
    env->SetDoubleArrayRegion(result, 0, 3, values);
    return result;
}


extern "C"
JNIEXPORT jdoubleArray JNICALL
Java_com_cinm_enhance_NativeFrameAnalyzer_analyzeMotion(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray previousArray,
    jbyteArray currentArray,
    jint width,
    jint height
) {
    if (previousArray == nullptr || currentArray == nullptr ||
        width < 16 || height < 16) {
        return nullptr;
    }

    const jsize previousLength = env->GetArrayLength(previousArray);
    const jsize currentLength = env->GetArrayLength(currentArray);
    const jlong expected = static_cast<jlong>(width) * height;
    if (expected != previousLength || expected != currentLength) {
        return nullptr;
    }

    std::vector<jbyte> previous(static_cast<size_t>(previousLength));
    std::vector<jbyte> current(static_cast<size_t>(currentLength));
    env->GetByteArrayRegion(previousArray, 0, previousLength, previous.data());
    env->GetByteArrayRegion(currentArray, 0, currentLength, current.data());
    if (env->ExceptionCheck()) {
        return nullptr;
    }

    const auto pixel = [width](const std::vector<jbyte>& image, int x, int y) {
        const size_t index = static_cast<size_t>(y) *
                             static_cast<size_t>(width) +
                             static_cast<size_t>(x);
        return static_cast<int>(
            static_cast<unsigned char>(image[index])
        );
    };

    constexpr int blockSize = 8;
    constexpr int searchRadius = 4;
    constexpr int stride = 8;
    double sumDx = 0.0;
    double sumDy = 0.0;
    double sumMagnitude = 0.0;
    double sumSad = 0.0;
    long validBlocks = 0;

    for (int by = searchRadius; by + blockSize + searchRadius < height; by += stride) {
        for (int bx = searchRadius; bx + blockSize + searchRadius < width; bx += stride) {
            long bestSad = LONG_MAX;
            int bestDx = 0;
            int bestDy = 0;

            for (int dy = -searchRadius; dy <= searchRadius; ++dy) {
                for (int dx = -searchRadius; dx <= searchRadius; ++dx) {
                    long sad = 0;
                    for (int y = 0; y < blockSize; ++y) {
                        for (int x = 0; x < blockSize; ++x) {
                            const int a = pixel(previous, bx + x, by + y);
                            const int b = pixel(current, bx + x + dx, by + y + dy);
                            sad += std::abs(a - b);
                        }
                    }
                    if (sad < bestSad) {
                        bestSad = sad;
                        bestDx = dx;
                        bestDy = dy;
                    }
                }
            }

            sumDx += static_cast<double>(bestDx);
            sumDy += static_cast<double>(bestDy);
            sumMagnitude += std::sqrt(
                static_cast<double>(bestDx * bestDx + bestDy * bestDy)
            );
            sumSad += static_cast<double>(bestSad) /
                      static_cast<double>(blockSize * blockSize);
            ++validBlocks;
        }
    }

    const double divisor = validBlocks > 0
        ? static_cast<double>(validBlocks) : 1.0;
    const jdouble values[5] = {
        sumDx / divisor,
        sumDy / divisor,
        sumMagnitude / divisor,
        sumSad / divisor,
        static_cast<double>(validBlocks)
    };

    jdoubleArray result = env->NewDoubleArray(5);
    if (result == nullptr) {
        return nullptr;
    }
    env->SetDoubleArrayRegion(result, 0, 5, values);
    return result;
}
