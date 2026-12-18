package com.example.game.ui

import com.example.game.vehicle.DrivingControlPreset
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleEngineState
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Engine-independent responsive Driving HUD & GPS layout specification (Phase 3.3.4-R10).
 *
 * Mirrored 1:1 with `app/src/main/assets/specs/hud_layout_specs.json` and `HUD_LAYOUT_SPEC.md`
 * so Android (`InfinityEngine` / Jetpack Compose) and Linux/Windows (Godot 4) share identical
 * zone geometry, non-overlap invariants, touch-safety minimums, and vehicle/camera adaptations.
 */
enum class HudScreenClass {
    PORTRAIT_FALLBACK,
    COMPACT_PHONE,
    STANDARD_PHONE,
    WIDE_PHONE,
    TABLET_DESKTOP
}

data class HudRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    /** Returns true if two rectangles strictly overlap beyond a tiny floating-point epsilon. */
    fun overlaps(other: HudRect, epsilon: Float = 0.25f): Boolean {
        return left < other.right - epsilon &&
            right > other.left + epsilon &&
            top < other.bottom - epsilon &&
            bottom > other.top + epsilon
    }

    /** Returns true if this rect stays completely inside [0, maxWidth] x [0, maxHeight]. */
    fun fitsInside(maxWidth: Float, maxHeight: Float, epsilon: Float = 0.25f): Boolean {
        return left >= -epsilon &&
            top >= -epsilon &&
            right <= maxWidth + epsilon &&
            bottom <= maxHeight + epsilon
    }
}

data class HudTouchSafetySpec(
    val minTouchTargetDp: Float = 48f,
    val minInterButtonGapDp: Float = 6f,
    val minPedalGapDp: Float = 8f,
    val minSteerButtonGapDp: Float = 10f,
    val exitIsolatedFromPedals: Boolean = true,
    val exitMinVerticalClearanceFromSteeringDp: Float = 28f,
    val cameraLookRequireUnconsumed: Boolean = true,
    val cameraLookTouchSlopDp: Float = 6f,
    val simultaneousMultiTouchSupported: Boolean = true
)

data class HudScreenProfile(
    val screenClass: HudScreenClass,
    val outerHorizontalPadDp: Float,
    val outerVerticalPadDp: Float,
    val zoneGapDp: Float,
    val speedometerWidthDp: Float,
    val speedometerHeightDp: Float,
    val gpsMaxWidthDp: Float,
    val gpsHeightDp: Float,
    val gpsCompactCameraHeightDp: Float,
    val minimapDiameterDp: Float,
    val minimapDistanceChipHeightDp: Float,
    val utilityButtonSizeDp: Float,
    val utilityButtonGapDp: Float,
    val steerButtonWidthDp: Float,
    val steerButtonHeightDp: Float,
    val steerButtonGapDp: Float,
    val virtualWheelSizeDp: Float,
    val steerStickWidthDp: Float,
    val steerStickHeightDp: Float,
    val driftWidthDp: Float,
    val driftHeightDp: Float,
    val brakeWidthDp: Float,
    val brakeHeightDp: Float,
    val accelWidthDp: Float,
    val accelHeightDp: Float,
    val pedalGapDp: Float,
    val hornWidthDp: Float,
    val hornHeightDp: Float,
    val exitHeightDp: Float,
    val useStackedTopBand: Boolean
)

data class CameraHudAdjustment(
    val mode: VehicleCameraMode,
    val compactGpsBanner: Boolean,
    val centerClearanceRatioMin: Float,
    val badgeLabel: String
)

data class VehicleHudCategoryProfile(
    val category: VehicleCategory,
    val hasEngine: Boolean,
    val supportsManualTransmission: Boolean,
    val accelLabel: String,
    val hornLabel: String,
    val usesCadenceBar: Boolean
)

