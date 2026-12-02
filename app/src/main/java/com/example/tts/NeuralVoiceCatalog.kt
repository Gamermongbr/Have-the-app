package com.example.tts

import com.example.data.model.NeuralVoiceModelSpec

object NeuralVoiceCatalog {
    val models: List<NeuralVoiceModelSpec> = listOf(
        NeuralVoiceModelSpec(
            id = "ryan_us_high",
            displayName = "Ryan (Studio HD)",
            subtitle = "American Male • Rich, Calm Audiobook Voice",
            accentTag = "US",
            localeTag = "en-US",
            isMale = true,
            qualityTag = "Studio HD",
            approxSizeMb = 112,
            archiveName = "vits-piper-en_US-ryan-high.tar.bz2",
            samplePhrase = "Good evening. Settle in comfortably, and let us follow along word by word through this chapter."
        ),
        NeuralVoiceModelSpec(
            id = "joe_us_medium",
            displayName = "Joe (Warm Baritone)",
            subtitle = "American Male • Natural Everyday Narrator",
            accentTag = "US",
            localeTag = "en-US",
            isMale = true,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_US-joe-medium.tar.bz2",
            samplePhrase = "Every clear page reads smoothly when the voice sounds relaxed, human, and unhurried."
        ),
        NeuralVoiceModelSpec(
            id = "bryce_us_medium",
            displayName = "Bryce (Clear US)",
            subtitle = "American Male • Crisp Non-Fiction Delivery",
            accentTag = "US",
            localeTag = "en-US",
            isMale = true,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_US-bryce-medium.tar.bz2",
            samplePhrase = "Precision and natural cadence keep essays, manuals, and long articles effortless to absorb."
        ),
        NeuralVoiceModelSpec(
            id = "alan_uk_medium",
            displayName = "Alan (British)",
            subtitle = "British Male • Calm Editorial Reader",
            accentTag = "UK",
            localeTag = "en-GB",
            isMale = true,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_GB-alan-medium.tar.bz2",
            samplePhrase = "Good day. Follow each highlighted word closely as we explore the pages ahead."
        ),
        NeuralVoiceModelSpec(
            id = "northern_uk_male",
            displayName = "Northern British Male",
            subtitle = "British Male • Deep Storytelling Tone",
            accentTag = "UK",
            localeTag = "en-GB",
            isMale = true,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_GB-northern_english_male-medium.tar.bz2",
            samplePhrase = "A grounded, realistic British voice turns dense documents into an engaging audiobook."
        ),
        NeuralVoiceModelSpec(
            id = "lessac_us_high",
            displayName = "Lessac (Studio HD)",
            subtitle = "American Female • Expressive Literary Voice",
            accentTag = "US",
            localeTag = "en-US",
            isMale = false,
            qualityTag = "Studio HD",
            approxSizeMb = 112,
            archiveName = "vits-piper-en_US-lessac-high.tar.bz2",
            samplePhrase = "Clean typography and realistic neural speech make long reading sessions a pleasure."
        ),
        NeuralVoiceModelSpec(
            id = "amy_us_medium",
            displayName = "Amy (Smooth US)",
            subtitle = "American Female • Warm Conversational Tone",
            accentTag = "US",
            localeTag = "en-US",
            isMale = false,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_US-amy-medium.tar.bz2",
            samplePhrase = "Tap any line on the page to start listening immediately with realistic offline speech."
        ),
        NeuralVoiceModelSpec(
            id = "cori_uk_high",
            displayName = "Cori (British HD)",
            subtitle = "British Female • Studio Audiobook Voice",
            accentTag = "UK",
            localeTag = "en-GB",
            isMale = false,
            qualityTag = "Studio HD",
            approxSizeMb = 112,
            archiveName = "vits-piper-en_GB-cori-high.tar.bz2",
            samplePhrase = "Measured phrasing and crisp British pronunciation bring every sentence to life."
        ),
        NeuralVoiceModelSpec(
            id = "alba_uk_medium",
            displayName = "Alba (Scottish UK)",
            subtitle = "British Female • Gentle Melodic Cadence",
            accentTag = "UK",
            localeTag = "en-GB",
            isMale = false,
            qualityTag = "Natural",
            approxSizeMb = 63,
            archiveName = "vits-piper-en_GB-alba-medium.tar.bz2",
            samplePhrase = "Sit back and enjoy effortless, calm narration completely offline on your device."
        )
    )

    fun findById(id: String): NeuralVoiceModelSpec? = models.firstOrNull { it.id == id }
}
