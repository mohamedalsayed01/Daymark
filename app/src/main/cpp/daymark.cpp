#include <jni.h>
#include <llama.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <limits>
#include <memory>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
using Tokens = std::vector<llama_token>;
using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using Context = std::unique_ptr<llama_context, decltype(&llama_free)>;
using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;

constexpr int context_size = 512;
constexpr int batch_size = 32;
constexpr int output_limit = 64;
constexpr int prompt_limit = context_size - output_limit;
constexpr int max_messages = 9;
constexpr auto time_limit = std::chrono::seconds(120);

struct PendingJavaException {};
struct DeadlineExpired {};
struct QuestionTooLong {};

void check_java(JNIEnv *env) {
    if (env->ExceptionCheck()) {
        throw PendingJavaException{};
    }
}

void fail(JNIEnv *env, const char *message, const char *type = "java/io/IOException") {
    if (!env->ExceptionCheck()) {
        jclass error = env->FindClass(type);
        if (error != nullptr) {
            env->ThrowNew(error, message);
        }
    }
}

std::string read_bytes(JNIEnv *env, jbyteArray bytes, jsize limit) {
    if (bytes == nullptr) {
        throw std::invalid_argument("Missing input.");
    }
    const jsize size = env->GetArrayLength(bytes);
    if (size <= 0 || size > limit) {
        throw std::invalid_argument("Invalid input length.");
    }
    std::string result(static_cast<size_t>(size), '\0');
    env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte *>(result.data()));
    check_java(env);
    return result;
}

class Stream {
public:
    Stream(JNIEnv *env, jobject sink) : env_(env), sink_(sink) {
        if (sink == nullptr) {
            throw std::invalid_argument("Missing output stream.");
        }
        jclass type = env->GetObjectClass(sink);
        check_java(env);
        accept_ = env->GetMethodID(type, "onBytes", "([B)V");
        env->DeleteLocalRef(type);
        check_java(env);
    }

    void emit(const llama_vocab *vocab, llama_token token) const {
        // Both pinned BPE vocabularies have short pieces. Never truncate an oversized one.
        std::array<char, 1024> piece{};
        int32_t length = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, false);
        if (length < 0 || static_cast<size_t>(length) > piece.size()) {
            throw std::runtime_error("Invalid model output.");
        }
        if (length == 0) {
            return;
        }
        jbyteArray bytes = env_->NewByteArray(length);
        check_java(env_);
        if (!bytes) {
            throw std::bad_alloc();
        }
        env_->SetByteArrayRegion(bytes, 0, length, reinterpret_cast<const jbyte *>(piece.data()));
        check_java(env_);
        env_->CallVoidMethod(sink_, accept_, bytes);
        env_->DeleteLocalRef(bytes);
        check_java(env_);
    }

private:
    JNIEnv *env_;
    jobject sink_;
    jmethodID accept_{};
};

void append(Tokens &out, const llama_vocab *vocab, const std::string &text, bool markers) {
    const int32_t length = static_cast<int32_t>(text.size());
    const int32_t required = llama_tokenize(vocab, text.data(), length, nullptr, 0, false, markers);
    if (required >= 0 || required == std::numeric_limits<int32_t>::min()) {
        throw std::runtime_error("Could not tokenize text.");
    }
    const size_t start = out.size();
    out.resize(start + static_cast<size_t>(-required));
    int32_t count = llama_tokenize(vocab, text.data(), length, out.data() + start,
                                   -required, false, markers);
    if (count != -required) {
        throw std::runtime_error("Unexpected token count.");
    }
}

void message(Tokens &out, const llama_vocab *vocab, const char *role, const std::string &content) {
    append(out, vocab, std::string("<|im_start|>") + role + "\n", true);
    // Treat markers embedded in user text or earlier replies as ordinary text.
    append(out, vocab, content, false);
    append(out, vocab, "<|im_end|>\n", true);
}

