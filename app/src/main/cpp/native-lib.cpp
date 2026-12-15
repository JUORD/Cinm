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
        width < 24 || height < 24) {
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
        return static_cast<int>(static_cast<unsigned char>(image[index]));
    };

    struct MotionVector { int dx; int dy; double magnitude; double sad; };
    std::vector<MotionVector> vectors;
    constexpr int blockSize = 8;
    constexpr int searchRadius = 4;
    constexpr int stride = 8;
    long totalBlocks = 0;
    double totalSad = 0.0;

    for (int by = searchRadius; by + blockSize + searchRadius < height; by += stride) {
        for (int bx = searchRadius; bx + blockSize + searchRadius < width; bx += stride) {
            ++totalBlocks;
            double sum = 0.0;
            double sumSquared = 0.0;
            for (int y = 0; y < blockSize; ++y) {
                for (int x = 0; x < blockSize; ++x) {
                    const double value = pixel(previous, bx + x, by + y);
                    sum += value;
                    sumSquared += value * value;
                }
            }
            const double count = static_cast<double>(blockSize * blockSize);
            const double variance = std::max(0.0, sumSquared / count - (sum / count) * (sum / count));
            // Flat blocks do not contain enough structure for reliable matching.
            if (variance < 18.0) continue;

            long bestSad = LONG_MAX;
            long secondBestSad = LONG_MAX;
            int bestDx = 0;
            int bestDy = 0;

            for (int dy = -searchRadius; dy <= searchRadius; ++dy) {
                for (int dx = -searchRadius; dx <= searchRadius; ++dx) {
                    long sad = 0;
                    for (int y = 0; y < blockSize; ++y) {
                        for (int x = 0; x < blockSize; ++x) {
                            sad += std::abs(
                                pixel(previous, bx + x, by + y) -
                                pixel(current, bx + x + dx, by + y + dy)
                            );
                        }
                    }
                    if (sad < bestSad) {
                        secondBestSad = bestSad;
                        bestSad = sad;
                        bestDx = dx;
                        bestDy = dy;
                    } else if (sad < secondBestSad) {
                        secondBestSad = sad;
                    }
                }
            }

            const double normalizedSad = static_cast<double>(bestSad) / count;
            const double uniqueness = secondBestSad == LONG_MAX
                ? 0.0
                : static_cast<double>(secondBestSad - bestSad) /
                  std::max(1.0, static_cast<double>(secondBestSad));
            // Reject very poor matches and ambiguous repeated-pattern matches.
            if (normalizedSad > 42.0 || uniqueness < 0.025) continue;

            vectors.push_back({
                bestDx,
                bestDy,
                std::sqrt(static_cast<double>(bestDx * bestDx + bestDy * bestDy)),
                normalizedSad
            });
            totalSad += normalizedSad;
        }
    }

    if (vectors.empty()) {
        const jdouble emptyValues[6] = {0.0, 0.0, 0.0, 0.0, 0.0, 0.0};
        jdoubleArray result = env->NewDoubleArray(6);
        if (result != nullptr) env->SetDoubleArrayRegion(result, 0, 6, emptyValues);
        return result;
    }

    std::vector<int> dxValues;
    std::vector<int> dyValues;
    std::vector<double> magnitudeValues;
    dxValues.reserve(vectors.size());
    dyValues.reserve(vectors.size());
    magnitudeValues.reserve(vectors.size());
    for (const auto& vector : vectors) {
        dxValues.push_back(vector.dx);
        dyValues.push_back(vector.dy);
        magnitudeValues.push_back(vector.magnitude);
    }
    const auto medianInt = [](std::vector<int>& values) -> double {
        const size_t middle = values.size() / 2;
        std::nth_element(values.begin(), values.begin() + middle, values.end());
        if (values.size() % 2 == 1) return values[middle];
        const int upper = values[middle];
        std::nth_element(values.begin(), values.begin() + middle - 1, values.end());
        return (static_cast<double>(values[middle - 1]) + upper) / 2.0;
    };
    const auto medianDouble = [](std::vector<double>& values) -> double {
        const size_t middle = values.size() / 2;
        std::nth_element(values.begin(), values.begin() + middle, values.end());
        if (values.size() % 2 == 1) return values[middle];
        const double upper = values[middle];
        std::nth_element(values.begin(), values.begin() + middle - 1, values.end());
        return (values[middle - 1] + upper) / 2.0;
    };

    const double medianDx = medianInt(dxValues);
    const double medianDy = medianInt(dyValues);
    const double medianMagnitude = medianDouble(magnitudeValues);
    const double meanSad = totalSad / static_cast<double>(vectors.size());
    const double confidence = totalBlocks > 0
        ? static_cast<double>(vectors.size()) / static_cast<double>(totalBlocks)
        : 0.0;

    const jdouble values[6] = {
        medianDx,
        medianDy,
        medianMagnitude,
        meanSad,
        static_cast<double>(vectors.size()),
        confidence
    };
    jdoubleArray result = env->NewDoubleArray(6);
    if (result == nullptr) return nullptr;
    env->SetDoubleArrayRegion(result, 0, 6, values);
    return result;
}
