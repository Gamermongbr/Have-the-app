package com.example.tts

import com.example.data.model.NeuralVoiceModelSpec

object NeuralVoiceCatalog {
    val models: List<NeuralVoiceModelSpec> = listOf(
        NeuralVoiceModelSpec(
            id = "kitten_nano_v0_8_int8",
            displayName = "Kitten TTS Nano 0.8 (8 Voices)",
            subtitle = "Fast 15M INT8 Nano • Includes Otis, Jasper, Leo, Bella & More",
            accentTag = "US",
            localeTag = "en-US",
            isMale = true,
            qualityTag = "Nano 0.8",
            approxSizeMb = 30,
            archiveName = "kitten-nano-en-v0_8-int8.tar.bz2",
            samplePhrase = "Hello. You are listening to Kitten TTS Nano zero point eight, delivering smooth offline reading effortlessly.",
            expectedSpeakers = 8
        ),
        NeuralVoiceModelSpec(
            id = "kitten_nano_v0_2_fp16",
            displayName = "Kitten TTS Nano 0.2 (8 Voices)",
            subtitle = "Ultra-Compact FP16 Nano • Smooth 8-Voice Offline Narrator",
            accentTag = "US",
            localeTag = "en-US",
            isMale = true,
            qualityTag = "Nano 0.2",
            approxSizeMb = 25,
            archiveName = "kitten-nano-en-v0_2-fp16.tar.bz2",
            samplePhrase = "Welcome back to your book. Kitten TTS Nano keeps every page clear, responsive, and completely offline.",
            expectedSpeakers = 8
        )
    )

    fun findById(id: String): NeuralVoiceModelSpec? = models.firstOrNull { it.id == id }
}
