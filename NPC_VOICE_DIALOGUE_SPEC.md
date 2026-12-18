# Project Infinity — Cross-Platform NPC Voice & Dialogue Specification

**Spec ID:** `npc_voice_dialogue_v1`  
**Schema Version:** `1`  
**Revision:** `PHASE-3.3.5-A`  
**Machine-Readable Source of Truth:** `app/src/main/assets/specs/npc_voice_dialogue_specs.json`  
**Android Runtime Mirror:** `com.example.game.npc.NpcVoiceDialogueSpec`  
**Offline Policy:** 100% offline — zero paid APIs, zero cloud TTS requests, zero `INTERNET` permission.

---

## 1. Purpose & Cross-Platform Contract

This specification defines a deterministic, engine-independent NPC voice synthesis and conversation UX contract shared across:
- **Android** (`android_infinity_engine` — OpenGL ES 3.0 + Jetpack Compose)
- **Linux** (`linux_godot4` — Godot 4 desktop build)
- **Windows** (`windows_godot4` — Godot 4 desktop build)

Because every NPC's voice pitch, speaking rate, vocal warmth, emotional modulation, and conversation UI rules are derived deterministically from `NpcIdentityProfile`, `NpcPersonalityTraits`, `NpcEmotion`, and `DialogueMood`, the same resident (such as Maya Solis or Sergei Volkov) sounds recognizably consistent on Android, Linux, and Windows.

---

## 2. Conversation Modes & HUD Privacy Contract

### 2.1 Conversation Modes (`NpcConversationMode`)
- **`VOICE` (Default):** Automatically speaks each NPC dialogue line using offline synthesis while displaying synchronized subtitles, speaking progress, voice timbre label, and replay/stop controls.
- **`TEXT`:** Displays the full branching dialogue interface silently with immediate cancellation of any in-progress utterance.
- Players can switch between `VOICE` and `TEXT` at any time inside the conversation interface or in Settings, and the preference persists locally in `settings.json`.

### 2.2 Compact HUD Prompt & Identity Containment
- **Proximity HUD Trigger:** When the player is within interaction range of an NPC, the main HUD displays ONLY a **compact message icon** (`52dp × 52dp`, `>= 48dp` minimum touch target) with zero NPC name, occupation, resident badge, or relationship banner text.
- **Conversation-Only Identity & Relationship Display:** NPC identity (`fullName`, `LOCAL` persistent-resident indicator, `occupation`, `homeDistrictName`, `backgroundSummary`) and relationship status (`relationshipTier`, rapport/memory cue, active emotion & mood) appear **exclusively inside the opened conversation interface**.

---

## 3. Deterministic Voice Identity & Personality Synthesis

Each NPC's base `NpcVoiceProfile` is derived deterministically from:
1. **Body Voice Band (`BodyPreset`):**
   - `MALE`: `basePitch = 0.88`, `pitchSpan = 0.14`, `baseRate = 0.98`, `formantBaseHz = 128 Hz`
   - `FEMALE`: `basePitch = 1.15`, `pitchSpan = 0.16`, `baseRate = 1.01`, `formantBaseHz = 216 Hz`
2. **Archetype Modifier (`NpcArchetype`):** All 10 archetypes apply subtle register and cadence offsets (e.g., `INDUSTRIAL_WORKER` deeper/gruffer, `SHOP_WORKER` warmer, `ATHLETE` brisker, `MEDICAL_PERSONNEL` calm and measured).
3. **Personality Modulation (`NpcPersonalityTraits`):**
   - `friendliness` lifts pitch warmth (`+0.08 * (friendliness - 0.5)`)
   - `confidence` controls projection volume (`+0.12 * (confidence - 0.5)`)
   - `patience` inversely shapes cadence (`-0.16 * (patience - 0.5)` — impatient NPCs speak brisker, patient NPCs speak unhurriedly)
   - `aggression` adds lower vocal weight (`-0.09 * (aggression - 0.5)`) and snappier pace (`+0.07 * (aggression - 0.5)`)
4. **Character Identity Signature:**
   - All **16 persistent important residents** have curated voice timbre presets in `importantResidentVoicePresets`.
   - Procedural ambient citizens derive stable deterministic micro-jitter from `identityId` and `generationSeed` so repeated encounters with the same citizen keep the same voice.

---

## 4. Natural Emotional Speech Modulation

Before each dialogue line is spoken, `NpcVoiceDialogueSpec.resolveEmotionalSpeech(...)` modulates the NPC's base `NpcVoiceProfile` by the active `NpcEmotion`, `emotionIntensity` (`0..1`), and `DialogueMood`:

| Emotion | Pitch Delta | Rate Delta | Volume Delta | Pause Scale | Prosody Contour |
|---|---:|---:|---:|---:|---|
| `NEUTRAL` | `0.00` | `0.00` | `0.00` | `1.00` | `STEADY` |
| `HAPPINESS` | `+0.10` | `+0.07` | `+0.06` | `0.90` | `WARM_LIFT` |
| `SADNESS` | `-0.11` | `-0.14` | `-0.14` | `1.28` | `SOFT_FALL` |
| `ANGER` | `-0.08` | `+0.12` | `+0.12` | `0.80` | `SHARP_EMPHATIC` |
| `FEAR` | `+0.15` | `+0.15` | `-0.04` | `0.84` | `TENSE_TREMOLO` |
| `SURPRISE` | `+0.17` | `+0.09` | `+0.08` | `0.88` | `RISING_BRIGHT` |

All resulting parameters are strictly clamped within safe intelligibility bounds (`pitch 0.68..1.48`, `rate 0.72..1.38`, `volume 0.35..1.00`).

---

## 5. Speech Synchronization with Dialogue Progression

- **Turn Progression:** Opening a conversation or selecting any branching option immediately cancels any prior utterance (`QUEUE_FLUSH`) and speaks the new NPC line (in `VOICE` mode).
- **Closing Farewell Hold:** When a closing dialogue turn is reached in `VOICE` mode, auto-dismiss waits until speech completes plus `0.75 s` grace (capped at `7.50 s` safety ceiling) so farewells are never truncated mid-sentence.
- **Immediate Interruption Triggers:** Selecting a new choice, switching from `VOICE` to `TEXT`, closing the conversation, walking out of interaction range, entering a vehicle, or pausing/backgrounding the app stops active speech cleanly.
- **Facial Lip-Sync Synchronization:** Active speech drives `lipSyncAmplitude` (`0..1`) directly into `NpcEmotionSystem`'s `speechEnvelope` / `mouthOpen`, settling smoothly to closed when the utterance finishes.

---

## 6. Offline Platform Backends (Zero Cloud / Paid APIs)

| Platform | Primary Offline Backend | Offline Fallback Backend |
|---|---|---|
| **Android** | `android.speech.tts.TextToSpeech` filtered strictly to local voices (`!voice.isNetworkConnectionRequired`), queried via `<action android:name="android.intent.action.TTS_SERVICE" />` | `OfflineFormantVoiceFallbackBackend`: deterministic 22,050 Hz syllable formant PCM synthesizer routed into pooled `OfflineStereoAudioMixer` |
| **Linux (Godot 4)** | `DisplayServer.tts_speak(...)` via local `speech-dispatcher` / `eSpeak-NG` or bundled local Piper ONNX model | Procedural `AudioStreamGenerator` formant syllable synth consuming `npc_voice_dialogue_specs.json` |
| **Windows (Godot 4)** | `DisplayServer.tts_speak(...)` via local Windows SAPI5 / OneCore installed offline voices | Procedural `AudioStreamGenerator` formant syllable synth consuming `npc_voice_dialogue_specs.json` |
