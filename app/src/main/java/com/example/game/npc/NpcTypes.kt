package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.BodyPreset
import com.example.game.player.CharacterAppearance
import com.example.game.player.ColorSwatch
import com.example.game.player.HairstylePreset
import com.example.game.world.DistrictId
import com.example.game.world.SectorId
import kotlin.math.abs

/**
 * 10 distinct city pedestrian archetypes for Phase 3.1 Living City Population.
 */
enum class NpcArchetype(
    val displayName: String,
    val baseWalkSpeed: Float,
    val baseJogSpeed: Float,
    val cautiousness: Float, // 0.2..1.0 likelihood of yielding/caution near roads & vehicles
    val greetingLines: List<String>
) {
    BUSINESS_PROFESSIONAL(
        "Executive",
        baseWalkSpeed = 1.65f,
        baseJogSpeed = 3.5f,
        cautiousness = 0.80f,
        greetingLines = listOf(
            "Busy afternoon in the city. Stay sharp out there.",
            "Good day. Heading toward the financial towers?",
            "Hello there. Great weather along the avenue today."
        )
    ),
    OFFICE_WORKER(
        "Office Commuter",
        baseWalkSpeed = 1.55f,
        baseJogSpeed = 3.4f,
        cautiousness = 0.78f,
        greetingLines = listOf(
            "Hey! Just grabbing a quick break from the office.",
            "Hi there! Sunset traffic is calm right now.",
            "Good afternoon. Nice day for a walk across town."
        )
    ),
    TOURIST(
        "Visitor",
        baseWalkSpeed = 1.32f,
        baseJogSpeed = 3.1f,
        cautiousness = 0.68f,
        greetingLines = listOf(
            "Hi! The skyline and marina look amazing from here.",
            "Hello! Exploring the city sights too?",
            "Hey there! Have you visited Golden Sands Beach yet?"
        )
    ),
    CONSTRUCTION_WORKER(
        "Site Engineer",
        baseWalkSpeed = 1.48f,
        baseJogSpeed = 3.3f,
        cautiousness = 0.72f,
        greetingLines = listOf(
            "Watch your step near the work zones, friend.",
            "Hey! Crew's keeping the roads and docks in top shape.",
            "Afternoon! Solid build weather today."
        )
    ),
    INDUSTRIAL_WORKER(
        "Dock Specialist",
        baseWalkSpeed = 1.50f,
        baseJogSpeed = 3.35f,
        cautiousness = 0.70f,
        greetingLines = listOf(
            "Busy shift down at the container terminal.",
            "Hey there. Plenty of cargo moving through the harbor.",
            "Take it easy out by the freight lanes."
        )
    ),
    ATHLETE(
        "Runner",
        baseWalkSpeed = 1.72f,
        baseJogSpeed = 3.85f,
        cautiousness = 0.65f,
        greetingLines = listOf(
            "Great loop around Infinity Park today!",
            "Hey! Getting some miles in along the boardwalk.",
            "Keep moving! Best views in the city are out here."
        )
    ),
    CASUAL_PEDESTRIAN(
        "Local Resident",
        baseWalkSpeed = 1.42f,
        baseJogSpeed = 3.25f,
        cautiousness = 0.75f,
        greetingLines = listOf(
            "Hey! Good to see a friendly face in the neighborhood.",
            "Hi there. Quiet afternoon around here.",
            "Hello! Enjoying the golden hour?"
        )
    ),
    SHOP_WORKER(
        "Local Merchant",
        baseWalkSpeed = 1.46f,
        baseJogSpeed = 3.2f,
        cautiousness = 0.76f,
        greetingLines = listOf(
            "Welcome to the district! Lots of great shops nearby.",
            "Hi there! Let me know if you need directions.",
            "Good afternoon! Market plaza is lively today."
        )
    ),
    SECURITY_PERSONNEL(
        "Civic Security",
        baseWalkSpeed = 1.58f,
        baseJogSpeed = 3.6f,
        cautiousness = 0.88f,
        greetingLines = listOf(
            "All clear on this block. Have a safe walk.",
            "Afternoon, citizen. Civic quarter is peaceful today.",
            "Staying alert around the plaza. Need directions?"
        )
    ),
    MEDICAL_PERSONNEL(
        "Medical Staff",
        baseWalkSpeed = 1.56f,
        baseJogSpeed = 3.55f,
        cautiousness = 0.86f,
        greetingLines = listOf(
            "Hello! Just stepping outside Infinity General for fresh air.",
            "Hi there. Stay hydrated and watch the crosswalks.",
            "Good afternoon! Hospital plaza is right nearby."
        )
    )
}

