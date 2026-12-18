package com.example.game.settings

import com.example.game.engine.DevicePerformanceTier
import com.example.game.npc.NpcConversationMode
import com.example.game.vehicle.DrivingControlPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Shared 4-tier quality scale for individual graphics subsystems.
 */
enum class QualityTier(val displayName: String, val level: Int) {
    LOW("Low", 0),
    MEDIUM("Medium", 1),
    HIGH("High", 2),
    ULTRA("Ultra", 3)
}

/**
 * Real scalable graphics presets that alter actual OpenGL ES 3.0 rendering budgets.
 * - LOW / MEDIUM / HIGH / ULTRA apply tuned coherent bundles across every subsystem.
 * - CUSTOM unlocks per-subsystem tuning of all 14 individual graphics settings.
 */
enum class GraphicsQuality(
    val displayName: String,
    val renderScale: Float,
    val shadowMapSize: Int,
    val pcfSoftShadows: Boolean,
    val drawDistance: Float,
    val lodLevel: Int,
    val enhancedSpecular: Boolean,
    val summary: String
) {
    LOW(
        displayName = "Low",
        renderScale = 0.65f,
        shadowMapSize = 0,
        pcfSoftShadows = false,
        drawDistance = 120f,
        lodLevel = 0,
        enhancedSpecular = false,
        summary = "65% res · No shadows · 128px textures · Fast battery-friendly rendering"
    ),
    MEDIUM(
        displayName = "Medium",
        renderScale = 0.80f,
        shadowMapSize = 512,
        pcfSoftShadows = false,
        drawDistance = 165f,
        lodLevel = 1,
        enhancedSpecular = false,
        summary = "80% res · 512px shadows · 256px PBR · Balanced mobile smoothness"
    ),
    HIGH(
        displayName = "High",
        renderScale = 0.95f,
        shadowMapSize = 1024,
        pcfSoftShadows = true,
        drawDistance = 225f,
        lodLevel = 2,
        enhancedSpecular = true,
        summary = "95% res · 1024px PCF · Normal maps · FXAA · Bloom · Rich foliage"
    ),
    ULTRA(
        displayName = "Ultra",
        renderScale = 1.0f,
        shadowMapSize = 2048,
        pcfSoftShadows = true,
        drawDistance = 285f,
        lodLevel = 3,
        enhancedSpecular = true,
        summary = "100% native res · 2048px PCF · 512px PBR · Full reflections, AO & bloom"
    ),
    CUSTOM(
        displayName = "Custom",
        renderScale = 0.85f,
        shadowMapSize = 1024,
        pcfSoftShadows = true,
        drawDistance = 190f,
        lodLevel = 2,
        enhancedSpecular = true,
        summary = "User-tuned per-subsystem PBR, shadow, reflection & post-FX controls"
    );

    fun defaultConfig(): GraphicsConfig = GraphicsConfig.forPreset(this)
}

enum class FrameRateLimit(val fps: Int, val label: String) {
    FPS_30(30, "30 FPS"),
    FPS_45(45, "45 FPS"),
    FPS_60(60, "60 FPS")
}

enum class CameraShoulderOffset(val displayName: String, val lateralMeters: Float) {
    LEFT("Left", -0.46f),
    CENTER("Center", 0f),
    RIGHT("Right", 0.46f)
}

/**
 * Resolved per-frame rendering configuration read by OpenGL renderer, world streamer,
 * asset manager, character renderer, vehicle renderer and post-process pipeline.
 */
