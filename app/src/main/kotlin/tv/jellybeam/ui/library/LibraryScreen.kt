package tv.jellybeam.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import tv.jellybeam.AppGraph
import tv.jellybeam.JellybeamTheme
import tv.jellybeam.R
import tv.jellybeam.TvDesign
import tv.jellybeam.i18n.rememberUiStrings
import tv.jellybeam.nav.CHANNEL_GRID
import tv.jellybeam.nav.COUNTRY_GRID
import tv.jellybeam.ui.cards.ArtBox
import tv.jellybeam.ui.cards.CardArtImage
import tv.jellybeam.ui.cards.CardFormatting
import tv.jellybeam.ui.cards.CardTitleText
import tv.jellybeam.ui.cards.CollectionStackCard
import tv.jellybeam.ui.cards.PosterCard
import tv.jellybeam.ui.common.ActiveWhileTop
import tv.jellybeam.ui.detail.CollectionFormatting
import tv.jellybeam.ui.cards.PreloadOnDwell
import tv.jellybeam.ui.cards.renditionAspect
import tv.jellybeam.ui.common.archivo
import tv.jellybeam.ui.discover.TvBrowseColumnGap
import tv.jellybeam.ui.discover.TvBrowseFocusClearance
import tv.jellybeam.ui.discover.TvBrowseRowGap
import tv.jellybeam.ui.discover.TvBrowseStatus
import tv.jellybeam.ui.focus.LocalFocusGate
import tv.jellybeam.ui.focus.FocusRestorer
import tv.jellybeam.ui.focus.RefreshRestoreOwner
import tv.jellybeam.ui.focus.rememberRefreshRestoreOwner
import tv.jellybeam.ui.focus.asFocusTarget
import tv.jellybeam.ui.focus.focusKey
import tv.jellybeam.ui.focus.placeByKeys
import tv.jellybeam.ui.focus.LocalFocusSeat
import tv.jellybeam.ui.focus.restoreOnRefresh
import tv.jellybeam.ui.focus.restoreNow
import tv.jellybeam.ui.focus.rememberFocusMemory
import tv.jellybeam.ui.focus.requestFocusWithRetry
import tv.jellybeam.ui.focus.ringClearBringIntoViewSpec
import tv.jellybeam.ui.nav.LocalDrawerFocusCoordinator
import uniffi.jellybeam_core.Card
import uniffi.jellybeam_core.GridCounts
import uniffi.jellybeam_core.GridFilters
import uniffi.jellybeam_core.GridSort
import uniffi.jellybeam_core.ImageKind
import uniffi.jellybeam_core.StatusFilter
import uniffi.jellybeam_core.ViewKind
import uniffi.jellybeam_core.ViewSnapshot
import uniffi.jellybeam_core.WatchedFilter

/** Shared with [ChannelFolderList]: both title blocks use the same horizontal margin. */
internal val PAGE_MARGIN = TvDesign.SafeHorizontal

private val CELL_WIDTH_MAX = 220.dp
private const val LIVE_GRID_COLUMNS = 4

/** docs/16 §4: how long focus must rest on a poster before the header readout follows it. */
private const val READOUT_REST_MS = 150L

/** The grid is homogeneous, so one fixed contentType covers every cell. */
private const val CONTENT_TYPE_POSTER = "poster"

// The readout is drawn inside this header, not over the first poster row.
private val SORTABLE_HEADER_HEIGHT = 110.dp

/** docs/16 §4.3: the Ends by deadline the core still applies; one at or before [nowMs] is ignored there, so it is no filter here. */
internal fun GridFilters.liveEndsBy(nowMs: Long): Long? = endsByMs?.takeIf { it > nowMs }

/** Whether any [GridFilters] departs from its default (docs/16 §4.1's "filtered" branch, §4.5's
 * empty-result gate).
 */
internal fun GridFilters.isAnyActive(nowMs: Long): Boolean =
    watched != WatchedFilter.ANY || genre != null || decade != null || status != StatusFilter.ANY || itemType != null || liveEndsBy(nowMs) != null

