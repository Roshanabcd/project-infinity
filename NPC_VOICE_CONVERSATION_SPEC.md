# Project Infinity — Cross-Platform Microphone NPC Conversation Specification

**Spec ID:** `npc_voice_conversation_v1`  
**Schema Version:** `1`  
**Revision:** `PHASE-3.3.5-B`  
**Extends:** `npc_voice_dialogue_v1` (`NPC_VOICE_DIALOGUE_SPEC.md`, Phase 3.3.5-A)  
**Machine-Readable Source of Truth:** `app/src/main/assets/specs/npc_voice_conversation_specs.json`  
**Android Runtime Mirror:** `com.example.game.npc.NpcVoiceConversationSpec`  
**Offline Policy:** 100% offline — zero paid APIs, zero cloud STT/LLM requests, zero `INTERNET` permission.

---

## 1. Purpose & Cross-Platform Contract

This specification defines the engine-independent offline microphone conversation pipeline shared across:
- **Android** (`android_infinity_engine` — Kotlin + Jetpack Compose + Android on-device `SpeechRecognizer`)
- **Linux** (`linux_godot4` — Godot 4 desktop build with local `whisper.cpp` / `Vosk` GDExtension)
- **Windows** (`windows_godot4` — Godot 4 desktop build with local Windows SAPI5 / OneCore or `whisper.cpp` GDExtension)

All three platforms consume the exact same branching dialogue tree (`NpcDialogueEngine`), 4-axis NPC personalities (`NpcPersonalityTraits`), memory/relationship system (`NpcMemoryManager`), turn-taking state machine, 7-gate microphone authorization rules, 3-layer acoustic echo-loop prevention, spoken intent scoring weights, and graceful text fallback contract.

---

## 2. Compact HUD Entry & Strict Microphone Authorization

### 2.1 Compact Entry Contract
- Conversations start through the compact `52dp × 52dp` circular message icon (`npc_interact_button`) on the main gameplay HUD.
- NPC identity (`fullName`, `LOCAL` badge, `occupation`, `homeDistrictName`) and relationship status remain hidden on the main HUD and appear **exclusively inside the opened conversation interface**.
- Opening a conversation does **not** silently activate the microphone (`autoActivateMicOnConversationOpen = false`).

### 2.2 Seven-Gate Microphone Authorization Invariant
Microphone capture may activate **only** when **all 7 gates** hold simultaneously:
1. `GAMEPLAY_PLAYING_SCREEN_ACTIVE` — app is in active gameplay (`GameScreen.PLAYING`), never in menus, map, pause, settings, or background.
2. `PLAYER_ON_FOOT_NOT_IN_VEHICLE` — player is on foot (never driving).
3. `ACTIVE_NON_CLOSING_DIALOGUE_SESSION` — a live NPC conversation is open and not on a closing farewell turn.
4. `VOICE_CONVERSATION_MODE_SELECTED` — player selected `VOICE` mode (`TEXT` mode strictly disables the microphone).
5. `MICROPHONE_PERMISSION_GRANTED` — OS runtime microphone permission (`android.permission.RECORD_AUDIO` on Android) has been granted.
6. `CONVERSATION_MIC_EXPLICITLY_AUTHORIZED` — player explicitly authorized voice input during the active conversation (automatically revoked on conversation end, walk-away, vehicle entry, pause, screen change, backgrounding, or mode switch to `TEXT`).
7. `NPC_NOT_SPEAKING_AND_ECHO_GUARD_CLEAR` — NPC speech playback is completely stopped and the acoustic echo-tail guard timer has reached `0.0 s`.

If **any** gate becomes false at any time, the active speech recognizer is canceled and released immediately.

---

## 3. Three-Layer NPC-to-Microphone Echo Prevention

Phone and laptop speakers can easily feed synthesized NPC speech straight back into the microphone. This specification mandates three independent barriers:

1. **Hard Half-Duplex Mutex (`hardHalfDuplexMutex = true`):**
   - `isNpcSpeaking` and `isMicListening` may **never** be true simultaneously.
   - Starting NPC speech always cancels microphone recognition first (`cancelMicBeforeNpcSpeech = true`).
   - User-initiated barge-in interruption stops NPC speech first (`stopNpcSpeechBeforeBargeInMic = true`) before scheduling microphone capture.
2. **Acoustic Echo-Tail Guard Timers:**
   - **Natural turn handoff:** `postNpcSpeechEchoGuardSec = 0.38 s` silence window after NPC speech completes before listening can start.
   - **Explicit barge-in interruption:** `bargeInInterruptEchoGuardSec = 0.22 s` hardware audio-flush window after canceling NPC speech before listening starts.
3. **Self-Echo Transcript Rejection:**
   - Any recognized transcript with `>= 3` words whose normalized token overlap with the NPC's currently displayed/spoken line is `>= 0.72` is discarded as acoustic speaker bleed rather than advancing the conversation.

---

