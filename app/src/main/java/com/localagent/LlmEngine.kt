package com.localagent

/** Contrat du moteur d'inférence. */
interface LlmEngine {
    val isReady: Boolean
    fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit)
}