/**
 * Lightweight optional accessories rendered via shared low-poly primitives attached to head/chest/hand joints.
 */
enum class NpcAccessoryType {
    NONE,
    PHONE,
    HARDHAT,
    CAP,
    BACKPACK,
    BRIEFCASE,
    SAFETY_VEST,
    SUNGLASSES,
    MEDICAL_BADGE
}

/**
 * Distinct individual gait & cadence profiles so pedestrians never march identically.
 */
enum class NpcWalkingStyle(
    val speedFactor: Float,
    val animCadenceFactor: Float,
    val preferJogChance: Float
) {
    CASUAL(0.95f, 0.94f, 0.02f),
    BRISK(1.12f, 1.08f, 0.06f),
    RELAXED(0.84f, 0.86f, 0.00f),
    ATHLETIC(1.16f, 1.12f, 0.58f),
    CONFIDENT(1.04f, 1.00f, 0.03f)
}

/**
 * All 18 required Phase 3.1 NPC behavior states (+ non-graphic vehicle impact recovery).
 */
enum class NpcBehaviorState(val label: String) {
    IDLE("Idle"),
    WALK("Walking"),
    JOG("Jogging"),
    STAND("Standing"),
    WAIT("Waiting"),
    LOOK_AROUND("Looking Around"),
    OBSERVE_ACTIVITY("Observing"),
    AVOID_OBSTACLE("Avoiding"),
    CROSS_ROAD("Crossing Road"),
    YIELD("Yielding"),
    SIT("Sitting"),
    APPROACH_DESTINATION("Approaching"),
    REACH_DESTINATION("Arrived"),
    CHANGE_DIRECTION("Turning"),
    REACT_PLAYER("Greeting"),
    REACT_VEHICLE("Caution"),
    FLEE_DANGER("Evading"),
    RECOVER_STUCK("Rerouting"),
    RECOVER_IMPACT("Recovering")
}

/**
 * 4-tier NPC LOD controlling rendering detail, skeletal update rate, AI tick cadence, and shadow casting.
 */
enum class NpcLodLevel(
    val aiTickStride: Int,
    val animTickStride: Int,
    val castsShadow: Boolean
) {
    NEAR_HIGH(aiTickStride = 1, animTickStride = 1, castsShadow = true),
    MID_MEDIUM(aiTickStride = 2, animTickStride = 2, castsShadow = false),
    FAR_LOW(aiTickStride = 4, animTickStride = 4, castsShadow = false),
    INACTIVE_OFFSCREEN(aiTickStride = 8, animTickStride = 16, castsShadow = false)
}

enum class NpcActivityType(val label: String, val defaultDurationMinSec: Float, val defaultDurationMaxSec: Float) {
    SHOP_WINDOW("Window Shopping", 5.5f, 11.0f),
    BUS_STOP_WAIT("Waiting at Stop", 7.0f, 14.0f),
    BENCH_SIT("Sitting on Bench", 10.0f, 20.0f),
    PARK_STROLL("Park Stroll", 4.0f, 8.0f),
    PARK_JOG("Park Jog", 3.0f, 6.0f),
    WAREHOUSE_WORK("Harbor Work", 6.5f, 13.0f),
    WATERFRONT_GAZE("Waterfront View", 6.0f, 12.0f),
    SOCIAL_CHAT("Socializing", 7.5f, 15.0f),
    PLAZA_STAND("Plaza Break", 5.0f, 10.0f),
    FUEL_STATION_WAIT("Station Pause", 5.0f, 9.5f)
}

/**
 * Validated ambient activity point placed across all 8 districts with occupancy capacity tracking.
 */
