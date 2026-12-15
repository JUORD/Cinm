#include <jni.h>
#include <string>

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
