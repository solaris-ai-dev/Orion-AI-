package com.localagent

fun interface TokenCallback { fun onToken(t: String) }

class LlamaEngine : LlmEngine {
    companion object { init { System.loadLibrary("llama_jni") } }

    private var ready = false
    override val isReady get() = ready

    private external fun nativeLoad(path: String, nCtx: Int, threads: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int, cb: TokenCallback)
    private external fun nativeStop()

    fun load(path: String, nCtx: Int = 2048): Boolean {
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        ready = nativeLoad(path, nCtx, threads)
        return ready
    }
    fun stop() = nativeStop()

    override fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit) {
        check(ready) { "Modèle non chargé" }
        nativeGenerate(prompt, maxTokens) { onToken(it) }
    }

    /** Format ChatML (Qwen). */
    fun chat(user: String, onToken: (String) -> Unit) {
        val p = "<|im_start|>system\nTu es un assistant de programmation concis.<|im_end|>\n" +
            "<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
        generate(p, 512, onToken)
    }
}