data class NpcActivityPoint(
    val id: String,
    val position: Vec3,
    val facingYawDeg: Float,
    val district: DistrictId,
    val sectorId: SectorId,
    val activityType: NpcActivityType,
    val capacity: Int = 1,
    val approachPosition: Vec3 = position
) {
    private val occupants = HashSet<Int>()

    fun hasCapacity(): Boolean = occupants.size < capacity
    fun occupantCount(): Int = occupants.size
    fun isOccupiedBy(npcId: Int): Boolean = occupants.contains(npcId)

    fun reserve(npcId: Int): Boolean {
        if (occupants.contains(npcId)) return true
        if (occupants.size >= capacity) return false
        occupants.add(npcId)
        return true
    }

    fun release(npcId: Int) {
        occupants.remove(npcId)
    }

    fun clearOccupants() {
        occupants.clear()
    }
}

/**
 * Reusable visual + behavioral appearance preset shared by the GPU character models (zero duplicate meshes).
 */
data class NpcAppearancePreset(
    val presetId: String,
    val displayName: String,
    val archetype: NpcArchetype,
    val bodyPreset: BodyPreset,
    val hairstyle: HairstylePreset,
    val skinRgb: FloatArray,
    val hairRgb: FloatArray,
    val shirtRgb: FloatArray,
    val trouserRgb: FloatArray,
    val shoeRgb: FloatArray,
    val heightScale: Float,
    val buildScaleXZ: Float,
    val accessory: NpcAccessoryType,
    val walkingStyle: NpcWalkingStyle
) {
    /**
     * Computes visual distance from a player's CharacterAppearance so NPCs avoid looking like clones.
     */
    fun visualDistanceFrom(player: CharacterAppearance): Float {
        var d = if (bodyPreset == player.bodyPreset) 0f else 0.8f
        if (hairstyle != player.hairstyle) d += 0.35f
        d += rgbDiff(shirtRgb, player.shirtSwatch) * 1.4f
        d += rgbDiff(trouserRgb, player.trouserSwatch) * 0.9f
        d += rgbDiff(skinRgb, player.skinSwatch) * 0.6f
        return d
    }

    private fun rgbDiff(a: FloatArray, b: ColorSwatch): Float {
        return abs(a[0] - b.r) + abs(a[1] - b.g) + abs(a[2] - b.b)
    }
}

/**
 * 28 distinguishable pedestrian appearance presets across Male & Female rigs and all 10 archetypes.
 */
object NpcAppearanceCatalog {
    // Rich skin tone palette
    private val SKIN_FAIR = floatArrayOf(0.95f, 0.80f, 0.69f)
    private val SKIN_LIGHT = floatArrayOf(0.88f, 0.70f, 0.56f)
    private val SKIN_OLIVE = floatArrayOf(0.79f, 0.60f, 0.45f)
    private val SKIN_TAN = floatArrayOf(0.68f, 0.49f, 0.34f)
    private val SKIN_BROWN = floatArrayOf(0.51f, 0.34f, 0.23f)
    private val SKIN_DEEP = floatArrayOf(0.35f, 0.22f, 0.15f)

    // Hair palette
    private val HAIR_JET = floatArrayOf(0.11f, 0.11f, 0.13f)
    private val HAIR_ESPRESSO = floatArrayOf(0.24f, 0.16f, 0.11f)
    private val HAIR_CHESTNUT = floatArrayOf(0.42f, 0.26f, 0.16f)
    private val HAIR_AUBURN = floatArrayOf(0.55f, 0.24f, 0.14f)
    private val HAIR_BLONDE = floatArrayOf(0.79f, 0.65f, 0.38f)
    private val HAIR_SILVER = floatArrayOf(0.72f, 0.74f, 0.78f)

