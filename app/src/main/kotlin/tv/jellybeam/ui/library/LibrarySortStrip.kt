package tv.jellybeam.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime
import java.util.Date
import kotlinx.coroutines.launch
import tv.jellybeam.JellybeamTheme
import tv.jellybeam.R
import tv.jellybeam.TvDesign
import tv.jellybeam.i18n.rememberUiStrings
import tv.jellybeam.ui.discover.TvBrowseChip
import tv.jellybeam.ui.nav.LocalHomeNavRequester
import tv.jellybeam.ui.focus.LocalFocusGate
import tv.jellybeam.ui.focus.requestFocusWithRetry
import uniffi.jellybeam_core.Decade
import uniffi.jellybeam_core.GridSortField
import uniffi.jellybeam_core.StatusFilter
import uniffi.jellybeam_core.ViewSnapshot
import uniffi.jellybeam_core.WatchedFilter

/** docs/16-library-sort-filter.md §4.3: which panel, if any, the strip has open below FILTER;
 * hoisted to [LibraryScreen] so becoming-top can force it closed.
 */
internal enum class LibraryStripPanel { GENRE, YEARS, TYPE, ENDS_BY }

/** Which strip row owns focus, for the strip's key edges (§4.2): Left/Right stop at row ends,
 * Up is a no-op on SORT, Down leaves from FILTER or the panel's last wrapped line.
 */
private enum class StripRow { SORT, FILTER, PANEL }

private val STRIP_LABEL_WIDTH = 96.dp
private val STRIP_CHIP_GAP = TvDesign.RowGap
private val STRIP_SHAPE = RoundedCornerShape(TvDesign.PanelRadius)

private val SORT_FIELDS = listOf(GridSortField.NAME, GridSortField.DATE_ADDED, GridSortField.YEAR, GridSortField.RUNTIME)
private val DECADES = listOf(Decade.D2020S, Decade.D2010S, Decade.D2000S, Decade.D1990S, Decade.D1980S, Decade.OLDER)

private fun stripLabelStyle() = TextStyle(fontFamily = JellybeamTheme.MartianMono, color = JellybeamTheme.Panna2, fontSize = TvDesign.Caption)

/** docs/16 §4.3: the device's clock format, one for the Ends by chip, its panel and its summary segment. */
@Composable
internal fun rememberClockLabel(): (Long) -> String {
    val context = LocalContext.current
    val clock = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    return { ms -> clock.format(Date(ms)) }
}

/**
 * docs/16-library-sort-filter.md §4.2/§4.3's sort/filter strip: a glass panel with a SORT
 * row and a FILTER row, plus a panel row when [panel] is non-null. Down from the strip's last row
 * closes it via [onCloseStrip], like Back (see [LibraryScreen] for the origin-focus rules).
 * [activeSortChipRequester] opens the strip on the active sort chip (§4.2). [panel]/
 * [onPanelChange] are hoisted to [LibraryScreen] so a becoming-top return from Detail forces
 * the panel closed.
 */