Tokens prompt_for(JNIEnv *env, const llama_vocab *vocab, jobjectArray messages) {
    const jsize count = messages ? env->GetArrayLength(messages) : 0;
    if (count < 1 || count > max_messages || count % 2 != 1) {
        throw std::invalid_argument("Invalid chat history.");
    }
    Tokens prompt;
    message(prompt, vocab, "system", "You are Daymark, a helpful assistant. Answer briefly in one sentence.");
    std::vector<Tokens> turns;
    for (jsize i = 0; i < count; ++i) {
        auto bytes = static_cast<jbyteArray>(env->GetObjectArrayElement(messages, i));
        check_java(env);
        const std::string text = read_bytes(env, bytes, 65536);
        env->DeleteLocalRef(bytes);
        if (i % 2 == 0) {
            turns.emplace_back();
        }
        message(turns.back(), vocab, i % 2 == 0 ? "user" : "assistant", text);
    }
    append(turns.back(), vocab, "<|im_start|>assistant\n", true);
    size_t begin = turns.size() - 1;
    size_t used = prompt.size() + turns.back().size();
    if (used > prompt_limit) {
        throw QuestionTooLong{};
    }
    while (begin > 0 && used + turns[begin - 1].size() <= prompt_limit) {
        used += turns[--begin].size();
    }
    for (size_t i = begin; i < turns.size(); ++i) {
        prompt.insert(prompt.end(), turns[i].begin(), turns[i].end());
    }
    return prompt;
}

struct Session {
    std::atomic<bool> cancelled{false};
    Clock::time_point deadline{};
    Model model{nullptr, llama_model_free};
    Context context{nullptr, llama_free};
    Tokens decoded;

    bool interrupted() const {
        return cancelled.load(std::memory_order_relaxed) || Clock::now() >= deadline;
    }

    void check() const {
        if (cancelled.load(std::memory_order_relaxed)) {
            throw std::runtime_error("Stopped.");
        }
        if (Clock::now() >= deadline) {
            throw DeadlineExpired{};
        }
    }

    void load(const std::string &path) {
        check();
        if (model) {
            return;
        }
        if (path.find('\0') != std::string::npos) {
            throw std::invalid_argument("Invalid model path.");
        }
        auto weights = llama_model_default_params();
        weights.n_gpu_layers = 0;
        weights.use_mmap = true;
        weights.use_mlock = false;
        weights.use_extra_bufts = false;
        weights.progress_callback = [](float, void *data) {
            return !static_cast<Session *>(data)->interrupted();
        };
        weights.progress_callback_user_data = this;
        Model next_model(llama_model_load_from_file(path.c_str(), weights), llama_model_free);
        check();
        if (!next_model) {
            throw std::runtime_error("Could not load the model. Free memory and retry.");
        }
        auto params = llama_context_default_params();
        params.n_ctx = context_size;
        params.n_batch = batch_size;
        params.n_ubatch = batch_size;
        params.n_threads = 2;
        params.n_threads_batch = 2;
        params.offload_kqv = false;
        params.op_offload = false;
        params.abort_callback = [](void *data) {
            return static_cast<Session *>(data)->interrupted();
        };
        params.abort_callback_data = this;
        Context next_context(llama_init_from_model(next_model.get(), params), llama_free);
        check();
        if (!next_context || llama_n_ctx(next_context.get()) < context_size) {
            throw std::runtime_error("Could not allocate model memory.");
        }
        model = std::move(next_model);
        context = std::move(next_context);
    }

    void clear() {
        decoded.clear();
        if (context) {
            llama_memory_clear(llama_get_memory(context.get()), true);
        }
    }

    void decode(llama_token *tokens, int count) {
        check();
        int status = llama_decode(context.get(), llama_batch_get_one(tokens, count));
        check();
        if (status == 1) {
            throw std::runtime_error("Context full. Start a new chat.");
        }
        if (status == 2) {
            throw std::runtime_error("Generation interrupted. Try again.");
        }
        if (status != 0) {
            throw std::runtime_error("The model could not decode this turn. Try again.");
        }
        decoded.insert(decoded.end(), tokens, tokens + count);
    }