    val presets: List<NpcAppearancePreset> = listOf(
        // Business Professionals (3)
        NpcAppearancePreset("exec_m_navy", "Marcus Vance", NpcArchetype.BUSINESS_PROFESSIONAL, BodyPreset.MALE, HairstylePreset.SWEPT_WAVE, SKIN_LIGHT, HAIR_ESPRESSO, floatArrayOf(0.14f, 0.19f, 0.31f), floatArrayOf(0.13f, 0.15f, 0.21f), floatArrayOf(0.16f, 0.12f, 0.09f), 1.04f, 1.02f, NpcAccessoryType.BRIEFCASE, NpcWalkingStyle.CONFIDENT),
        NpcAppearancePreset("exec_f_plum", "Elena Park", NpcArchetype.BUSINESS_PROFESSIONAL, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_FAIR, HAIR_JET, floatArrayOf(0.38f, 0.17f, 0.26f), floatArrayOf(0.17f, 0.18f, 0.22f), floatArrayOf(0.15f, 0.15f, 0.17f), 0.99f, 0.96f, NpcAccessoryType.PHONE, NpcWalkingStyle.BRISK),
        NpcAppearancePreset("exec_m_charcoal", "David Okafor", NpcArchetype.BUSINESS_PROFESSIONAL, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_DEEP, HAIR_JET, floatArrayOf(0.24f, 0.26f, 0.30f), floatArrayOf(0.18f, 0.19f, 0.22f), floatArrayOf(0.12f, 0.12f, 0.14f), 1.06f, 1.04f, NpcAccessoryType.BRIEFCASE, NpcWalkingStyle.CONFIDENT),

        // Office Workers (3)
        NpcAppearancePreset("office_f_sky", "Hannah Brooks", NpcArchetype.OFFICE_WORKER, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_OLIVE, HAIR_CHESTNUT, floatArrayOf(0.56f, 0.72f, 0.86f), floatArrayOf(0.22f, 0.24f, 0.30f), floatArrayOf(0.24f, 0.20f, 0.18f), 0.97f, 0.95f, NpcAccessoryType.PHONE, NpcWalkingStyle.BRISK),
        NpcAppearancePreset("office_m_sage", "Liam Chen", NpcArchetype.OFFICE_WORKER, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_LIGHT, HAIR_JET, floatArrayOf(0.35f, 0.48f, 0.44f), floatArrayOf(0.26f, 0.25f, 0.23f), floatArrayOf(0.22f, 0.18f, 0.14f), 1.00f, 0.98f, NpcAccessoryType.BACKPACK, NpcWalkingStyle.CASUAL),
        NpcAppearancePreset("office_f_cream", "Priya Nair", NpcArchetype.OFFICE_WORKER, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_BROWN, HAIR_JET, floatArrayOf(0.86f, 0.82f, 0.74f), floatArrayOf(0.19f, 0.23f, 0.29f), floatArrayOf(0.26f, 0.22f, 0.19f), 0.96f, 0.96f, NpcAccessoryType.BRIEFCASE, NpcWalkingStyle.CONFIDENT),

        // Tourists (3)
        NpcAppearancePreset("tour_f_coral", "Sofia Morales", NpcArchetype.TOURIST, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_TAN, HAIR_ESPRESSO, floatArrayOf(0.89f, 0.42f, 0.34f), floatArrayOf(0.82f, 0.77f, 0.66f), floatArrayOf(0.88f, 0.88f, 0.86f), 0.98f, 0.97f, NpcAccessoryType.SUNGLASSES, NpcWalkingStyle.RELAXED),
        NpcAppearancePreset("tour_m_teal", "Lucas Meyer", NpcArchetype.TOURIST, BodyPreset.MALE, HairstylePreset.SWEPT_WAVE, SKIN_FAIR, HAIR_BLONDE, floatArrayOf(0.20f, 0.65f, 0.66f), floatArrayOf(0.68f, 0.60f, 0.46f), floatArrayOf(0.82f, 0.83f, 0.85f), 1.03f, 1.00f, NpcAccessoryType.BACKPACK, NpcWalkingStyle.RELAXED),
        NpcAppearancePreset("tour_f_sun", "Chloe Bennett", NpcArchetype.TOURIST, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_LIGHT, HAIR_AUBURN, floatArrayOf(0.92f, 0.74f, 0.28f), floatArrayOf(0.30f, 0.46f, 0.66f), floatArrayOf(0.90f, 0.86f, 0.82f), 0.95f, 0.94f, NpcAccessoryType.CAP, NpcWalkingStyle.RELAXED),

        // Construction Workers (3)
        NpcAppearancePreset("const_m_hi_vis", "Carlos Mendez", NpcArchetype.CONSTRUCTION_WORKER, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_OLIVE, HAIR_JET, floatArrayOf(0.92f, 0.56f, 0.10f), floatArrayOf(0.23f, 0.30f, 0.42f), floatArrayOf(0.38f, 0.25f, 0.14f), 1.05f, 1.06f, NpcAccessoryType.HARDHAT, NpcWalkingStyle.CONFIDENT),
        NpcAppearancePreset("const_f_hi_vis", "Tessa Kowalski", NpcArchetype.CONSTRUCTION_WORKER, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_FAIR, HAIR_BLONDE, floatArrayOf(0.84f, 0.86f, 0.18f), floatArrayOf(0.24f, 0.26f, 0.29f), floatArrayOf(0.34f, 0.24f, 0.15f), 0.99f, 1.00f, NpcAccessoryType.HARDHAT, NpcWalkingStyle.BRISK),
        NpcAppearancePreset("const_m_denim", "Andre Jackson", NpcArchetype.CONSTRUCTION_WORKER, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_DEEP, HAIR_JET, floatArrayOf(0.90f, 0.46f, 0.12f), floatArrayOf(0.21f, 0.25f, 0.33f), floatArrayOf(0.32f, 0.22f, 0.13f), 1.06f, 1.07f, NpcAccessoryType.SAFETY_VEST, NpcWalkingStyle.CASUAL),

        // Industrial Workers (2)
        NpcAppearancePreset("ind_m_slate", "Viktor Petrov", NpcArchetype.INDUSTRIAL_WORKER, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_FAIR, HAIR_SILVER, floatArrayOf(0.27f, 0.36f, 0.46f), floatArrayOf(0.20f, 0.22f, 0.26f), floatArrayOf(0.18f, 0.17f, 0.16f), 1.04f, 1.05f, NpcAccessoryType.SAFETY_VEST, NpcWalkingStyle.CASUAL),
        NpcAppearancePreset("ind_f_olive", "Maya Alvarez", NpcArchetype.INDUSTRIAL_WORKER, BodyPreset.FEMALE, HairstylePreset.SHORT_FADE, SKIN_TAN, HAIR_ESPRESSO, floatArrayOf(0.32f, 0.40f, 0.32f), floatArrayOf(0.22f, 0.24f, 0.28f), floatArrayOf(0.24f, 0.20f, 0.16f), 0.98f, 0.99f, NpcAccessoryType.CAP, NpcWalkingStyle.BRISK),

        // Athletes / Joggers (3)
        NpcAppearancePreset("ath_f_lime", "Nadia Kim", NpcArchetype.ATHLETE, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_LIGHT, HAIR_JET, floatArrayOf(0.36f, 0.80f, 0.42f), floatArrayOf(0.15f, 0.16f, 0.20f), floatArrayOf(0.92f, 0.36f, 0.26f), 0.98f, 0.94f, NpcAccessoryType.NONE, NpcWalkingStyle.ATHLETIC),
        NpcAppearancePreset("ath_m_cobalt", "Jordan Reed", NpcArchetype.ATHLETE, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_BROWN, HAIR_JET, floatArrayOf(0.16f, 0.45f, 0.86f), floatArrayOf(0.16f, 0.17f, 0.21f), floatArrayOf(0.90f, 0.90f, 0.92f), 1.05f, 0.99f, NpcAccessoryType.CAP, NpcWalkingStyle.ATHLETIC),
        NpcAppearancePreset("ath_f_magenta", "Zoe Laurent", NpcArchetype.ATHLETE, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_OLIVE, HAIR_CHESTNUT, floatArrayOf(0.82f, 0.24f, 0.48f), floatArrayOf(0.18f, 0.20f, 0.24f), floatArrayOf(0.24f, 0.78f, 0.84f), 0.96f, 0.93f, NpcAccessoryType.SUNGLASSES, NpcWalkingStyle.ATHLETIC),

        // Casual Pedestrians (4)
        NpcAppearancePreset("cas_m_burgundy", "Noah Patel", NpcArchetype.CASUAL_PEDESTRIAN, BodyPreset.MALE, HairstylePreset.SWEPT_WAVE, SKIN_BROWN, HAIR_JET, floatArrayOf(0.56f, 0.18f, 0.22f), floatArrayOf(0.22f, 0.30f, 0.44f), floatArrayOf(0.84f, 0.82f, 0.78f), 1.01f, 1.00f, NpcAccessoryType.PHONE, NpcWalkingStyle.CASUAL),
        NpcAppearancePreset("cas_f_mint", "Grace Harper", NpcArchetype.CASUAL_PEDESTRIAN, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_FAIR, HAIR_BLONDE, floatArrayOf(0.46f, 0.74f, 0.64f), floatArrayOf(0.24f, 0.32f, 0.46f), floatArrayOf(0.86f, 0.86f, 0.88f), 0.95f, 0.95f, NpcAccessoryType.BACKPACK, NpcWalkingStyle.RELAXED),
        NpcAppearancePreset("cas_m_mustard", "Mateo Silva", NpcArchetype.CASUAL_PEDESTRIAN, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_TAN, HAIR_ESPRESSO, floatArrayOf(0.82f, 0.62f, 0.22f), floatArrayOf(0.20f, 0.22f, 0.26f), floatArrayOf(0.20f, 0.20f, 0.22f), 0.99f, 1.01f, NpcAccessoryType.CAP, NpcWalkingStyle.CASUAL),
        NpcAppearancePreset("cas_f_lavender", "Amara Diallo", NpcArchetype.CASUAL_PEDESTRIAN, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_DEEP, HAIR_JET, floatArrayOf(0.58f, 0.48f, 0.78f), floatArrayOf(0.18f, 0.20f, 0.26f), floatArrayOf(0.88f, 0.84f, 0.78f), 1.00f, 0.97f, NpcAccessoryType.PHONE, NpcWalkingStyle.CASUAL),

        // Shop Workers (3)
        NpcAppearancePreset("shop_f_apron", "Claire Sato", NpcArchetype.SHOP_WORKER, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_LIGHT, HAIR_JET, floatArrayOf(0.22f, 0.48f, 0.36f), floatArrayOf(0.18f, 0.19f, 0.22f), floatArrayOf(0.16f, 0.16f, 0.18f), 0.95f, 0.96f, NpcAccessoryType.NONE, NpcWalkingStyle.CASUAL),
        NpcAppearancePreset("shop_m_barista", "Owen Gallagher", NpcArchetype.SHOP_WORKER, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_FAIR, HAIR_AUBURN, floatArrayOf(0.48f, 0.34f, 0.24f), floatArrayOf(0.20f, 0.24f, 0.32f), floatArrayOf(0.24f, 0.19f, 0.15f), 1.02f, 1.00f, NpcAccessoryType.CAP, NpcWalkingStyle.BRISK),
        NpcAppearancePreset("shop_f_boutique", "Layla Hassan", NpcArchetype.SHOP_WORKER, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_OLIVE, HAIR_ESPRESSO, floatArrayOf(0.76f, 0.32f, 0.36f), floatArrayOf(0.18f, 0.18f, 0.21f), floatArrayOf(0.22f, 0.18f, 0.16f), 0.97f, 0.95f, NpcAccessoryType.PHONE, NpcWalkingStyle.CONFIDENT),

        // Security Personnel (2)
        NpcAppearancePreset("sec_m_civic", "Samuel Grant", NpcArchetype.SECURITY_PERSONNEL, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_BROWN, HAIR_JET, floatArrayOf(0.14f, 0.22f, 0.38f), floatArrayOf(0.11f, 0.13f, 0.18f), floatArrayOf(0.10f, 0.10f, 0.12f), 1.07f, 1.05f, NpcAccessoryType.CAP, NpcWalkingStyle.CONFIDENT),
        NpcAppearancePreset("sec_f_civic", "Rachel Foster", NpcArchetype.SECURITY_PERSONNEL, BodyPreset.FEMALE, HairstylePreset.PONYTAIL, SKIN_LIGHT, HAIR_CHESTNUT, floatArrayOf(0.15f, 0.24f, 0.40f), floatArrayOf(0.12f, 0.14f, 0.20f), floatArrayOf(0.10f, 0.10f, 0.12f), 1.00f, 0.99f, NpcAccessoryType.SUNGLASSES, NpcWalkingStyle.CONFIDENT),

        // Medical Personnel (2)
        NpcAppearancePreset("med_f_scrubs", "Dr. Simone Carter", NpcArchetype.MEDICAL_PERSONNEL, BodyPreset.FEMALE, HairstylePreset.SWEPT_WAVE, SKIN_DEEP, HAIR_JET, floatArrayOf(0.86f, 0.90f, 0.93f), floatArrayOf(0.22f, 0.56f, 0.62f), floatArrayOf(0.88f, 0.90f, 0.92f), 0.99f, 0.97f, NpcAccessoryType.MEDICAL_BADGE, NpcWalkingStyle.BRISK),
        NpcAppearancePreset("med_m_scrubs", "Nurse Ethan Ward", NpcArchetype.MEDICAL_PERSONNEL, BodyPreset.MALE, HairstylePreset.SHORT_FADE, SKIN_FAIR, HAIR_SILVER, floatArrayOf(0.24f, 0.58f, 0.66f), floatArrayOf(0.20f, 0.48f, 0.56f), floatArrayOf(0.86f, 0.88f, 0.90f), 1.03f, 1.01f, NpcAccessoryType.MEDICAL_BADGE, NpcWalkingStyle.BRISK)
    )

