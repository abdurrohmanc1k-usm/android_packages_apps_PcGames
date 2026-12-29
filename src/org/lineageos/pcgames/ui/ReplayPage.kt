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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.Page
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.ReplayDuration
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.core.ReplayResolution
import org.lineageos.pcgames.replay.ReplayState
import org.lineageos.pcgames.replay.ReplayStatus
import org.lineageos.pcui.scroll.desktopVerticalScroll

private val STATUS_TEXTS = mapOf(
    ReplayStatus.OFF to R.string.replay_status_off,
    ReplayStatus.RECORDING to R.string.replay_status_recording,
    ReplayStatus.NO_ENCODER to R.string.replay_no_encoder,
    ReplayStatus.NO_SOFTWARE_ENCODER to R.string.replay_no_software_encoder,
    ReplayStatus.FAILED to R.string.replay_failed,
)

private val RESOLUTION_LABELS = mapOf(
    ReplayResolution.P1440 to "1440p",
    ReplayResolution.P1080 to "1080p",
    ReplayResolution.P900 to "900p",
    ReplayResolution.P720 to "720p",
    ReplayResolution.P540 to "540p",
    ReplayResolution.P480 to "480p",
)

// The processor's encoder: off (the GPU's encoder only) or on for a GPU without one.
private val SOFTWARE_ENCODER_CHOICES = listOf(
    false to R.string.replay_software_off,
    true to R.string.replay_software_on,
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

/**
 * Turning the replay on and off, saving now, the processor's encoder for a GPU without one, the output resolution
 * and how long it keeps (a shortcut or a typed length). B goes back to the games.
 */
@Composable
fun ReplayPage(model: HubViewModel) {
    val context = LocalContext.current
    val status by ReplayState.status.collectAsState()
    var isEnabled by remember { mutableStateOf(ReplayState.isEnabled(context)) }
    var resolution by remember { mutableStateOf(ReplayState.resolution(context)) }
    var isSoftwareAllowed by remember { mutableStateOf(ReplayState.isSoftwareEncoderAllowed(context)) }
    var seconds by remember { mutableIntStateOf(ReplayState.lengthSeconds(context)) }
    var maxSeconds by remember { mutableIntStateOf(ReplayState.maxSeconds(context)) }
    var note by remember { mutableStateOf<String?>(null) }
    val display = remember { ReplayState.displaySize(context) }
    val first = remember { FocusRequester() }
    BackHandler { model.show(Page.GAMES) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // The service turns the setting off by itself when it cannot record.
    LaunchedEffect(status) { isEnabled = ReplayState.isEnabled(context) }

    val restarted = stringResource(R.string.replay_restarted)
    // After a change of the settings: the length now used, and whether the recording started over.
    val onChanged = { message: String?, wasRecording: Boolean ->
        seconds = ReplayState.lengthSeconds(context)
        maxSeconds = ReplayState.maxSeconds(context)
        note = listOfNotNull(message, restarted.takeIf { wasRecording }).joinToString(" ").ifEmpty { null }
    }

    Box(Modifier.fillMaxSize().background(HubColors.night)) {
        Column(
            Modifier.padding(horizontal = 56.dp, vertical = 40.dp).width(600.dp).desktopVerticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.replay_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = HubColors.text)
            Text(stringResource(R.string.replay_summary), style = MaterialTheme.typography.bodyLarge, color = HubColors.muted)
            Text(stringResource(STATUS_TEXTS.getValue(status)), style = MaterialTheme.typography.bodyLarge, color = HubColors.tide)
            note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = HubColors.ember) }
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

            SectionTitle(R.string.replay_software_encoder)
            SOFTWARE_ENCODER_CHOICES.forEach { (isAllowed, label) ->
                OptionRow(stringResource(label), {
                    isSoftwareAllowed = isAllowed
                    onChanged(null, ReplayState.setSoftwareEncoderAllowed(context, isAllowed))
                }, isSelected = isSoftwareAllowed == isAllowed)
            }
            Text(stringResource(R.string.replay_software_summary), style = MaterialTheme.typography.bodyMedium, color = HubColors.muted)

            SectionTitle(R.string.replay_resolution)
            ReplayResolution.offeredFor(display.x, display.y).forEach { choice ->
                val size = choice.sizeFor(display.x, display.y)
                val label = RESOLUTION_LABELS[choice] ?: stringResource(R.string.resolution_screen)
                // A saved resolution as large as this display or larger records at the display's size.
                val isChosen = choice == resolution || (choice == ReplayResolution.SCREEN && !resolution.isBelow(display.x, display.y))
                OptionRow(stringResource(R.string.resolution_label, label, size.width, size.height), {
                    val wasRecording = ReplayState.isRecording()
                    resolution = choice
                    ReplayState.setResolution(context, choice)
                    onChanged(null, wasRecording)
                }, isSelected = isChosen)
            }

            SectionTitle(R.string.replay_length)
            ReplayPlan.LENGTHS_SECONDS.filter { it <= maxSeconds }.forEach { length ->
                OptionRow(lengthLabel(length), {
                    val wasRecording = ReplayState.isRecording()
                    ReplayState.setLengthSeconds(context, length)
                    onChanged(null, wasRecording)
                }, isSelected = length == seconds)
            }
            LengthField(seconds, onChanged)
            Text(
                stringResource(R.string.replay_max_length, ReplayDuration.format(maxSeconds)),
                style = MaterialTheme.typography.bodyMedium,
                color = HubColors.muted,
            )
        }
    }
}

/**
 * A length typed by hand: "1:30" or "1,5" (minutes). Under 15 seconds becomes 15 seconds; over what the memory
 * allows at this resolution becomes the most it allows, and the page says so.
 */
@Composable
private fun LengthField(seconds: Int, onChanged: (String?, Boolean) -> Unit) {
    val context = LocalContext.current
    var text by remember(seconds) { mutableStateOf(ReplayDuration.format(seconds)) }
    var isWrong by remember { mutableStateOf(false) }
    val minText = stringResource(R.string.replay_length_min, ReplayPlan.MIN_SECONDS)
    val cappedText = stringResource(R.string.replay_length_capped)
    val apply = apply@{
        val requested = ReplayDuration.parse(text)
        isWrong = requested == null
        requested ?: return@apply
        val wasRecording = ReplayState.isRecording()
        val used = ReplayState.setLengthSeconds(context, requested)
        val messages = mapOf(
            (requested < ReplayPlan.MIN_SECONDS) to minText,
            (used < requested) to cappedText.format(ReplayDuration.format(used)),
        )
        text = ReplayDuration.format(used)
        onChanged(messages[true], wasRecording)
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            isWrong = false
        },
        singleLine = true,
        isError = isWrong,
        label = { Text(stringResource(R.string.replay_length_custom)) },
        supportingText = { if (isWrong) Text(stringResource(R.string.replay_length_wrong)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { apply() }),
        modifier = Modifier.width(320.dp),
    )
}

@Composable
private fun SectionTitle(text: Int) {
    Spacer(Modifier.height(8.dp))
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = HubColors.text)
}

@Composable
private fun lengthLabel(seconds: Int): String =
    if (seconds < 60) stringResource(R.string.length_seconds, seconds) else stringResource(R.string.length_minutes, seconds / 60)
