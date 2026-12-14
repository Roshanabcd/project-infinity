package com.example.game.future

import com.example.game.math.Vec3

/**
 * Documented architectural interfaces for Phase 2.3–Phase 7 systems.
 * Intentionally unimplemented as live online/gameplay services in Phase 2.2 —
 * zero fake multiplayer, zero fake downloads, zero backend network calls.
 */

enum class VehicleType { CAR, MOTORCYCLE, BICYCLE, TRUCK, BOAT, HELICOPTER, AIRPLANE }

interface VehicleManager {
    fun spawnVehicle(type: VehicleType, position: Vec3, yawDeg: Float): String
    fun enterVehicle(vehicleId: String): Boolean
    fun exitCurrentVehicle(): Boolean
    fun update(dt: Float)
}

interface NpcManager {
    fun update(dt: Float, playerPosition: Vec3)
    fun getActiveNpcCount(): Int
}

interface TrafficManager {
    fun update(dt: Float, playerPosition: Vec3)
    fun setTrafficDensity(density: Float)
}

interface MissionManager {
    fun startMission(missionId: String): Boolean
    fun abandonActiveMission()
    fun getActiveMissionId(): String?
}

interface StoryManager {
    fun getCurrentChapter(): Int
    fun triggerBeat(beatId: String)
}

interface PoliceManager {
    fun getWantedLevel(): Int
    fun reportOffense(position: Vec3, severity: Int)
    fun update(dt: Float, playerPosition: Vec3)
}

interface CombatManager {
    fun performPrimaryAction()
    fun applyDamage(targetId: String, amount: Float)
}

interface EconomyManager {
    fun getPlayerBalance(): Long
    fun credit(amount: Long, reason: String): Boolean
    fun debit(amount: Long, reason: String): Boolean
}

interface InventoryManager {
    fun addItem(itemId: String, quantity: Int): Boolean
    fun removeItem(itemId: String, quantity: Int): Boolean
    fun equipSlot(slotName: String, itemId: String?): Boolean
}

enum class WeatherCondition { CLEAR, CLOUDY, RAIN, STORM, FOG }

interface WeatherManager {
    fun getTimeOfDayHours(): Float
    fun getCurrentWeather(): WeatherCondition
    fun update(dt: Float)
}

// ============================================================================
// Hybrid Online / Expandable Large-World Architecture (Phase 2.2 Contracts)
// Offline world remains 100% independent; no backend or network calls active yet.
// ============================================================================

enum class WorldRegionMode {
    OFFLINE_BUNDLED,
    ONLINE_STREAMABLE
}

data class WorldContentVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val buildTag: String
)

data class DownloadableSectorDescriptor(
    val sectorId: String,
    val regionId: String,
    val version: Int,
    val compressedSizeBytes: Long,
    val uncompressedSizeBytes: Long,
    val sha256Checksum: String,
    val boundsMinX: Float,
    val boundsMinZ: Float,
    val boundsMaxX: Float,
    val boundsMaxZ: Float,
    val requiredForOfflineBase: Boolean = false
)

data class WorldContentManifest(
    val regionId: String,
    val displayName: String,
    val mode: WorldRegionMode,
    val contentVersion: WorldContentVersion,
    val totalWorldMetersX: Float,
    val totalWorldMetersZ: Float,
    val sectorSizeMeters: Float,
    val sectors: List<DownloadableSectorDescriptor>
)

enum class SectorDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED_RESUMABLE,
    VERIFYING_CHECKSUM,
    CACHED_READY,
    CORRUPTED
}

interface AssetIntegrityVerifier {
    fun computeSha256(filePath: String): String?
    fun verifySectorChecksum(sectorId: String, expectedSha256: String): Boolean
}

interface LocalContentCache {
    fun getSectorCacheState(sectorId: String): SectorDownloadState
    fun getCachedBytesUsed(): Long
    fun getMaxStorageBudgetBytes(): Long
    fun evictLeastRecentlyUsed(bytesNeeded: Long): Boolean
    fun clearRegionCache(regionId: String): Boolean
}

interface ResumableDownloadManager {
    suspend fun downloadOrResumeSector(
        descriptor: DownloadableSectorDescriptor,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit
    ): Boolean
    fun pauseDownload(sectorId: String)
    fun cancelDownload(sectorId: String)
}

interface WorldRegionSelector {
    fun getAvailableOfflineRegions(): List<WorldContentManifest>
    fun getActiveRegionId(): String
    fun selectRegion(regionId: String): Boolean
}

interface WorldStreamingManager {
    suspend fun fetchRegionManifest(regionId: String): WorldContentManifest?
    fun getContentCache(): LocalContentCache
    fun getIntegrityVerifier(): AssetIntegrityVerifier
    fun getDownloadManager(): ResumableDownloadManager
}

interface NetworkManager {
    fun isConnected(): Boolean
    suspend fun joinSession(sessionId: String): Boolean
    suspend fun leaveSession()
}

// ============================================================================
// Phase 2.4 Future High-Resolution Asset Pack & Dynamic Atmosphere Hooks
// Interfaces only — no downloads, no backend calls, no active day/night sim yet.
// ============================================================================

enum class AssetPackTier {
    BUNDLED_STANDARD,
    OPTIONAL_HIGH_RES_TEXTURES,
    OPTIONAL_ULTRA_VEHICLES_CHARACTERS
}

