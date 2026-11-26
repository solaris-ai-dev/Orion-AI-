package com.localagent

interface LlmEngine {
    val isReady: Boolean
    fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit)
}

object NoEngine : LlmEngine {
    override val isReady = false
    override fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit) {
        throw IllegalStateException("Moteur llama.cpp non intégré : aucun modèle chargé.")
    }
}
