package com.example.game.npc

import android.content.Context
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
 * spatial offline pedestrian audio, offline NPC voice conversations, and performance diagnostics.
 */
class NpcManager(
    private val world: WorldManager,
    filesDir: File? = null,
    enableAudioHardware: Boolean = true,
    sharedAudioManager: AudioManager? = null,
    appContext: Context? = null,
    customSpeechBackend: NpcSpeechRecognitionBackend? = null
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
    val voiceManager = NpcVoiceManager(
        appContext = appContext,
        enableAudioHardware = enableAudioHardware
    )
    val voiceConversationCoordinator = NpcVoiceConversationCoordinator(
        appContext = appContext,
        enableAudioHardware = enableAudioHardware,
        customSpeechBackend = customSpeechBackend
    )

    private var spokenActionCallback: ((SpokenInterpretationResult) -> Unit)? = null

    init {
        voiceConversationCoordinator.bindCallbacks(
            sessionSupplier = { interactionSystem.activeSession },
            personalitySupplier = { npcId -> populationManager.findById(npcId)?.identity?.personality },
            districtSupplier = { npcId ->
                val npc = populationManager.findById(npcId)
                if (npc != null) world.getPrimaryDistrictAt(npc.x, npc.z).displayName else ""
            },
            interruptNpcSpeech = {
                voiceManager.stopSpeaking(clearActiveTurn = false)
                interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
            },
            spokenActionResolved = { result ->
                spokenActionCallback?.invoke(result)
            },
            stateChanged = {
                val updated = interactionSystem.syncVoiceState(
                    voiceManager.playbackState,
                    voiceConversationCoordinator.state
                )
                micStateChangedCallback?.invoke(updated)
            }
        )
    }

    private var micStateChangedCallback: ((NpcDialogueSession?) -> Unit)? = null

    fun setSpokenActionCallback(callback: ((SpokenInterpretationResult) -> Unit)?) {
        spokenActionCallback = callback
    }

    fun setMicStateChangedCallback(callback: ((NpcDialogueSession?) -> Unit)?) {
        micStateChangedCallback = callback
    }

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
        voiceConversationCoordinator.revokeAuthorizationAndStop()
        voiceManager.stopSpeaking(clearActiveTurn = true)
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
        playerAppearance: CharacterAppearance?,
        isPlayingScreen: Boolean = true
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
        memoryManager.stepGradualRecovery(safeDt)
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

        // 6. Step offline NPC voice synthesis & synchronize interaction closing hold / auto-dismissal
        voiceManager.step(safeDt)
        val voiceState = voiceManager.playbackState
        val activeSessionBefore = interactionSystem.activeSession
        val voiceActivelySpeaking = voiceState.isSpeaking &&
            activeSessionBefore != null &&
            voiceState.activeNpcId == activeSessionBefore.npcId
        interactionSystem.update(
            pool = pool,
            playerPos = playerPos,
            playerInVehicle = playerInVehicle,
            dt = safeDt,
            isVoiceActivelySpeaking = voiceActivelySpeaking
        )
        if (interactionSystem.activeSession == null) {
            voiceConversationCoordinator.revokeAuthorizationAndStop()
            if (voiceManager.playbackState.isSpeaking || voiceManager.playbackState.activeNpcId >= 0) {
                voiceManager.stopSpeaking(clearActiveTurn = true)
            }
        } else {
            val activeNow = interactionSystem.activeSession
            val speakingNow = voiceManager.playbackState.isSpeaking &&
                activeNow != null &&
                voiceManager.playbackState.activeNpcId == activeNow.npcId
            voiceConversationCoordinator.step(
                dt = safeDt,
                isPlayingScreen = isPlayingScreen,
                isPlayerInVehicle = playerInVehicle,
                session = activeNow,
                mode = voiceManager.playbackState.conversationMode,
                isNpcSpeaking = speakingNow
            )
            interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
        }

        // 6b. Phase 3.3.3–3.3.5-A LOD-gated emotions, voice-synced lip-sync, blinking, eye contact & posture
        val latestVoice = voiceManager.playbackState
        for (i in pool.indices) {
            val npc = pool[i]
            if (npc.active) {
                val lipSync = if (npc.isInteractingWithPlayer &&
                    latestVoice.conversationMode == NpcConversationMode.VOICE
                ) {
                    if (latestVoice.activeNpcId == npc.npcId) latestVoice.lipSyncAmplitude else 0f
                } else {
                    null
                }
                emotionSystem.updateNpc(npc, safeDt, playerPos, playerInVehicle, voiceLipSyncAmplitude = lipSync)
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
        voiceConversationCoordinator.revokeAuthorizationAndStop()
        voiceManager.setConversationMode(settings.npcConversationMode, settings = null, replayCurrentTurnIfVoice = false)
        val session = interactionSystem.startInteraction(populationManager.pool, playerPos) ?: return null
        val npc = populationManager.findById(session.npcId)
        if (npc != null) {
            identityManager.recordImportantState(npc)
            speakForSessionTurn(npc, session, settings)
        }
        voiceConversationCoordinator.onConversationOpened(
            mode = settings.npcConversationMode,
            npcStartedSpeaking = voiceManager.playbackState.isSpeaking
        )
        if (!settings.npcConversationMode.spokenOutputEnabled) {
            audioManager.playNpcGreeting(2.0f, settings)
        }
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state) ?: session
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
        settings: GameSettings,
        spokenTranscriptOverride: String? = null
    ): NpcDialogueSession? {
        voiceConversationCoordinator.cancelListening(isNpcSpeaking = false)
        voiceManager.setConversationMode(settings.npcConversationMode, settings = null, replayCurrentTurnIfVoice = false)
        val session = interactionSystem.selectOption(
            pool = populationManager.pool,
            playerPos = playerPos,
            optionId = optionId,
            spokenTranscriptOverride = spokenTranscriptOverride
        )
        if (session == null) {
            voiceConversationCoordinator.revokeAuthorizationAndStop()
            voiceManager.stopSpeaking(clearActiveTurn = true)
            return null
        }
        val npc = populationManager.findById(session.npcId)
        if (npc != null) {
            identityManager.recordImportantState(npc)
            speakForSessionTurn(npc, session, settings)
        }
        if (!settings.npcConversationMode.spokenOutputEnabled &&
            (session.isClosing || session.mood == DialogueMood.WELCOMING)
        ) {
            audioManager.playNpcGreeting(2.2f, settings)
        }
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state) ?: session
    }

    fun greetActiveNpc(settings: GameSettings, playerPos: Vec3? = null): NpcDialogueSession? {
        voiceConversationCoordinator.cancelListening(isNpcSpeaking = false)
        voiceManager.setConversationMode(settings.npcConversationMode, settings = null, replayCurrentTurnIfVoice = false)
        val session = interactionSystem.greetActiveNpc(populationManager.pool, playerPos) ?: return null
        val npc = populationManager.findById(session.npcId)
        if (npc != null) {
            identityManager.recordImportantState(npc)
            speakForSessionTurn(npc, session, settings)
        }
        if (!settings.npcConversationMode.spokenOutputEnabled) {
            audioManager.playNpcGreeting(2.0f, settings)
        }
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state) ?: session
    }

    fun askDirections(playerPos: Vec3, settings: GameSettings = GameSettings()): NpcDialogueSession? {
        voiceConversationCoordinator.cancelListening(isNpcSpeaking = false)
        voiceManager.setConversationMode(settings.npcConversationMode, settings = null, replayCurrentTurnIfVoice = false)
        val session = interactionSystem.askDirections(populationManager.pool, playerPos) ?: return null
        val npc = populationManager.findById(session.npcId)
        if (npc != null) {
            speakForSessionTurn(npc, session, settings)
        }
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state) ?: session
    }

    fun setConversationMode(mode: NpcConversationMode, settings: GameSettings): NpcDialogueSession? {
        if (mode == NpcConversationMode.TEXT) {
            voiceConversationCoordinator.revokeAuthorizationAndStop()
        } else if (interactionSystem.activeSession != null) {
            voiceConversationCoordinator.onNpcSpeechStarting()
        }
        val state = voiceManager.setConversationMode(
            mode = mode,
            settings = settings,
            replayCurrentTurnIfVoice = interactionSystem.activeSession != null
        )
        if (mode == NpcConversationMode.VOICE && interactionSystem.activeSession != null) {
            voiceConversationCoordinator.onConversationOpened(
                mode = mode,
                npcStartedSpeaking = state.isSpeaking
            )
        }
        return interactionSystem.syncVoiceState(state, voiceConversationCoordinator.state)
    }

    fun replayActiveVoiceLine(settings: GameSettings): NpcDialogueSession? {
        if (interactionSystem.activeSession == null) return null
        voiceConversationCoordinator.onNpcSpeechStarting()
        if (voiceManager.playbackState.conversationMode != NpcConversationMode.VOICE) {
            voiceManager.setConversationMode(NpcConversationMode.VOICE, settings = null, replayCurrentTurnIfVoice = false)
        }
        voiceManager.replayActiveLine(settings)
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    fun stopActiveVoiceLine(): NpcDialogueSession? {
        voiceManager.stopSpeaking(clearActiveTurn = false)
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    fun requestStartVoiceListening(
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean
    ): MicStartRequestResult {
        val active = interactionSystem.activeSession
        val speakingNow = voiceManager.playbackState.isSpeaking &&
            active != null &&
            voiceManager.playbackState.activeNpcId == active.npcId
        val result = voiceConversationCoordinator.requestStartListening(
            isPlayingScreen = isPlayingScreen,
            isPlayerInVehicle = isPlayerInVehicle,
            session = active,
            mode = voiceManager.playbackState.conversationMode,
            isNpcSpeaking = speakingNow
        )
        interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
        return result
    }

    fun onMicPermissionResult(
        granted: Boolean,
        isPlayingScreen: Boolean,
        isPlayerInVehicle: Boolean
    ): MicStartRequestResult {
        val active = interactionSystem.activeSession
        val speakingNow = voiceManager.playbackState.isSpeaking &&
            active != null &&
            voiceManager.playbackState.activeNpcId == active.npcId
        val result = voiceConversationCoordinator.onMicrophonePermissionResult(
            granted = granted,
            isPlayingScreen = isPlayingScreen,
            isPlayerInVehicle = isPlayerInVehicle,
            session = active,
            mode = voiceManager.playbackState.conversationMode,
            isNpcSpeaking = speakingNow
        )
        interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
        return result
    }

    fun cancelVoiceListening(): NpcDialogueSession? {
        val active = interactionSystem.activeSession
        val speakingNow = voiceManager.playbackState.isSpeaking &&
            active != null &&
            voiceManager.playbackState.activeNpcId == active.npcId
        voiceConversationCoordinator.cancelListening(isNpcSpeaking = speakingNow)
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    fun toggleAutoTurnListening(): NpcDialogueSession? {
        val next = !voiceConversationCoordinator.state.autoTurnEnabled
        voiceConversationCoordinator.setAutoTurnEnabled(next)
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    fun revokeVoiceMicrophone(): NpcDialogueSession? {
        voiceConversationCoordinator.revokeAuthorizationAndStop()
        return interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    fun endInteraction() {
        voiceConversationCoordinator.revokeAuthorizationAndStop()
        voiceManager.stopSpeaking(clearActiveTurn = true)
        interactionSystem.endInteraction(populationManager.pool)
    }

    fun applySettings(settings: GameSettings) {
        if (settings.npcConversationMode == NpcConversationMode.TEXT) {
            voiceConversationCoordinator.revokeAuthorizationAndStop()
        }
        voiceManager.setConversationMode(
            mode = settings.npcConversationMode,
            settings = settings,
            replayCurrentTurnIfVoice = false
        )
        interactionSystem.syncVoiceState(voiceManager.playbackState, voiceConversationCoordinator.state)
    }

    private fun speakForSessionTurn(
        npc: NpcInstance,
        session: NpcDialogueSession,
        settings: GameSettings
    ) {
        if (voiceManager.playbackState.conversationMode.spokenOutputEnabled) {
            voiceConversationCoordinator.onNpcSpeechStarting()
        }
        voiceManager.speakDialogueTurn(
            npcId = npc.npcId,
            identity = npc.identity,
            text = session.message,
            emotion = npc.emotionState.emotion,
            emotionIntensity = npc.emotionState.targetIntensity,
            mood = session.mood,
            settings = settings
        )
    }

    fun saveNotableState(): Boolean =
        persistenceManager.saveNotableNpcs(populationManager.pool, identityManager, memoryManager)

    fun onPause() {
        voiceConversationCoordinator.onPause()
        voiceManager.onPause()
        audioManager.onPause()
        saveNotableState()
    }

    fun onResume() {
        voiceConversationCoordinator.onResume()
        voiceManager.onResume()
        audioManager.onResume()
    }

    fun release() {
        saveNotableState()
        voiceConversationCoordinator.release()
        voiceManager.release()
        audioManager.release()
        populationManager.clearAll()
        animationSystem.resetAll()
    }
}