    private val byArchetype: Map<NpcArchetype, List<NpcAppearancePreset>> = presets.groupBy { it.archetype }

    /**
     * Picks an archetype-matched preset biased away from duplicating the player's current appearance.
     */
    fun pickPreset(
        archetype: NpcArchetype,
        seed: Int,
        playerAppearance: CharacterAppearance?
    ): NpcAppearancePreset {
        val candidates = byArchetype[archetype].orEmpty().ifEmpty { presets }
        val start = (seed and 0x7FFFFFFF) % candidates.size
        if (playerAppearance == null || candidates.size == 1) return candidates[start]

        var best = candidates[start]
        var bestScore = best.visualDistanceFrom(playerAppearance)
        if (bestScore >= 0.75f) return best
        for (offset in 1 until candidates.size) {
            val cand = candidates[(start + offset) % candidates.size]
            val score = cand.visualDistanceFrom(playerAppearance)
            if (score > bestScore) {
                best = cand
                bestScore = score
            }
        }
        return best
    }
}

/**
 * Shared deterministic 14-second intersection traffic signal cycle synchronized between
 * InfinityRenderer traffic lights and Phase 3.1 pedestrian crosswalk crossing logic.
 */
object TrafficSignalCycle {
    const val CYCLE_DURATION_SEC = 14.0f
    const val NS_GREEN_END_SEC = 5.5f
    const val NS_AMBER_END_SEC = 7.0f
    const val EW_GREEN_END_SEC = 12.5f

