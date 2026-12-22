package org.lineageos.pcgames.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.Page
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.replay.ReplayState
import org.lineageos.pcgames.replay.ReplayStatus

private val STATUS_TEXTS = mapOf(
    ReplayStatus.OFF to R.string.replay_status_off,
    ReplayStatus.RECORDING to R.string.replay_status_recording,
    ReplayStatus.NO_ENCODER to R.string.replay_no_encoder,
    ReplayStatus.FAILED to R.string.replay_failed,
)

/** The chip at the top of the games: whether the replay records, and the way to its page. */
@Composable
fun ReplayChip(onOpen: () -> Unit) {
    val status by ReplayState.status.collectAsState()
    val isRecording = status == ReplayStatus.RECORDING
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(HubColors.panel)
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (isRecording) HubColors.ember else HubColors.muted))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(if (isRecording) R.string.replay_chip_on else R.string.replay_chip_off),
            style = MaterialTheme.typography.labelLarge,
            color = HubColors.text,
        )
    }
}

/** Turning the replay on and off, how long it keeps, and saving now. B goes back to the games. */
@Composable
fun ReplayPage(model: HubViewModel) {
    val context = LocalContext.current
    val status by ReplayState.status.collectAsState()
    var isEnabled by remember { mutableStateOf(ReplayState.isEnabled(context)) }
    var seconds by remember { mutableIntStateOf(ReplayState.lengthSeconds(context)) }
    val lengths = remember { ReplayState.lengthsOffered(context) }
    val first = remember { FocusRequester() }
    BackHandler { model.show(Page.GAMES) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // The service turns the setting off by itself when it cannot record.
    LaunchedEffect(status) { isEnabled = ReplayState.isEnabled(context) }

    Box(Modifier.fillMaxSize().background(HubColors.night)) {
        Column(
            Modifier.padding(horizontal = 56.dp, vertical = 40.dp).width(560.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.replay_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = HubColors.text)
            Text(stringResource(R.string.replay_summary), style = MaterialTheme.typography.bodyLarge, color = HubColors.muted)
            Text(stringResource(STATUS_TEXTS.getValue(status)), style = MaterialTheme.typography.bodyLarge, color = HubColors.tide)
            Spacer(Modifier.height(8.dp))
            OptionRow(
                stringResource(if (isEnabled) R.string.replay_turn_off else R.string.replay_turn_on),
                {
                    isEnabled = !isEnabled
                    ReplayState.setEnabled(context, isEnabled)
                },
                Modifier.focusRequester(first),
            )
            OptionRow(stringResource(R.string.replay_save), { ReplayState.save(context) })
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.replay_length), style = MaterialTheme.typography.titleMedium, color = HubColors.text)
            lengths.forEach { length ->
                OptionRow(lengthLabel(length), {
                    ReplayState.setLengthSeconds(context, length)
                    seconds = length
                }, isSelected = length == seconds)
            }
            if (lengths.last() < ReplayPlan.LENGTHS_SECONDS.last()) {
                Text(stringResource(R.string.replay_small_pc), style = MaterialTheme.typography.bodyMedium, color = HubColors.muted)
            }
        }
    }
}

@Composable
private fun lengthLabel(seconds: Int): String =
    if (seconds < 60) stringResource(R.string.length_seconds, seconds) else stringResource(R.string.length_minutes, seconds / 60)