@Composable
internal fun LibrarySortStrip(
    view: ViewSnapshot,
    state: LibraryUiState,
    viewModel: LibraryViewModel,
    isTop: Boolean,
    activeSortChipRequester: FocusRequester,
    panel: LibraryStripPanel?,
    onPanelChange: (LibraryStripPanel?) -> Unit,
    onCloseStrip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val topNavigation = LocalHomeNavRequester.current
    val focusGate = LocalFocusGate.current
    val scope = rememberCoroutineScope()

    var focusRow by remember { mutableStateOf(StripRow.SORT) }
    var focusIndex by remember { mutableIntStateOf(0) }

    // Which chip a panel Select/Back returns focus to (§4.3); stays composed while open.
    var openerRequester by remember { mutableStateOf<FocusRequester?>(null) }
    val panelCurrentRequester = remember { FocusRequester() }

    // Chip indices to their FlowRow top offsets; only the last visual line leaves a group.
    val sortChipTops = remember { mutableStateMapOf<Int, Float>() }
    val filterChipTops = remember(view.id) { mutableStateMapOf<Int, Float>() }
    val panelChipTops = remember(panel) { mutableStateMapOf<Int, Float>() }

    val clockLabel = rememberClockLabel()
    // docs/16 §4.3: the Ends by marks are read once per panel open, so they never move under focus.
    val endsByOptions = remember(panel) {
        if (panel == LibraryStripPanel.ENDS_BY) endsByMarks(ZonedDateTime.now()).map { it.toEpochMilli() } else emptyList()
    }

    val filterChipCount = 4 + (if (view.isTvLibrary) 1 else 0) + (if (view.isFavorites) 1 else 0) + (if (view.isMovieNight) 1 else 0)
    val panelChipCount = when (panel) {
        LibraryStripPanel.GENRE -> state.genres.size + 1
        LibraryStripPanel.YEARS -> DECADES.size + 1
        LibraryStripPanel.TYPE -> state.itemTypes.size + 1
        LibraryStripPanel.ENDS_BY -> endsByOptions.size + 1
        null -> 0
    }

    fun closePanel(commitFocus: Boolean) {
        onPanelChange(null)
        if (commitFocus) {
            val opener = openerRequester
            if (opener != null) {
                scope.launch { requestFocusWithRetry(focusGate) { opener.requestFocus() } }
            }
        }
    }

    /** docs/16 §4.3: one panel row, Any then [options]; focus opens on [current], or on Any when it isn't offered. */
    @Composable
    fun <T : Any> PanelOptions(options: List<T>, current: T?, label: (T) -> String, onPick: (T?) -> Unit) {
        val anyLabel = stringResource(R.string.library_any)
        val currentIndex = options.indexOf(current) + 1
        (listOf(null) + options).forEachIndexed { i, option ->
            StripChip(
                label = option?.let(label) ?: anyLabel,
                active = option == current,
                onSelect = { onPick(option); closePanel(commitFocus = true) },
                focusRequester = if (i == currentIndex) panelCurrentRequester else null,
                onFocusChange = { focused -> if (focused) { focusRow = StripRow.PANEL; focusIndex = i } },
                onTopPositioned = { panelChipTops[i] = it },
            )
        }
    }

    /** docs/16 §4.3: a FILTER chip that opens [target]; its requester is where Select/Back on the panel returns focus. */
    @Composable
    fun PanelChip(target: LibraryStripPanel, label: String, active: Boolean, index: Int) {
        val requester = remember { FocusRequester() }
        StripChip(
            label = label,
            active = active,
            onSelect = { openerRequester = requester; onPanelChange(target) },
            focusRequester = requester,
            onFocusChange = { focused -> if (focused) { focusRow = StripRow.FILTER; focusIndex = index } },
            onTopPositioned = { filterChipTops[index] = it },
        )
    }

    // §4.3 "On open, focus the current value's chip".
    LaunchedEffect(panel) {
        if (panel != null) {
            requestFocusWithRetry(focusGate) { panelCurrentRequester.requestFocus() }
        }
    }

    // §4.3 "Back closes unchanged": registers later than LibraryScreen's, so it wins (LIFO).
    BackHandler(enabled = isTop && panel != null) { closePanel(commitFocus = true) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_MARGIN)
            .background(JellybeamTheme.GlassSurface, STRIP_SHAPE)
            .border(1.dp, JellybeamTheme.GlassBorder, STRIP_SHAPE),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(TvDesign.RowItemGap)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val rowSize = when (focusRow) {
                        StripRow.SORT -> SORT_FIELDS.size
                        StripRow.FILTER -> filterChipCount
                        StripRow.PANEL -> panelChipCount
                    }
                    val chipTops = when (focusRow) {
                        StripRow.SORT -> sortChipTops
                        StripRow.FILTER -> filterChipTops
                        StripRow.PANEL -> panelChipTops
                    }
                    val top = chipTops[focusIndex]
                    val earlierLine = top != null && chipTops.values.any { it < top - 1f }
                    val laterLine = top != null && chipTops.values.any { it > top + 1f }
                    when (event.key) {
                        Key.DirectionLeft -> focusIndex <= 0
                        Key.DirectionRight -> focusIndex >= rowSize - 1
                        Key.DirectionUp -> if (focusRow == StripRow.SORT && !earlierLine) {
                            if (panel != null) true else topNavigation != null &&
                                tv.jellybeam.ui.focus.tryRequestFocus { topNavigation.requestFocus() }
                        } else false
                        Key.DirectionDown -> when {
                            laterLine -> false
                            focusRow == StripRow.SORT -> false
                            focusRow == StripRow.FILTER && panel != null -> false
                            else -> {
                                onCloseStrip()
                                true
                            }
                        }
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(TvDesign.RowGap),
        ) {
            val strings = rememberUiStrings()
            // -- SORT row ---------------------------------------------------
            Row(modifier = Modifier.fillMaxWidth()) {
                BasicText(text = stringResource(R.string.library_sort_label), modifier = Modifier.width(STRIP_LABEL_WIDTH).padding(top = 11.dp), style = stripLabelStyle())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP), verticalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP)) {
                    SORT_FIELDS.forEachIndexed { index, field ->
                        val active = field == state.sort.field
                        StripChip(
                            label = GridSummaryFormat.sortChipLabel(strings, field, state.sort),
                            active = active,
                            onSelect = { viewModel.setSort(field) },
                            focusRequester = if (active) activeSortChipRequester else null,
                            onFocusChange = { focused -> if (focused) { focusRow = StripRow.SORT; focusIndex = index } },
                            onTopPositioned = { sortChipTops[index] = it },
                        )
                    }
                }
            }

            // -- FILTER row ---------------------------------------------------
            Row(modifier = Modifier.fillMaxWidth()) {
                BasicText(text = stringResource(R.string.library_filter_label), modifier = Modifier.width(STRIP_LABEL_WIDTH).padding(top = 11.dp), style = stripLabelStyle())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP), verticalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP)) {
                    var index = 0

                    val watchedLabel = when (state.filters.watched) {
                        WatchedFilter.ANY -> stringResource(R.string.library_watched_any)
                        WatchedFilter.UNWATCHED -> stringResource(R.string.library_watched_unwatched)
                        WatchedFilter.HAS_UNWATCHED -> stringResource(R.string.library_has_unwatched)
                        WatchedFilter.WATCHED -> stringResource(R.string.library_watched_watched)
                    }
                    val watchedIndex = index++
                    StripChip(
                        label = watchedLabel,
                        active = state.filters.watched != WatchedFilter.ANY,
                        onSelect = { viewModel.cycleWatched() },
                        onFocusChange = { focused -> if (focused) { focusRow = StripRow.FILTER; focusIndex = watchedIndex } },
                        onTopPositioned = { filterChipTops[watchedIndex] = it },
                    )

                    PanelChip(LibraryStripPanel.GENRE, state.filters.genre ?: stringResource(R.string.library_genre), state.filters.genre != null, index++)
                    PanelChip(
                        LibraryStripPanel.YEARS,
                        state.filters.decade?.let { GridSummaryFormat.decadeLabel(strings, it) } ?: stringResource(R.string.library_years),
                        state.filters.decade != null,
                        index++,
                    )
                    if (view.isMovieNight) {
                        val endsBy = state.filters.liveEndsBy(System.currentTimeMillis())
                        PanelChip(
                            LibraryStripPanel.ENDS_BY,
                            GridSummaryFormat.endsByLabel(strings, endsBy, clockLabel),
                            endsBy != null,
                            index++,
                        )
                    }
                    if (view.isFavorites) {
                        PanelChip(
                            LibraryStripPanel.TYPE,
                            state.filters.itemType?.let { GridSummaryFormat.itemTypeLabel(strings, it) } ?: stringResource(R.string.library_type),
                            state.filters.itemType != null,
                            index++,
                        )
                    }

                    if (view.isTvLibrary) {
                        val statusLabel = when (state.filters.status) {
                            StatusFilter.ANY -> stringResource(R.string.library_status_any)
                            StatusFilter.CONTINUING -> stringResource(R.string.library_status_continuing)
                            StatusFilter.ENDED -> stringResource(R.string.library_status_ended)
                        }
                        val statusIndex = index++
                        StripChip(
                            label = statusLabel,
                            active = state.filters.status != StatusFilter.ANY,
                            onSelect = { viewModel.cycleStatus() },
                            onFocusChange = { focused -> if (focused) { focusRow = StripRow.FILTER; focusIndex = statusIndex } },
                            onTopPositioned = { filterChipTops[statusIndex] = it },
                        )
                    }

                    val resetIndex = index
                    StripChip(
                        label = stringResource(R.string.library_reset),
                        active = false,
                        onSelect = { viewModel.resetSortAndFilters() },
                        onFocusChange = { focused -> if (focused) { focusRow = StripRow.FILTER; focusIndex = resetIndex } },
                        onTopPositioned = { filterChipTops[resetIndex] = it },
                    )
                }
            }

            // -- Genre/Years/Type/Ends by panel ----------------------------------
            if (panel != null) {
                Row(modifier = Modifier.fillMaxWidth().padding(start = STRIP_LABEL_WIDTH)) {
                    FlowRow(
                        modifier = Modifier.heightIn(max = 126.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP),
                        verticalArrangement = Arrangement.spacedBy(STRIP_CHIP_GAP),
                    ) {
                        when (panel) {
                            LibraryStripPanel.GENRE -> PanelOptions(state.genres, state.filters.genre, { it }, viewModel::setGenre)
                            LibraryStripPanel.YEARS -> PanelOptions(DECADES, state.filters.decade, { GridSummaryFormat.decadeLabel(strings, it) }, viewModel::setDecade)
                            LibraryStripPanel.TYPE -> PanelOptions(state.itemTypes, state.filters.itemType, { GridSummaryFormat.itemTypeLabel(strings, it) }, viewModel::setItemType)
                            LibraryStripPanel.ENDS_BY -> PanelOptions(endsByOptions, state.filters.endsByMs, clockLabel, viewModel::setEndsBy)
                            null -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StripChip(
    label: String,
    active: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onTopPositioned: ((Float) -> Unit)? = null,
) {
    TvBrowseChip(
        label = label,
        selected = active,
        onSelect = onSelect,
        modifier = modifier
            .let { if (onTopPositioned != null) it.onGloballyPositioned { coords -> onTopPositioned(coords.positionInParent().y) } else it }
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .onFocusChanged { onFocusChange(it.isFocused) },
    )
}