    /**
     * Returns true when pedestrians walking parallel to the given axis have a WALK (green) signal.
     * Crossing an E-W road means walking along the N-S axis (walkAxisNS = true), which goes with N-S green.
     * Crossing a N-S road means walking along the E-W axis (walkAxisNS = false), which goes with E-W green.
     */
    fun isPedestrianWalkGreen(walkAxisNS: Boolean, elapsedTimeSec: Float): Boolean {
        val phase = ((elapsedTimeSec % CYCLE_DURATION_SEC) + CYCLE_DURATION_SEC) % CYCLE_DURATION_SEC
        return if (walkAxisNS) {
            phase < NS_GREEN_END_SEC
        } else {
            phase >= NS_AMBER_END_SEC && phase < EW_GREEN_END_SEC
        }
    }

    /**
     * Returns true if the signal is amber (caution — finish crossing if already in street, don't start new).
     */
    fun isPedestrianAmber(walkAxisNS: Boolean, elapsedTimeSec: Float): Boolean {
        val phase = ((elapsedTimeSec % CYCLE_DURATION_SEC) + CYCLE_DURATION_SEC) % CYCLE_DURATION_SEC
        return if (walkAxisNS) {
            phase >= NS_GREEN_END_SEC && phase < NS_AMBER_END_SEC
        } else {
            phase >= EW_GREEN_END_SEC
        }
    }
}

