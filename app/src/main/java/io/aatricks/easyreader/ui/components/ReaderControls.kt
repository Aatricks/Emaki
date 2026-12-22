package io.aatricks.easyreader.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import io.aatricks.easyreader.R
import io.aatricks.easyreader.ui.theme.EasyReaderSpacing
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import io.aatricks.easyreader.util.TextUtils

// Buttons grow past this when the label needs more room at a large font scale; the vertical
// content padding is what was missing before, so the label had no slack and clipped instead.
private val MIN_TOUCH_TARGET = 48.dp
private val BUTTON_H_PADDING = 14.dp
private val BUTTON_V_PADDING = 8.dp

@Composable
fun TopInfoBar(
    novelName: String,
    chapterTitle: String,
    onLibraryClick: () -> Unit,
    onShowChapterList: () -> Unit,
    onShowSettings: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = EasyReaderSpacing.sm, vertical = EasyReaderSpacing.xs),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EasyReaderSpacing.xs, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EasyReaderSpacing.xs)
        ) {
            FilledTonalIconButton(
                onClick = onLibraryClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = stringResource(R.string.reader_open_drawer)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = TextUtils.titleForDisplay(novelName).ifBlank { stringResource(R.string.app_name) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (chapterTitle.isNotBlank()) {
                    Text(
                        text = chapterTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            FilledTonalButton(
                onClick = onShowChapterList,
                modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET),
                contentPadding = PaddingValues(horizontal = BUTTON_H_PADDING, vertical = BUTTON_V_PADDING)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(EasyReaderSpacing.xxs))
                Text(
                    text = stringResource(R.string.reader_chapters),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            val openSettingsLabel = stringResource(R.string.reader_open_settings)
            OutlinedButton(
                onClick = onShowSettings,
                contentPadding = PaddingValues(horizontal = BUTTON_H_PADDING, vertical = BUTTON_V_PADDING),
                modifier = Modifier
                    .heightIn(min = MIN_TOUCH_TARGET)
                    .semantics { contentDescription = openSettingsLabel }
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomNavigationBar(
    progress: Float,
    canNavigatePrevious: Boolean,
    canNavigateNext: Boolean,
    onPreviousClick: () -> Unit,
    onNextClick: () -> Unit,
    onProgressChange: (Float) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = EasyReaderSpacing.sm, vertical = EasyReaderSpacing.xs),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = EasyReaderSpacing.sm, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(EasyReaderSpacing.xs)
        ) {
            var sliderValue by remember(progress) { mutableFloatStateOf(progress) }
            val sliderInteractionSource = remember { MutableInteractionSource() }
            val sliderColors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.reader_chapter_progress),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.progress_percentage, sliderValue.toInt()),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = EasyReaderSpacing.xxs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val progressLabel = stringResource(R.string.reader_chapter_progress)
            val progressState = stringResource(R.string.reader_progress_state, sliderValue.toInt())
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onProgressChange(sliderValue) },
                valueRange = 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = progressLabel
                        stateDescription = progressState
                    },
                colors = sliderColors,
                interactionSource = sliderInteractionSource,
                thumb = {
                    SliderDefaults.Thumb(
                        interactionSource = sliderInteractionSource,
                        thumbSize = DpSize(20.dp, 20.dp),
                        colors = sliderColors,
                        enabled = true
                    )
                },
                track = { sliderState ->
                    SliderDefaults.Track(
                        sliderState = sliderState,
                        modifier = Modifier.fillMaxWidth(),
                        colors = sliderColors,
                        enabled = true
                    )
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EasyReaderSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChapterNavButton(
                    text = stringResource(R.string.reader_previous_chapter),
                    enabled = canNavigatePrevious,
                    onClick = onPreviousClick,
                    leading = true
                )

                Spacer(modifier = Modifier.weight(1f))
                ChapterNavButton(
                    text = stringResource(R.string.reader_next_chapter),
                    enabled = canNavigateNext,
                    onClick = onNextClick,
                    leading = false
                )
            }
        }
    }
}

@Composable
private fun ChapterNavButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    leading: Boolean
) {
    val hapticFeedback = LocalHapticFeedback.current
    FilledTonalButton(
        onClick = {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
            onClick()
        },
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = BUTTON_H_PADDING, vertical = BUTTON_V_PADDING),
        modifier = Modifier.heightIn(min = MIN_TOUCH_TARGET)
    ) {
        if (leading) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(EasyReaderSpacing.xxs))
        }

        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )

        if (!leading) {
            Spacer(modifier = Modifier.width(EasyReaderSpacing.xxs))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
