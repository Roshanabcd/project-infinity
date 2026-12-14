package com.example.game.player

import com.example.game.settings.parseFlatJsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class BodyPreset(val displayName: String, val assetPath: String) {
    MALE("Male", "models/character_male.glb"),
    FEMALE("Female", "models/character_female.glb")
}

enum class HairstylePreset(val displayName: String, val primitiveSlotName: String) {
    SHORT_FADE("Short Fade", "hair_short_fade"),
    SWEPT_WAVE("Swept Wave", "hair_swept_wave"),
    PONYTAIL("Ponytail", "hair_ponytail")
}

data class ColorSwatch(
    val id: String,
    val label: String,
    val r: Float,
    val g: Float,
    val b: Float
) {
    val hexArgb: Long
        get() {
            val ri = (r * 255f).toInt().coerceIn(0, 255)
            val gi = (g * 255f).toInt().coerceIn(0, 255)
            val bi = (b * 255f).toInt().coerceIn(0, 255)
            return 0xFF000000L or (ri.toLong() shl 16) or (gi.toLong() shl 8) or bi.toLong()
        }
}

enum class OutfitPreset(
    val displayName: String,
    val subtitle: String,
    val shirtColorId: String,
    val trouserColorId: String,
    val shoeColorId: String,
    val topRoughness: Float,
    val bottomRoughness: Float,
    val topMetallic: Float
) {
    SUNSET_STREETWEAR(
        displayName = "Sunset Streetwear",
        subtitle = "Matte twill jacket · Indigo denim · White trainers",
        shirtColorId = "navy",
        trouserColorId = "indigo",
        shoeColorId = "white",
        topRoughness = 0.72f,
        bottomRoughness = 0.84f,
        topMetallic = 0.04f
    ),
    DOWNTOWN_EXECUTIVE(
        displayName = "Downtown Luxe",
        subtitle = "Satin-sheen charcoal coat · Slate tailored pants · Onyx lows",
        shirtColorId = "charcoal",
        trouserColorId = "slate",
        shoeColorId = "black",
        topRoughness = 0.44f,
        bottomRoughness = 0.62f,
        topMetallic = 0.14f
    ),
    COASTAL_RUNNER(
        displayName = "Coastal Runner",
        subtitle = "Athletic coral windbreaker · Olive joggers · Amber runners",
        shirtColorId = "coral",
        trouserColorId = "olive",
        shoeColorId = "amber",
        topRoughness = 0.50f,
        bottomRoughness = 0.78f,
        topMetallic = 0.08f
    )
}

object CharacterPalettes {
    val skinTones = listOf(
        ColorSwatch("fair", "Fair", 0.96f, 0.83f, 0.75f),
        ColorSwatch("warm_light", "Warm Light", 0.90f, 0.74f, 0.62f),
        ColorSwatch("olive", "Medium Olive", 0.80f, 0.63f, 0.49f),
        ColorSwatch("golden", "Golden Tan", 0.71f, 0.51f, 0.37f),
        ColorSwatch("brown", "Rich Brown", 0.53f, 0.35f, 0.24f),
        ColorSwatch("espresso", "Deep Espresso", 0.36f, 0.23f, 0.16f)
    )

    val hairColors = listOf(
        ColorSwatch("black", "Jet Black", 0.12f, 0.11f, 0.11f),
        ColorSwatch("chestnut", "Chestnut", 0.34f, 0.21f, 0.13f),
        ColorSwatch("blonde", "Golden Blonde", 0.80f, 0.67f, 0.40f),
        ColorSwatch("auburn", "Auburn", 0.56f, 0.22f, 0.14f),
        ColorSwatch("silver", "Silver Slate", 0.72f, 0.74f, 0.78f)
    )

    val shirtColors = listOf(
        ColorSwatch("navy", "Midnight Navy", 0.16f, 0.30f, 0.48f),
        ColorSwatch("charcoal", "Charcoal", 0.20f, 0.22f, 0.25f),
        ColorSwatch("coral", "Sunset Coral", 0.84f, 0.34f, 0.24f),
        ColorSwatch("emerald", "Forest Teal", 0.15f, 0.46f, 0.42f),
        ColorSwatch("amber", "Solar Ochre", 0.84f, 0.58f, 0.18f),
        ColorSwatch("burgundy", "Burgundy", 0.52f, 0.15f, 0.22f),
        ColorSwatch("ivory", "Off-White", 0.88f, 0.86f, 0.82f)
    )

    val trouserColors = listOf(
        ColorSwatch("indigo", "Indigo Denim", 0.19f, 0.26f, 0.38f),
        ColorSwatch("slate", "Tailored Slate", 0.24f, 0.26f, 0.30f),
        ColorSwatch("black", "Onyx Black", 0.14f, 0.15f, 0.17f),
        ColorSwatch("khaki", "Desert Khaki", 0.64f, 0.56f, 0.44f),
        ColorSwatch("olive", "Cargo Olive", 0.29f, 0.34f, 0.24f),
        ColorSwatch("stone", "Light Stone", 0.62f, 0.64f, 0.68f)
    )

    val shoeColors = listOf(
        ColorSwatch("white", "Cloud White", 0.92f, 0.92f, 0.94f),
        ColorSwatch("black", "Onyx Black", 0.16f, 0.17f, 0.20f),
        ColorSwatch("amber", "Solar Amber", 0.88f, 0.56f, 0.16f),
        ColorSwatch("crimson", "Crimson", 0.74f, 0.20f, 0.22f),
        ColorSwatch("cyan", "Electric Cyan", 0.18f, 0.64f, 0.76f),
        ColorSwatch("tan", "Suede Tan", 0.66f, 0.48f, 0.32f)
    )

