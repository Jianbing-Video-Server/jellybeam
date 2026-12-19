package tv.jellybeam.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tv.jellybeam.AppGraph
import tv.jellybeam.TvDesign
import tv.jellybeam.data.SourceDetails
import tv.jellybeam.R
import tv.jellybeam.data.runCatchingCancellable
import tv.jellybeam.ui.common.Pill
import tv.jellybeam.ui.common.PillMetrics
import tv.jellybeam.ui.focus.FocusMemory
import tv.jellybeam.ui.focus.focusKey
import uniffi.jellybeam_core.Card

internal data class PhysicalSource(val card: Card, val label: String, val unavailable: Boolean)

/** An explicit selection stays visible if its probe later fails, so Play cannot silently switch files. */
internal fun preferredPhysicalCard(entry: Card, selected: Card?, choices: List<PhysicalSource>): Card {
    if (selected != null) return selected
    if (choices.none { it.card.id == entry.id && it.unavailable }) return entry
    return choices.firstOrNull { !it.unavailable }?.card ?: entry
}

internal class PhysicalSources(
    val choices: List<PhysicalSource>,
    val selectedCard: Card,
    val blockedLabel: Int?,
    val select: (Card) -> Unit,
)

@Composable
internal fun rememberPhysicalSources(entry: Card, isTop: Boolean): PhysicalSources {
    var choices by remember(entry.id) { mutableStateOf(emptyList<PhysicalSource>()) }
    var selected by remember(entry.id) { mutableStateOf<Card?>(null) }
    val needsSources = entry.itemType == "Movie" || entry.itemType == "Episode"
    var checking by remember(entry.id) { mutableStateOf(needsSources) }
    LaunchedEffect(entry.id, isTop) {
        if (!isTop || !needsSources) return@LaunchedEffect
        checking = true
        val gateway = AppGraph.gateway
        runCatchingCancellable {
            val files = gateway.mediaSourceCatalog(entry.id)?.sources(entry.id).orEmpty()
            if (files.isEmpty()) return@runCatchingCancellable emptyList()
            val unavailable = gateway.unavailableMediaSources(files)
            val siblings = files.map { it.itemId }.filter { it != entry.id }
            val cards = (if (siblings.isEmpty()) emptyList() else gateway.cardsByIds(siblings)).associateBy { it.id }
            files.mapNotNull { file ->
                val physical = if (file.itemId == entry.id) entry else cards[file.itemId]
                physical?.let { PhysicalSource(it, file.label, file.itemId in unavailable) }
            }
        }.onSuccess { choices = it }
        checking = false
    }
    val preferred = preferredPhysicalCard(entry, selected, choices)
    val unavailable = choices.firstOrNull { it.card.id == preferred.id }?.unavailable == true
    val blockedLabel = when {
        checking -> R.string.media_source_checking
        unavailable -> R.string.media_source_unavailable
        else -> null
    }
    return PhysicalSources(choices, preferred, blockedLabel) { card -> selected = card }
}

// Give a fast source check a chance to seed Play. A slow server must still leave the menu reachable.
@Composable
internal fun sourceFocusReady(sources: PhysicalSources): Boolean {
    val checking = sources.blockedLabel == R.string.media_source_checking
    var allowFallback by remember(sources.selectedCard.id, checking) { mutableStateOf(false) }
    LaunchedEffect(checking) {
        if (checking) {
            delay(350)
            allowFallback = true
        }
    }
    return !checking || allowFallback
}

@Composable
internal fun SourceRow(sources: PhysicalSources, memory: FocusMemory, onOpenDetails: () -> Unit) {
    val entry = sources.selectedCard
    if (entry.itemType != "Movie" && entry.itemType != "Episode") return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(TvDesign.RowGap),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val only = sources.choices.singleOrNull()
        if (only != null) {
            val label = if (only.unavailable) stringResource(R.string.media_source_unavailable_label, only.label) else only.label
            BasicText(stringResource(R.string.media_source_single, label), style = EYEBROW_STYLE)
        } else if (sources.choices.isNotEmpty()) {
            BasicText(stringResource(R.string.media_source_label), style = EYEBROW_STYLE)
            for (choice in sources.choices) key(choice.card.id) {
                val selected = choice.card.id == entry.id
                val availabilityLabel = if (choice.unavailable) {
                    stringResource(R.string.media_source_unavailable_label, choice.label)
                } else {
                    choice.label
                }
                SourcePill(
                    label = if (selected) stringResource(R.string.media_source_selected, availabilityLabel) else availabilityLabel,
                    enabled = !choice.unavailable,
                    selected = selected,
                    memory = memory,
                    focusId = "source:${choice.card.id}",
                    onClick = { sources.select(choice.card) },
                )
            }
        }
        SourcePill(
            label = stringResource(R.string.media_source_details),
            enabled = true,
            selected = false,
            memory = memory,
            focusId = SOURCE_DETAILS_KEY,
            onClick = onOpenDetails,
        )
    }
}

internal const val SOURCE_DETAILS_KEY = "sources:details"
private val SOURCE_PILL_METRICS = PillMetrics(32.dp, 12.dp, 0.dp, 0.dp, TvDesign.Caption)

@Composable
private fun SourcePill(
    label: String,
    enabled: Boolean,
    selected: Boolean,
    memory: FocusMemory,
    focusId: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Pill(
        label = label,
        focused = focused,
        selected = selected,
        dim = !enabled,
        metrics = SOURCE_PILL_METRICS,
        modifier = if (enabled) Modifier.focusKey(memory, focusId) else Modifier,
        action = Modifier.clickable(interactionSource = interactionSource, indication = null, enabled = enabled, onClick = onClick),
        weight = FontWeight.Medium,
    )
}

@Composable
internal fun SourceDetailsSheet(id: String, isTop: Boolean, onClose: () -> Unit) {
    var data by remember(id) { mutableStateOf<SourceDetails?>(null) }
    var loading by remember(id) { mutableStateOf(true) }
    LaunchedEffect(id) {
        data = runCatchingCancellable { AppGraph.gateway.mediaSourceDetails(listOf(id))[id] }.getOrNull()
        loading = false
    }
    val details = data
    val sections = listOfNotNull(
        details?.streams?.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        details?.filenameTags?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.media_source_filename_tags, it.joinToString(" · ")) },
        details?.filename,
    )
    SynopsisPanel(
        title = stringResource(R.string.media_source_details),
        overview = if (sections.isEmpty()) {
            stringResource(if (loading) R.string.media_source_details_loading else R.string.media_source_details_unknown)
        } else {
            sections.joinToString("\n\n")
        },
        open = true,
        isTop = isTop,
        onClose = onClose,
    )
}
