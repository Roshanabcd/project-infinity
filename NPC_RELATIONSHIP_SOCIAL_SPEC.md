# Portable NPC Relationship & Social Behaviour Specification (Phase 3.3.6)

- **Spec ID:** `npc_relationship_social_v1`
- **Schema Version:** `1`
- **Revision:** `PHASE-3.3.6`
- **Offline Compliance:** 100% offline; zero paid APIs; zero `INTERNET` permission required.
- **Canonical Asset:** `app/src/main/assets/specs/npc_relationship_social_specs.json`
- **Android 1:1 Mirror:** `com.example.game.npc.NpcRelationshipSocialSpec`

## 1. Five-Axis Dynamic Relationship Model
Every remembered NPC maintains five bounded `[0.0 .. 100.0]` relationship axes initialized from their 4-axis personality (`friendliness`, `confidence`, `patience`, `aggression`):

| Axis | Default | Personality Baseline Rule | Social Role |
|---|---:|---|---|
| `friendship` | `20.0` | `16 + friendliness * 12` | Warmth, returning greetings, camaraderie |
| `trust` | `25.0` | `18 + patience * 10 - aggression * 6` | Openness, local tips/assistance, forgiveness |
| `respect` | `25.0` | `20 + confidence * 10` | Direct/composed rapport, professional regard |
| `fear` | `0.0` | `2 + (1 - confidence) * 12` | Flinching, personal-space widening, calm avoidance or flight |
| `hostility` | `0.0` | `(aggression - 0.65) * 14` (clamped `>= 0`) | Cold refusal, angry reactions, guarded distance |

## 2. Social Stances & Behaviour Directives
Six deterministic social stances translate the 5 axes + personality into natural world behavior, dialogue tone, and emotion:

1. **`TRUSTED_CONFIDANT`** (`TRUSTED_ALLY`, low fear/hostility) — Extended `7.5 m` recognition greeting, warm wave, proactive local district assistance, relaxed `1.6 m` personal space.
2. **`HELPFUL_FRIEND`** (`FRIENDLY` or high respect/trust with low fear/hostility) — `6.0 m` friendly greeting, local district guidance & assistance unlocked, `1.8 m` personal space.
3. **`POLITE_ACQUAINTANCE`** (`ACQUAINTANCE`, balanced axes) — `4.4 m` polite nod/recognition, natural recall of previous district/topic, `2.1 m` personal space.
4. **`GUARDED_STRANGER`** (`STRANGER` or mild `WARY` below avoidance threshold) — `3.4 m` cautious gaze, brief neutral replies, `2.6 m` personal space.
5. **`FEARFUL_AVOIDANT`** (`fear >= 42` and fear dominates hostility) — Widens personal space to `4.8 m`, sidesteps/reroutes calmly at `<= 1.85 m/s` when approached, flees only if `fear >= 72` and player approaches rapidly (`>= 4.2 m/s`), surfaces a calm reassurance dialogue option when spoken to.
6. **`HOSTILE_COLD`** (`hostility >= 50` or `HOSTILE` tier) — Refuses assistance, keeps `3.8 m` distance, turns guarded/brusque with `ANGER` emotion, and never waves warmly until repaired via sincere apology.

## 3. Gradual Progression & Anti-Repetition Guarantees
- **Diminishing Returns:** Repeating the exact same positive event back-to-back scales gains by `[1.00, 0.86, 0.74, 0.64, 0.56]` (floor `0.54`) so players cannot unrealistically jump from Stranger to Trusted Ally in a single burst, while mixing varied topics restores full `1.00x` progression.
- **Single-Event Caps:** Positive single-event gain capped at `+14.0`; negative impact spike capped at `+42.0`.
- **Gradual Time Recovery:** A low-frequency `1.0 s` accumulator gently decays transient `fear` (`0.32/s`, reduced to `35%` while an unresolved severe incident remains) and mild `hostility` (`0.18/s` below `56.0`), while clamping unresolved severe impacts at floor `38.0` until the player actively apologizes or reassures the NPC.
- **Non-Repeating Dialogue Rotation:** Bounded circular per-NPC variant cursors (`<= 64` entries) rotate multi-variant recognition greetings, assistance tips, reassurance replies, and closings so consecutive conversations never repeat identical lines.

## 4. Persistence & Schema Compatibility
- **Android Storage:** `filesDir/npc_state.json` upgraded to **Schema v4**, persisting all 5 axes (`friendship`, `trust`, `respect`, `fear`, `hostility`), discussed topics, bounded event history, `assistanceCount`, and `lastDistrictName`.
- **Backward Compatibility:** Readers gracefully load Schema `v1`, `v2`, `v3`, and `v4` save files (missing `fear` defaults to `0.0` or personality baseline).

## 5. Low-End Device Optimization (Android / Linux / Windows)
- **Bounded Memory:** Hard cap of `16` persistent important NPCs + `32` ambient LRU records (`48` total), `<= 6` recent events per NPC, `<= 64` dialogue cursor entries.
- **Zero-Allocation Hot Path:** `NpcMemoryManager.mutationVersion` increments only on state changes. Each pooled NPC caches its 5 axes, tier, and social stance as primitives and refreshes in **O(1)** only when `cachedMemoryVersion != memoryManager.mutationVersion`, eliminating per-frame object allocations during AI ticks.

## 6. Cross-Platform Engine Mapping
| Platform | Runtime | Spec Path | Social Controller | Persistence |
|---|---|---|---|---|
| **Android** | InfinityEngine (Kotlin / Compose) | `app/src/main/assets/specs/npc_relationship_social_specs.json` | `NpcSocialBehaviorController.kt` + `NpcRelationshipSocialSpec.kt` | `NpcPersistenceManager.kt` (`filesDir/npc_state.json`) |
| **Linux** | Godot 4.x (GDScript / C#) | `res://specs/npc_relationship_social_specs.json` | `res://scripts/npc/npc_social_relationship_controller.gd` | `user://npc_state.json` |
| **Windows** | Godot 4.x (GDScript / C#) | `res://specs/npc_relationship_social_specs.json` | `res://scripts/npc/npc_social_relationship_controller.gd` | `user://npc_state.json` |