    int prefill(Tokens &prompt) {
        // Replay the last token even on exact matches to ensure fresh logits.
        const size_t cap = std::min(decoded.size(), prompt.size() - 1);
        size_t kept = 0;
        while (kept < cap && decoded[kept] == prompt[kept]) {
            ++kept;
        }
        auto memory = llama_get_memory(context.get());
        if (kept < decoded.size() &&
            !llama_memory_seq_rm(memory, 0, static_cast<llama_pos>(kept), -1)) {
            clear();
            kept = 0;
        }
        decoded.resize(kept);
        while (decoded.size() < prompt.size()) {
            size_t remaining = prompt.size() - decoded.size();
            decode(prompt.data() + decoded.size(),
                   static_cast<int>(std::min<size_t>(batch_size, remaining)));
        }
        return static_cast<int>(kept);
    }

    std::array<jint, 4> generate(JNIEnv *env, jobjectArray messages, const Stream &stream) {
        const auto *vocab = llama_model_get_vocab(model.get());
        Tokens prompt = prompt_for(env, vocab, messages);
        const int reused = prefill(prompt);
        Sampler sampler(llama_sampler_init_greedy(), llama_sampler_free);
        if (!sampler) {
            throw std::runtime_error("Could not initialize the sampler.");
        }
        int generated = 0;
        while (generated < output_limit) {
            check();
            llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
            if (token == LLAMA_TOKEN_NULL) {
                throw std::runtime_error("No token returned by the model.");
            }
            if (llama_vocab_is_eog(vocab, token)) {
                break;
            }
            stream.emit(vocab, token);
            ++generated;
            if (generated < output_limit) {
                decode(&token, 1);
            }
        }
        check();
        return {generated, static_cast<jint>(prompt.size()), reused, generated == output_limit};
    }
};

Session *session(jlong handle) {
    return reinterpret_cast<Session *>(static_cast<intptr_t>(handle));
}
} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) {
    try {
        llama_backend_init();
        return JNI_VERSION_1_6;
    } catch (...) {
        return JNI_ERR;
    }
}

extern "C" JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *, void *) {
    llama_backend_free();
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_daymark_watch_NativeEngine_create(JNIEnv *env, jclass, jboolean x86_device) {
    // Forced ARM translation on x86 Wear images can SIGILL in a quantized dot product.
    // Compare CPU families only. An ARM64 watch may run an ARMv7 user process.
#if defined(__i386__) || defined(__x86_64__)
    constexpr bool x86_build = true;
#else
    constexpr bool x86_build = false;
#endif
    if ((x86_device == JNI_TRUE) != x86_build) {
        return 0;
    }
    try {
        return reinterpret_cast<intptr_t>(new Session());
    } catch (...) {
        fail(env, "Could not allocate an inference session.");
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_daymark_watch_NativeEngine_begin(JNIEnv *, jclass, jlong handle) {
    auto *state = session(handle);
    state->cancelled.store(false, std::memory_order_relaxed);
    state->deadline = Clock::now() + time_limit;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_daymark_watch_NativeEngine_cancel(JNIEnv *, jclass, jlong handle) {
    session(handle)->cancelled.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_dev_daymark_watch_NativeEngine_run(JNIEnv *env, jclass, jlong handle, jbyteArray path,
                                       jobjectArray messages, jobject sink) {
    auto *state = session(handle);
    try {
        Stream output(env, sink);
        state->load(read_bytes(env, path, 4096));
        const auto summary = state->generate(env, messages, output);
        jintArray result = env->NewIntArray(static_cast<jsize>(summary.size()));
        check_java(env);
        if (!result) {
            throw std::bad_alloc();
        }
        env->SetIntArrayRegion(result, 0, static_cast<jsize>(summary.size()), summary.data());
        check_java(env);
        return result;
    } catch (const PendingJavaException &) {
        // The VM already holds the exception raised by the observer.
    } catch (const DeadlineExpired &) {
        fail(env, "Inference deadline exceeded", "java/io/InterruptedIOException");
    } catch (const QuestionTooLong &) {
        fail(env, "Prompt exceeds the context budget",
             "dev/daymark/watch/NativeEngine$QuestionTooLong");
    } catch (const std::bad_alloc &) {
        fail(env, "Not enough free memory. Try the smaller model.");
    } catch (...) {
        // Third-party exception messages can contain user text or invalid modified UTF-8.
        fail(env, "Native inference failed");
    }
    state->clear();
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_daymark_watch_NativeEngine_destroy(JNIEnv *, jclass, jlong handle) {
    delete session(handle);
}