## 4. Natural Turn State Machine, Interruptions & Cancellation

| Turn State | Microphone | NPC Speech | Allowed Player Actions |
|---|---|---|---|
| `IDLE` | Off & Unauthorized | Off | Open conversation via compact message icon |
| `NPC_SPEAKING` | Off (Mutex blocked) | Playing | Tap **Interrupt & Speak**, tap **Stop**, tap any dialogue option, switch to **Text**, or **Close** |
| `POST_SPEECH_ECHO_GUARD` | Off (Tail guard) | Off | Wait `0.22–0.38 s`, tap **Cancel**, tap any option, or **Close** |
| `READY_FOR_PLAYER` | Off (Standby) | Off | Tap **Speak** (Mic), enable session **Auto-Turn**, tap **Replay**, tap any dialogue option, switch to **Text**, or **Close** |
| `LISTENING` | **Active** | Off | Speak naturally, tap **Cancel**, say `"cancel"` / `"never mind"`, tap any dialogue option, switch to **Text**, or **Close** |
| `CLARIFICATION_NEEDED` | Off | Off | Retry **Speak**, tap any dialogue option, switch to **Text**, or **Close** |
| `TEXT_FALLBACK` | Off | Optional (Voice TTS) or Off (Text) | Tap any branching dialogue option, retry mic authorization, or switch to **Text** |

- **Natural Multi-Turn Hands-Free Option:** Once the player has authorized the microphone in the active conversation, enabling **Auto-Turn** automatically hands the floor to the microphone after the NPC finishes a non-closing turn and the `0.38 s` echo guard clears. Closing farewell turns never auto-reopen the microphone.

---

## 5. Offline Spoken Response Interpretation

The offline interpreter (`NpcSpokenResponseInterpreter`) evaluates the n-best recognition hypotheses against the active branching dialogue turn using zero network calls:

1. **Control Commands (Priority 1):**
   - `CANCEL_LISTENING`: `"cancel"`, `"stop listening"`, `"never mind"`, `"forget it"`, `"hold on"`
   - `REPLAY_NPC_LINE`: `"repeat"`, `"say that again"`, `"what did you say"`, `"pardon"`, `"replay"`
   - `SWITCH_TO_TEXT`: `"text mode"`, `"switch to text"`, `"silent mode"`, `"mute voice"`
   - `END_CONVERSATION`: `"bye"`, `"goodbye"`, `"see you"`, `"got to go"`, `"end conversation"` (routes through `OPTION_FAREWELL` / `OPTION_DONE` if available so the NPC delivers their natural farewell!)
2. **Ordinal Selection (Priority 2, confidence `0.92`):** `"first"` / `"option one"` -> option 0, through `"fourth"` / `"option four"` -> option 3.
3. **Topic Intent + Entity + Lexical Scoring (Priority 3):**
   - Combines topic intent keywords (`weight = 0.56`), normalized token overlap with option text (`weight = 0.34`), and dynamic entity matches against the NPC's actual occupation, home district, current district, and real `WorldLandmark` names (`weight = 0.28`), decayed by `0.06` per n-best hypothesis rank.
   - **Personality Tie-Breaking (`personalityTieBreakBonus = 0.09`):** When two follow-up options are within `0.08` score margin, the NPC's 4-axis `NpcInteractionTone` (`WARM`, `BLUNT`, `HURRIED`, `CAUTIOUS`, `COMPOSED`) resolves the interpretation naturally.
   - **Clarification Threshold (`minAcceptConfidence = 0.34`):** Unclear or unrelated utterances never force a wrong branch; instead the NPC offers a short, personality-authentic clarification prompt while keeping all text options immediately clickable.

---

## 6. Graceful Text Fallback & Platform Backends

| Platform | Offline Speech Recognition Backend | Graceful Fallback |
|---|---|---|
| **Android** | API 31+: `SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)` + `EXTRA_PREFER_OFFLINE = true`; API 24–30: `SpeechRecognizer.createSpeechRecognizer(ctx)` + `EXTRA_PREFER_OFFLINE = true`; `<uses-permission android:name="android.permission.RECORD_AUDIO" />` (`android.hardware.microphone` `required="false"`) + `<queries>` `RecognitionService` | Transitions to `TEXT_FALLBACK` with clear inline reason (`PERMISSION_DENIED`, `OFFLINE_RECOGNIZER_UNAVAILABLE`, `RECOGNIZER_ERROR`, `HARDWARE_DISABLED`); all branching choices stay immediately tappable + one-tap `Text` mode toggle |
| **Linux (Godot 4)** | Local `AudioEffectCapture` piped to offline `whisper.cpp` or `Vosk` GDExtension | Identical `TEXT_FALLBACK` UI state and branching dialogue choices |
| **Windows (Godot 4)** | Local `AudioEffectCapture` piped to offline Windows SAPI5 / OneCore or `whisper.cpp` GDExtension | Identical `TEXT_FALLBACK` UI state and branching dialogue choices |