data class GraphicsConfig(
    val textureQuality: QualityTier,
    val renderResolutionScale: Float,
    val shadowQuality: QualityTier,
    val reflectionQuality: QualityTier,
    val vegetationDensity: QualityTier,
    val drawDistance: Float,
    val characterDetail: QualityTier,
    val vehicleDetail: QualityTier,
    val waterQuality: QualityTier,
    val antiAliasingFxaa: Boolean,
    val bloomEnabled: Boolean,
    val motionBlurEnabled: Boolean,
    val ambientOcclusionEnabled: Boolean
) {
    val shadowMapSize: Int
        get() = when (shadowQuality) {
            QualityTier.LOW -> 0
            QualityTier.MEDIUM -> 512
            QualityTier.HIGH -> 1024
            QualityTier.ULTRA -> 2048
        }

    val pcfSoftShadows: Boolean
        get() = shadowQuality.level >= QualityTier.HIGH.level

    val normalMapsEnabled: Boolean
        get() = textureQuality.level >= QualityTier.MEDIUM.level

    val enhancedSpecular: Boolean
        get() = reflectionQuality.level >= QualityTier.HIGH.level

    val lodLevel: Int
        get() = vegetationDensity.level

    val textureSizePx: Int
        get() = when (textureQuality) {
            QualityTier.LOW -> 128
            QualityTier.MEDIUM -> 256
            QualityTier.HIGH, QualityTier.ULTRA -> 512
        }

    val requiresPostProcessPass: Boolean
        get() = antiAliasingFxaa || bloomEnabled || motionBlurEnabled || ambientOcclusionEnabled || renderResolutionScale < 0.99f

    companion object {
        fun forPreset(preset: GraphicsQuality): GraphicsConfig = when (preset) {
            GraphicsQuality.LOW -> GraphicsConfig(
                textureQuality = QualityTier.LOW,
                renderResolutionScale = 0.65f,
                shadowQuality = QualityTier.LOW,
                reflectionQuality = QualityTier.LOW,
                vegetationDensity = QualityTier.LOW,
                drawDistance = 120f,
                characterDetail = QualityTier.LOW,
                vehicleDetail = QualityTier.LOW,
                waterQuality = QualityTier.LOW,
                antiAliasingFxaa = false,
                bloomEnabled = false,
                motionBlurEnabled = false,
                ambientOcclusionEnabled = false
            )
            GraphicsQuality.MEDIUM -> GraphicsConfig(
                textureQuality = QualityTier.MEDIUM,
                renderResolutionScale = 0.80f,
                shadowQuality = QualityTier.MEDIUM,
                reflectionQuality = QualityTier.MEDIUM,
                vegetationDensity = QualityTier.MEDIUM,
                drawDistance = 165f,
                characterDetail = QualityTier.MEDIUM,
                vehicleDetail = QualityTier.MEDIUM,
                waterQuality = QualityTier.MEDIUM,
                antiAliasingFxaa = false,
                bloomEnabled = false,
                motionBlurEnabled = false,
                ambientOcclusionEnabled = false
            )
            GraphicsQuality.HIGH -> GraphicsConfig(
                textureQuality = QualityTier.HIGH,
                renderResolutionScale = 0.95f,
                shadowQuality = QualityTier.HIGH,
                reflectionQuality = QualityTier.HIGH,
                vegetationDensity = QualityTier.HIGH,
                drawDistance = 225f,
                characterDetail = QualityTier.HIGH,
                vehicleDetail = QualityTier.HIGH,
                waterQuality = QualityTier.HIGH,
                antiAliasingFxaa = true,
                bloomEnabled = true,
                motionBlurEnabled = false,
                ambientOcclusionEnabled = true
            )
            GraphicsQuality.ULTRA -> GraphicsConfig(
                textureQuality = QualityTier.ULTRA,
                renderResolutionScale = 1.0f,
                shadowQuality = QualityTier.ULTRA,
                reflectionQuality = QualityTier.ULTRA,
                vegetationDensity = QualityTier.ULTRA,
                drawDistance = 285f,
                characterDetail = QualityTier.ULTRA,
                vehicleDetail = QualityTier.ULTRA,
                waterQuality = QualityTier.ULTRA,
                antiAliasingFxaa = true,
                bloomEnabled = true,
                motionBlurEnabled = false,
                ambientOcclusionEnabled = true
            )
            GraphicsQuality.CUSTOM -> forPreset(GraphicsQuality.HIGH)
        }
    }
}