    fun findSwatch(list: List<ColorSwatch>, id: String): ColorSwatch =
        list.firstOrNull { it.id == id } ?: list.first()
}

data class CharacterAppearance(
    val bodyPreset: BodyPreset = BodyPreset.MALE,
    val outfitPreset: OutfitPreset = OutfitPreset.SUNSET_STREETWEAR,
    val skinToneId: String = "warm_light",
    val hairstyle: HairstylePreset = HairstylePreset.SHORT_FADE,
    val hairColorId: String = "black",
    val shirtColorId: String = "navy",
    val trouserColorId: String = "indigo",
    val shoeColorId: String = "white"
) {
    val skinSwatch: ColorSwatch get() = CharacterPalettes.findSwatch(CharacterPalettes.skinTones, skinToneId)
    val hairSwatch: ColorSwatch get() = CharacterPalettes.findSwatch(CharacterPalettes.hairColors, hairColorId)
    val shirtSwatch: ColorSwatch get() = CharacterPalettes.findSwatch(CharacterPalettes.shirtColors, shirtColorId)
    val trouserSwatch: ColorSwatch get() = CharacterPalettes.findSwatch(CharacterPalettes.trouserColors, trouserColorId)
    val shoeSwatch: ColorSwatch get() = CharacterPalettes.findSwatch(CharacterPalettes.shoeColors, shoeColorId)

    fun withOutfitPreset(preset: OutfitPreset): CharacterAppearance = copy(
        outfitPreset = preset,
        shirtColorId = preset.shirtColorId,
        trouserColorId = preset.trouserColorId,
        shoeColorId = preset.shoeColorId
    )

    fun toJsonString(): String = buildString {
        appendLine("{")
        appendLine("  \"schemaVersion\": 1,")
        appendLine("  \"bodyPreset\": \"${bodyPreset.name}\",")
        appendLine("  \"outfitPreset\": \"${outfitPreset.name}\",")
        appendLine("  \"skinToneId\": \"$skinToneId\",")
        appendLine("  \"hairstyle\": \"${hairstyle.name}\",")
        appendLine("  \"hairColorId\": \"$hairColorId\",")
        appendLine("  \"shirtColorId\": \"$shirtColorId\",")
        appendLine("  \"trouserColorId\": \"$trouserColorId\",")
        appendLine("  \"shoeColorId\": \"$shoeColorId\"")
        append("}")
    }

    companion object {
        fun fromJsonString(raw: String): CharacterAppearance? {
            val map = parseFlatJsonObject(raw) ?: return null
            return CharacterAppearance(
                bodyPreset = runCatching { BodyPreset.valueOf(map["bodyPreset"] ?: "MALE") }.getOrDefault(BodyPreset.MALE),
                outfitPreset = runCatching { OutfitPreset.valueOf(map["outfitPreset"] ?: "SUNSET_STREETWEAR") }.getOrDefault(OutfitPreset.SUNSET_STREETWEAR),
                skinToneId = map["skinToneId"]?.takeIf { id -> CharacterPalettes.skinTones.any { it.id == id } } ?: "warm_light",
                hairstyle = runCatching { HairstylePreset.valueOf(map["hairstyle"] ?: "SHORT_FADE") }.getOrDefault(HairstylePreset.SHORT_FADE),
                hairColorId = map["hairColorId"]?.takeIf { id -> CharacterPalettes.hairColors.any { it.id == id } } ?: "black",
                shirtColorId = map["shirtColorId"]?.takeIf { id -> CharacterPalettes.shirtColors.any { it.id == id } } ?: "navy",
                trouserColorId = map["trouserColorId"]?.takeIf { id -> CharacterPalettes.trouserColors.any { it.id == id } } ?: "indigo",
                shoeColorId = map["shoeColorId"]?.takeIf { id -> CharacterPalettes.shoeColors.any { it.id == id } } ?: "white"
            )
        }
    }
}

/**
 * Offline local persistence manager for player character customization.
 * Stored independently from slot_0.json so all Phase 1 save files remain 100% compatible.
 */
class CustomizationManager(private val storageDir: File) {
    private val file = File(storageDir, "character_customization.json")
    private val tempFile = File(storageDir, "character_customization.json.tmp")

    private val _appearance = MutableStateFlow(loadInternal())
    val appearance: StateFlow<CharacterAppearance> = _appearance.asStateFlow()

    val current: CharacterAppearance get() = _appearance.value

    fun applyAppearance(newAppearance: CharacterAppearance) {
        _appearance.value = newAppearance
        persistInternal(newAppearance)
    }

    fun resetToDefault(): CharacterAppearance {
        val def = CharacterAppearance()
        applyAppearance(def)
        return def
    }

    private fun loadInternal(): CharacterAppearance {
        if (!file.exists()) return CharacterAppearance()
        return runCatching {
            CharacterAppearance.fromJsonString(file.readText(Charsets.UTF_8)) ?: CharacterAppearance()
        }.getOrElse { CharacterAppearance() }
    }

    private fun persistInternal(appearance: CharacterAppearance) {
        runCatching {
            storageDir.mkdirs()
            val serialized = appearance.toJsonString()
            tempFile.writeText(serialized, Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tempFile.renameTo(file)) {
                file.writeText(serialized, Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }
}