/**
 * Contextual on-foot proximity prompt shown when the player stands near a calm pedestrian.
 */
data class NpcInteractionPrompt(
    val npcId: Int,
    val npcName: String,
    val archetypeLabel: String,
    val distanceMeters: Float,
    val occupation: String = archetypeLabel,
    val isImportantNpc: Boolean = false,
    val recognizedPlayer: Boolean = false,
    val relationshipTier: NpcRelationshipTier = NpcRelationshipTier.STRANGER
)

/**
 * Phase 3.3.2–3.3.4 Interactive Branching Dialogue Session enriched with unique NPC identity,
 * 4-axis personality temperament, live mood, emotion, relationship memory, selectable branching
 * responses, and paused activity context.
 */
data class NpcDialogueSession(
    val npcId: Int,
    val npcName: String,
    val archetypeLabel: String,
    val message: String,
    val isDirectionsResponse: Boolean = false,
    val identityId: String = "",
    val occupation: String = archetypeLabel,
    val backgroundSummary: String = "",
    val temperamentLabel: String = "",
    val homeDistrictName: String = "",
    val isImportantNpc: Boolean = false,
    val nodeId: String = NpcDialogueEngine.NODE_OPENING,
    val mood: DialogueMood = DialogueMood.ENGAGED,
    val options: List<NpcDialogueOptionUi> = emptyList(),
    val lastPlayerChoiceLabel: String? = null,
    val turnIndex: Int = 0,
    val isClosing: Boolean = false,
    val referencedLandmarkName: String? = null,
    val pausedActivityLabel: String? = null,
    val emotion: NpcEmotion = NpcEmotion.NEUTRAL,
    val emotionIntensity: Float = 0f,
    val activeGestureLabel: String = "",
    val recognizedPlayer: Boolean = false,
    val relationshipTier: NpcRelationshipTier = NpcRelationshipTier.STRANGER,
    val friendshipScore: Int = 20,
    val trustScore: Int = 25,
    val respectScore: Int = 25,
    val hostilityScore: Int = 0,
    val fearScore: Int = 0,
    val socialStanceLabel: String = "",
    val assistanceAvailable: Boolean = false,
    val memoryCue: String = "",
    // Phase 3.3.5-A Offline NPC Voice Conversation fields
    val voiceTimbreLabel: String = "",
    val conversationMode: NpcConversationMode = NpcConversationMode.VOICE,
    val isNpcSpeaking: Boolean = false,
    val speechProgress: Float = 0f,
    val voiceBackendLabel: String = "Offline Voice",
    // Phase 3.3.5-B Offline Microphone Conversation fields
    val conversationTurnState: NpcConversationTurnState = NpcConversationTurnState.IDLE,
    val isMicListening: Boolean = false,
    val isMicAuthorizedForSession: Boolean = false,
    val hasMicPermission: Boolean = false,
    val offlineSpeechAvailable: Boolean = false,
    val speechBackendLabel: String = "Offline Speech",
    val autoTurnEnabled: Boolean = false,
    val micLevelRms: Float = 0f,
    val echoGuardActive: Boolean = false,
    val partialTranscript: String = "",
    val lastSpokenTranscript: String = "",
    val clarificationPrompt: String = "",
    val micFallbackReason: MicFallbackReason = MicFallbackReason.NONE
)