data class GameSettings(
    val graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM,
    val frameRateLimit: FrameRateLimit = FrameRateLimit.FPS_60,
    val cameraSensitivity: Float = 1.0f,
    val controlSensitivity: Float = 1.0f,
    val cameraDistance: Float = 4.6f,
    val cameraShoulderOffset: CameraShoulderOffset = CameraShoulderOffset.RIGHT,
    val cameraAutoCenter: Boolean = true,
    val masterVolume: Float = 0.85f,
    val musicVolume: Float = 0.65f,
    val sfxVolume: Float = 0.90f,
    val invertCameraY: Boolean = false,
    val adaptiveResolution: Boolean = true,
    val showPerformanceOverlay: Boolean = false,
    val drivingControlPreset: DrivingControlPreset = DrivingControlPreset.BUTTONS,
    val drivingSteerSensitivity: Float = 1.0f,
    val manualTransmission: Boolean = false,
    // Phase 2.4 Granular Graphics Settings (used directly when graphicsQuality == CUSTOM, synced on preset select)
    val textureQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).textureQuality,
    val renderResolutionScale: Float = GraphicsConfig.forPreset(graphicsQuality).renderResolutionScale,
    val shadowQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).shadowQuality,
    val reflectionQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).reflectionQuality,
    val vegetationDensity: QualityTier = GraphicsConfig.forPreset(graphicsQuality).vegetationDensity,
    val drawDistance: Float = GraphicsConfig.forPreset(graphicsQuality).drawDistance,
    val characterDetail: QualityTier = GraphicsConfig.forPreset(graphicsQuality).characterDetail,
    val vehicleDetail: QualityTier = GraphicsConfig.forPreset(graphicsQuality).vehicleDetail,
    val waterQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).waterQuality,
    val antiAliasingFxaa: Boolean = GraphicsConfig.forPreset(graphicsQuality).antiAliasingFxaa,
    val bloomEnabled: Boolean = GraphicsConfig.forPreset(graphicsQuality).bloomEnabled,
    val motionBlurEnabled: Boolean = GraphicsConfig.forPreset(graphicsQuality).motionBlurEnabled,
    val ambientOcclusionEnabled: Boolean = GraphicsConfig.forPreset(graphicsQuality).ambientOcclusionEnabled,
    // Phase 3.1 Living City & Pedestrian Population Settings
    val npcPopulationDensity: QualityTier = when (graphicsQuality) {
        GraphicsQuality.LOW -> QualityTier.LOW
        GraphicsQuality.MEDIUM -> QualityTier.MEDIUM
        GraphicsQuality.HIGH -> QualityTier.HIGH
        GraphicsQuality.ULTRA -> QualityTier.ULTRA
        GraphicsQuality.CUSTOM -> QualityTier.MEDIUM
    },
    val npcDetailLevel: QualityTier = GraphicsConfig.forPreset(graphicsQuality).characterDetail,
    val crowdAnimationQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).characterDetail,
    val npcShadowQuality: QualityTier = GraphicsConfig.forPreset(graphicsQuality).shadowQuality,
    val ambientPedestrianAudio: Boolean = true,
    val adaptivePopulationManagement: Boolean = true,
    val showNpcDiagnostics: Boolean = false,
    // Phase 3.2 Autonomous Traffic & Road Simulation Settings
    val trafficDensity: QualityTier = when (graphicsQuality) {
        GraphicsQuality.LOW -> QualityTier.LOW
        GraphicsQuality.MEDIUM -> QualityTier.MEDIUM
        GraphicsQuality.HIGH -> QualityTier.HIGH
        GraphicsQuality.ULTRA -> QualityTier.ULTRA
        GraphicsQuality.CUSTOM -> QualityTier.MEDIUM
    },
    val adaptiveTrafficDensity: Boolean = true,
    val trafficAudioEnabled: Boolean = true,
    val showMapTrafficCongestion: Boolean = true,
    val showTrafficDiagnostics: Boolean = false,
    // Phase 3.3.5-A Offline NPC Voice Conversation Settings
    val npcConversationMode: NpcConversationMode = NpcConversationMode.VOICE,
    val npcVoiceVolume: Float = 0.90f
) {
    val effectiveSfxGain: Float get() = (masterVolume * sfxVolume).coerceIn(0f, 1f)
    val effectiveMusicGain: Float get() = (masterVolume * musicVolume).coerceIn(0f, 1f)

    /** Alias for Phase 2.4 Adaptive Performance Mode (persists alongside adaptiveResolution for full backward compatibility). */
    val adaptivePerformanceMode: Boolean get() = adaptiveResolution

    /** Resolved active GraphicsConfig honoring either the chosen preset or CUSTOM granular settings. */
    val effectiveGraphics: GraphicsConfig
        get() = if (graphicsQuality == GraphicsQuality.CUSTOM) {
            GraphicsConfig(
                textureQuality = textureQuality,
                renderResolutionScale = renderResolutionScale.coerceIn(0.55f, 1.0f),
                shadowQuality = shadowQuality,
                reflectionQuality = reflectionQuality,
                vegetationDensity = vegetationDensity,
                drawDistance = drawDistance.coerceIn(110f, 300f),
                characterDetail = characterDetail,
                vehicleDetail = vehicleDetail,
                waterQuality = waterQuality,
                antiAliasingFxaa = antiAliasingFxaa,
                bloomEnabled = bloomEnabled,
                motionBlurEnabled = motionBlurEnabled,
                ambientOcclusionEnabled = ambientOcclusionEnabled
            )
        } else {
            GraphicsConfig.forPreset(graphicsQuality)
        }

    /** Apply a coherent graphics preset and synchronize all individual fields to that preset. */
    fun withGraphicsPreset(preset: GraphicsQuality): GameSettings {
        if (preset == GraphicsQuality.CUSTOM) {
            return copy(graphicsQuality = GraphicsQuality.CUSTOM)
        }
        val cfg = GraphicsConfig.forPreset(preset)
        val crowdTier = when (preset) {
            GraphicsQuality.LOW -> QualityTier.LOW
            GraphicsQuality.MEDIUM -> QualityTier.MEDIUM
            GraphicsQuality.HIGH -> QualityTier.HIGH
            GraphicsQuality.ULTRA -> QualityTier.ULTRA
            GraphicsQuality.CUSTOM -> QualityTier.MEDIUM
        }
        return copy(
            graphicsQuality = preset,
            textureQuality = cfg.textureQuality,
            renderResolutionScale = cfg.renderResolutionScale,
            shadowQuality = cfg.shadowQuality,
            reflectionQuality = cfg.reflectionQuality,
            vegetationDensity = cfg.vegetationDensity,
            drawDistance = cfg.drawDistance,
            characterDetail = cfg.characterDetail,
            vehicleDetail = cfg.vehicleDetail,
            waterQuality = cfg.waterQuality,
            antiAliasingFxaa = cfg.antiAliasingFxaa,
            bloomEnabled = cfg.bloomEnabled,
            motionBlurEnabled = cfg.motionBlurEnabled,
            ambientOcclusionEnabled = cfg.ambientOcclusionEnabled,
            npcPopulationDensity = crowdTier,
            npcDetailLevel = cfg.characterDetail,
            crowdAnimationQuality = cfg.characterDetail,
            npcShadowQuality = cfg.shadowQuality,
            trafficDensity = crowdTier
        )
    }

    /**
     * Phase 3.3.4-R7: Applies hardware-matched defaults for low-end, mid-range, or high-end
     * devices (portable spec `performance_stability_specs.json`).
     */
    fun withDeviceTierRecommendation(tier: DevicePerformanceTier): GameSettings {
        return withGraphicsPreset(tier.recommendedPreset).copy(
            frameRateLimit = tier.recommendedFpsLimit,
            npcPopulationDensity = tier.recommendedNpcDensity,
            trafficDensity = tier.recommendedTrafficDensity,
            adaptiveResolution = true,
            adaptivePopulationManagement = true,
            adaptiveTrafficDensity = true
        )
    }

    /** Modify one or more granular graphics parameters, automatically switching preset to CUSTOM. */
    fun withCustomGraphics(transform: GameSettings.() -> GameSettings): GameSettings {
        val synced = if (graphicsQuality == GraphicsQuality.CUSTOM) this else withGraphicsPreset(graphicsQuality)
        return synced.transform().copy(graphicsQuality = GraphicsQuality.CUSTOM)
    }

    fun toJsonString(): String = buildString {
        appendLine("{")
        appendLine("  \"schemaVersion\": $CURRENT_SCHEMA_VERSION,")
        appendLine("  \"graphicsQuality\": \"${graphicsQuality.name}\",")
        appendLine("  \"frameRateLimit\": \"${frameRateLimit.name}\",")
        appendLine("  \"cameraSensitivity\": $cameraSensitivity,")
        appendLine("  \"controlSensitivity\": $controlSensitivity,")
        appendLine("  \"cameraDistance\": $cameraDistance,")
        appendLine("  \"cameraShoulderOffset\": \"${cameraShoulderOffset.name}\",")
        appendLine("  \"cameraAutoCenter\": $cameraAutoCenter,")
        appendLine("  \"masterVolume\": $masterVolume,")
        appendLine("  \"musicVolume\": $musicVolume,")
        appendLine("  \"sfxVolume\": $sfxVolume,")
        appendLine("  \"invertCameraY\": $invertCameraY,")
        appendLine("  \"adaptiveResolution\": $adaptiveResolution,")
        appendLine("  \"adaptivePerformanceMode\": $adaptiveResolution,")
        appendLine("  \"showPerformanceOverlay\": $showPerformanceOverlay,")
        appendLine("  \"drivingControlPreset\": \"${drivingControlPreset.name}\",")
        appendLine("  \"drivingSteerSensitivity\": $drivingSteerSensitivity,")
        appendLine("  \"manualTransmission\": $manualTransmission,")
        appendLine("  \"textureQuality\": \"${textureQuality.name}\",")
        appendLine("  \"renderResolutionScale\": $renderResolutionScale,")
        appendLine("  \"shadowQuality\": \"${shadowQuality.name}\",")
        appendLine("  \"reflectionQuality\": \"${reflectionQuality.name}\",")
        appendLine("  \"vegetationDensity\": \"${vegetationDensity.name}\",")
        appendLine("  \"drawDistance\": $drawDistance,")
        appendLine("  \"characterDetail\": \"${characterDetail.name}\",")
        appendLine("  \"vehicleDetail\": \"${vehicleDetail.name}\",")
        appendLine("  \"waterQuality\": \"${waterQuality.name}\",")
        appendLine("  \"antiAliasingFxaa\": $antiAliasingFxaa,")
        appendLine("  \"bloomEnabled\": $bloomEnabled,")
        appendLine("  \"motionBlurEnabled\": $motionBlurEnabled,")
        appendLine("  \"ambientOcclusionEnabled\": $ambientOcclusionEnabled,")
        appendLine("  \"npcPopulationDensity\": \"${npcPopulationDensity.name}\",")
        appendLine("  \"npcDetailLevel\": \"${npcDetailLevel.name}\",")
        appendLine("  \"crowdAnimationQuality\": \"${crowdAnimationQuality.name}\",")
        appendLine("  \"npcShadowQuality\": \"${npcShadowQuality.name}\",")
        appendLine("  \"ambientPedestrianAudio\": $ambientPedestrianAudio,")
        appendLine("  \"adaptivePopulationManagement\": $adaptivePopulationManagement,")
        appendLine("  \"showNpcDiagnostics\": $showNpcDiagnostics,")
        appendLine("  \"trafficDensity\": \"${trafficDensity.name}\",")
        appendLine("  \"adaptiveTrafficDensity\": $adaptiveTrafficDensity,")
        appendLine("  \"trafficAudioEnabled\": $trafficAudioEnabled,")
        appendLine("  \"showMapTrafficCongestion\": $showMapTrafficCongestion,")
        appendLine("  \"showTrafficDiagnostics\": $showTrafficDiagnostics,")
        appendLine("  \"npcConversationMode\": \"${npcConversationMode.name}\",")
        appendLine("  \"npcVoiceVolume\": $npcVoiceVolume")
        append("}")
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 8

        fun fromJsonString(raw: String): GameSettings? {
            val map = parseFlatJsonObject(raw) ?: return null
            val quality = runCatching {
                GraphicsQuality.valueOf(map["graphicsQuality"] ?: GraphicsQuality.MEDIUM.name)
            }.getOrDefault(GraphicsQuality.MEDIUM)

            val presetDefaults = GraphicsConfig.forPreset(quality)

            val fpsLimit = runCatching {
                FrameRateLimit.valueOf(map["frameRateLimit"] ?: FrameRateLimit.FPS_60.name)
            }.getOrDefault(FrameRateLimit.FPS_60)

            val shoulder = runCatching {
                CameraShoulderOffset.valueOf(map["cameraShoulderOffset"] ?: CameraShoulderOffset.RIGHT.name)
            }.getOrDefault(CameraShoulderOffset.RIGHT)

            val drivingPreset = runCatching {
                DrivingControlPreset.valueOf(map["drivingControlPreset"] ?: DrivingControlPreset.BUTTONS.name)
            }.getOrDefault(DrivingControlPreset.BUTTONS)

            fun parseTier(key: String, fallback: QualityTier): QualityTier =
                runCatching { QualityTier.valueOf(map[key] ?: fallback.name) }.getOrDefault(fallback)

            val adaptive = map["adaptivePerformanceMode"]?.toBooleanStrictOrNull()
                ?: map["adaptiveResolution"]?.toBooleanStrictOrNull()
                ?: true

            return GameSettings(
                graphicsQuality = quality,
                frameRateLimit = fpsLimit,
                cameraSensitivity = (map["cameraSensitivity"]?.toFloatOrNull() ?: 1.0f).coerceIn(0.3f, 2.5f),
                controlSensitivity = (map["controlSensitivity"]?.toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 2.0f),
                cameraDistance = (map["cameraDistance"]?.toFloatOrNull() ?: 4.6f).coerceIn(2.8f, 8.2f),
                cameraShoulderOffset = shoulder,
                cameraAutoCenter = map["cameraAutoCenter"]?.toBooleanStrictOrNull() ?: true,
                masterVolume = (map["masterVolume"]?.toFloatOrNull() ?: 0.85f).coerceIn(0f, 1f),
                musicVolume = (map["musicVolume"]?.toFloatOrNull() ?: 0.65f).coerceIn(0f, 1f),
                sfxVolume = (map["sfxVolume"]?.toFloatOrNull() ?: 0.90f).coerceIn(0f, 1f),
                invertCameraY = map["invertCameraY"]?.toBooleanStrictOrNull() ?: false,
                adaptiveResolution = adaptive,
                showPerformanceOverlay = map["showPerformanceOverlay"]?.toBooleanStrictOrNull() ?: false,
                drivingControlPreset = drivingPreset,
                drivingSteerSensitivity = (map["drivingSteerSensitivity"]?.toFloatOrNull() ?: 1.0f).coerceIn(0.5f, 1.8f),
                manualTransmission = map["manualTransmission"]?.toBooleanStrictOrNull() ?: false,
                textureQuality = parseTier("textureQuality", presetDefaults.textureQuality),
                renderResolutionScale = (map["renderResolutionScale"]?.toFloatOrNull() ?: presetDefaults.renderResolutionScale).coerceIn(0.55f, 1.0f),
                shadowQuality = parseTier("shadowQuality", presetDefaults.shadowQuality),
                reflectionQuality = parseTier("reflectionQuality", presetDefaults.reflectionQuality),
                vegetationDensity = parseTier("vegetationDensity", presetDefaults.vegetationDensity),
                drawDistance = (map["drawDistance"]?.toFloatOrNull() ?: presetDefaults.drawDistance).coerceIn(110f, 300f),
                characterDetail = parseTier("characterDetail", presetDefaults.characterDetail),
                vehicleDetail = parseTier("vehicleDetail", presetDefaults.vehicleDetail),
                waterQuality = parseTier("waterQuality", presetDefaults.waterQuality),
                antiAliasingFxaa = map["antiAliasingFxaa"]?.toBooleanStrictOrNull() ?: presetDefaults.antiAliasingFxaa,
                bloomEnabled = map["bloomEnabled"]?.toBooleanStrictOrNull() ?: presetDefaults.bloomEnabled,
                motionBlurEnabled = map["motionBlurEnabled"]?.toBooleanStrictOrNull() ?: presetDefaults.motionBlurEnabled,
                ambientOcclusionEnabled = map["ambientOcclusionEnabled"]?.toBooleanStrictOrNull() ?: presetDefaults.ambientOcclusionEnabled,
                npcPopulationDensity = parseTier(
                    "npcPopulationDensity",
                    when (quality) {
                        GraphicsQuality.LOW -> QualityTier.LOW
                        GraphicsQuality.MEDIUM -> QualityTier.MEDIUM
                        GraphicsQuality.HIGH -> QualityTier.HIGH
                        GraphicsQuality.ULTRA -> QualityTier.ULTRA
                        GraphicsQuality.CUSTOM -> QualityTier.MEDIUM
                    }
                ),
                npcDetailLevel = parseTier("npcDetailLevel", presetDefaults.characterDetail),
                crowdAnimationQuality = parseTier("crowdAnimationQuality", presetDefaults.characterDetail),
                npcShadowQuality = parseTier("npcShadowQuality", presetDefaults.shadowQuality),
                ambientPedestrianAudio = map["ambientPedestrianAudio"]?.toBooleanStrictOrNull() ?: true,
                adaptivePopulationManagement = map["adaptivePopulationManagement"]?.toBooleanStrictOrNull() ?: true,
                showNpcDiagnostics = map["showNpcDiagnostics"]?.toBooleanStrictOrNull() ?: false,
                trafficDensity = parseTier(
                    "trafficDensity",
                    when (quality) {
                        GraphicsQuality.LOW -> QualityTier.LOW
                        GraphicsQuality.MEDIUM -> QualityTier.MEDIUM
                        GraphicsQuality.HIGH -> QualityTier.HIGH
                        GraphicsQuality.ULTRA -> QualityTier.ULTRA
                        GraphicsQuality.CUSTOM -> QualityTier.MEDIUM
                    }
                ),
                adaptiveTrafficDensity = map["adaptiveTrafficDensity"]?.toBooleanStrictOrNull() ?: true,
                trafficAudioEnabled = map["trafficAudioEnabled"]?.toBooleanStrictOrNull() ?: true,
                showMapTrafficCongestion = map["showMapTrafficCongestion"]?.toBooleanStrictOrNull() ?: true,
                showTrafficDiagnostics = map["showTrafficDiagnostics"]?.toBooleanStrictOrNull() ?: false,
                npcConversationMode = runCatching {
                    NpcConversationMode.valueOf(map["npcConversationMode"] ?: NpcConversationMode.VOICE.name)
                }.getOrDefault(NpcConversationMode.VOICE),
                npcVoiceVolume = (map["npcVoiceVolume"]?.toFloatOrNull() ?: 0.90f).coerceIn(0f, 1f)
            )
        }
    }
}