data class DrivingGpsDisplayModel(
    val primaryText: String,
    val distanceText: String?,
    val isDirectWaypoint: Boolean,
    val relativeBearingDeg: Float?
)

data class ComputedDrivingHudLayout(
    val safeWidthDp: Float,
    val safeHeightDp: Float,
    val profile: HudScreenProfile,
    val cameraAdjustment: CameraHudAdjustment,
    val vehicleProfile: VehicleHudCategoryProfile,
    val speedometerRect: HudRect,
    val exitClusterRect: HudRect,
    val gpsBannerRect: HudRect?,
    val utilityClusterRect: HudRect,
    val minimapRect: HudRect,
    val minimapDistanceChipRect: HudRect,
    val steeringRect: HudRect,
    val hornShiftRect: HudRect,
    val pedalClusterRect: HudRect,
    val gpsMaxUsableWidthDp: Float,
    val centerClearWidthRatio: Float,
    val centerClearHeightRatio: Float
) {
    /**
     * Verifies strict pairwise non-overlap among all active driving HUD zones
     * and guarantees every zone remains within the safe viewport bounds.
     */
    fun validateNonOverlap(): List<String> {
        val violations = mutableListOf<String>()
        val namedRects = mutableListOf(
            "speedometer" to speedometerRect,
            "exitCluster" to exitClusterRect,
            "utilityCluster" to utilityClusterRect,
            "minimap" to minimapRect,
            "minimapDistanceChip" to minimapDistanceChipRect,
            "steering" to steeringRect,
            "hornShift" to hornShiftRect,
            "pedalCluster" to pedalClusterRect
        )
        if (gpsBannerRect != null) {
            namedRects.add("gpsBanner" to gpsBannerRect)
        }

        for ((name, rect) in namedRects) {
            if (!rect.fitsInside(safeWidthDp, safeHeightDp)) {
                violations.add("$name out of bounds ($rect vs ${safeWidthDp}x${safeHeightDp})")
            }
        }
        for (i in namedRects.indices) {
            for (j in i + 1 until namedRects.size) {
                val (nameA, rectA) = namedRects[i]
                val (nameB, rectB) = namedRects[j]
                if (rectA.overlaps(rectB)) {
                    violations.add("$nameA overlaps $nameB ($rectA vs $rectB)")
                }
            }
        }
        return violations
    }
}

