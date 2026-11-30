package com.localagent
import java.io.File

fun interface TokenCallback { fun onToken(t: String) }

class LlamaEngine : LlmEngine {
    companion object { init { System.loadLibrary("llama_jni") } }

    private var ready = false
    override val isReady get() = ready

    /** Contexte réellement utilisé : limité à 2048 pour les gros modèles (> 1,5 Go) afin de tenir en RAM. */
    @Volatile var contextSize = 2048
        private set

    private external fun nativeLoad(path: String, nCtx: Int, threads: Int): Boolean
    private external fun nativeGenerate(prompt: String, maxTokens: Int, cb: TokenCallback)
    private external fun nativeStop()

    fun load(path: String, nCtx: Int, threads: Int): Boolean {
        val big = File(path).length() > 1_500_000_000L
        contextSize = if (big) minOf(nCtx, 2048) else nCtx
        ready = nativeLoad(path, contextSize, threads)
        return ready
    }
    fun stop() = nativeStop()

    override fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit) {
        check(ready) { "Modèle non chargé" }
        nativeGenerate(prompt, maxTokens) { onToken(it) }
    }
}
