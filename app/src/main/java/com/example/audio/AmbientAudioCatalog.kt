package com.example.audio

import com.example.data.model.AmbientCategory
import com.example.data.model.AmbientSoundSpec

object AmbientAudioCatalog {
    val tracks: List<AmbientSoundSpec> = listOf(
        AmbientSoundSpec(
            id = "brown_noise",
            title = "Deep Brown Noise",
            subtitle = "Warm low-frequency rumble for deep reading focus",
            category = AmbientCategory.FOCUS,
            sourceLabel = "Built-in Studio Loop",
            url = "builtin://brown_noise"
        ),
        AmbientSoundSpec(
            id = "pink_noise",
            title = "Soft Pink Noise",
            subtitle = "Balanced velvet acoustic warmth, gentle on ears",
            category = AmbientCategory.FOCUS,
            sourceLabel = "Built-in Studio Loop",
            url = "builtin://pink_noise"
        ),
        AmbientSoundSpec(
            id = "white_noise",
            title = "Satin White Noise",
            subtitle = "Air-filtered studio white noise with zero harsh hiss",
            category = AmbientCategory.FOCUS,
            sourceLabel = "Built-in Studio Loop",
            url = "builtin://white_noise"
        ),
        AmbientSoundSpec(
            id = "ocean_waves",
            title = "Ocean Waves",
            subtitle = "Rolling sea waves crashing gently on a rocky shore",
            category = AmbientCategory.WATER,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/water/waves_crashing_on_rock_beach.ogg"
        ),
        AmbientSoundSpec(
            id = "water_stream",
            title = "Flowing Water Stream",
            subtitle = "Continuous bubbling water stream & fountain flow",
            category = AmbientCategory.WATER,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/water/fountain_water_bubbling.ogg"
        ),
        AmbientSoundSpec(
            id = "gentle_rain",
            title = "Light Rain",
            subtitle = "Soft, steady rainfall for calm focus",
            category = AmbientCategory.WATER,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/weather/light_rain.ogg"
        ),
        AmbientSoundSpec(
            id = "afternoon_storm",
            title = "Afternoon Rainstorm",
            subtitle = "Distant rolling rainstorm ambience",
            category = AmbientCategory.WATER,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/weather/afternoon_storm_long.ogg"
        ),
        AmbientSoundSpec(
            id = "chirping_birds",
            title = "Chirping Songbirds",
            subtitle = "Morning songbirds singing outdoors",
            category = AmbientCategory.NATURE,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/animals/june_songbirds.ogg"
        ),
        AmbientSoundSpec(
            id = "garden_birds",
            title = "Garden Birds",
            subtitle = "Afternoon garden songbirds & outdoor ambience",
            category = AmbientCategory.NATURE,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/animals/june_songbirds_with_crows.ogg"
        ),
        AmbientSoundSpec(
            id = "forest_breeze",
            title = "Spring Forest Breeze",
            subtitle = "Leaves rustling and gentle woodland wind",
            category = AmbientCategory.NATURE,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/ambiences/spring_day_forest.ogg"
        ),
        AmbientSoundSpec(
            id = "night_owl",
            title = "Nighttime Owl",
            subtitle = "Peaceful owl calls in quiet night woods",
            category = AmbientCategory.NIGHT,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/animals/owl_hooting.ogg"
        ),
        AmbientSoundSpec(
            id = "night_crickets",
            title = "Nighttime Crickets",
            subtitle = "Evening crickets chirping in open air",
            category = AmbientCategory.NIGHT,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/ambiences/crickets_with_distant_traffic.ogg"
        ),
        AmbientSoundSpec(
            id = "reading_cafe",
            title = "Reading Room & Café",
            subtitle = "Soft background room murmur & study ambience",
            category = AmbientCategory.FOCUS,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/ambiences/coffee_shop.ogg"
        ),
        AmbientSoundSpec(
            id = "cozy_fireplace",
            title = "Warm Fireplace",
            subtitle = "Gentle wood fire crackle for evening reading",
            category = AmbientCategory.FOCUS,
            sourceLabel = "Google Sound Library",
            url = "https://actions.google.com/sounds/v1/ambiences/fire.ogg"
        )
    )

    fun findById(id: String): AmbientSoundSpec? = tracks.firstOrNull { it.id == id }
}
