#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <string>
#include <vector>
#include "llama.h"

static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static std::atomic<bool> g_stop{false};
static std::vector<llama_token> g_cache;  // tokens déjà présents dans le KV cache
static const int CHUNK = 256;

// Longueur du préfixe qui se termine sur une frontière UTF-8 complète.
static size_t utf8_complete(const std::string &s) {
    size_t n = s.size(), i = n;
    int back = 0;
    while (i > 0 && back < 4 && ((unsigned char)s[i - 1] & 0xC0) == 0x80) { i--; back++; }
    if (i == 0) return n;
    unsigned char c = s[i - 1];
    int need = c >= 0xF0 ? 4 : c >= 0xE0 ? 3 : c >= 0xC0 ? 2 : 1;
    return (need > back + 1) ? i - 1 : n;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_localagent_LlamaEngine_nativeLoad(JNIEnv *env, jobject, jstring path, jint nCtx, jint threads) {
    g_cache.clear();
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_free_model(g_model); g_model = nullptr; }
    const char *p = env->GetStringUTFChars(path, nullptr);
    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    g_model = llama_load_model_from_file(p, mp);
    env->ReleaseStringUTFChars(path, p);
    if (!g_model) return JNI_FALSE;
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = nCtx; cp.n_batch = CHUNK; cp.n_ubatch = CHUNK;
    cp.n_threads = threads; cp.n_threads_batch = threads;
    g_ctx = llama_new_context_with_model(g_model, cp);
    return g_ctx ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_localagent_LlamaEngine_nativeStop(JNIEnv *, jobject) { g_stop = true; }

extern "C" JNIEXPORT void JNICALL
Java_com_localagent_LlamaEngine_nativeGenerate(JNIEnv *env, jobject, jstring prompt, jint maxTokens, jobject cb) {
    if (!g_model || !g_ctx) return;
    g_stop = false;
    jmethodID onToken = env->GetMethodID(env->GetObjectClass(cb), "onToken", "(Ljava/lang/String;)V");
    const char *pc = env->GetStringUTFChars(prompt, nullptr);
    std::string text(pc);
    env->ReleaseStringUTFChars(prompt, pc);

    int n = -llama_tokenize(g_model, text.c_str(), text.size(), nullptr, 0, true, true);
    if (n <= 0) return;
    std::vector<llama_token> toks(n);
    llama_tokenize(g_model, text.c_str(), text.size(), toks.data(), n, true, true);
    int nctx = llama_n_ctx(g_ctx);
    if (n >= nctx - 8) { g_cache.clear(); llama_kv_cache_clear(g_ctx); return; }
    if (n + maxTokens > nctx) maxTokens = nctx - n;

    // Réutilise le KV cache pour le début commun (system prompt, tours précédents).
    size_t common = 0;
    while (common < g_cache.size() && common < toks.size() && g_cache[common] == toks[common]) common++;
    if (common >= toks.size()) common = toks.size() - 1;
    llama_kv_cache_seq_rm(g_ctx, 0, (llama_pos)common, -1);
    g_cache.resize(common);

    // Décode le reste du prompt par morceaux (évite de dépasser n_batch).
    for (size_t i = common; i < toks.size() && !g_stop; i += CHUNK) {
        int len = (int)std::min<size_t>(CHUNK, toks.size() - i);
        llama_batch b = llama_batch_get_one(toks.data() + i, len);
        if (llama_decode(g_ctx, b) != 0) { g_cache.clear(); llama_kv_cache_clear(g_ctx); return; }
        g_cache.insert(g_cache.end(), toks.begin() + i, toks.begin() + i + len);
    }
    if (g_stop) return;

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.3f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    std::string pending;
    for (int i = 0; i < maxTokens && !g_stop; i++) {
        llama_token tok = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_token_is_eog(g_model, tok)) break;
        char buf[256];
        int len = llama_token_to_piece(g_model, tok, buf, sizeof(buf), 0, true);
        if (len > 0) pending.append(buf, len);
        size_t ok = utf8_complete(pending);
        if (ok > 0) {
            jstring js = env->NewStringUTF(pending.substr(0, ok).c_str());
            env->CallVoidMethod(cb, onToken, js);
            env->DeleteLocalRef(js);
            pending.erase(0, ok);
        }
        llama_batch b = llama_batch_get_one(&tok, 1);
        if (llama_decode(g_ctx, b) != 0) break;
        g_cache.push_back(tok);
    }
    llama_sampler_free(smpl);
}