data class HighResAssetPackDescriptor(
    val packId: String,
    val tier: AssetPackTier,
    val version: Int,
    val compressedSizeBytes: Long,
    val sha256Checksum: String,
    val targetTextureResolutionPx: Int
)

interface HighResAssetPackManager {
    fun getInstalledTier(): AssetPackTier
    fun listAvailableOptionalPacks(): List<HighResAssetPackDescriptor>
    fun isPackReady(packId: String): Boolean
}

interface DynamicAtmosphereHook {
    fun getTimeOfDayNormalized(): Float // 0.0..1.0 (golden hour default ~0.72)
    fun getWeatherCondition(): WeatherCondition
    fun getCloudCoverage(): Float
}

// ============================================================================
// Phase 3.2–Phase 7 Future NPC Role & Simulation Contracts
// Documented architectural hooks prepared by Phase 3.1; intentionally inactive
// until their respective phases are authorized.
// ============================================================================

interface TrafficDriverController {
    val npcId: Int
    val assignedVehicleId: String?
    fun updateDrivingDecision(dt: Float, signalGreen: Boolean, pedestrianInCrosswalk: Boolean)
}

interface PoliceOfficerNpc {
    val npcId: Int
    val badgeCode: String
    fun respondToIncident(worldPos: Vec3, alertLevel: Int)
}

interface EmergencyResponderNpc {
    val npcId: Int
    val unitType: String // e.g., "PARAMEDIC", "FIREFIGHTER"
    fun dispatchToLocation(worldPos: Vec3)
}

interface ShopkeeperNpc {
    val npcId: Int
    val shopId: String
    fun getCatalogId(): String
}

interface MissionCharacterNpc {
    val npcId: Int
    val missionId: String
    fun onMissionBeatTriggered(beatId: String)
}

interface EnemyNpc {
    val npcId: Int
    val factionId: String
    fun evaluateThreat(targetPos: Vec3): Float
}

interface CompanionNpc {
    val npcId: Int
    fun setFollowTarget(targetPos: Vec3, preferredDistanceMeters: Float)
}

interface OnlineMultiplayerAvatar {
    val remotePlayerId: String
    fun applyNetworkTransform(pos: Vec3, yawDeg: Float, animClip: String)
}

/**
 * Phase 3.2 hook: coordinates crosswalk yielding between autonomous traffic vehicles and pedestrians.
 */
interface NpcTrafficCrosswalkCoordinator {
    fun isCrosswalkClearOfVehicles(intersectionId: String, axisNS: Boolean): Boolean
    fun registerPedestrianCrossing(intersectionId: String, npcId: Int, crossing: Boolean)
}

/**
 * Phase 3.3 hook: plug-in provider for branching conversations, personality traits, and memory.
 */
interface NpcAdvancedDialogueProvider {
    fun getGreetingFor(npcId: Int, archetypeName: String, districtName: String): String?
    fun getAvailableTopics(npcId: Int): List<String>
}

/**
 * Phase 3.4 hook: time-of-day work/commute/leisure schedules for living city simulation.
 */
interface NpcDailyRoutineProvider {
    fun getPreferredActivityForTime(archetypeName: String, timeOfDayHours: Float): String?
}

// ============================================================================
// Phase 3.2+ Future Traffic Service, Emergency, Mission & Sync Contracts
// Architectural interfaces prepared by Phase 3.2; full gameplay systems remain
// strictly locked until their respective future phases.
// ============================================================================

enum class SpecialTrafficRole {
    CIVILIAN,
    POLICE_PATROL,
    POLICE_PURSUIT,
    AMBULANCE,
    FIRE_ENGINE,
    TAXI_SERVICE,
    PUBLIC_TRANSIT_BUS,
    DELIVERY_COURIER,
    STORY_MISSION_VEHICLE
}

data class TrafficIncidentDispatchEvent(
    val incidentId: Int,
    val worldPos: Vec3,
    val severity: Float,
    val involvedPlayer: Boolean,
    val segmentId: String?,
    val timestampSec: Float
)

interface TrafficIncidentListener {
    fun onTrafficIncident(event: TrafficIncidentDispatchEvent)
}

interface EmergencyTrafficDispatcher {
    fun dispatchUnit(role: SpecialTrafficRole, targetPos: Vec3, priority: Int): String?
    fun recallUnit(vehicleId: String)
}

interface PoliceTrafficPursuitHook {
    fun beginPursuit(suspectPos: Vec3, wantedLevel: Int)
    fun updatePursuitTarget(suspectPos: Vec3, suspectVelocity: Vec3)
    fun endPursuit()
}

interface PublicTransitServiceHook {
    fun getActiveRouteIds(): List<String>
    fun requestTaxiPickup(pickupPos: Vec3, destinationPos: Vec3): String?
}

interface ScriptedTrafficVehicleHook {
    fun reserveVehicleForMission(vehicleId: String, missionId: String): Boolean
    fun releaseMissionVehicle(vehicleId: String)
}

interface MultiplayerTrafficSyncHook {
    fun exportAuthoritativeTrafficSnapshot(): ByteArray
    fun applyRemoteTrafficDelta(payload: ByteArray)
}


