// Link the app's ARM release objects into a standalone Android executable.
// The fixture supplies only the JNIEnv calls used by a single streamed turn.
#include <jni.h>

#include <algorithm>
#include <array>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

extern "C" {
jlong Java_dev_daymark_watch_NativeEngine_create(JNIEnv *, jclass, jboolean);
void Java_dev_daymark_watch_NativeEngine_begin(JNIEnv *, jclass, jlong);
jintArray Java_dev_daymark_watch_NativeEngine_run(JNIEnv *, jclass, jlong, jbyteArray,
                                                  jobjectArray, jobject);
void Java_dev_daymark_watch_NativeEngine_destroy(JNIEnv *, jclass, jlong);
}

struct _jmethodID {};

namespace {
_jclass klass;
_jmethodID accept;
_jobjectArray messages;
_jbyteArray model, prompt, piece;
_jintArray stats;
_jobject observer;
const std::string question = "What is the capital of France?";
std::string filename, fragment, answer, error;
std::array<jint, 4> scores{};

void require(bool condition, const char *what) {
    if (!condition) {
        std::fprintf(stderr, "FAILED: %s %s\n", what, error.c_str());
        std::exit(EXIT_FAILURE);
    }
}

JNINativeInterface fixture() {
    JNINativeInterface f{};
    f.GetObjectClass = [](JNIEnv *, jobject target) -> jclass {
        require(target == &observer, "observer");
        return &klass;
    };
    f.ExceptionCheck = [](JNIEnv *) -> jboolean { return error.empty() ? JNI_FALSE : JNI_TRUE; };
    f.FindClass = [](JNIEnv *, const char *) -> jclass { return &klass; };
    f.ThrowNew = [](JNIEnv *, jclass, const char *msg) -> jint {
        error = msg;
        return 0;
    };
    f.DeleteLocalRef = [](JNIEnv *, jobject) { /* Fixture objects have static storage. */ };
    f.GetMethodID = [](JNIEnv *, jclass, const char *name, const char *sig) -> jmethodID {
        require(!std::strcmp(name, "onBytes") && !std::strcmp(sig, "([B)V"), "signature");
        return &accept;
    };
    f.GetArrayLength = [](JNIEnv *, jarray array) -> jsize {
        if (array == &messages) {
            return 1;
        }
        require(array == &model || array == &prompt, "array identity");
        return static_cast<jsize>((array == &model ? filename : question).size());
    };
    f.GetObjectArrayElement = [](JNIEnv *, jobjectArray array, jsize index) -> jobject {
        require(array == &messages && index == 0, "messages");
        return &prompt;
    };
    f.GetByteArrayRegion = [](JNIEnv *, jbyteArray array, jsize off, jsize len, jbyte *buffer) {
        require(array == &model || array == &prompt, "input identity");
        const auto &input = array == &model ? filename : question;
        require(off == 0 && static_cast<size_t>(len) == input.size(), "input length");
        std::memcpy(buffer, input.data(), input.size());
    };
    f.NewByteArray = [](JNIEnv *, jsize length) -> jbyteArray {
        require(length > 0 && length <= 1024, "piece size");
        fragment.resize(length);
        return &piece;
    };
    f.SetByteArrayRegion = [](JNIEnv *, jbyteArray array, jsize off, jsize len, const jbyte *buffer) {
        require(array == &piece && off == 0 && static_cast<size_t>(len) == fragment.size(),
                "piece length");
        std::memcpy(fragment.data(), buffer, fragment.size());
    };
    f.CallVoidMethodV = [](JNIEnv *, jobject target, jmethodID method, va_list args) {
        require(target == &observer && method == &accept && va_arg(args, jbyteArray) == &piece,
                "sink");
        answer += fragment;
    };
    f.NewIntArray = [](JNIEnv *, jsize length) -> jintArray {
        require(length == 4, "stats size");
        return &stats;
    };
    f.SetIntArrayRegion = [](JNIEnv *, jintArray array, jsize off, jsize len, const jint *data) {
        require(array == &stats && off == 0 && len == 4, "stats");
        std::copy_n(data, scores.size(), scores.begin());
    };
    return f;
}
} // namespace

int main(int argc, char **argv) {
    require(argc == 2, "Expected a single model path");
    filename = argv[1];
    require(!filename.empty() && filename.size() <= 4096, "model path length");
    const auto table = fixture();
    JNIEnv env{&table};
    require(JNI_OnLoad(nullptr, nullptr) == JNI_VERSION_1_6, "backend");
    require(Java_dev_daymark_watch_NativeEngine_create(&env, &klass, JNI_TRUE) == 0,
            "refuse x86 host");
    const auto handle = Java_dev_daymark_watch_NativeEngine_create(&env, &klass, JNI_FALSE);
    require(handle != 0 && error.empty(), "ARM session");

    std::string first;
    for (int i = 0; i < 2; ++i) {
        std::printf("Starting %d in %zu-bit process\n", i + 1, sizeof(void *) * 8);
        std::fflush(stdout);
        const auto start = std::chrono::steady_clock::now();
        answer.clear();
        Java_dev_daymark_watch_NativeEngine_begin(&env, &klass, handle);
        auto result = Java_dev_daymark_watch_NativeEngine_run(&env, &klass, handle, &model,
                                                              &messages, &observer);
        require(error.empty() && result == &stats, "inference");
        const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - start);
        std::printf("Generated %d, prompt %d, reused %d, limited %d, %lld ms. %s\n",
                    scores[0], scores[1], scores[2], scores[3],
                    static_cast<long long>(elapsed.count()), answer.c_str());
        std::fflush(stdout);
        require(answer.find("Paris") != std::string::npos && scores[0] > 0 && scores[0] <= 64,
                "expected answer");
        require(scores[1] > 0 && scores[1] + scores[0] <= 512 && !scores[3], "context");
        require(scores[2] == (i == 0 ? 0 : scores[1] - 1), "cache");
        if (i == 0) {
            first = answer;
        } else {
            require(first == answer, "repeatability");
        }
    }
    Java_dev_daymark_watch_NativeEngine_destroy(&env, &klass, handle);
    JNI_OnUnload(nullptr, nullptr);
    std::puts("PASS");
}