data class DrivingHudLayoutSpec(
    val schemaVersion: Int = 1,
    val specId: String = "driving_hud_layout_v1",
    val revision: String = "PHASE-3.3.4-R10",
    val touchSafety: HudTouchSafetySpec = HudTouchSafetySpec(),
    val screenProfiles: Map<HudScreenClass, HudScreenProfile> = DEFAULT_SCREEN_PROFILES,
    val cameraAdjustments: Map<VehicleCameraMode, CameraHudAdjustment> = DEFAULT_CAMERA_ADJUSTMENTS,
    val vehicleProfiles: Map<VehicleCategory, VehicleHudCategoryProfile> = DEFAULT_VEHICLE_PROFILES
) {
    fun classifyScreen(safeWidthDp: Float, safeHeightDp: Float): HudScreenClass {
        if (safeWidthDp < safeHeightDp || safeWidthDp < 520f) {
            return HudScreenClass.PORTRAIT_FALLBACK
        }
        return when {
            safeWidthDp < 680f || safeHeightDp < 350f -> HudScreenClass.COMPACT_PHONE
            safeWidthDp < 860f -> HudScreenClass.STANDARD_PHONE
            safeWidthDp < 1020f -> HudScreenClass.WIDE_PHONE
            else -> HudScreenClass.TABLET_DESKTOP
        }
    }

    fun profileFor(safeWidthDp: Float, safeHeightDp: Float): HudScreenProfile {
        val screenClass = classifyScreen(safeWidthDp, safeHeightDp)
        return screenProfiles[screenClass] ?: DEFAULT_SCREEN_PROFILES.getValue(HudScreenClass.STANDARD_PHONE)
    }

    fun cameraAdjustmentFor(mode: VehicleCameraMode): CameraHudAdjustment {
        return cameraAdjustments[mode] ?: DEFAULT_CAMERA_ADJUSTMENTS.getValue(VehicleCameraMode.CHASE_FAR)
    }

    fun vehicleProfileFor(category: VehicleCategory?): VehicleHudCategoryProfile {
        val resolved = category ?: VehicleCategory.SPORTS_CAR
        return vehicleProfiles[resolved] ?: DEFAULT_VEHICLE_PROFILES.getValue(VehicleCategory.SPORTS_CAR)
    }

    fun accelLabelFor(category: VehicleCategory?, engineState: VehicleEngineState): String {
        val vp = vehicleProfileFor(category)
        if (!vp.hasEngine) return vp.accelLabel
        return when (engineState) {
            VehicleEngineState.DISABLED -> "DEAD"
            VehicleEngineState.OFF -> "OFF"
            VehicleEngineState.RUNNING, VehicleEngineState.HUMAN_POWERED -> vp.accelLabel
        }
    }

    /**
     * Resolves clean, scannable GPS banner copy for both road-graph routes and off-road direct waypoints.
     */
    fun resolveGpsDisplay(
        navTurnInstruction: String?,
        navRemainingRoadMeters: Int?,
        waypointLabel: String?,
        waypointDistanceMeters: Float?,
        waypointRelativeBearingDeg: Float?
    ): DrivingGpsDisplayModel? {
        if (!navTurnInstruction.isNullOrBlank()) {
            val distMeters = navRemainingRoadMeters ?: waypointDistanceMeters?.roundToInt()
            return DrivingGpsDisplayModel(
                primaryText = navTurnInstruction.trim(),
                distanceText = distMeters?.let { formatDistanceMeters(it) },
                isDirectWaypoint = false,
                relativeBearingDeg = null
            )
        }
        if (!waypointLabel.isNullOrBlank() && waypointDistanceMeters != null) {
            return DrivingGpsDisplayModel(
                primaryText = waypointLabel.trim().uppercase(),
                distanceText = formatDistanceMeters(waypointDistanceMeters.roundToInt()),
                isDirectWaypoint = true,
                relativeBearingDeg = waypointRelativeBearingDeg
            )
        }
        return null
    }

    fun formatDistanceMeters(meters: Int): String {
        val clamped = max(0, meters)
        return if (clamped >= 1000) {
            val km = clamped / 1000f
            String.format("%.1fkm", km)
        } else {
            "${clamped}m"
        }
    }

    /**
     * Computes deterministic, non-overlapping bounding rectangles for every Driving HUD element
     * for any safe viewport, vehicle category, camera mode, steering preset, and GPS/manual state.
     */
    fun computeLayout(
        safeWidthDp: Float,
        safeHeightDp: Float,
        category: VehicleCategory = VehicleCategory.SPORTS_CAR,
        cameraMode: VehicleCameraMode = VehicleCameraMode.CHASE_FAR,
        controlPreset: DrivingControlPreset = DrivingControlPreset.BUTTONS,
        manualTransmission: Boolean = false,
        hasActiveGps: Boolean = true,
        hasContextualActionPill: Boolean = false
    ): ComputedDrivingHudLayout {
        val w = max(320f, safeWidthDp)
        val h = max(300f, safeHeightDp)
        val p = profileFor(w, h)
        val camAdj = cameraAdjustmentFor(cameraMode)
        val vehProf = vehicleProfileFor(category)

        val padX = p.outerHorizontalPadDp
        val padY = p.outerVerticalPadDp
        val gap = p.zoneGapDp

        // 1. Top-Left Speedometer
        val speedRect = HudRect(
            left = padX,
            top = padY,
            right = padX + p.speedometerWidthDp,
            bottom = padY + p.speedometerHeightDp
        )

        // 2. Top-Right Minimap + Distance Chip + Core Utility Cluster
        val minimapRect = HudRect(
            left = w - padX - p.minimapDiameterDp,
            top = padY,
            right = w - padX,
            bottom = padY + p.minimapDiameterDp
        )
        val distanceChipRect = HudRect(
            left = minimapRect.left,
            top = minimapRect.bottom + 4f,
            right = minimapRect.right,
            bottom = minimapRect.bottom + 4f + p.minimapDistanceChipHeightDp
        )

        // Portrait fallback stacks 2 core buttons in 1 column (48w x 102h); landscape uses 2x2 grid (102-106w x 102-106h)
        val utilCols = if (p.useStackedTopBand) 1 else 2
        val utilRows = 2
        val utilW = utilCols * p.utilityButtonSizeDp + (utilCols - 1) * p.utilityButtonGapDp
        val utilH = utilRows * p.utilityButtonSizeDp + (utilRows - 1) * p.utilityButtonGapDp
        val utilRight = minimapRect.left - p.utilityButtonGapDp
        val utilityRect = HudRect(
            left = utilRight - utilW,
            top = padY,
            right = utilRight,
            bottom = padY + utilH
        )

        // 3. Top-Center (Landscape) or Tier-2 (Portrait) GPS Banner
        val gpsHeight = if (camAdj.compactGpsBanner) p.gpsCompactCameraHeightDp else p.gpsHeightDp
        val topBandBottom = max(max(speedRect.bottom, utilityRect.bottom), distanceChipRect.bottom)
        val gpsUsableMaxW: Float
        val gpsRect: HudRect?
        if (p.useStackedTopBand) {
            gpsUsableMaxW = min(p.gpsMaxWidthDp, (w - padX * 2f).coerceAtLeast(120f))
            gpsRect = if (hasActiveGps) {
                val gx = (w - gpsUsableMaxW) * 0.5f
                HudRect(gx, topBandBottom + 6f, gx + gpsUsableMaxW, topBandBottom + 6f + gpsHeight)
            } else {
                null
            }
        } else {
            val freeLeft = speedRect.right + gap
            val freeRight = utilityRect.left - gap
            gpsUsableMaxW = min(p.gpsMaxWidthDp, (freeRight - freeLeft).coerceAtLeast(0f))
            gpsRect = if (hasActiveGps && gpsUsableMaxW >= 96f) {
                val gx = freeLeft + (freeRight - freeLeft - gpsUsableMaxW) * 0.5f
                HudRect(gx, padY, gx + gpsUsableMaxW, padY + gpsHeight)
            } else {
                null
            }
        }

        // 4. Mid-Left Isolated EXIT + Optional Contextual Action (Recover / Ignition / Garage)
        val exitTop = if (p.useStackedTopBand && gpsRect != null) {
            gpsRect.bottom + 6f
        } else {
            speedRect.bottom + 6f
        }
        val exitWidth = if (hasContextualActionPill) {
            min(p.speedometerWidthDp + 24f, 204f)
        } else {
            min(p.speedometerWidthDp, 112f)
        }
        val exitRect = HudRect(
            left = padX,
            top = exitTop,
            right = padX + exitWidth,
            bottom = exitTop + p.exitHeightDp
        )

        // 5. Bottom-Left Steering Zone
        val steerW: Float
        val steerH: Float
        when (controlPreset) {
            DrivingControlPreset.BUTTONS -> {
                steerW = p.steerButtonWidthDp * 2f + p.steerButtonGapDp
                steerH = p.steerButtonHeightDp
            }
            DrivingControlPreset.VIRTUAL_WHEEL -> {
                val maxWheelH = (h - padY - exitRect.bottom - touchSafety.exitMinVerticalClearanceFromSteeringDp)
                    .coerceIn(92f, p.virtualWheelSizeDp)
                steerW = maxWheelH
                steerH = maxWheelH
            }
            DrivingControlPreset.JOYSTICK -> {
                steerW = p.steerStickWidthDp
                steerH = p.steerStickHeightDp
            }
            DrivingControlPreset.TILT -> {
                steerW = min(156f, p.speedometerWidthDp)
                steerH = 56f
            }
        }
        val steerRect = HudRect(
            left = padX,
            top = h - padY - steerH,
            right = padX + steerW,
            bottom = h - padY
        )

        // 6. Bottom-Right Driving Pedals + Horn / Manual Shift Row (strictly separated from EXIT)
        val pedalRowW = p.driftWidthDp + p.pedalGapDp + p.brakeWidthDp + p.pedalGapDp + p.accelWidthDp
        val pedalRowH = p.accelHeightDp
        val pedalRect = HudRect(
            left = w - padX - pedalRowW,
            top = h - padY - pedalRowH,
            right = w - padX,
            bottom = h - padY
        )

        val showManualButtons = manualTransmission && vehProf.supportsManualTransmission
        val shiftPairW = if (showManualButtons) (touchSafety.minTouchTargetDp * 2f + 8f + 8f) else 0f
        val hornRowW = shiftPairW + p.hornWidthDp
        val hornRowH = p.hornHeightDp
        // Align Horn/Manual row cleanly over the left/middle side of pedals (never directly pressing over GAS)
        val hornRight = (w - padX - p.accelWidthDp - p.pedalGapDp * 0.5f)
            .coerceAtLeast(padX + hornRowW)
            .coerceAtMost(w - padX)
        val hornLeft = (hornRight - hornRowW).coerceAtLeast(pedalRect.left)
        val hornBottom = pedalRect.top - 10f
        val hornRect = HudRect(
            left = hornLeft,
            top = hornBottom - hornRowH,
            right = hornLeft + hornRowW,
            bottom = hornBottom
        )

        val centerTop = gpsRect?.bottom ?: padY
        val centerBottom = min(steerRect.top, pedalRect.top)
        val centerClearHeightRatio = ((centerBottom - centerTop) / h).coerceIn(0f, 1f)
        val centerClearWidthRatio = ((pedalRect.left - steerRect.right) / w).coerceIn(0f, 1f)

        return ComputedDrivingHudLayout(
            safeWidthDp = w,
            safeHeightDp = h,
            profile = p,
            cameraAdjustment = camAdj,
            vehicleProfile = vehProf,
            speedometerRect = speedRect,
            exitClusterRect = exitRect,
            gpsBannerRect = gpsRect,
            utilityClusterRect = utilityRect,
            minimapRect = minimapRect,
            minimapDistanceChipRect = distanceChipRect,
            steeringRect = steerRect,
            hornShiftRect = hornRect,
            pedalClusterRect = pedalRect,
            gpsMaxUsableWidthDp = gpsUsableMaxW,
            centerClearWidthRatio = centerClearWidthRatio,
            centerClearHeightRatio = centerClearHeightRatio
        )
    }

    companion object {
        val DEFAULT_SCREEN_PROFILES: Map<HudScreenClass, HudScreenProfile> = mapOf(
            HudScreenClass.PORTRAIT_FALLBACK to HudScreenProfile(
                screenClass = HudScreenClass.PORTRAIT_FALLBACK,
                outerHorizontalPadDp = 8f,
                outerVerticalPadDp = 8f,
                zoneGapDp = 8f,
                speedometerWidthDp = 156f,
                speedometerHeightDp = 96f,
                gpsMaxWidthDp = 320f,
                gpsHeightDp = 40f,
                gpsCompactCameraHeightDp = 36f,
                minimapDiameterDp = 74f,
                minimapDistanceChipHeightDp = 20f,
                utilityButtonSizeDp = 48f,
                utilityButtonGapDp = 6f,
                steerButtonWidthDp = 60f,
                steerButtonHeightDp = 58f,
                steerButtonGapDp = 10f,
                virtualWheelSizeDp = 108f,
                steerStickWidthDp = 128f,
                steerStickHeightDp = 64f,
                driftWidthDp = 48f,
                driftHeightDp = 52f,
                brakeWidthDp = 54f,
                brakeHeightDp = 64f,
                accelWidthDp = 60f,
                accelHeightDp = 80f,
                pedalGapDp = 8f,
                hornWidthDp = 50f,
                hornHeightDp = 48f,
                exitHeightDp = 48f,
                useStackedTopBand = true
            ),
            HudScreenClass.COMPACT_PHONE to HudScreenProfile(
                screenClass = HudScreenClass.COMPACT_PHONE,
                outerHorizontalPadDp = 10f,
                outerVerticalPadDp = 8f,
                zoneGapDp = 8f,
                speedometerWidthDp = 160f,
                speedometerHeightDp = 98f,
                gpsMaxWidthDp = 240f,
                gpsHeightDp = 40f,
                gpsCompactCameraHeightDp = 36f,
                minimapDiameterDp = 82f,
                minimapDistanceChipHeightDp = 22f,
                utilityButtonSizeDp = 48f,
                utilityButtonGapDp = 6f,
                steerButtonWidthDp = 66f,
                steerButtonHeightDp = 60f,
                steerButtonGapDp = 12f,
                virtualWheelSizeDp = 112f,
                steerStickWidthDp = 136f,
                steerStickHeightDp = 68f,
                driftWidthDp = 52f,
                driftHeightDp = 52f,
                brakeWidthDp = 60f,
                brakeHeightDp = 64f,
                accelWidthDp = 66f,
                accelHeightDp = 82f,
                pedalGapDp = 10f,
                hornWidthDp = 52f,
                hornHeightDp = 48f,
                exitHeightDp = 48f,
                useStackedTopBand = false
            ),
            HudScreenClass.STANDARD_PHONE to HudScreenProfile(
                screenClass = HudScreenClass.STANDARD_PHONE,
                outerHorizontalPadDp = 12f,
                outerVerticalPadDp = 10f,
                zoneGapDp = 10f,
                speedometerWidthDp = 184f,
                speedometerHeightDp = 106f,
                gpsMaxWidthDp = 300f,
                gpsHeightDp = 44f,
                gpsCompactCameraHeightDp = 38f,
                minimapDiameterDp = 94f,
                minimapDistanceChipHeightDp = 22f,
                utilityButtonSizeDp = 48f,
                utilityButtonGapDp = 8f,
                steerButtonWidthDp = 74f,
                steerButtonHeightDp = 66f,
                steerButtonGapDp = 14f,
                virtualWheelSizeDp = 124f,
                steerStickWidthDp = 148f,
                steerStickHeightDp = 74f,
                driftWidthDp = 56f,
                driftHeightDp = 56f,
                brakeWidthDp = 66f,
                brakeHeightDp = 70f,
                accelWidthDp = 72f,
                accelHeightDp = 88f,
                pedalGapDp = 12f,
                hornWidthDp = 58f,
                hornHeightDp = 48f,
                exitHeightDp = 48f,
                useStackedTopBand = false
            ),
            HudScreenClass.WIDE_PHONE to HudScreenProfile(
                screenClass = HudScreenClass.WIDE_PHONE,
                outerHorizontalPadDp = 14f,
                outerVerticalPadDp = 10f,
                zoneGapDp = 12f,
                speedometerWidthDp = 196f,
                speedometerHeightDp = 110f,
                gpsMaxWidthDp = 340f,
                gpsHeightDp = 44f,
                gpsCompactCameraHeightDp = 38f,
                minimapDiameterDp = 102f,
                minimapDistanceChipHeightDp = 24f,
                utilityButtonSizeDp = 48f,
                utilityButtonGapDp = 8f,
                steerButtonWidthDp = 78f,
                steerButtonHeightDp = 68f,
                steerButtonGapDp = 16f,
                virtualWheelSizeDp = 132f,
                steerStickWidthDp = 154f,
                steerStickHeightDp = 78f,
                driftWidthDp = 58f,
                driftHeightDp = 58f,
                brakeWidthDp = 68f,
                brakeHeightDp = 74f,
                accelWidthDp = 76f,
                accelHeightDp = 94f,
                pedalGapDp = 14f,
                hornWidthDp = 60f,
                hornHeightDp = 48f,
                exitHeightDp = 48f,
                useStackedTopBand = false
            ),
            HudScreenClass.TABLET_DESKTOP to HudScreenProfile(
                screenClass = HudScreenClass.TABLET_DESKTOP,
                outerHorizontalPadDp = 18f,
                outerVerticalPadDp = 14f,
                zoneGapDp = 16f,
                speedometerWidthDp = 212f,
                speedometerHeightDp = 114f,
                gpsMaxWidthDp = 400f,
                gpsHeightDp = 46f,
                gpsCompactCameraHeightDp = 40f,
                minimapDiameterDp = 116f,
                minimapDistanceChipHeightDp = 24f,
                utilityButtonSizeDp = 48f,
                utilityButtonGapDp = 10f,
                steerButtonWidthDp = 82f,
                steerButtonHeightDp = 72f,
                steerButtonGapDp = 18f,
                virtualWheelSizeDp = 140f,
                steerStickWidthDp = 164f,
                steerStickHeightDp = 82f,
                driftWidthDp = 62f,
                driftHeightDp = 62f,
                brakeWidthDp = 72f,
                brakeHeightDp = 78f,
                accelWidthDp = 80f,
                accelHeightDp = 98f,
                pedalGapDp = 16f,
                hornWidthDp = 64f,
                hornHeightDp = 50f,
                exitHeightDp = 48f,
                useStackedTopBand = false
            )
        )

        val DEFAULT_CAMERA_ADJUSTMENTS: Map<VehicleCameraMode, CameraHudAdjustment> = mapOf(
            VehicleCameraMode.CHASE_FAR to CameraHudAdjustment(
                mode = VehicleCameraMode.CHASE_FAR,
                compactGpsBanner = false,
                centerClearanceRatioMin = 0.45f,
                badgeLabel = "Chase"
            ),
            VehicleCameraMode.CHASE_CLOSE to CameraHudAdjustment(
                mode = VehicleCameraMode.CHASE_CLOSE,
                compactGpsBanner = false,
                centerClearanceRatioMin = 0.45f,
                badgeLabel = "Close"
            ),
            VehicleCameraMode.COCKPIT to CameraHudAdjustment(
                mode = VehicleCameraMode.COCKPIT,
                compactGpsBanner = true,
                centerClearanceRatioMin = 0.50f,
                badgeLabel = "Cockpit"
            ),
            VehicleCameraMode.HOOD to CameraHudAdjustment(
                mode = VehicleCameraMode.HOOD,
                compactGpsBanner = true,
                centerClearanceRatioMin = 0.50f,
                badgeLabel = "Hood"
            )
        )

        val DEFAULT_VEHICLE_PROFILES: Map<VehicleCategory, VehicleHudCategoryProfile> =
            VehicleCategory.entries.associateWith { cat ->
                val isBike = cat.driveType == VehicleDriveType.BICYCLE
                VehicleHudCategoryProfile(
                    category = cat,
                    hasEngine = !isBike,
                    supportsManualTransmission = !isBike,
                    accelLabel = if (isBike) "PEDAL" else "GAS",
                    hornLabel = if (isBike) "BELL" else "HORN",
                    usesCadenceBar = isBike
                )
            }

        val DEFAULT = DrivingHudLayoutSpec()
    }
}
