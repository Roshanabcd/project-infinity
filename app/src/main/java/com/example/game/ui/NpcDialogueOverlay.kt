package com.example.game.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.npc.DialogueMood
import com.example.game.npc.DialogueTopicCategory
import com.example.game.npc.NpcConversationMode
import com.example.game.npc.NpcDialogueOptionUi
import com.example.game.npc.NpcDialogueSession
import com.example.game.npc.NpcEmotion
import com.example.game.npc.NpcRelationshipTier
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassOverlay
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.StaminaExhausted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Phase 3.3.2–3.3.5-A Responsive Mobile Voice & Branching Dialogue Interface:
 * - Exclusively displays NPC identity (Name, LOCAL badge, Occupation, District) and relationship details
 * - Provides a touch-friendly (>= 48dp) Voice / Text conversation mode switcher and Replay/Stop control
 * - Synchronizes live offline speaking status, voice timbre label, and speech progress with dialogue turns
 * - Renders touch-friendly (>= 48dp) selectable branching dialogue options in a responsive 2-column grid
 */
@Composable
fun NpcBranchingDialogueCard(
    session: NpcDialogueSession,
    onSelectOption: (String) -> Unit,
    onClose: () -> Unit,
    onSetConversationMode: (NpcConversationMode) -> Unit = {},
    onReplayVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onRequestMicListening: () -> Unit = {},
    onCancelMicListening: () -> Unit = {},
    onToggleAutoTurn: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val moodColor = emotionOrMoodAccentColor(session.emotion, session.mood)
    val cardShape = RoundedCornerShape(16.dp)
    val accentBrush = Brush.horizontalGradient(
        colors = listOf(ElectricCyan.copy(alpha = 0.85f), SolarAmber.copy(alpha = 0.78f))
    )

    Column(
        modifier = modifier
            .widthIn(min = 320.dp, max = 468.dp)
            .fillMaxWidth(0.54f)
            .clip(cardShape)
            .background(ObsidianBg.copy(alpha = 0.94f))
            .border(1.5.dp, moodColor.copy(alpha = 0.72f), cardShape)
            .testTag("npc_dialogue_card")
    ) {
        // Subtle gradient top hairline
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(accentBrush)
        )

        Column(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // 1. Identity + Mood Header + 48dp Close Target
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = session.npcName.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (session.isImportantNpc) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(SolarAmber.copy(alpha = 0.22f))
                                    .border(1.dp, SolarAmber.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.npc_badge_local),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SolarAmber
                                )
                            }
                        }
                        val relColor = relationshipTierColor(session.relationshipTier)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(relColor.copy(alpha = 0.18f))
                                .border(1.dp, relColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                .testTag("npc_dialogue_relationship_badge")
                        ) {
                            Text(
                                text = session.relationshipTier.displayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = relColor,
                                maxLines = 1
                            )
                        }
                    }

                    Text(
                        text = buildString {
                            append(session.occupation)
                            if (session.homeDistrictName.isNotEmpty()) {
                                append(" · ")
                                append(session.homeDistrictName)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = SolarAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Live Emotion + Mood / Temperament Chip
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val badgeLabel = if (session.emotion != NpcEmotion.NEUTRAL) {
                        "${session.emotion.displayLabel} · ${session.mood.displayLabel}"
                    } else {
                        session.mood.displayLabel
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(moodColor.copy(alpha = 0.16f))
                            .border(1.dp, moodColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                            .testTag("npc_dialogue_mood_badge")
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val subCaption = buildString {
                        if (session.temperamentLabel.isNotEmpty()) append(session.temperamentLabel)
                        if (session.activeGestureLabel.isNotEmpty() && session.activeGestureLabel != "Calm") {
                            if (isNotEmpty()) append(" · ")
                            append(session.activeGestureLabel)
                        }
                    }
                    if (subCaption.isNotEmpty()) {
                        Text(
                            text = subCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                val closeCd = stringResource(R.string.cd_close_dialogue)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(GlassOverlay)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose)
                        .semantics { contentDescription = closeCd }
                        .testTag("npc_close_dialogue_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = closeCd,
                        tint = TextPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            // 1b. Voice / Text Mode Selector + Offline Voice Playback Status & Replay/Stop Control
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("npc_dialogue_voice_bar"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Segmented Voice / Text mode toggle (>= 48dp touch targets)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface.copy(alpha = 0.85f))
                        .border(1.dp, BorderSubtle.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val voiceSelected = session.conversationMode == NpcConversationMode.VOICE
                    val voiceCd = stringResource(R.string.cd_dialogue_mode_voice)
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (voiceSelected) ElectricCyan.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                width = if (voiceSelected) 1.dp else 0.dp,
                                color = if (voiceSelected) ElectricCyan else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSetConversationMode(NpcConversationMode.VOICE) }
                            .padding(horizontal = 10.dp)
                            .semantics { contentDescription = voiceCd }
                            .testTag("npc_dialogue_mode_voice"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.RecordVoiceOver,
                            contentDescription = null,
                            tint = if (voiceSelected) ElectricCyan else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.npc_mode_voice),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (voiceSelected) ElectricCyan else TextSecondary
                        )
                    }

                    val textSelected = session.conversationMode == NpcConversationMode.TEXT
                    val textCd = stringResource(R.string.cd_dialogue_mode_text)
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (textSelected) SolarAmber.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                width = if (textSelected) 1.dp else 0.dp,
                                color = if (textSelected) SolarAmber else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSetConversationMode(NpcConversationMode.TEXT) }
                            .padding(horizontal = 10.dp)
                            .semantics { contentDescription = textCd }
                            .testTag("npc_dialogue_mode_text"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TextFields,
                            contentDescription = null,
                            tint = if (textSelected) SolarAmber else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.npc_mode_text),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (textSelected) SolarAmber else TextSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Live voice timbre + speaking indicator
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("npc_dialogue_speaking_indicator"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val statusLine = when {
                        session.conversationMode == NpcConversationMode.TEXT ->
                            stringResource(R.string.npc_voice_silent_mode)
                        session.isNpcSpeaking ->
                            if (session.voiceTimbreLabel.isNotEmpty()) {
                                "Speaking · ${session.voiceTimbreLabel}"
                            } else {
                                stringResource(R.string.npc_voice_speaking)
                            }
                        session.voiceTimbreLabel.isNotEmpty() -> session.voiceTimbreLabel
                        else -> session.voiceBackendLabel
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (session.conversationMode == NpcConversationMode.VOICE) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = null,
                                tint = if (session.isNpcSpeaking) HealthEmerald else TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (session.isNpcSpeaking) HealthEmerald else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (session.conversationMode == NpcConversationMode.VOICE && session.isNpcSpeaking) {
                        LinearProgressIndicator(
                            progress = { session.speechProgress.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = HealthEmerald,
                            trackColor = BorderSubtle.copy(alpha = 0.45f)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Replay or Stop spoken utterance (>= 48dp touch target)
                val replayOrStopCd = if (session.isNpcSpeaking) {
                    stringResource(R.string.cd_stop_npc_voice)
                } else {
                    stringResource(R.string.cd_replay_npc_voice)
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (session.isNpcSpeaking) SolarAmber.copy(alpha = 0.20f) else GlassOverlay
                        )
                        .border(
                            1.dp,
                            if (session.isNpcSpeaking) SolarAmber else BorderSubtle,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            if (session.isNpcSpeaking) onStopVoice() else onReplayVoice()
                        }
                        .semantics { contentDescription = replayOrStopCd }
                        .testTag("npc_dialogue_voice_replay_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (session.isNpcSpeaking) Icons.Default.Stop else Icons.Default.Replay,
                        contentDescription = replayOrStopCd,
                        tint = if (session.isNpcSpeaking) SolarAmber else ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 1c. Phase 3.3.5-B Offline Microphone Conversation Controls (VOICE mode only, non-closing)
            if (session.conversationMode == NpcConversationMode.VOICE && !session.isClosing) {
                NpcVoiceMicControlBar(
                    session = session,
                    onRequestMicListening = onRequestMicListening,
                    onCancelMicListening = onCancelMicListening,
                    onToggleAutoTurn = onToggleAutoTurn,
                    onSwitchToTextMode = { onSetConversationMode(NpcConversationMode.TEXT) }
                )
            }

            // Compact memory recognition cue or opening background context line (inside conversation only)
            val contextSubline = when {
                session.memoryCue.isNotEmpty() -> session.memoryCue
                session.turnIndex == 0 && session.backgroundSummary.isNotEmpty() -> session.backgroundSummary
                else -> ""
            }
            if (contextSubline.isNotEmpty()) {
                Text(
                    text = contextSubline,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (session.memoryCue.isNotEmpty()) relationshipTierColor(session.relationshipTier) else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("npc_dialogue_memory_cue")
                )
            }

            // Phase 3.3.6 Compact 5-axis relationship telemetry strip (strictly inside conversation UI)
            if (session.recognizedPlayer || session.fearScore >= 20 || session.hostilityScore >= 20) {
                NpcRelationshipAxisStrip(session = session)
            }

            // 2. Spoken Turn Content with Smooth Turn Transition
            AnimatedContent(
                targetState = Triple(session.turnIndex, session.nodeId, session.message),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "npc_dialogue_turn_transition"
            ) { (_, _, messageText) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianSurface.copy(alpha = 0.78f))
                        .border(1.dp, BorderSubtle.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .heightIn(max = 96.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val lastPlayerLine = session.lastPlayerChoiceLabel
                    if (!lastPlayerLine.isNullOrBlank()) {
                        Text(
                            text = "You: \"$lastPlayerLine\"",
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = FontStyle.Italic,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = messageText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        modifier = Modifier.testTag("npc_dialogue_message")
                    )
                }
            }

            // 3. Selectable Branching Dialogue Responses (2-column responsive grid, >= 48dp touch targets)
            val options = session.options
            if (options.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("npc_dialogue_options_list"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val rows = options.chunked(2)
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            rowItems.forEach { option ->
                                DialogueOptionPill(
                                    option = option,
                                    onClick = { onSelectOption(option.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowItems.size == 1 && options.size > 2) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogueOptionPill(
    option: NpcDialogueOptionUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = optionAccentColor(option.category)
    val icon = optionIcon(option.category)
    val pillShape = RoundedCornerShape(10.dp)
    val bgAlpha = if (option.category == DialogueTopicCategory.CLOSING) 0.14f else 0.17f

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(pillShape)
            .background(accent.copy(alpha = bgAlpha))
            .border(1.dp, accent.copy(alpha = 0.72f), pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("npc_dialogue_option_${option.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = option.label,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun NpcRelationshipAxisStrip(session: NpcDialogueSession) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianSurface.copy(alpha = 0.62f))
            .border(1.dp, BorderSubtle.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("npc_dialogue_relationship_metrics"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RelationshipMetricChip(label = "FRD", value = session.friendshipScore, accent = HealthEmerald)
        RelationshipMetricChip(label = "TRS", value = session.trustScore, accent = ElectricCyan)
        RelationshipMetricChip(label = "RSP", value = session.respectScore, accent = SolarAmber)
        if (session.fearScore >= 15) {
            RelationshipMetricChip(label = "FEAR", value = session.fearScore, accent = Color(0xFFF59E0B))
        }
        if (session.hostilityScore >= 15) {
            RelationshipMetricChip(label = "HOST", value = session.hostilityScore, accent = StaminaExhausted)
        }
        if (session.socialStanceLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = session.socialStanceLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RelationshipMetricChip(
    label: String,
    value: Int,
    accent: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1
        )
        Text(
            text = value.coerceIn(0, 100).toString(),
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1
        )
    }
}

private fun emotionOrMoodAccentColor(emotion: NpcEmotion, mood: DialogueMood): Color = when (emotion) {
    NpcEmotion.HAPPINESS -> HealthEmerald
    NpcEmotion.SADNESS -> Color(0xFF7FA6D6)
    NpcEmotion.ANGER -> StaminaExhausted
    NpcEmotion.FEAR -> Color(0xFFF59E0B)
    NpcEmotion.SURPRISE -> ElectricCyan
    NpcEmotion.NEUTRAL -> when (mood) {
        DialogueMood.WELCOMING -> HealthEmerald
        DialogueMood.ENGAGED -> ElectricCyan
        DialogueMood.THOUGHTFUL -> ElectricCyan
        DialogueMood.IMPATIENT -> SolarAmber
        DialogueMood.GUARDED -> Color(0xFF94A3B8)
        DialogueMood.BRUSQUE -> StaminaExhausted
        DialogueMood.FAREWELL -> SolarAmber
    }
}

private fun relationshipTierColor(tier: NpcRelationshipTier): Color = when (tier) {
    NpcRelationshipTier.TRUSTED_ALLY -> HealthEmerald
    NpcRelationshipTier.FRIENDLY -> ElectricCyan
    NpcRelationshipTier.ACQUAINTANCE -> SolarAmber
    NpcRelationshipTier.STRANGER -> TextSecondary
    NpcRelationshipTier.WARY -> Color(0xFFF59E0B)
    NpcRelationshipTier.HOSTILE -> StaminaExhausted
}

private fun optionAccentColor(category: DialogueTopicCategory): Color = when (category) {
    DialogueTopicCategory.DIRECTIONS -> SolarAmber
    DialogueTopicCategory.MISSION_HOOK -> SolarAmber
    DialogueTopicCategory.INTRODUCTION, DialogueTopicCategory.OCCUPATION -> ElectricCyan
    DialogueTopicCategory.CASUAL, DialogueTopicCategory.DISTRICT, DialogueTopicCategory.FOLLOW_UP, DialogueTopicCategory.GREETING -> HealthEmerald
    DialogueTopicCategory.CLOSING -> BorderSubtle
}

private fun optionIcon(category: DialogueTopicCategory): ImageVector = when (category) {
    DialogueTopicCategory.GREETING -> Icons.Default.WavingHand
    DialogueTopicCategory.INTRODUCTION -> Icons.Default.Person
    DialogueTopicCategory.OCCUPATION -> Icons.Default.Badge
    DialogueTopicCategory.DISTRICT -> Icons.Default.LocationCity
    DialogueTopicCategory.DIRECTIONS -> Icons.Default.Explore
    DialogueTopicCategory.MISSION_HOOK -> Icons.Default.Star
    DialogueTopicCategory.CLOSING -> Icons.AutoMirrored.Filled.ExitToApp
    DialogueTopicCategory.CASUAL, DialogueTopicCategory.FOLLOW_UP -> Icons.Default.ChatBubbleOutline
}
