package com.dragony.bitkibakimi.data

import com.dragony.bitkibakimi.R

/**
 * Common house plants with typical indoor intervals (days). These are starting points: the
 * user can change every value. Feeding is for the growing season (spring-summer).
 */
object BitkiPresets {

    val all: List<BitkiPreset> = listOf(
        BitkiPreset("pothos", R.string.bitki_p_pothos, "Epipremnum aureum", "🌿", 7, 30, BitkiLight.MEDIUM, R.string.bitki_tip_pothos),
        BitkiPreset("monstera", R.string.bitki_p_monstera, "Monstera deliciosa", "🌿", 7, 30, BitkiLight.BRIGHT, R.string.bitki_tip_monstera),
        BitkiPreset("succulent", R.string.bitki_p_succulent, "Echeveria, Crassula…", "🪴", 14, 60, BitkiLight.DIRECT, R.string.bitki_tip_succulent),
        BitkiPreset("cactus", R.string.bitki_p_cactus, "Cactaceae", "🌵", 21, 90, BitkiLight.DIRECT, R.string.bitki_tip_cactus),
        BitkiPreset("orchid", R.string.bitki_p_orchid, "Phalaenopsis", "🌸", 7, 30, BitkiLight.BRIGHT, R.string.bitki_tip_orchid),
        BitkiPreset("snake", R.string.bitki_p_snake, "Dracaena trifasciata", "🪴", 14, 60, BitkiLight.LOW, R.string.bitki_tip_snake),
        BitkiPreset("zz", R.string.bitki_p_zz, "Zamioculcas zamiifolia", "🌿", 14, 60, BitkiLight.LOW, R.string.bitki_tip_zz),
        BitkiPreset("peace_lily", R.string.bitki_p_peace_lily, "Spathiphyllum", "🤍", 5, 30, BitkiLight.MEDIUM, R.string.bitki_tip_peace_lily),
        BitkiPreset("rubber", R.string.bitki_p_rubber, "Ficus elastica", "🌳", 7, 30, BitkiLight.BRIGHT, R.string.bitki_tip_rubber),
        BitkiPreset("ficus", R.string.bitki_p_ficus, "Ficus benjamina", "🌳", 7, 30, BitkiLight.BRIGHT, R.string.bitki_tip_ficus),
        BitkiPreset("aloe", R.string.bitki_p_aloe, "Aloe vera", "🌵", 14, 60, BitkiLight.DIRECT, R.string.bitki_tip_aloe),
        BitkiPreset("spider", R.string.bitki_p_spider, "Chlorophytum comosum", "🌱", 5, 30, BitkiLight.MEDIUM, R.string.bitki_tip_spider),
        BitkiPreset("violet", R.string.bitki_p_violet, "Saintpaulia", "💜", 5, 21, BitkiLight.BRIGHT, R.string.bitki_tip_violet),
        BitkiPreset("geranium", R.string.bitki_p_geranium, "Pelargonium", "🌺", 3, 14, BitkiLight.DIRECT, R.string.bitki_tip_geranium),
        BitkiPreset("dieffenbachia", R.string.bitki_p_dieffenbachia, "Dieffenbachia", "🍃", 6, 30, BitkiLight.MEDIUM, R.string.bitki_tip_dieffenbachia),
        BitkiPreset("yucca", R.string.bitki_p_yucca, "Yucca elephantipes", "🌴", 14, 60, BitkiLight.BRIGHT, R.string.bitki_tip_yucca),
        BitkiPreset("basil", R.string.bitki_p_basil, "Ocimum basilicum", "🌿", 2, 14, BitkiLight.DIRECT, R.string.bitki_tip_basil),
        BitkiPreset("rosemary", R.string.bitki_p_rosemary, "Salvia rosmarinus", "🌿", 7, 45, BitkiLight.DIRECT, R.string.bitki_tip_rosemary),
        BitkiPreset("lavender", R.string.bitki_p_lavender, "Lavandula", "💐", 10, 60, BitkiLight.DIRECT, R.string.bitki_tip_lavender),
        BitkiPreset("fern", R.string.bitki_p_fern, "Nephrolepis exaltata", "🌿", 3, 30, BitkiLight.MEDIUM, R.string.bitki_tip_fern),
    )

    fun of(key: String?): BitkiPreset? = if (key.isNullOrBlank()) null else all.firstOrNull { it.key == key }
}