/**
 * Compact per-NPC debug record surfaced ONLY when developer NPC diagnostics overlay is enabled.
 */
data class NpcDebugEntry(
    val npcId: Int,
    val x: Float,
    val z: Float,
    val state: NpcBehaviorState,
    val lod: NpcLodLevel,
    val archetype: NpcArchetype,
    val targetX: Float?,
    val targetZ: Float?,
    val fullName: String = "",
    val temperament: String = "",
    val isImportant: Boolean = false,
    val emotion: NpcEmotion = NpcEmotion.NEUTRAL,
    val relationshipTier: NpcRelationshipTier = NpcRelationshipTier.STRANGER
)

/**
 * Real-time NPC population & performance telemetry for PerformanceDiagnosticsCard & Dev Overlay.
 */
data class NpcDiagnosticsSnapshot(
    val spawnedCount: Int = 0,
    val activeCount: Int = 0,
    val visibleCount: Int = 0,
    val nearLodCount: Int = 0,
    val midLodCount: Int = 0,
    val farLodCount: Int = 0,
    val budgetTarget: Int = 20,
    val navQueueLength: Int = 0,
    val aiUpdateMs: Float = 0f,
    val animUpdateMs: Float = 0f,
    val renderUpdateMs: Float = 0f,
    val collisionChecksLastFrame: Int = 0,
    val navNodeCount: Int = 0,
    val crosswalkCount: Int = 0,
    val activityPointCount: Int = 0,
    val uniqueIdentityCount: Int = 0,
    val activeImportantNpcCount: Int = 0,
    val rememberedNpcCount: Int = 0,
    val debugEntries: List<NpcDebugEntry> = emptyList()
)
