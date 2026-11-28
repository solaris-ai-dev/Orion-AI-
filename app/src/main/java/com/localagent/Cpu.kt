package com.localagent
import java.io.File

object Cpu {
    /** Nombre de threads conseillé : les cœurs performants uniquement (2 à 4). */
    fun recommendedThreads(): Int {
        val n = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until n).mapNotNull { i ->
            try { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() } catch (e: Exception) { null }
        }
        if (freqs.isEmpty()) return (n / 2).coerceIn(2, 4)
        val top = freqs.max()
        return freqs.count { it >= top * 0.8 }.coerceIn(2, 4)
    }
}
