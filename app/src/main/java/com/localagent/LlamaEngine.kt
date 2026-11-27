package com.localagent

fun interface TokenCallback { fun onToken(t: String) }

class LlamaEngine : LlmEngine {
    companion object { init { System.loadLibrary("llama_jni") } }

    private var ready = false
    override val isReady get() = ready

    private external fun nativeLoad(path: String, nCtx: Int, threads: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int, cb: TokenCallback)
    private external fun nativeStop()

    fun load(path: String, nCtx: Int, threads: Int): Boolean {
        ready = nativeLoad(path, nCtx, threads)
        return ready
    }
    fun stop() = nativeStop()

    override fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit) {
        check(ready) { "Modèle non chargé" }
        nativeGenerate(prompt, maxTokens) { onToken(it) }
    }
}
