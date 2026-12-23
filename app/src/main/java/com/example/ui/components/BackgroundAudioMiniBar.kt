package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.BackgroundAudioSummary

@Composable
fun BackgroundAudioMiniBar(
    summary: BackgroundAudioSummary,
    onTogglePlayPause: () -> Unit,
    onOpenAmbient: () -> Unit,
    onStopAll: () -> Unit,
    onOpenDocument: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActivelyPlaying = summary.isTtsPlaying || summary.isAmbientPlaying
    val titleText = when {
        summary.isTtsPlaying || summary.isTtsPaused ->
            summary.documentTitle.ifBlank { stringResource(R.string.background_playback_active) }
        summary.activeAmbientTitle.isNotBlank() -> summary.activeAmbientTitle
        else -> stringResource(R.string.background_playback_active)
    }
    val subtitleText = buildString {
        if (summary.isTtsPlaying) {
            append("Listening")
        } else if (summary.isTtsPaused) {
            append("Paused")
        }
        if (summary.activeAmbientTitle.isNotBlank() && (summary.isTtsPlaying || summary.isTtsPaused)) {
            append(" • ")
            append(summary.activeAmbientTitle)
        } else if (summary.isAmbientLoading) {
            append("Loading ambient loop…")
        } else if (summary.isAmbientPlaying) {
            append("Ambient loop active")
        } else if (summary.activeAmbientTitle.isNotBlank()) {
            append("Ambient paused")
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = summary.documentId.isNotBlank(), onClick = onOpenDocument)
            .testTag("background_audio_mini_bar"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (summary.isTtsPlaying || summary.isTtsPaused) {
                        Icons.Filled.Headphones
                    } else {
                        Icons.Filled.Spa
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onOpenAmbient,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("mini_bar_ambient_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Spa,
                    contentDescription = stringResource(R.string.ambient_sounds),
                    tint = if (summary.isAmbientPlaying) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("mini_bar_play_pause_button")
            ) {
                Icon(
                    imageVector = if (isActivelyPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isActivelyPlaying) {
                        stringResource(R.string.pause_narration)
                    } else {
                        stringResource(R.string.play_narration)
                    },
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            IconButton(
                onClick = onStopAll,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("mini_bar_stop_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.stop_all_audio),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
