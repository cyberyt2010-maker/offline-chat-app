#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <cstdio>
#include <android/log.h>
#include "llama.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "llama_jni", __VA_ARGS__)

static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static std::string g_path;
static std::string g_last_error;

// التقاط آخر سطور خطأ من llama.cpp لعرضها في التطبيق بدل رسالة عامة
static void log_cb(enum ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR || level == GGML_LOG_LEVEL_WARN) {
        std::string line(text ? text : "");
        while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) line.pop_back();
        if (!line.empty()) {
            g_last_error += line;
            g_last_error += " | ";
            if (g_last_error.size() > 600)
                g_last_error = g_last_error.substr(g_last_error.size() - 600);
        }
        __android_log_print(ANDROID_LOG_ERROR, "llama_jni", "%s", text ? text : "");
    }
}

static void free_all() {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_path.clear();
}

static int try_load(const std::string &p, bool use_mmap, int n_ctx, int n_batch) {
    free_all();
    llama_model_params mp = llama_model_default_params();
    mp.load_mode = use_mmap ? LLAMA_LOAD_MODE_MMAP : LLAMA_LOAD_MODE_NONE;
    g_model = llama_model_load_from_file(p.c_str(), mp);
    if (!g_model) return 1;
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = n_ctx;
    cp.n_batch = n_batch;
    cp.n_ubatch = n_batch;
    cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
    cp.n_threads = 4;
    cp.n_threads_batch = 4;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) { free_all(); return 2; }
    g_path = p;
    return 0;
}

// 0 نجاح، 1 فشل ملف النموذج، 2 فشل السياق في كل المحاولات
extern "C" JNIEXPORT jint JNICALL
Java_com_abdr_offlinechat_LlamaEngine_nativeLoad(JNIEnv *env, jobject, jstring jpath) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    std::string p(path);
    env->ReleaseStringUTFChars(jpath, path);
    if (g_model && g_ctx && g_path == p) return 0;
    g_last_error.clear();
    llama_log_set(log_cb, nullptr);
    llama_backend_init();
    // ملف موجود فعلاً؟
    FILE *f = fopen(p.c_str(), "rb");
    if (!f) { g_last_error = "الملف ما يتفتحش: " + p; return 1; }
    fclose(f);
    // سلّم محاولات: دفعات صغيرة أولاً (ذاكرة سياق أقل على 32-bit/2GB)،
    // ثم سياق أصغر، ثم بلا mmap إذا فشل mmap
    int rc = try_load(p, true, 768, 128);
    if (rc == 0) return 0;
    int rc2 = try_load(p, true, 512, 64);
    if (rc2 == 0) return 0;
    int rc3 = try_load(p, false, 512, 64);
    if (rc3 == 0) return 0;
    // إذا وصل أي محاولة لمرحلة السياق فالملف سليم والمشكل ذاكرة/سياق
    return (rc == 2 || rc2 == 2 || rc3 == 2) ? 2 : 1;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_abdr_offlinechat_LlamaEngine_nativeLastError(JNIEnv *env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}

// callback: onToken(byte[]): Boolean  (false = توقف)
extern "C" JNIEXPORT jint JNICALL
Java_com_abdr_offlinechat_LlamaEngine_nativeGenerate(
        JNIEnv *env, jobject, jstring jprompt, jint max_tokens, jfloat temperature,
        jobject callback) {
    if (!g_model || !g_ctx) return -1;
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    const char *prompt_c = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(prompt_c);
    env->ReleaseStringUTFChars(jprompt, prompt_c);

    // إعادة ضبط KV cache لكل طلب (سياق المحادثة داخل الـ prompt)
    llama_memory_t mem = llama_get_memory(g_ctx);
    if (mem) llama_memory_clear(mem, true);

    std::vector<llama_token> tokens(prompt.size() + 16);
    int n = llama_tokenize(vocab, prompt.c_str(), (int32_t)prompt.size(),
                           tokens.data(), (int32_t)tokens.size(), true, true);
    if (n < 0) {
        tokens.resize(-n);
        n = llama_tokenize(vocab, prompt.c_str(), (int32_t)prompt.size(),
                           tokens.data(), (int32_t)tokens.size(), true, true);
        if (n < 0) return -2;
    }
    tokens.resize(n);
    // قصّ من اليسار إذا تجاوز السياق (نخلي آخر 700 توكن للـ prompt)
    const int max_prompt = 448;
    if ((int)tokens.size() > max_prompt)
        tokens.erase(tokens.begin(), tokens.begin() + (tokens.size() - max_prompt));

    for (size_t off = 0; off < tokens.size(); off += 128) {
        int chunk = (int)std::min<size_t>(128, tokens.size() - off);
        llama_batch batch = llama_batch_get_one(tokens.data() + off, chunk);
        if (llama_decode(g_ctx, batch) != 0) return -3;
    }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    jclass cb_class = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_class, "onToken", "([B)Z");

    int generated = 0;
    for (int i = 0; i < max_tokens; i++) {
        llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, id)) break;
        char buf[256];
        int len = llama_token_to_piece(vocab, id, buf, sizeof(buf), 0, true);
        if (len > 0) {
            jbyteArray arr = env->NewByteArray(len);
            env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte *>(buf));
            jboolean cont = env->CallBooleanMethod(callback, on_token, arr);
            env->DeleteLocalRef(arr);
            if (env->ExceptionCheck()) { env->ExceptionClear(); break; }
            if (!cont) break;
        }
        generated++;
        llama_batch next = llama_batch_get_one(&id, 1);
        if (llama_decode(g_ctx, next) != 0) break;
    }
    llama_sampler_free(smpl);
    return generated;
}

extern "C" JNIEXPORT void JNICALL
Java_com_abdr_offlinechat_LlamaEngine_nativeFree(JNIEnv *, jobject) {
    free_all();
}
