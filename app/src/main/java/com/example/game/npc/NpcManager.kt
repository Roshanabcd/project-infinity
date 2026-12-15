package com.example.game.npc

import com.example.game.audio.AudioManager
import com.example.game.future.NpcManager as FutureNpcManagerContract
import com.example.game.gltf.GltfAsset
import com.example.game.math.Vec3
import com.example.game.physics.DynamicCapsuleCollider
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PedestrianCollisionSolver
import com.example.game.physics.PhysicsSystem
import com.example.game.player.CharacterAppearance
import com.example.game.settings.GameSettings
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.WorldManager
import java.io.File

/**
 * Phase 3.1 Top-Level Living City NPC Orchestrator.
 * Coordinates navigation, spawning, object-pooled population, spatial perception, hybrid AI,
 * pooled skeletal animations, 4-tier LOD, proximity interactions, lightweight persistence,
 * spatial offline pedestrian audio, and performance diagnostics.
 */
class NpcManager(
    private val world: WorldManager,
    filesDir: File? = null,
    enableAudioHardware: Boolean = true,
    sharedAudioManager: AudioManager? = null
) : FutureNpcManagerContract {

    val identityManager = NpcIdentityManager()
    val memoryManager = NpcMemoryManager()
    val emotionSystem = NpcEmotionSystem()
    val navigationSystem = NpcNavigationSystem(world)
    val scheduleManager = NpcScheduleManager(navigationSystem)
    val lodManager = NpcLodManager()
    val perceptionSystem = NpcPerceptionSystem()
    val collisionSolver = PedestrianCollisionSolver(world)
    val controller = NpcController(world, navigationSystem, collisionSolver)
    val behaviorSystem = NpcBehaviorSystem(
        navigationSystem,
        scheduleManager,
        controller,
        emotionSystem = emotionSystem,
        memoryManager = memoryManager
    )
    val spawnManager = NpcSpawnManager(world, navigationSystem, scheduleManager, lodManager, identityManager)
    val populationManager = NpcPopulationManager(spawnManager, behaviorSystem, navigationSystem, identityManager)
    val animationSystem = NpcAnimationSystem()
    val interactionSystem = NpcInteractionSystem(
        world,
        emotionSystem = emotionSystem,
        memoryManager = memoryManager
    )
    val persistenceManager = NpcPersistenceManager(filesDir)
    val audioManager = NpcAudioManager(
        enableAudioHardware = enableAudioHardware,
        sharedAudioManager = sharedAudioManager
    )

    private val perceptionScratch = NpcPerceptionSnapshot()
    private val lodCountsScratch = IntArray(4)
    private val aiAccumDt = FloatArray(NpcPopulationManager.MAX_POOL_SIZE)

    private var frameCounter: Int = 0
    private var initialized: Boolean = false
    private var lastRenderMs: Float = 0f

    @Volatile
    var latestDiagnostics: NpcDiagnosticsSnapshot = NpcDiagnosticsSnapshot()
        private set

    fun bindCharacterAssets(male: GltfAsset?, female: GltfAsset?) {
        animationSystem.bindCharacterAssets(male, female)
    }

    fun initializeWorldPopulation(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        settings: GameSettings,
        vehicles: List<VehicleInstance>,
        playerAppearance: CharacterAppearance?,
        restorePersisted: Boolean = true
    ) {
        val bundle = if (restorePersisted) persistenceManager.loadStateBundle() else null
        if (bundle != null) {
            identityManager.applyPersistedImportantRecords(bundle.importantNpcs)
            memoryManager.importPersistedRecords(bundle.memories)
        } else if (!restorePersisted) {
            memoryManager.clearAll()
        }
        val district = world.getPrimaryDistrictAt(playerPos.x, playerPos.z)
        populationManager.populateInitial(
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            currentDistrict = district,
            densityTier = settings.npcPopulationDensity,
            vehicles = vehicles,
            playerAppearance = playerAppearance,
            persistedSeeds = bundle?.notableNpcs.orEmpty(),
            persistedImportant = bundle?.importantNpcs.orEmpty()
        )
        // Process initial batch of pathfinding requests immediately so spawned NPCs begin walking naturally
        navigationSystem.processPathQueue(maxRequests = 16) { npcId, result ->
            applyPathResult(npcId, result)
        }
        initialized = true
    }

    fun resetPopulation(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        settings: GameSettings,
        vehicles: List<VehicleInstance>,
        playerAppearance: CharacterAppearance?
    ) {
        interactionSystem.endInteraction(populationManager.pool)
        animationSystem.resetAll()
        initializeWorldPopulation(
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            settings = settings,
            vehicles = vehicles,
            playerAppearance = playerAppearance,
            restorePersisted = false
        )
    }

    fun notifyVehicleHorn(worldX: Float, worldZ: Float, fromPlayer: Boolean = true) {
        perceptionSystem.notifyVehicleHorn(worldX, worldZ, fromPlayer = fromPlayer)
    }

    fun recordRenderDurationMs(renderMs: Float) {
        lastRenderMs = renderMs
    }

    /**
     * Implements future contract for quick simulation step; full loop uses [stepSimulation].
     */
    override fun update(dt: Float, playerPosition: Vec3) {
        stepSimulation(
            dt = dt,
            elapsedWorldSec = frameCounter * dt,
            playerPos = playerPosition,
            playerVel = Vec3.ZERO,
            playerInVehicle = false,
            cameraPos = playerPosition,
            cameraYawDeg = 0f,
            vehicles = emptyList(),
            settings = GameSettings(),
            adaptivePopulationMultiplier = 1f,
            playerAppearance = null
        )
    }

    override fun getActiveNpcCount(): Int = populationManager.activeCount

    fun stepSimulation(
        dt: Float,
        elapsedWorldSec: Float,
        playerPos: Vec3,
        playerVel: Vec3,
        playerInVehicle: Boolean,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        vehicles: List<VehicleInstance>,
        settings: GameSettings,
        adaptivePopulationMultiplier: Float,
        playerAppearance: CharacterAppearance?
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (!initialized) {
            initializeWorldPopulation(
                playerPos = playerPos,
                cameraPos = cameraPos,
                cameraYawDeg = cameraYawDeg,
                settings = settings,
                vehicles = vehicles,
                playerAppearance = playerAppearance,
                restorePersisted = true
            )
        }

        frameCounter++
        val aiStartNs = System.nanoTime()

        val pool = populationManager.pool
        val currentDistrict = world.getPrimaryDistrictAt(playerPos.x, playerPos.z)

        // 1. Update 4-tier LOD & camera frustum visibility
        val lodThresholds = lodManager.computeThresholds(settings.npcDetailLevel, settings.npcShadowQuality)
        lodManager.updateLodLevels(pool, playerPos, cameraPos, cameraYawDeg, lodThresholds, lodCountsScratch)

        // 2. Gradual sector-aware population spawning & despawning
        populationManager.updatePopulation(
            dt = safeDt,
            playerPos = playerPos,
            cameraPos = cameraPos,
            cameraYawDeg = cameraYawDeg,
            currentDistrict = currentDistrict,
            densityTier = settings.npcPopulationDensity,
            adaptiveMultiplier = adaptivePopulationMultiplier,
            adaptiveEnabled = settings.adaptivePopulationManagement,
            vehicles = vehicles,
            playerAppearance = playerAppearance
        )

        // 3. Process budgeted A* pathfinding queue (max 3 per frame to prevent frame spikes)
        navigationSystem.processPathQueue(maxRequests = 3) { npcId, result ->
            applyPathResult(npcId, result)
        }

        // 4. Rebuild spatial perception hash grid once per frame
        perceptionSystem.beginFrame(safeDt, pool)

        // 5. Staggered LOD AI & movement updates
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active) continue
            aiAccumDt[i] += safeDt

            val stride = npc.lodLevel.aiTickStride
            val urgent = npc.isInteractingWithPlayer ||
                npc.state == NpcBehaviorState.FLEE_DANGER ||
                npc.state == NpcBehaviorState.RECOVER_IMPACT ||
                npc.distanceToPlayer < 12f
            if (!urgent && ((frameCounter + npc.aiTickOffset) % stride != 0)) {
                continue
            }

            val stepDt = aiAccumDt[i].coerceIn(0.001f, 0.20f)
            aiAccumDt[i] = 0f

            perceptionSystem.evaluate(
                npc = npc,
                playerPos = playerPos,
                playerVel = playerVel,
                playerInVehicle = playerInVehicle,
                vehicles = vehicles,
                out = perceptionScratch
            )

            val startled = behaviorSystem.tickAi(
                npc = npc,
                aiDt = stepDt,
                elapsedWorldSec = elapsedWorldSec,
                playerPos = playerPos,
                perception = perceptionScratch,
                vehicles = vehicles
            )
            if (startled) {
                audioManager.playNpcStartled(npc.distanceToPlayer, settings)
            }
        }

        // 5b. Phase 3.3.4-R4: Per-frame LOD-independent vehicle-to-NPC (with swept anti-tunneling)
        // and O(1) spatial-hash crowded NPC-to-NPC capsule separation + wall/vehicle clamping.
        collisionSolver.resolveCrowdedNpcCollisions(pool, vehicles, safeDt)

        // 6. Update proximity interaction prompts, closing timer & auto-dismissal
        interactionSystem.update(pool, playerPos, playerInVehicle, safeDt)

        // 6b. Phase 3.3.3 LOD-gated emotions, blinking, eye contact, head micro-motion & posture smoothing
        for (i in pool.indices) {
            val npc = pool[i]
            if (npc.active) {
                emotionSystem.updateNpc(npc, safeDt, playerPos, playerInVehicle)
            }
        }

        val aiMs = (System.nanoTime() - aiStartNs) / 1_000_000f

        // 7. Pooled skeletal animations with LOD budgeting
        val animStartNs = System.nanoTime()
        animationSystem.updateAnimations(
            pool = pool,
            dt = safeDt,
            frameCounter = frameCounter,
            crowdQuality = settings.crowdAnimationQuality,
            maxAnimators = lodThresholds.maxNearFullAnimators
        )
        val animMs = (System.nanoTime() - animStartNs) / 1_000_000f

        // 8. Distance-based spatial stereo footstep & crowd ambience audio (Phase 3.3.4-R6)
        audioManager.update(safeDt, lodCountsScratch[1] + lodCountsScratch[2], settings)
        for (i in pool.indices) {
            val npc = pool[i]
            if (npc.active && npc.footstepPending) {
                npc.footstepPending = false
                val npcSurface = world.sampleFootstepSurface(npc.x, npc.y, npc.z)
                audioManager.playSpatialNpcFootstep(
                    npc = npc,
                    surface = npcSurface,
                    listenerX = playerPos.x,
                    listenerZ = playerPos.z,
                    listenerYawDeg = cameraYawDeg,
                    playerInVehicle = playerInVehicle,
                    elapsedWorldSec = elapsedWorldSec,
                    settings = settings
                )
            }
        }

        // 9. Update diagnostics snapshot every 8 frames (Phase 3.3.4-R7: avoids per-frame debug list allocation)
        if (frameCounter == 1 || frameCounter % 8 == 0) {
            val debugList = if (settings.showNpcDiagnostics) {
                pool.filter { it.active }.map { n ->
                    val wp = n.currentWaypoint()
                    NpcDebugEntry(
                        npcId = n.npcId,
                        x = n.x,
                        z = n.z,
                        state = n.state,
                        lod = n.lodLevel,
                        archetype = n.preset.archetype,
                        targetX = wp?.position?.x,
                        targetZ = wp?.position?.z,
                        fullName = n.identity.fullName,
                        temperament = n.identity.personality.temperamentLabel(),
                        isImportant = n.identity.isImportant,
                        emotion = n.emotionState.emotion,
                        relationshipTier = memoryManager.getSnapshot(n.identity).tier
                    )
                }
            } else {
                emptyList()
            }
            latestDiagnostics = NpcDiagnosticsSnapshot(
                spawnedCount = populationManager.activeCount,
                activeCount = populationManager.activeCount,
                visibleCount = lodCountsScratch[0],
                nearLodCount = lodCountsScratch[1],
                midLodCount = lodCountsScratch[2],
                farLodCount = lodCountsScratch[3],
                budgetTarget = populationManager.currentTargetBudget,
                navQueueLength = navigationSystem.pendingRequestCount,
                aiUpdateMs = aiMs,
                animUpdateMs = animMs,
                renderUpdateMs = lastRenderMs,
                collisionChecksLastFrame = perceptionSystem.queriesThisFrame +
                    collisionSolver.lastPairwiseChecks + collisionSolver.lastVehicleChecks,
                navNodeCount = navigationSystem.nodes.size,
                crosswalkCount = navigationSystem.crosswalkEdgeCount,
                activityPointCount = navigationSystem.activityPoints.size,
                uniqueIdentityCount = identityManager.activeUniqueIdentityCount,
                activeImportantNpcCount = identityManager.activeImportantCount,
                rememberedNpcCount = memoryManager.totalMemoryCount,
                debugEntries = debugList
            )
        }
    }

    private fun applyPathResult(npcId: Int, result: PedPathResult) {
        val npc = populationManager.findById(npcId) ?: return
        if (result.waypoints.isNotEmpty()) {
            npc.setPath(result.waypoints)
        } else {
            npc.waitingForPath = false
            npc.reservedActivity?.release(npc.npcId)
            npc.reservedActivity = null
            npc.transitionState(NpcBehaviorState.LOOK_AROUND, npc.nextRandRange(1.8f, 3.4f))
        }
    }

    /**
     * Populates reusable [DynamicCapsuleCollider]s for nearby active NPCs so [PhysicsSystem.moveCharacter]
     * enforces anti-tunneling player-to-NPC collision during walk, sprint, crouch, and jump.
     */
    fun populateNearbyPlayerNpcColliders(
        playerPos: Vec3,
        outList: MutableList<DynamicCapsuleCollider>,
        scratchPool: MutableList<DynamicCapsuleCollider>
    ): List<DynamicCapsuleCollider> = collisionSolver.populatePlayerNearbyNpcColliders(
        playerPos = playerPos,
        pool = populationManager.pool,
        outList = outList,
        scratchPool = scratchPool
    )

    /**
     * Runs mutual Player-to-NPC separation after NPC movement so neither a walking pedestrian
     * nor a sprinting player can overlap each other, while respecting anchored NPCs and walls.
     */
    fun resolvePlayerVsNpcOverlap(
        playerPos: Vec3,
        playerVel: Vec3,
        playerRadius: Float,
        playerHeight: Float,
        vehicles: List<VehicleInstance>,
        physics: PhysicsSystem?,
        vehicleColliders: List<OrientedBoxCollider> = emptyList()
    ): Vec3 = collisionSolver.resolvePlayerVsNpcs(
        playerPos = playerPos,
        playerVel = playerVel,
        playerRadius = playerRadius,
        playerHeight = playerHeight,
        pool = populationManager.pool,
        vehicles = vehicles,
        physics = physics,
        vehicleColliders = vehicleColliders
    )

    fun interactWithNearbyNpc(playerPos: Vec3, settings: GameSettings): NpcDialogueSession? {
        val session = interactionSystem.startInteraction(populationManager.pool, playerPos)
        if (session != null) {
            populationManager.findById(session.npcId)?.let { identityManager.recordImportantState(it) }
            audioManager.playNpcGreeting(2.0f, settings)
        }
        return session
    }

    fun registerDialogueProvider(provider: DialogueGraphProvider) {
        interactionSystem.dialogueEngine.registerProvider(provider)
    }

    fun unregisterDialogueProvider(providerId: String) {
        interactionSystem.dialogueEngine.unregisterProvider(providerId)
    }

    fun selectDialogueOption(
        playerPos: Vec3,
        optionId: String,
        settings: GameSettings
    ): NpcDialogueSession? {
        val session = interactionSystem.selectOption(populationManager.pool, playerPos, optionId)
        if (session != null) {
            populationManager.findById(session.npcId)?.let { identityManager.recordImportantState(it) }
            if (session.isClosing || session.mood == DialogueMood.WELCOMING) {
                audioManager.playNpcGreeting(2.2f, settings)
            }
        }
        return session
    }

    fun greetActiveNpc(settings: GameSettings, playerPos: Vec3? = null): NpcDialogueSession? {
        val session = interactionSystem.greetActiveNpc(populationManager.pool, playerPos)
        if (session != null) {
            populationManager.findById(session.npcId)?.let { identityManager.recordImportantState(it) }
            audioManager.playNpcGreeting(2.0f, settings)
        }
        return session
    }

    fun askDirections(playerPos: Vec3): NpcDialogueSession? =
        interactionSystem.askDirections(populationManager.pool, playerPos)

    fun endInteraction() {
        interactionSystem.endInteraction(populationManager.pool)
    }

    fun saveNotableState(): Boolean =
        persistenceManager.saveNotableNpcs(populationManager.pool, identityManager, memoryManager)

    fun onPause() {
        audioManager.onPause()
        saveNotableState()
    }

    fun onResume() {
        audioManager.onResume()
    }

    fun release() {
        saveNotableState()
        audioManager.release()
        populationManager.clearAll()
        animationSystem.resetAll()
    }
}
