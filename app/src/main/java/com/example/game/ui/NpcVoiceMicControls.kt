package com.example.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.npc.MicFallbackReason
import com.example.game.npc.NpcConversationTurnState
import com.example.game.npc.NpcDialogueSession
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HealthEmerald
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SolarAmber
import com.example.ui.theme.StaminaExhausted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Phase 3.3.5-B Offline Microphone Conversation Control Bar (rendered strictly inside
 * [NpcBranchingDialogueCard] during active VOICE-mode conversations):
 * - >= 48dp accessible Speak / Interrupt / Cancel microphone button
 * - Live offline RMS level indicator and partial transcript preview while listening
 * - Session-scoped Auto-Turn toggle (only surfaced once microphone is authorized in this conversation)
 * - Clean, graceful Text fallback banner + one-tap Text Mode switch when offline STT is unavailable
 */
@Composable
fun NpcVoiceMicControlBar(
    session: NpcDialogueSession,
    onRequestMicListening: () -> Unit,
    onCancelMicListening: () -> Unit,
    onToggleAutoTurn: () -> Unit,
    onSwitchToTextMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val unavailableOffline = session.conversationTurnState == NpcConversationTurnState.TEXT_FALLBACK &&
        (session.micFallbackReason == MicFallbackReason.OFFLINE_RECOGNIZER_UNAVAILABLE ||
            session.micFallbackReason == MicFallbackReason.HARDWARE_DISABLED)

    val containerShape = RoundedCornerShape(10.dp)
    val borderColor = when {
        session.isMicListening -> HealthEmerald.copy(alpha = 0.85f)
        session.echoGuardActive -> SolarAmber.copy(alpha = 0.72f)
        session.conversationTurnState == NpcConversationTurnState.CLARIFICATION_NEEDED -> SolarAmber.copy(alpha = 0.65f)
        unavailableOffline -> BorderSubtle.copy(alpha = 0.75f)
        else -> ElectricCyan.copy(alpha = 0.50f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(ObsidianSurface.copy(alpha = 0.82f))
            .border(1.dp, borderColor, containerShape)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("npc_dialogue_mic_bar"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (unavailableOffline) {
                // Graceful text fallback: no dead-end mic button, provide one-tap switch to Text mode
                val textCd = stringResource(R.string.cd_dialogue_mode_text)
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(SolarAmber.copy(alpha = 0.18f))
                        .border(1.dp, SolarAmber.copy(alpha = 0.72f), RoundedCornerShape(9.dp))
                        .clickable(onClick = onSwitchToTextMode)
                        .padding(horizontal = 10.dp)
                        .semantics { contentDescription = textCd }
                        .testTag("npc_dialogue_fallback_text_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.TextFields,
                        contentDescription = null,
                        tint = SolarAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.npc_mic_use_text),
                        style = MaterialTheme.typography.labelMedium,
                        color = SolarAmber
                    )
                }
            } else {
                // Primary Mic / Interrupt / Cancel button (>= 48dp accessible touch target)
                val isListening = session.isMicListening
                val isEchoGuard = session.echoGuardActive
                val isInterrupt = !isListening && !isEchoGuard && session.isNpcSpeaking

                val buttonLabel = when {
                    isListening -> stringResource(R.string.npc_mic_cancel)
                    isEchoGuard -> stringResource(R.string.npc_mic_cancel)
                    isInterrupt -> stringResource(R.string.npc_mic_interrupt)
                    else -> stringResource(R.string.npc_mic_speak)
                }
                val buttonCd = when {
                    isListening || isEchoGuard -> stringResource(R.string.cd_npc_mic_cancel)
                    isInterrupt -> stringResource(R.string.cd_npc_mic_interrupt)
                    else -> stringResource(R.string.cd_npc_mic_speak)
                }
                val buttonAccent = when {
                    isListening -> StaminaExhausted
                    isEchoGuard || isInterrupt -> SolarAmber
                    else -> ElectricCyan
                }
                val buttonTag = if (isListening || isEchoGuard) {
                    "npc_dialogue_mic_cancel_button"
                } else {
                    "npc_dialogue_mic_button"
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(buttonAccent.copy(alpha = 0.20f))
                        .border(1.2.dp, buttonAccent.copy(alpha = 0.85f), RoundedCornerShape(9.dp))
                        .clickable {
                            if (isListening || isEchoGuard) {
                                onCancelMicListening()
                            } else {
                                onRequestMicListening()
                            }
                        }
                        .padding(horizontal = 11.dp)
                        .semantics { contentDescription = buttonCd }
                        .testTag(buttonTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isListening || isEchoGuard) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = null,
                        tint = buttonAccent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = buttonLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = buttonAccent,
                        maxLines = 1
                    )
                }
            }

            // Center live microphone status, RMS bars, partial transcript, or fallback explanation
            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag("npc_dialogue_mic_status"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                when {
                    session.isMicListening -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MicRmsLevelBars(level = session.micLevelRms)
                            Text(
                                text = if (session.partialTranscript.isNotBlank()) {
                                    "\"${session.partialTranscript}\""
                                } else {
                                    stringResource(R.string.npc_mic_listening)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontStyle = if (session.partialTranscript.isNotBlank()) FontStyle.Italic else FontStyle.Normal,
                                color = HealthEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Say a reply, \"repeat\", \"cancel\", or \"goodbye\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    session.echoGuardActive -> {
                        Text(
                            text = stringResource(R.string.npc_mic_echo_guard),
                            style = MaterialTheme.typography.labelSmall,
                            color = SolarAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    session.conversationTurnState == NpcConversationTurnState.CLARIFICATION_NEEDED &&
                        session.clarificationPrompt.isNotBlank() -> {
                        Text(
                            text = session.clarificationPrompt,
                            style = MaterialTheme.typography.labelSmall,
                            color = SolarAmber,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("npc_dialogue_clarification_banner")
                        )
                    }
                    session.micFallbackReason != MicFallbackReason.NONE -> {
                        Text(
                            text = session.micFallbackReason.userMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("npc_dialogue_fallback_banner")
                        )
                    }
                    session.isNpcSpeaking -> {
                        Text(
                            text = "Mic paused while NPC speaks · Tap Interrupt to reply",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    else -> {
                        Text(
                            text = "${session.speechBackendLabel} · Tap Speak or pick a reply",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Optional session-scoped Auto-Turn toggle (only when mic is already authorized in this conversation)
            if (session.isMicAuthorizedForSession && session.hasMicPermission && session.offlineSpeechAvailable) {
                val autoCd = stringResource(R.string.cd_npc_mic_auto_turn)
                val active = session.autoTurnEnabled
                val accent = if (active) HealthEmerald else TextSecondary
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) HealthEmerald.copy(alpha = 0.18f) else Color.Transparent)
                        .border(
                            1.dp,
                            if (active) HealthEmerald.copy(alpha = 0.78f) else BorderSubtle.copy(alpha = 0.6f),
                            RoundedCornerShape(9.dp)
                        )
                        .clickable(onClick = onToggleAutoTurn)
                        .padding(horizontal = 8.dp)
                        .semantics { contentDescription = autoCd }
                        .testTag("npc_dialogue_autoturn_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Autorenew,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.npc_mic_auto_turn),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
            }
        }
    }
}

@Composable
private fun MicRmsLevelBars(level: Float) {
    val clamped = level.coerceIn(0f, 1f)
    val weights = floatArrayOf(0.55f, 0.85f, 1.00f, 0.75f, 0.50f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in weights.indices) {
            val h = (4f + clamped * 12f * weights[i]).coerceIn(4f, 16f)
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (clamped > 0.12f) HealthEmerald else ElectricCyan.copy(alpha = 0.65f))
            )
        }
    }
}