/**
 * Pure-Kotlin strict flat JSON object parser (works identically on Android runtime and plain JVM tests).
 */
internal fun parseFlatJsonObject(raw: String): Map<String, String>? {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
    val body = trimmed.substring(1, trimmed.length - 1).trim()
    if (body.isEmpty()) return emptyMap()

    val result = linkedMapOf<String, String>()
    val entries = splitTopLevelCommas(body)
    for (entry in entries) {
        val colon = findUnquotedColon(entry)
        if (colon <= 0) return null
        val keyPart = entry.substring(0, colon).trim()
        val valPart = entry.substring(colon + 1).trim()
        if (!keyPart.startsWith("\"") || !keyPart.endsWith("\"") || keyPart.length < 2) return null
        val key = keyPart.substring(1, keyPart.length - 1)
        val value = if (valPart.startsWith("\"") && valPart.endsWith("\"") && valPart.length >= 2) {
            valPart.substring(1, valPart.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        } else {
            if (valPart != "true" && valPart != "false" && valPart != "null" && valPart.toDoubleOrNull() == null) return null
            valPart
        }
        result[key] = value
    }
    return result
}

private fun splitTopLevelCommas(input: String): List<String> {
    val parts = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    var escape = false
    for (ch in input) {
        if (escape) {
            cur.append(ch)
            escape = false
        } else if (ch == '\\' && inQuotes) {
            cur.append(ch)
            escape = true
        } else if (ch == '"') {
            inQuotes = !inQuotes
            cur.append(ch)
        } else if (ch == ',' && !inQuotes) {
            parts.add(cur.toString())
            cur.clear()
        } else {
            cur.append(ch)
        }
    }
    if (cur.isNotEmpty()) parts.add(cur.toString())
    return parts
}

private fun findUnquotedColon(entry: String): Int {
    var inQuotes = false
    var escape = false
    for (i in entry.indices) {
        val ch = entry[i]
        if (escape) {
            escape = false
        } else if (ch == '\\' && inQuotes) {
            escape = true
        } else if (ch == '"') {
            inQuotes = !inQuotes
        } else if (ch == ':' && !inQuotes) {
            return i
        }
    }
    return -1
}

class SettingsManager(private val storageDir: File) {
    private val settingsFile = File(storageDir, "settings.json")
    private val tempFile = File(storageDir, "settings.json.tmp")
    val hadSavedSettingsAtLaunch: Boolean = settingsFile.exists()

    private val _settings = MutableStateFlow(loadInternal())
    val settings: StateFlow<GameSettings> = _settings.asStateFlow()

    val current: GameSettings get() = _settings.value

    fun update(transform: (GameSettings) -> GameSettings): GameSettings {
        val prev = _settings.value
        val updated = transform(prev)
        if (updated == prev) return prev
        _settings.value = updated
        persistInternal(updated)
        return updated
    }

    /**
     * Applies hardware-recommended graphics & FPS cap only on a brand-new install with no
     * existing `settings.json`, never overwriting saved user preferences.
     */
    fun applyDeviceRecommendationIfFresh(tier: DevicePerformanceTier): Boolean {
        if (hadSavedSettingsAtLaunch || settingsFile.exists()) return false
        update { it.withDeviceTierRecommendation(tier) }
        return true
    }

    fun resetDefaults(recommendedTier: DevicePerformanceTier? = null): GameSettings {
        val defaults = if (recommendedTier != null) {
            GameSettings().withDeviceTierRecommendation(recommendedTier)
        } else {
            GameSettings()
        }
        _settings.value = defaults
        persistInternal(defaults)
        return defaults
    }

    private fun loadInternal(): GameSettings {
        if (!settingsFile.exists()) return GameSettings()
        return runCatching {
            val content = settingsFile.readText(Charsets.UTF_8)
            GameSettings.fromJsonString(content) ?: GameSettings()
        }.getOrElse {
            GameSettings()
        }
    }

    private fun persistInternal(settings: GameSettings) {
        runCatching {
            storageDir.mkdirs()
            val serialized = settings.toJsonString()
            tempFile.writeText(serialized, Charsets.UTF_8)
            if (settingsFile.exists()) settingsFile.delete()
            if (!tempFile.renameTo(settingsFile)) {
                settingsFile.writeText(serialized, Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }
}