/**
 * A `ViewKind.LIBRARY` view's full poster grid (docs/07 §3): title shows the server-configured
 * name verbatim. Live country/channel grids use wider artwork and fewer columns.
 *
 * docs/16-library-sort-filter.md: a [ViewSnapshot.supportsSortFilter] library (Movies/TV Shows)
 * additionally gets a summary line under the title ([LibrarySummaryLine]), a sort/filter strip
 * that Up from the top row opens ([LibrarySortStrip]), and an index rail at the grid's right edge
 * that Right from the last column opens ([IndexRail]). Every other `LIBRARY` view keeps the plain
 * grid.
 *
 * Other live views are diverted to [ChannelFolderList] instead: a
 * plugin channel's recordings have no art, no runtime, and mostly identical names.
 *
 * [isTop] is [tv.jellybeam.MainActivity]'s `JellybeamRoot`/`RetainedScreenLayer` wiring,
 * same contract as every other retained screen.
 *
 * docs/15-focus-and-selection.md §2-§5: [tv.jellybeam.ui.focus.FocusMemory] keys every cell
 * `"card:<Card.id>"`; [tv.jellybeam.ui.focus.FocusRestorer] is the one becoming-top effect. No §2
 * rule-2 selected item on a library grid, so `selectedKey` stays `null`. Once
 * [tv.jellybeam.ui.focus.FocusMemory.seeded], a stale-key fallback looks up the currently
 * first-visible card's key rather than snapping to cell 0; a fresh entry lands on
 * [initialFocusRequester]. docs/16 §6: the strip and rail hold their own origin-poster keys
 * ([stripOriginKey]/[railOriginKey]) and are never a becoming-top restore target;
 * `LaunchedEffect(isTop)` below forces both closed on any return.
 *
 * The strip closes outright ([closeStrip]) whenever focus would leave it downward or on Back,
 * same as a becoming-top return. The index rail does not compress while the strip is
 * open/closing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    view: ViewSnapshot,
    onOpenDetail: (Card) -> Unit,
    isTop: Boolean = true,
    viewModel: LibraryViewModel = viewModel(
        key = "library-${view.id}",
        factory = LibraryViewModelFactory(AppGraph.gateway, view),
    ),
) {
    val focusGate = LocalFocusGate.current
    val state by viewModel.state.collectAsState()

    val isLiveGrid = view.collectionType == COUNTRY_GRID || view.collectionType == CHANNEL_GRID
    if (view.kind != ViewKind.LIBRARY && !isLiveGrid) {
        ChannelFolderList(
            view = view,
            state = state,
            viewModel = viewModel,
            onOpenDetail = onOpenDetail,
            isTop = isTop,
        )
        return
    }
    val gridColumns = if (isLiveGrid) LIVE_GRID_COLUMNS else GRID_COLUMNS

    var focusedIndex by remember { mutableStateOf<Int?>(null) }
    // docs/16 §4: the readout follows the poster focus has rested on for [READOUT_REST_MS]; a step
    // passes through a null blur, which never clears it, and it latches by id, never index.
    var restedId by remember { mutableStateOf<String?>(null) }
    // Written by the cell itself: an insert ahead of focus shifts indices without a focus event.
    var focusedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // A blur (focus left the grid) cancels a pending latch but never clears the readout.
        snapshotFlow { focusedId }.collectLatest { id ->
            if (id != null) {
                delay(READOUT_REST_MS)
                restedId = id
            }
        }
    }
    val initialFocusRequester = remember { FocusRequester() }
    val gridState = remember { LazyGridState() }

    // Page Up/Down's own scroll-then-focus job, serialized so a held/rapid key doesn't stack.
    val pagingScope = rememberCoroutineScope()
    var pagingJob by remember { mutableStateOf<Job?>(null) }

    // docs/16 §4.2/§4.4: the strip and rail's own open/focus state, plus a dedicated scope for
    // their (non-paging) focus asks.
    val scope = rememberCoroutineScope()
    var stripOpen by remember { mutableStateOf(false) }
    var stripOriginKey by remember { mutableStateOf<String?>(null) }
    // docs/16 §6: the sort/filters in effect when the strip opened; [closeStrip] compares these
    // against the current [state] to decide whether [stripOriginKey] is still safe to refocus.
    var stripOriginSort by remember { mutableStateOf<GridSort?>(null) }
    var stripOriginFilters by remember { mutableStateOf<GridFilters?>(null) }
    var panel by remember { mutableStateOf<LibraryStripPanel?>(null) }
    val activeSortChipRequester = remember { FocusRequester() }

    var railIndex by remember { mutableIntStateOf(0) }
    var railOriginKey by remember { mutableStateOf<String?>(null) }
    val railRequester = remember { FocusRequester() }
    val strings = rememberUiStrings()
    val railEntries = remember(state.sort, state.groups, strings) {
        IndexRailModel.build(strings, state.sort, state.groups, LocalDate.now())
    }

    // Request the next page when focus/scroll enters the last three loaded rows.
    LaunchedEffect(gridState, state.items.size, state.hasMore, gridColumns) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .filter { it >= state.items.size - gridColumns * 3 }
            .collect { viewModel.loadNextPage() }
    }

    // Always a no-op here: LibraryViewModel.onBecameTop is a no-op for LIBRARY, since mirror
    // change events already cover it. Kept for symmetry with [ChannelFolderList]'s effect.
    LaunchedEffect(isTop) {
        if (isTop) viewModel.onBecameTop()
    }

    ActiveWhileTop(isTop, viewModel::setActive)

    // docs/16 §4.2/§6: a return to top always finds the strip closed and its panel gone; neither
    // is a becoming-top restore target.
    LaunchedEffect(isTop) {
        if (!isTop) {
            stripOpen = false
            panel = null
        }
    }

    val memory = rememberFocusMemory(view.id)
    val lifecycleOwner = LocalLifecycleOwner.current
    // docs/15-focus-and-selection.md §3: whether any descendant of this screen's root Box holds
    // focus. Read by the refresh guard below (`false` after a refresh disposes the focused cell
    // with nothing re-placing it); `onFocusChanged.hasFocus` covers the strip and rail too.
    var libraryHasFocus by remember { mutableStateOf(false) }

    // [RefreshRestoreOwner] (docs/15 §3) owns the refresh guard's `restoreNow` coroutine.
    // [restoreOnRefresh] wires the shared [tv.jellybeam.ui.focus.refreshGuardEligible] predicate this guard and Home's read.
    val refreshOwner = rememberRefreshRestoreOwner(isTop)
    // docs/15 §3: focus on the music bar or the drawer is still held; a refresh never takes it back.
    val seat = LocalFocusSeat.current
    // Live top state read via `rememberUpdatedState`, never the captured `isTop` parameter: the
    // refresh guard's eligibility and the drawer close's in-place check.
    val latestIsTop by rememberUpdatedState(isTop)

    // docs/15 §3: opening the drawer leaves this screen top+resumed with focus moved outside its
    // root and [memory] not frozen, so a live refresh while open could satisfy the guard below
    // and steal focus back into the grid. [drawerOpen] closes that gap: matching
    // [tv.jellybeam.ui.nav.DrawerFocusCoordinator]'s contract, this returns `false` from
    // [onDrawerClosed] and lets [tv.jellybeam.ui.nav.NavDrawerHost]'s generic restore keep going.
    var drawerOpen by remember { mutableStateOf(false) }
    val drawerFocusCoordinator = LocalDrawerFocusCoordinator.current
    if (drawerFocusCoordinator != null) {
        // `SideEffect`, not `remember`, so these closures see the current recomposition's state.
        SideEffect {
            drawerFocusCoordinator.onDrawerOpened = {
                drawerOpen = true
                refreshOwner.ownershipLost()
            }
            drawerFocusCoordinator.onDrawerClosed = { _ ->
                drawerOpen = false
                false
            }
        }
    }

    // docs/15-focus-and-selection.md §5: scroll a not-yet-composed card into view by id before
    // FocusRestorer retries the lookup. A stale id short-circuits to the fallback below.
    memory.scrollTo = scrollTo@{ key ->
        val id = key.removePrefix("card:")
        if (id == key) return@scrollTo false
        val index = state.items.indexOfFirst { it.id == id }
        if (index >= 0) gridState.scrollToItem(index)
        index >= 0
    }

    // docs/15 §2 rule 3: only once [tv.jellybeam.ui.focus.FocusMemory.seeded] does a stale/missing
    // key fall back to the currently first-visible card, never a hardcoded cell 0; a fresh entry
    // lands on [initialFocusRequester]. Hoisted to a `val` so the refresh guard below shares one
    // fallback with [FocusRestorer], which also guards an empty grid indexing into an empty list.
    val libraryFallback = fallback@{
        val items = state.items
        if (items.isEmpty()) return@fallback null
        if (memory.seeded) {
            val index = gridState.firstVisibleItemIndex.coerceIn(0, items.lastIndex)
            memory.target("card:${items[index].id}") ?: initialFocusRequester.asFocusTarget()
        } else {
            initialFocusRequester.asFocusTarget()
        }
    }

    FocusRestorer(
        memory = memory,
        isTop = isTop,
        ready = state.items.isNotEmpty(),
        fallback = libraryFallback,
        tag = "library",
    )

    // docs/15 §3: "Content/library refresh -- kept if the key still resolves; otherwise rule 2,
    // then 3. Never index." A live mirror change, re-sort, or filter change can replace
    // [state.items] with a fresh list that no longer contains the focused card's id, so Compose
    // disposes the focused cell with nothing re-placing it. `frame` lets Compose apply the new
    // list before `eligible` reads [libraryHasFocus]; only a refresh that left focus nowhere
    // triggers a restore. No §2 rule 2 selected item here, so `memory.restoreNow` tries
    // [FocusMemory.lastKey] and, on a miss, falls to [libraryFallback].
    //
    // [latestIsTop]/[drawerOpen] are read live (not the captured `isTop` parameter), so a
    // navigation or drawer-open landing mid-`frame` can never be outrun by a stale read.
    LaunchedEffect(state.items, state.counts, state.groups) {
        refreshOwner.restoreOnRefresh(
            scope = scope,
            memory = memory,
            lifecycle = lifecycleOwner.lifecycle,
            seat = seat,
            isTop = { latestIsTop },
            screenHasFocus = { libraryHasFocus },
            blocked = { drawerOpen },
            restore = {
                memory.restoreNow(focusGate, fallback = libraryFallback, tag = "library-refresh")
            },
        )
    }

    // docs/16 §4.2/§6: Back and Down-off-the-strip's-last-row share this one closing path.
    // [stripOriginKey] is only safe to refocus if [state]'s sort/filters still match
    // [stripOriginSort]/[stripOriginFilters]; otherwise the origin card may have moved or dropped
    // out of the filtered set, and this lands on the grid's first item instead. Either branch
    // finishes with `animateScrollToItem(0)`, since a plain bring-into-view can leave row 0
    // partially scrolled out of the space the collapsing strip just revealed. An empty grid has
    // nothing for focus to land on, so the strip stays: it is the way back out (Reset).
    val closeStrip: () -> Unit = closeStrip@{
        if (state.items.isEmpty()) return@closeStrip
        stripOpen = false
        panel = null
        val originKey = stripOriginKey
        val moved = stripOriginSort != null &&
            (stripOriginSort != state.sort || stripOriginFilters != state.filters)
        scope.launch {
            val restored = !moved && originKey != null && memory.placeByKeys(listOf(originKey), focusGate) != null
            if (!restored) {
                gridState.scrollToItem(0)
                state.items.firstOrNull()?.let { memory.placeByKeys(listOf("card:${it.id}"), focusGate) }
            }
            gridState.animateScrollToItem(0)
        }
    }

    // docs/16 §6, docs/15 §2: a loaded grid with no posters under active filters opens the strip
    // itself and lands focus on it, so Reset is reachable (a grid with no cell would hold none).
    val seed = librarySeed(
        isLoading = state.isLoading,
        count = state.items.size,
        filtersActive = state.filters.isAnyActive(System.currentTimeMillis()),
        userOpen = stripOpen,
    )
    LaunchedEffect(seed, isTop) {
        if (view.supportsSortFilter && isTop && seed == LibrarySeed.STRIP && !stripOpen) {
            stripOriginKey = null
            stripOriginSort = state.sort
            stripOriginFilters = state.filters
            stripOpen = true
            requestFocusWithRetry(focusGate) {
                activeSortChipRequester.requestFocus()
            }
        }
    }

    // `panel == null` leaves an open panel's own Back handling to [LibrarySortStrip] (offered
    // first, LIFO).
    BackHandler(enabled = isTop && !drawerOpen && stripOpen && panel == null && state.items.isNotEmpty()) { closeStrip() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(JellybeamTheme.Notte)
            // Observe the whole screen, including sort chips and rail, while posters refresh.
            .onFocusChanged { libraryHasFocus = it.hasFocus }
            .focusGroup()
            .onPreviewKeyEvent { event ->
                if (view.kind == ViewKind.LIBRARY && GridPaging.isPagingKey(event.key)) {
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // A held-key repeat is a no-op rather than re-triggering a scroll per frame.
                    if (event.nativeKeyEvent.repeatCount != 0) return@onPreviewKeyEvent true

                    val layoutInfo = gridState.layoutInfo
                    val visible = layoutInfo.visibleItemsInfo.map {
                        GridPaging.VisibleCell(index = it.index, top = it.offset.y, height = it.size.height)
                    }
                    val rows = GridPaging.fullyVisibleRows(
                        visible,
                        gridColumns,
                        layoutInfo.viewportStartOffset,
                        layoutInfo.viewportEndOffset,
                    )
                    val current = focusedIndex ?: gridState.firstVisibleItemIndex
                    val target = GridPaging.targetIndex(
                        current = current,
                        itemCount = state.items.size,
                        columns = gridColumns,
                        rows = rows,
                        forward = GridPaging.isForward(event.key),
                    )
                    if (target != null) {
                        val card = state.items[target]
                        pagingJob?.cancel()
                        pagingJob = pagingScope.launch {
                            gridState.scrollToItem(GridPaging.rowStart(target, gridColumns))
                            // The target row may have just entered composition -- retry across a
                            // few frames.
                            requestFocusWithRetry(focusGate) {
                                memory.target("card:${card.id}")?.requestFocus() ?: false
                            }
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                // docs/16 §4.2/§6: Up from the top row opens the strip fresh, recording the
                // origin poster and sort/filters so [closeStrip] can tell if the grid moved.
                if (view.supportsSortFilter && event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && !stripOpen) {
                    val idx = focusedIndex
                    if (idx != null && idx in state.items.indices && idx < gridColumns) {
                        stripOriginKey = "card:${state.items[idx].id}"
                        stripOriginSort = state.sort
                        stripOriginFilters = state.filters
                        stripOpen = true
                        scope.launch {
                            requestFocusWithRetry(focusGate) {
                                activeSortChipRequester.requestFocus()
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                // docs/16 §4.4: Right from the last column (or item) opens the rail at the
                // entry containing the focused poster.
                if (view.supportsSortFilter && event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    val idx = focusedIndex
                    if (idx != null && idx in state.items.indices && (idx % gridColumns == gridColumns - 1 || idx == state.items.lastIndex)) {
                        railOriginKey = "card:${state.items[idx].id}"
                        railIndex = IndexRailModel.entryIndexForOffset(railEntries, idx)
                        return@onPreviewKeyEvent tv.jellybeam.ui.focus.tryRequestFocus { railRequester.requestFocus() }
                    }
                }
                false
            },
    ) {
        val indexRailVisible = view.supportsSortFilter && state.items.isNotEmpty()
        val gridEndPadding = if (indexRailVisible) TvBrowseColumnGap else PAGE_MARGIN
        val availableWidth = maxWidth - PAGE_MARGIN - gridEndPadding - TvBrowseColumnGap * (gridColumns - 1) -
            (if (indexRailVisible) RAIL_WIDTH + PAGE_MARGIN else 0.dp)
        val cellWidth = (availableWidth / gridColumns).coerceIn(1.dp, CELL_WIDTH_MAX)
        // Request art at the cell's actual displayed width, not a flat 320 oversized for it.
        val density = LocalDensity.current
        val cellImageWidth = remember(cellWidth, density) {
            CardFormatting.bucketedImageWidth(with(density) { cellWidth.roundToPx() })
        }
        val cellImageUrl: (String, ImageKind, String) -> String? = remember(cellImageWidth) {
            { itemId, kind, tag -> AppGraph.gateway.imageUrl(itemId, kind, tag, cellImageWidth) }
        }
        val ringSpec = remember(density) { ringClearBringIntoViewSpec(with(density) { TvBrowseFocusClearance.toPx() }) }
        // docs/16 §4.4: the rail's top padding, so its labels stay level with the grid's first
        // row regardless of strip state; must live outside the strip-bearing Column.
        var headerHeight by remember { mutableStateOf(0.dp) }

        // docs/16 §4/§4.5: identical cell contents/behavior with or without sort/filter chrome,
        // so the Row-plus-rail and plain-grid layouts share one body.
        val posterGrid: @Composable () -> Unit = {
            if (state.items.isEmpty()) {
                val message = when {
                    state.isLoading -> R.string.browse_loading_library
                    state.filters.isAnyActive(System.currentTimeMillis()) -> R.string.library_no_titles_match
                    else -> R.string.browse_empty_library
                }
                TvBrowseStatus(
                    text = stringResource(message),
                    modifier = Modifier.fillMaxSize(),
                    loading = state.isLoading,
                )
            } else CompositionLocalProvider(LocalBringIntoViewSpec provides ringSpec) { LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PAGE_MARGIN, top = TvBrowseFocusClearance, end = gridEndPadding, bottom = TvDesign.SafeVertical,
                ),
                horizontalArrangement = Arrangement.spacedBy(TvBrowseColumnGap),
                verticalArrangement = Arrangement.spacedBy(TvBrowseRowGap),
            ) {
                itemsIndexed(
                    state.items,
                    key = { _, card -> card.id },
                    contentType = { _, _ -> CONTENT_TYPE_POSTER },
                ) { index, card ->
                    // docs/07 §4: derivedStateOf, keyed per-index, so a D-pad move only recomposes
                    // cells whose isFocused actually flips.
                    val isFocused by remember(index) { derivedStateOf { focusedIndex == index } }

                    var cellModifier = Modifier
                        .focusKey(memory, "card:${card.id}")
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                focusedIndex = index
                                focusedId = card.id
                                // docs/18 preload: a grid cell dwells like a shelf card (docs/13);
                                // Rust no-ops for a non-playable item type.
                                PreloadOnDwell.default.onCardFocused(card.id, card.itemType)
                            } else {
                                if (focusedIndex == index) {
                                    focusedIndex = null
                                }
                                if (focusedId == card.id) {
                                    focusedId = null
                                }
                                PreloadOnDwell.default.onCardUnfocused(card.id)
                            }
                        }
                    if (index == 0) {
                        cellModifier = cellModifier.focusRequester(initialFocusRequester)
                    }

                    if (isLiveGrid) {
                        LiveBrowseCard(
                            card = card,
                            isChannel = view.collectionType == CHANNEL_GRID,
                            isFocused = isFocused,
                            imageUrl = cellImageUrl,
                            onClick = { onOpenDetail(card) },
                            modifier = cellModifier,
                            width = cellWidth,
                        )
                    } else if (card.itemType == CollectionFormatting.BOXSET_ITEM_TYPE) {
                        // docs/07 §Collection card: members load per visible cell, never blocking.
                        val members by remember(card.id) { viewModel.collectionPreview(card.id) }.collectAsState(initial = null)
                        LaunchedEffect(card.id) { viewModel.loadCollectionPreview(card.id) }
                        CollectionStackCard(
                            card = card,
                            members = members,
                            isFocused = isFocused,
                            imageUrl = cellImageUrl,
                            onClick = { onOpenDetail(card) },
                            modifier = cellModifier,
                            width = cellWidth,
                        )
                    } else {
                        PosterCard(
                            card = card,
                            isFocused = isFocused,
                            imageUrl = cellImageUrl,
                            onClick = { onOpenDetail(card) },
                            modifier = cellModifier,
                            width = cellWidth,
                        )
                    }
                }
            } }
        }

        val titleStyle = TextStyle(
            fontFamily = JellybeamTheme.Archivo,
            fontWeight = FontWeight.Bold,
            color = JellybeamTheme.Panna,
            fontSize = TvDesign.Title,
        )

        if (view.supportsSortFilter) {
            // docs/16 §4.4: a top-level Row, not a Column -- [IndexRail] sits beside the
            // title/summary/strip/grid Column rather than below the strip, so opening/closing it
            // never touches the rail's height. [headerHeight] is the rail's top padding, keeping
            // its labels level with the grid's first row on every strip state.
            Row(modifier = Modifier.fillMaxSize().padding(end = if (indexRailVisible) PAGE_MARGIN else 0.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    // The title and summary measure first; the readout can only use the remaining width.
                    Row(modifier = Modifier.fillMaxWidth().heightIn(min = SORTABLE_HEADER_HEIGHT).onSizeChanged { size ->
                        headerHeight = with(density) { size.height.toDp() }
                    }) {
                        Column(
                            modifier = Modifier.padding(
                                start = PAGE_MARGIN, end = TvDesign.RowItemGap, top = TvDesign.SafeVertical, bottom = TvDesign.RowGap,
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BasicText(
                                text = view.name,
                                style = titleStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LibrarySummaryLine(
                                counts = state.counts,
                                sort = state.sort,
                                filters = state.filters,
                                noun = view.gridNoun,
                            )
                        }
                        // Remembered so a focus step's recomposition doesn't rescan the grid.
                        val readout = remember(restedId, state.items, state.isLoading) { readoutCard(restedId, state.items, state.isLoading) }
                        LibraryReadout(
                            card = readout,
                            startInset = 0.dp,
                            modifier = Modifier.weight(1f).height(SORTABLE_HEADER_HEIGHT),
                        )
                    }

                    // docs/16 §4.2: both directions at 150ms.
                    AnimatedVisibility(
                        visible = stripOpen,
                        enter = expandVertically(animationSpec = tween(150)),
                        exit = shrinkVertically(animationSpec = tween(150)),
                    ) {
                        LibrarySortStrip(
                            view = view,
                            state = state,
                            viewModel = viewModel,
                            isTop = isTop,
                            activeSortChipRequester = activeSortChipRequester,
                            panel = panel,
                            onPanelChange = { panel = it },
                            onCloseStrip = closeStrip,
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) { posterGrid() }
                }
                if (indexRailVisible) {
                    IndexRail(
                        entries = railEntries,
                        railIndex = railIndex,
                        onRailIndexChange = { railIndex = it },
                        focusedIndex = { focusedIndex },
                        gridState = gridState,
                        viewModel = viewModel,
                        memory = memory,
                        railRequester = railRequester,
                        isTop = isTop,
                        originKey = railOriginKey,
                        columns = gridColumns,
                        modifier = Modifier.fillMaxHeight().padding(top = headerHeight + TvBrowseFocusClearance, bottom = TvDesign.SafeVertical),
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                BasicText(
                    text = view.name,
                    modifier = Modifier.padding(start = PAGE_MARGIN, end = PAGE_MARGIN, top = TvDesign.SafeVertical, bottom = TvDesign.RowGap),
                    style = titleStyle,
                )
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) { posterGrid() }
            }
        }
    }
}

/** Countries keep scenic artwork; channel poster renditions have a baked-in footer below the logo. */
@Composable
private fun LiveBrowseCard(
    card: Card,
    isChannel: Boolean,
    isFocused: Boolean,
    imageUrl: (String, ImageKind, String) -> String?,
    onClick: () -> Unit,
    modifier: Modifier,
    width: Dp,
) {
    val source = CardFormatting.posterArtSource(card)
    val aspect = renditionAspect(source)
    Column(
        modifier = modifier
            .width(width)
            .zIndex(if (isFocused) 1f else 0f)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ArtBox(width = width, height = width * (if (isChannel) 0.625f else 9f / 16f), isFocused = isFocused) {
            CardArtImage(
                source = source,
                imageUrl = imageUrl,
                itemName = "",
                contentAlpha = 1f,
                blurhash = card.blurhash,
                modifier = Modifier.matchParentSize().then(
                    if (isChannel && aspect > 1f) Modifier.layout { measurable, constraints ->
                        // Display the logo area of the source poster, avoiding its preprinted name below.
                        val posterHeight = (constraints.maxWidth * aspect).toInt().coerceAtLeast(constraints.maxHeight)
                        val poster = measurable.measure(Constraints.fixed(constraints.maxWidth, posterHeight))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            poster.place(0, ((constraints.maxHeight - posterHeight) * 0.26f).toInt())
                        }
                    } else Modifier,
                ),
            )
        }
        CardTitleText(card.name, if (isFocused) JellybeamTheme.Panna else JellybeamTheme.Panna2)
    }
}

/** docs/16 §4.1: the always-present summary line under the title -- count segment `Panna2`,
 * every other segment `Panna`, `│` separators in `Grigio`; see [GridSummaryFormat.segments].
 */
@Composable
private fun LibrarySummaryLine(counts: GridCounts, sort: GridSort, filters: GridFilters, noun: GridNoun, modifier: Modifier = Modifier) {
    val strings = rememberUiStrings()
    val clockLabel = rememberClockLabel()
    val segments = GridSummaryFormat.segments(strings, counts, sort, filters, noun, System.currentTimeMillis(), clockLabel)
    BasicText(
        text = buildAnnotatedString {
            segments.forEachIndexed { index, segment ->
                if (index > 0) withStyle(SpanStyle(color = JellybeamTheme.Grigio)) { append("   │   ") }
                withStyle(SpanStyle(color = if (index == 0) JellybeamTheme.Panna2 else JellybeamTheme.Panna)) { append(segment) }
            }
        },
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = archivo(JellybeamTheme.Panna2, TvDesign.Caption).copy(fontFamily = JellybeamTheme.MartianMono),
    )
}
