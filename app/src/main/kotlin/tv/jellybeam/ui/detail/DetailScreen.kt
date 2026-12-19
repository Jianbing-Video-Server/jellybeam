package tv.jellybeam.ui.detail

import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.memory.MemoryCache
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.launch
import tv.jellybeam.AppGraph
import tv.jellybeam.TvDesign
import tv.jellybeam.JellybeamTheme
import tv.jellybeam.ui.cards.rememberEdgeMarginBringIntoViewSpec
import tv.jellybeam.R
import tv.jellybeam.i18n.UiStrings
import tv.jellybeam.i18n.rememberUiStrings
import tv.jellybeam.i18n.uppercaseUi
import tv.jellybeam.perf.PerfLog
import tv.jellybeam.player.PlaybackActivity
import tv.jellybeam.ui.common.ActiveWhileTop
import tv.jellybeam.ui.common.GlyphIcon
import tv.jellybeam.ui.common.PILL_SHAPE
import tv.jellybeam.ui.common.Pill
import tv.jellybeam.ui.common.PillMetrics
import tv.jellybeam.ui.common.PlayGlyph
import tv.jellybeam.ui.common.openTrailer
import tv.jellybeam.ui.common.rememberMinuteClock
import tv.jellybeam.ui.common.tvControlLift
import tv.jellybeam.ui.common.tvPressTracker
import tv.jellybeam.ui.discover.DISCOVER_PAGE_MARGIN
import tv.jellybeam.ui.discover.DiscoverErrorMessage
import tv.jellybeam.ui.cards.WIDE_ART_ASPECT
import tv.jellybeam.ui.cards.SkeletonBlock
import tv.jellybeam.ui.cards.ArtSource
import tv.jellybeam.ui.cards.BACKDROP_PLACEHOLDER_DIM
import tv.jellybeam.ui.cards.CardArtImage
import tv.jellybeam.ui.cards.CardFormatting
import tv.jellybeam.ui.cards.POSTER_CELL_WIDTH
import tv.jellybeam.ui.cards.PosterCard
import tv.jellybeam.ui.cards.PreloadOnDwell
import tv.jellybeam.ui.cards.ShelfEntry
import tv.jellybeam.ui.cards.focusRing
import tv.jellybeam.ui.cards.rememberHeaderPageBringIntoViewSpec
import tv.jellybeam.ui.cards.rememberSkeletonPulseAlpha
import tv.jellybeam.ui.cards.rememberShelfBringIntoViewSpec
import tv.jellybeam.ui.focus.LocalFocusGate
import tv.jellybeam.ui.focus.FocusMemory
import tv.jellybeam.ui.focus.FocusRestorer
import tv.jellybeam.ui.focus.FocusTarget
import tv.jellybeam.ui.focus.RefreshRestoreOwner
import tv.jellybeam.ui.focus.rememberRefreshRestoreOwner
import tv.jellybeam.ui.focus.asFocusTarget
import tv.jellybeam.ui.focus.focusKey
import tv.jellybeam.ui.focus.latestBringIntoView
import tv.jellybeam.ui.focus.placeByKeys
import tv.jellybeam.ui.focus.LocalFocusSeat
import tv.jellybeam.ui.focus.restoreNow
import tv.jellybeam.ui.focus.restoreOnRefresh
import tv.jellybeam.ui.focus.rememberFocusMemory
import tv.jellybeam.ui.nav.LocalDrawerFocusCoordinator
import tv.jellybeam.ui.focus.requestFocusWithRetry
import tv.jellybeam.ui.theme.BackdropScrim
import tv.jellybeam.ui.theme.DETAIL_HORIZONTAL_SCRIM_STOPS
import tv.jellybeam.ui.theme.DETAIL_VERTICAL_SCRIM_STOPS
import uniffi.jellybeam_core.Card
import uniffi.jellybeam_core.ImageKind
import uniffi.jellybeam_core.ItemDetail
import uniffi.jellybeam_core.PersonInfo
import uniffi.jellybeam_core.SeasonStats
import uniffi.jellybeam_core.SeriesPlayTarget
import tv.jellybeam.ui.nav.OwnDrawerLeft

// Episode/Series/Movie detail screens: each item type gets its own purpose-built layout (the
// three per-type composables below) rather than one generic header+action-row+grid shape. What's
// shared -- pill buttons, the spec strip, cast rows, the Similar Titles rail -- lives in the
// composables below the three screens. Series' episode section is a horizontal per-season shelf
// (wrapped in [tv.jellybeam.ui.cards.rememberShelfBringIntoViewSpec]) rather than a grid; a plain
// `Modifier.verticalScroll` Column is the page's scroll container for Series/Movie.

private const val SERIES_ITEM_TYPE = "Series"
private const val EPISODE_ITEM_TYPE = "Episode"

/** §0's shared safe area, matching Home's own updated `PAGE_MARGIN`. */
internal val PAGE_MARGIN = TvDesign.PageInset

private val EPISODE_BACKDROP_HEIGHT = 350.dp
private val SERIES_BACKDROP_HEIGHT = 330.dp
private val MOVIE_BACKDROP_HEIGHT = 330.dp

// docs/23-detail-layout-rules.md Rule 1: hero poster figure (148x222, radius 4, 26dp gap).
private val HERO_POSTER_WIDTH = 148.dp
private val HERO_POSTER_HEIGHT = 222.dp
private val HERO_POSTER_RADIUS = TvDesign.CardRadius
private val HERO_POSTER_GAP = 26.dp

// docs/23-detail-layout-rules.md Rule 2: one title clamp shared by all three screens.
internal val DETAIL_TITLE_STYLE = TextStyle(
    fontFamily = JellybeamTheme.Archivo,
    fontWeight = FontWeight.Bold,
    color = JellybeamTheme.Panna,
    fontSize = TvDesign.Hero,
    lineHeight = 40.sp,
)

// docs/11 §Loading state: every style and metric a skeleton measures lives here, shared with the
// real text, so a region and its skeleton cannot drift apart.
internal val EYEBROW_STYLE = TextStyle(fontFamily = JellybeamTheme.Archivo, color = JellybeamTheme.Panna2, fontSize = TvDesign.Caption, fontWeight = FontWeight.Medium)
internal val DETAIL_META_LINE_STYLE = TextStyle(fontFamily = JellybeamTheme.Archivo, color = JellybeamTheme.Panna, fontSize = TvDesign.Body, fontWeight = FontWeight.Medium)
internal val GENRE_CHIP_STYLE = EYEBROW_STYLE.copy(color = JellybeamTheme.Panna)
internal val GENRE_CHIP_VPAD = 4.dp
internal val CREDITS_LABEL_STYLE = EYEBROW_STYLE
internal val CREDITS_NAMES_STYLE = GENRE_CHIP_STYLE.copy(fontWeight = FontWeight.Normal)
private val CREDITS_STUDIO_STYLE = EYEBROW_STYLE
internal val CREDITS_SEPARATOR_STYLE = EYEBROW_STYLE.copy(color = JellybeamTheme.Grigio)
/** The box-drawing bar (as rendered) the credits and spec rows join their cells with. */
internal const val BOX_SEPARATOR = " │ "
internal val SPEC_TEXT_STYLE = EYEBROW_STYLE
internal val SPEC_PILL_VPAD = 5.dp
private val SPEC_PILL_HPAD = 12.dp
/** Small-caps section label shared by the Cast header and the Seasons label. */
internal val CAST_HEADER_STYLE = TextStyle(fontFamily = JellybeamTheme.Archivo, fontWeight = FontWeight.SemiBold, color = JellybeamTheme.Panna, fontSize = TvDesign.Section)
internal val CAST_NAME_STYLE = GENRE_CHIP_STYLE.copy(textAlign = TextAlign.Center)
internal val CAST_ROLE_STYLE = EYEBROW_STYLE.copy(fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
internal val CAST_HEADER_GAP = 12.dp
internal val CAST_NAME_GAP = 8.dp
internal val CAST_ROLE_GAP = 2.dp
internal val SEASON_CHIP_STYLE = GENRE_CHIP_STYLE.copy(fontWeight = FontWeight.SemiBold)
internal val SEASON_CHIP_VPAD = 7.dp
internal val SEASON_ROW_GAP = 14.dp
internal val SEASON_CHIP_GAP = TvDesign.RowGap
internal val EPISODE_SHELF_GAP = TvDesign.RowItemGap
internal val DETAIL_SHELF_FOCUS_ROOM = 12.dp

/** The overview's own focus-stop key ([OverviewBlock]/[MoreStop]/[SynopsisPanel]'s shared
 * contract).
 */
internal const val OVERVIEW_MORE_KEY = "overview:more"

/** The series lists' Retry chip (docs/15 §5); gone once a read lands, so a restore falls past it. */
private const val LISTS_RETRY_KEY = "lists:retry"

// One pill spec for every Detail screen's action row, enforced via `widthIn(min = ...)`, never
// `fillMaxWidth()`/`weight()` (which would stretch every button uniformly).
// The transport CTA keeps a broader silhouette than the secondary controls, even when they have focus.
internal val ACTION_BUTTON_HEIGHT = 46.dp
internal val ACTION_BUTTON_MIN_WIDTH = 124.dp
internal val ACTION_BUTTON_HPADDING = 24.dp
private val SECONDARY_ACTION_HEIGHT = 36.dp

/** docs/19 §1.5: the panel's own entry/exit tween, and the page's matching reflow -- both share
 * this one duration.
 */
private const val PANEL_SLIDE_MS = 250

private val SECTION_TOP_GAP = TvDesign.SectionGap

// §D.2: one scrim recipe ([tv.jellybeam.ui.theme.DETAIL_HORIZONTAL_SCRIM_STOPS]/
// [tv.jellybeam.ui.theme.DETAIL_VERTICAL_SCRIM_STOPS], a Detail-only pair distinct from Home hero's
// own) for all three Detail screens, except Episode, which needs its own deeper vertical curve --
// see [EPISODE_VERTICAL_SCRIM_STOPS].

/**
 * §C.2: the Episode synopsis can sit as high as ~33% up the 350dp [EPISODE_BACKDROP_HEIGHT]
 * backdrop in the shortest-stack case, past where [tv.jellybeam.ui.theme.DEFAULT_VERTICAL_SCRIM_STOPS]
 * has already faded. This curve holds full opacity out to 40% up before fading to clear by 62%,
 * still leaving the upper ~38% (the eyebrow/title band) visibly lit.
 */
val EPISODE_VERTICAL_SCRIM_STOPS: List<Pair<Float, Float>> = listOf(
    0.00f to 1.00f,
    0.40f to 1.00f,
    0.62f to 0.00f,
)

/**
 * Dispatches to the purpose-built Episode/Series/Movie layout for [card]'s item type. Any other
 * type fails open onto the Movie layout, rendering what it can and omitting the rest.
 * [isTop] is [tv.jellybeam.MainActivity]'s retained-layer wiring, defaulting to "already top" for
 * callers (tests, previews) that construct this directly.
 */
@Composable
fun DetailScreen(
    card: Card,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean = true,
    /** Called once when the mirror drops this page's item while it is on screen (docs/07 §5). */
    onRemoved: () -> Unit = {},
    /** docs/28 §1: opens the lobby holding this item id from that resume position. */
    onWatchTogether: (String, Long) -> Unit = { _, _ -> },
) {
    val sources = rememberPhysicalSources(card, isTop)
    val physical = sources.selectedCard
    androidx.compose.runtime.key(physical.id) {
        PhysicalDetailScreen(
            physical, onOpenDetail, onOpenPerson, isTop, onRemoved, onWatchTogether,
            sources = sources,
        )
    }
}

@Composable
private fun PhysicalDetailScreen(
    card: Card,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean,
    onRemoved: () -> Unit,
    onWatchTogether: (String, Long) -> Unit,
    sources: PhysicalSources,
    viewModel: DetailViewModel = viewModel(
        key = "detail-${card.id}",
        factory = DetailViewModelFactory(AppGraph.gateway, card, AppGraph.strings, LocalContext.current.applicationContext),
    ),
) {
    val focusGate = LocalFocusGate.current
    // Read only through [slice]s here and whole in [DetailPage], so a data arrival recomposes the
    // per-type page that draws it rather than this scope and the panel.
    val ui = viewModel.state.collectAsState()
    val itemRemoved by ui.slice { it.itemRemoved }
    val menu by ui.slice { it.menu }
    val pendingPlayback by ui.slice { it.pendingPlayback }
    val pendingSeriesNavigation by ui.slice { it.pendingSeriesNavigation }
    val pendingTrailerUrl by ui.slice { it.pendingTrailerUrl }
    val pendingWatchTogether by ui.slice { it.pendingWatchTogether }
    val toast by ui.slice { it.toast }
    // docs/19 §3.4: one [FocusMemory] shared by whichever per-type screen is active, hoisted here
    // so the panel (rendered once, beside [DetailPage]) and the door capture/restore focus by the
    // same key regardless of item type.
    val memory = rememberFocusMemory(card.id)

    // docs/10-perf-logging.md `detail.firstDraw`: one-shot per push, the first pre-draw of this
    // screen's content -- keyed on card.id so a fresh push (new composition) re-arms and a
    // still-loading recomposition of the same card never re-fires it.
    val detailLocalView = LocalView.current
    DisposableEffect(card.id, detailLocalView) {
        if (!PerfLog.enabled) return@DisposableEffect onDispose {}
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                detailLocalView.viewTreeObserver.removeOnPreDrawListener(this)
                PerfLog.markDetailPhase("detail.firstDraw")
                return true
            }
        }
        detailLocalView.viewTreeObserver.addOnPreDrawListener(listener)
        onDispose { detailLocalView.viewTreeObserver.removeOnPreDrawListener(listener) }
    }

    ActiveWhileTop(isTop, viewModel::setActive)

    // docs/07 §5: a title the mirror dropped has nothing left to show; leave once, when this page
    // is the one on screen (a retained page below leaves when it becomes top).
    LaunchedEffect(itemRemoved, isTop) {
        if (itemRemoved && isTop) onRemoved()
    }

    // §1.4: Play*/Go to series rows close the panel and hand back a one-shot target for this
    // screen to launch, since the ViewModel holds no Context.
    // docs/19 §1.5/§3.4: the panel slides rather than vanishing, so [composedMenu] lags one step
    // behind [menu] going `null`, staying composed until [panelOffsetX]'s exit animation
    // finishes and its `finishedListener` drops it.
    var composedMenu by remember(card.id) { mutableStateOf<MenuUiState?>(null) }
    LaunchedEffect(menu) {
        if (menu != null) composedMenu = menu
    }
    // docs/15 §4: the panel's close always returns focus to the door by key. Keyed on
    // [composedMenu] (not [menu]) so this fires once the panel has actually left
    // composition, not the instant the ViewModel clears state while the exit animation slides.
    var menuWasOpen by remember(card.id) { mutableStateOf(false) }
    // A row that leaves this page (Go to series, any Playback row) drops the panel at once instead
    // of sliding it out, so the still-composed panel's focus trap doesn't outlive the push. No
    // door restore either: this page is about to stop being top.
    fun dropPanelForNavigation() {
        menuWasOpen = false
        composedMenu = null
    }
    val context = LocalContext.current
    LaunchedEffect(pendingPlayback) {
        pendingPlayback?.let { pending ->
            dropPanelForNavigation()
            PerfLog.markStartup("playback.click")
            if (pending.targetId == card.id && sources.blockedLabel != null) {
                Toast.makeText(context, sources.blockedLabel, Toast.LENGTH_SHORT).show()
            } else {
                PlaybackActivity.launch(pending.targetId, startFromBeginning = pending.startFromBeginning)
            }
            viewModel.consumePendingPlayback()
        }
    }
    LaunchedEffect(pendingSeriesNavigation) {
        pendingSeriesNavigation?.let { series ->
            dropPanelForNavigation()
            onOpenDetail(series)
            viewModel.consumePendingSeriesNavigation()
        }
    }
    // docs/19 §1.3: a remote trailer opens in the system's player; the panel drops at once, as for any row that leaves the page.
    LaunchedEffect(pendingTrailerUrl) {
        pendingTrailerUrl?.let { url ->
            dropPanelForNavigation()
            if (!openTrailer(context, url)) Toast.makeText(context, R.string.trailer_unavailable, Toast.LENGTH_SHORT).show()
            viewModel.consumePendingTrailer()
        }
    }
    LaunchedEffect(pendingWatchTogether) {
        pendingWatchTogether?.let { pending ->
            dropPanelForNavigation()
            if (pending.targetId == card.id && sources.blockedLabel != null) {
                Toast.makeText(context, sources.blockedLabel, Toast.LENGTH_SHORT).show()
            } else {
                onWatchTogether(pending.targetId, pending.resumeTicks)
            }
            viewModel.consumePendingWatchTogether()
        }
    }

    val menuOpen = menu != null
    val panelOffsetX by animateDpAsState(
        targetValue = if (menuOpen) 0.dp else PANEL_WIDTH,
        animationSpec = tween(PANEL_SLIDE_MS, easing = FastOutSlowInEasing),
        label = "panel-offset",
        finishedListener = { end -> if (!menuOpen && end == PANEL_WIDTH) composedMenu = null },
    )
    // The page's own reflow (§1.5): the content column's end inset grows in lockstep with the
    // panel's entry, shrinks back as it leaves.
    val contentEndInset by animateDpAsState(
        targetValue = if (menuOpen) PANEL_WIDTH else 0.dp,
        animationSpec = tween(PANEL_SLIDE_MS, easing = FastOutSlowInEasing),
        label = "content-end-inset",
    )
    // docs/19 §1.5 FIX D: real content width (screen width minus the panel's current reflow),
    // threaded down alongside [contentEndInset] so below-fold LazyRows slice to whole cards -- see
    // [rememberCardWindow].
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val screenWidthDp = with(LocalDensity.current) { windowWidthPx.toDp() }
    val contentWidth = screenWidthDp - contentEndInset

    // docs/19 §1.5: Left closes the panel; the nav drawer's "focus can't move left" open gesture
    // is always true inside the panel's focus trap, so it stands down while the panel is composed.
    OwnDrawerLeft(composedMenu != null)
    LaunchedEffect(composedMenu) {
        if (composedMenu != null) {
            menuWasOpen = true
        } else if (menuWasOpen) {
            menuWasOpen = false
            if (isTop) memory.placeByKeys(listOf(MENU_DOOR_KEY), focusGate)
            // docs/15 §4: placing the door by key (not through `restoreNow`, which clears it
            // itself) left `invokerKey` set, so a later return landed on the door instead of the
            // card last browsed.
            memory.clearInvoker()
        }
    }

    // docs/19 §1, docs/31 §4.5: the Menu key toggles the panel the door opens, so a remote's
    // ToggleContextMenu (sent as this key) reaches it; consumed on both halves so a hold acts once.
    val menuKey = Modifier.onKeyEvent { event ->
        if (event.key != Key.Menu) return@onKeyEvent false
        if (event.type == KeyEventType.KeyUp) {
            if (menu == null) {
                memory.captureInvoker()
                viewModel.openMenu(allowPlayback = sources.blockedLabel == null)
            } else {
                viewModel.closeMenu()
            }
        }
        true
    }
    Box(modifier = Modifier.fillMaxSize().then(menuKey)) {
        // The action panel is a sibling of the per-type body, not a descendant, so a body's root
        // `onFocusChanged` reports `hasFocus = false` while the panel holds focus even though
        // focus is legitimately still on this page. [panelOpen] spans the panel's whole composed
        // lifetime (not just [menuOpen]'s target state) so each body's refresh guard can gate on
        // it.
        val panelOpen = menu != null || composedMenu != null
        DetailPage(ui, card.itemType, viewModel, onOpenDetail, onOpenPerson, isTop, memory, contentEndInset, contentWidth, panelOpen, sources)

        // The live model while open, the last-known one while the panel is still sliding out.
        (menu ?: composedMenu)?.let { shown ->
            val itemName by ui.slice { it.card.name }
            val collections by ui.slice { it.collections }
            val memberOfCollections by ui.slice { it.memberOfCollections }
            val extras by ui.slice { it.extras }
            val confirm by ui.slice { it.confirm }
            DetailActionPanel(
                menu = shown,
                itemName = itemName,
                collections = collections,
                memberOfCollections = memberOfCollections,
                extras = extras,
                strings = AppGraph.strings,
                confirm = confirm,
                offsetX = { panelOffsetX },
                isTop = isTop,
                onRunAction = viewModel::runAction,
                onEnterCollections = viewModel::enterCollections,
                onSelectCollection = viewModel::selectCollection,
                onBackFromCollections = viewModel::backFromCollections,
                onSelectExtra = viewModel::selectExtra,
                onBackFromExtras = viewModel::backFromExtras,
                onConfirmBulkMark = viewModel::confirmBulkMark,
                onDismissConfirm = viewModel::dismissConfirm,
                onClose = viewModel::closeMenu,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        toast?.let { text ->
            Box(modifier = Modifier.align(Alignment.BottomStart).padding(start = PAGE_MARGIN, bottom = 24.dp)) {
                DetailMenuToast(text = text)
            }
        }
    }
}

/** One [DetailUiState] field as its own state: a reader recomposes when that field changes, not on every write. */
@Composable
private fun <T> State<DetailUiState>.slice(select: (DetailUiState) -> T): State<T> =
    remember(this) { derivedStateOf(structuralEqualityPolicy()) { select(value) } }

/**
 * The only scope that reads every [DetailUiState] write: it hands each per-type page just the
 * fields it draws, so a write none of them uses (menu, toast, a field of another type) skips the
 * page. [card] is the live mirror card, so header UI tracks playback; [itemType] is the nav
 * card's, which never changes.
 */
@Composable
private fun DetailPage(
    ui: State<DetailUiState>,
    itemType: String,
    viewModel: DetailViewModel,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean,
    memory: FocusMemory,
    contentEndInset: Dp,
    contentWidth: Dp,
    panelOpen: Boolean,
    sources: PhysicalSources,
) {
    val state = ui.value
    when (itemType) {
        EPISODE_ITEM_TYPE -> EpisodeDetailScreen(
            card = state.card,
            detail = state.itemDetail,
            itemDetailLoaded = state.itemDetailLoaded,
            nextEpisode = state.nextEpisode,
            nextEpisodeLoaded = state.nextEpisodeLoaded,
            viewModel = viewModel,
            onOpenDetail = onOpenDetail,
            onOpenPerson = onOpenPerson,
            isTop = isTop,
            memory = memory,
            contentEndInset = contentEndInset,
            contentWidth = contentWidth,
            panelOpen = panelOpen,
            sources = sources,
        )
        SERIES_ITEM_TYPE -> {
            // docs/09 `show_virtual_episodes`: the one display list, rebuilt only when its inputs change.
            val episodes = remember(state.seasonEpisodes, state.showVirtualEpisodes) {
                DetailFormatting.visibleEpisodes(state.seasonEpisodes, state.showVirtualEpisodes)
            }
            SeriesDetailScreen(
                card = state.card,
                detail = state.itemDetail,
                itemDetailLoaded = state.itemDetailLoaded,
                libraryName = state.libraryName,
                libraryNameLoaded = state.libraryNameLoaded,
                seasons = state.seasons,
                seasonsSettled = state.seasonsSettled,
                selectedSeasonId = state.selectedSeasonId,
                shelfEnterable = episodeShelfEnterable(state.requestedSeasonId, state.selectedSeasonId),
                episodes = episodes,
                seasonStats = state.seasonStats,
                showVirtualEpisodes = state.showVirtualEpisodes == true,
                seriesPlay = state.seriesPlay,
                primaryHasSources = state.primaryHasSources,
                summarySettled = state.summarySettled,
                listError = state.listError,
                similar = state.similar,
                similarLoaded = state.similarLoaded,
                viewModel = viewModel,
                onOpenDetail = onOpenDetail,
                onOpenPerson = onOpenPerson,
                isTop = isTop,
                memory = memory,
                contentEndInset = contentEndInset,
                contentWidth = contentWidth,
                panelOpen = panelOpen,
            )
        }
        CollectionFormatting.BOXSET_ITEM_TYPE -> CollectionDetailScreen(
            card = state.card,
            members = state.members,
            membersSettled = state.membersSettled,
            memberSeasonCounts = state.memberSeasonCounts,
            play = state.collectionPlay,
            viewModel = viewModel,
            onOpenDetail = onOpenDetail,
            isTop = isTop,
            memory = memory,
            contentEndInset = contentEndInset,
            contentWidth = contentWidth,
            panelOpen = panelOpen,
        )
        else -> MovieDetailScreen(
            card = state.card,
            detail = state.itemDetail,
            itemDetailLoaded = state.itemDetailLoaded,
            libraryName = state.libraryName,
            libraryNameLoaded = state.libraryNameLoaded,
            similar = state.similar,
            similarLoaded = state.similarLoaded,
            showTrailer = state.pillTrailer != null,
            viewModel = viewModel,
            onOpenDetail = onOpenDetail,
            onOpenPerson = onOpenPerson,
            isTop = isTop,
            memory = memory,
            contentEndInset = contentEndInset,
            contentWidth = contentWidth,
            panelOpen = panelOpen,
            sources = sources,
        )
    }
}

// EPISODE (spec §2)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeDetailScreen(
    card: Card,
    detail: ItemDetail?,
    itemDetailLoaded: Boolean,
    nextEpisode: Card?,
    nextEpisodeLoaded: Boolean,
    viewModel: DetailViewModel,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean,
    memory: FocusMemory,
    contentEndInset: Dp,
    contentWidth: Dp,
    panelOpen: Boolean,
    sources: PhysicalSources,
) {
    val focusGate = LocalFocusGate.current
    // docs/19 §1.5 FIX D: whole-cards-only windowing is only active while the panel is open.
    val cardWindowActive = contentEndInset > 0.dp
    val strings = rememberUiStrings()
    // Keyed on the whole live [card], not its id: a refreshed Card must recompute rather than show
    // a stale value (docs/07-home-browse-behavior.md §1).
    val primaryAction = remember(strings, card, sources.blockedLabel) {
        if (sources.blockedLabel != null) DetailFormatting.PrimaryAction.Unavailable(strings.get(sources.blockedLabel))
        else DetailFormatting.resolvePrimaryAction(strings, card, null)
    }
    val hasResume = primaryAction is DetailFormatting.PrimaryAction.Playable && primaryAction.hasProgress
    val eyebrow = DetailFormatting.episodeEyebrow(strings, card.seriesName, card.parentIndexNumber, card.indexNumber)
    val metaItems = DetailFormatting.episodeHeaderItems(strings, card.productionYear, card.runtimeTicks, detail?.officialRating, detail?.genres.orEmpty())
    // docs/17-mini-player.md §6: [card] is the live mirror card, so a resume/watched flip landing
    // after a PiP dismissal is reflected here; not `remember`ed at all.
    val remainingLabel = CardFormatting.remainingLabel(strings, card.runtimeTicks, card.positionTicks)
    val resumeFraction = CardFormatting.watchProgress(card)
    val castMembers = remember(detail) { DetailFormatting.castMembers(detail?.people.orEmpty()) }
    // docs/15 §5: the cast row's LazyRow is the only lazy list here, so [memory]'s scrollTo only
    // ever has one list to search; an unmatched key is a miss per [FocusMemory.scrollTo]'s
    // contract.
    val castListState = remember(card.id) { LazyListState() }
    SideEffect {
        memory.scrollTo = { key ->
            val personId = key.removePrefix("person:")
            val index = if (personId != key) castMembers.indexOfFirst { it.id == personId } else -1
            if (index >= 0) {
                castListState.scrollToItem(index)
                true
            } else {
                false
            }
        }
    }
    // docs/23-detail-layout-rules.md Rule 2's full-synopsis panel.
    var synopsisOpen by remember(card.id) { mutableStateOf(false) }
    val synopsisScope = rememberCoroutineScope()
    var sourceDetailsOpen by remember(card.id) { mutableStateOf(false) }
    // docs/11 §Loading state: the lower band is present while either of its cells is loading or
    // has content, decided from region states (not raw data) so Up Next never shifts when the
    // spec strip arrives.
    val specFields = remember(strings, detail) { DetailFormatting.specCapsuleFields(strings, detail) }
    val specShow = regionShow(itemDetailLoaded, specFields.isNotEmpty())
    val upNextShow = regionShow(nextEpisodeLoaded, nextEpisode != null)
    val castShow = regionShow(itemDetailLoaded, castMembers.isNotEmpty())

    // Both of this screen's possible seed targets resolve straight from [card], no async fetch
    // gate, so [seedTarget] is stable from the first composition. The door renders unconditionally
    // (docs/19), so `hasSecondary` is always true and [DetailFormatting.FocusSeedTarget.NONE] can't
    // happen here; [resolveFocusSeedTarget] stays in place so wiring matches Series/Movie's shape.
    val hasPrimaryAction = DetailFormatting.primaryTakesFocus(primaryAction)
    val seedTarget = remember(card.id, hasPrimaryAction) {
        DetailFormatting.resolveFocusSeedTarget(hasPrimaryAction, hasSecondary = true)
    }

    val initialFocusRequester = remember(card.id) { FocusRequester() }
    val doorFocusRequester = remember(card.id) { FocusRequester() }
    // Hoisted so [FocusRestorer] and the refresh guard below share one fallback.
    val episodeFallback: () -> FocusTarget? = {
        (if (seedTarget == DetailFormatting.FocusSeedTarget.PRIMARY) initialFocusRequester else doorFocusRequester).asFocusTarget()
    }
    // docs/15 §5: one shared restore mechanism; the door always renders, so this screen always has
    // something focusable.
    FocusRestorer(
        memory = memory,
        isTop = isTop,
        ready = sourceFocusReady(sources),
        fallback = episodeFallback,
        tag = "detail-episode",
    )

    // REFRESH-STEALS-FOCUS guard (docs/15 §3): a live mirror refresh can replace
    // [card]/[detail]/[nextEpisode] with fresh values that no longer contain the
    // focused element's key (a cast member drops off, or the Up Next target disappears) -- both
    // are keyed lazy lists, so Compose disposes the focused node with nothing re-placing it. One
    // `withFrameNanos` lets Compose apply the new values (and clear focus, if it's going to)
    // before reading [episodeHasFocus]; only a refresh that actually left focus nowhere restores.
    // [panelOpen] is checked explicitly since the action panel is a sibling, not a descendant, so
    // it never shows up in [episodeHasFocus] and never touches [FocusMemory.frozen] itself.
    val lifecycleOwner = LocalLifecycleOwner.current
    var episodeHasFocus by remember(card.id) { mutableStateOf(false) }
    // docs/10-perf-logging.md `detail.focus`: one-shot per push, the moment initial focus lands.
    val episodeFocusMarked = remember(card.id) { booleanArrayOf(false) }
    // [RefreshRestoreOwner] owns the refresh guard's `restoreNow` coroutine;
    // [restoreOnRefresh] wires the shared guard. Cancelled wherever this body stops owning
    // focus: losing `isTop`, the action panel opening, losing RESUMED, or the drawer opening.
    val refreshOwner = rememberRefreshRestoreOwner(isTop)
    // docs/15 §3: focus on the music bar or the drawer is still held; a refresh never takes it back.
    val seat = LocalFocusSeat.current
    // The live top state every ownership hook below reads (`rememberUpdatedState`, never the
    // captured `isTop` param).
    val latestIsTop by rememberUpdatedState(isTop)
    LaunchedEffect(panelOpen) {
        // The panel holds focus outside the page; its close needs no release (docs/15 §5).
        if (panelOpen) refreshOwner.ownershipLost()
    }
    // Block refresh behind the drawer and restore the exact control on return.
    var drawerOpen by remember(card.id) { mutableStateOf(false) }
    var returningFromDrawer by remember(card.id) { mutableStateOf(false) }
    val drawerFocusCoordinator = LocalDrawerFocusCoordinator.current
    if (drawerFocusCoordinator != null) {
        // `SideEffect`, not `remember`, so these closures always see the current recomposition's
        // state.
        SideEffect {
            drawerFocusCoordinator.onDrawerOpened = {
                returningFromDrawer = false
                drawerOpen = true
                refreshOwner.ownershipLost()
            }
            drawerFocusCoordinator.onDrawerClosed = { navigatingAway ->
                drawerOpen = false
                returningFromDrawer = !navigatingAway
                returningFromDrawer
            }
        }
    }
    LaunchedEffect(returningFromDrawer, isTop, panelOpen) {
        if (returningFromDrawer && isTop && !panelOpen) {
            memory.restoreNow(focusGate, fallback = episodeFallback, tag = "detail-episode-drawer")
            returningFromDrawer = false
        }
    }
    // [latestPanelOpen] is read (`rememberUpdatedState`) instead of the `panelOpen` param
    // directly, so a panel-open landing mid-`frame` can't be outrun by a stale eligibility read.
    val latestPanelOpen by rememberUpdatedState(panelOpen)
    LaunchedEffect(card, detail, nextEpisode, hasPrimaryAction, sources.choices) {
        refreshOwner.restoreOnRefresh(
            scope = synopsisScope,
            memory = memory,
            lifecycle = lifecycleOwner.lifecycle,
            seat = seat,
            isTop = { latestIsTop },
            screenHasFocus = { episodeHasFocus },
            blocked = { latestPanelOpen || drawerOpen },
            restore = {
                memory.restoreNow(focusGate, fallback = episodeFallback, tag = "detail-episode-refresh")
            },
        )
    }

    // Provided at the scrolling container itself; see [rememberHeaderPageBringIntoViewSpec].
    val episodeScrollState = rememberScrollState()
    var episodeHeaderBottomPx by remember(card.id) { mutableFloatStateOf(Float.NaN) }

    @OptIn(ExperimentalFoundationApi::class)
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides rememberHeaderPageBringIntoViewSpec(episodeScrollState) { episodeHeaderBottomPx },
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // REFRESH-STEALS-FOCUS FIX: tracks [episodeHasFocus] for the
            // refresh guard above. Wraps the scrolling Column below AND the
            // full-synopsis panel (a nested surface, not a sibling like the
            // action panel), so a synopsis-open window already reads as
            // "focus is here" with no extra flag needed.
            .onFocusChanged {
                episodeHasFocus = it.hasFocus
                markDetailFocusOnce(episodeFocusMarked, it)
            },
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JellybeamTheme.Notte)
            .verticalScroll(episodeScrollState)
            .latestBringIntoView(episodeScrollState),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Computed inline, not remembered, so a refreshed Card recomputes instead of staying
            // stale.
            val artSource = CardFormatting.backdropArtSource(card)
            DetailBackdropImage(card = card, artSource = artSource, height = EPISODE_BACKDROP_HEIGHT)
            BackdropScrim(
                modifier = Modifier.fillMaxWidth().height(EPISODE_BACKDROP_HEIGHT),
                textColumnSide = Alignment.Start,
                horizontalStops = DETAIL_HORIZONTAL_SCRIM_STOPS,
                verticalStops = EPISODE_VERTICAL_SCRIM_STOPS,
            )

            // This whole screen is one top-anchored, flowed Column (text block -> lower band ->
            // cast row) so no section's position is ever hardcoded to a screen y that could drift
            // out of sync with content above it and overlap.
            val showLowerBand = lowerBandPresent(specShow, upNextShow)

            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = DETAIL_CONTENT_TOP)
                    .fillMaxWidth()
                    // docs/19 §1.5: the page's reflow while the panel is open -- content only,
                    // never the backdrop/scrim.
                    .padding(end = contentEndInset),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = PAGE_MARGIN).width(510.dp),
                    verticalArrangement = Arrangement.spacedBy(EPISODE_TEXT_GAP),
                ) {
                    eyebrow?.let { EyebrowText(it) }
                    BasicText(
                        text = card.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = DETAIL_TITLE_STYLE,
                    )
                    RegionReveal(
                        show = regionShow(itemDetailLoaded, metaItems.isNotEmpty()),
                        skeleton = { MetaLineSkeleton() },
                        content = {
                            // docs/19 §1.5 FIX B: drops whole trailing items as the panel reflow
                            // narrows this 510dp column.
                            ItemBoundaryLine(
                                items = metaItems,
                                separator = DetailFormatting.META_SEPARATOR,
                                style = DETAIL_META_LINE_STYLE,
                            )
                        },
                    )
                    if (hasResume && resumeFraction != null) {
                        ResumeProgressRow(fraction = resumeFraction, remainingLabel = remainingLabel)
                    }
                    // The button row closes the header for [rememberHeaderPageBringIntoViewSpec].
                    // No extra margin: [EPISODE_TEXT_GAP] already clears the ring outset.
                    Box(
                        modifier = Modifier.onGloballyPositioned {
                            episodeHeaderBottomPx = it.boundsInRoot().bottom + episodeScrollState.value
                        },
                    ) {
                        EpisodeActionRow(
                            card = card,
                            action = primaryAction,
                            seedTarget = seedTarget,
                            focusRequester = initialFocusRequester,
                            doorFocusRequester = doorFocusRequester,
                            memory = memory,
                            onOpenMenu = { memory.captureInvoker(); viewModel.openMenu(allowPlayback = sources.blockedLabel == null) },
                        )
                    }
                    OverviewBlock(
                        text = DetailFormatting.overview(card, detail),
                        color = JellybeamTheme.Panna,
                        memory = memory,
                        moreKey = OVERVIEW_MORE_KEY,
                        onMore = { synopsisOpen = true },
                    )
                    CreditsRegion(strings, itemDetailLoaded, detail?.directors, detail?.writers, emptyList())
                    SourceRow(sources, memory, onOpenDetails = { sourceDetailsOpen = true })
                }

                if (showLowerBand) {
                    Box(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = PAGE_MARGIN, end = PAGE_MARGIN),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopStart) {
                            RegionReveal(
                                show = specShow,
                                skeleton = { SpecStripSkeleton() },
                                content = { SpecStripRow(fields = specFields) },
                            )
                        }
                        RegionReveal(
                            show = upNextShow,
                            skeleton = { UpNextSkeleton() },
                            content = {
                                nextEpisode?.let { next ->
                                    UpNextPanel(nextEpisode = next, onClick = { onOpenDetail(next) }, memory = memory)
                                }
                            },
                        )
                    }
                }

                // docs/23-detail-layout-rules.md Rule 1: sections flow, the page scrolls,
                // nothing can overlap.
                RegionReveal(
                    show = castShow,
                    skeleton = {
                        Column {
                            Box(modifier = Modifier.height(12.dp))
                            CastRowSkeleton(showHeader = false, showRole = false, contentWidth = contentWidth)
                        }
                    },
                    content = {
                        Column {
                            Box(modifier = Modifier.height(12.dp))
                            CastRow(
                                members = castMembers,
                                onOpenPerson = onOpenPerson,
                                memory = memory,
                                listState = castListState,
                                showRole = false,
                                showHeader = false,
                                contentWidth = contentWidth,
                                active = cardWindowActive,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    },
                )
            }
        }

        Box(modifier = Modifier.height(32.dp))
    }
    if (synopsisOpen) {
        SynopsisPanel(
            title = card.name,
            overview = DetailFormatting.overview(card, detail).orEmpty(),
            open = synopsisOpen,
            onClose = {
                synopsisOpen = false
                synopsisScope.launch { memory.placeByKeys(listOf(OVERVIEW_MORE_KEY), focusGate) }
            },
            isTop = isTop,
        )
    } else if (sourceDetailsOpen) {
        SourceDetailsSheet(card.id, isTop) {
            sourceDetailsOpen = false
            synopsisScope.launch { memory.placeByKeys(listOf(SOURCE_DETAILS_KEY), focusGate) }
        }
    }
    }
    }
}

// The Episode text column's gap (Movie/Series use 11dp; this page has two more rows to fit).
private val EPISODE_TEXT_GAP = 8.dp

/**
 * §2 item 3's Episode button row, docs/19 rules 1-2: Resume/Play, then the `···` door at position
 * two. The door renders unconditionally, even with no primary action, so this row is never empty.
 * [focusRequester] seeds the primary pill when [seedTarget] is PRIMARY; [doorFocusRequester] seeds
 * the door otherwise.
 */
@Composable
private fun EpisodeActionRow(
    card: Card,
    action: DetailFormatting.PrimaryAction,
    seedTarget: DetailFormatting.FocusSeedTarget,
    focusRequester: FocusRequester,
    doorFocusRequester: FocusRequester,
    memory: FocusMemory,
    onOpenMenu: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(TvDesign.RowGap),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (action != DetailFormatting.PrimaryAction.None) {
            val label = when (action) {
                is DetailFormatting.PrimaryAction.Playable -> action.label
                is DetailFormatting.PrimaryAction.Unavailable -> action.label
                DetailFormatting.PrimaryAction.None -> ""
            }
            PrimaryPillButton(
                label = label,
                enabled = action is DetailFormatting.PrimaryAction.Playable,
                onClick = {
                    if (action is DetailFormatting.PrimaryAction.Playable) {
                        PerfLog.markStartup("playback.click")
                        PlaybackActivity.launch(action.targetId)
                    }
                },
                memory = memory,
                key = "action:primary",
                focusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.PRIMARY) focusRequester else null,
                preloadItemId = (action as? DetailFormatting.PrimaryAction.Playable)?.targetId,
            )
        }
        MenuDoorPill(
            onOpen = onOpenMenu,
            memory = memory,
            focusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.SECONDARY) doorFocusRequester else null,
        )
    }
}

// Shrunk from 122x69dp now that the panel flows in the lower band rather than floating over the
// backdrop.
internal val UP_NEXT_THUMB_WIDTH = 96.dp
internal val UP_NEXT_THUMB_HEIGHT = 54.dp
internal val UP_NEXT_PANEL_PADDING = 14.dp
internal val UP_NEXT_THUMB_TITLE_GAP = 11.dp
internal val UP_NEXT_PANEL_WIDTH = 310.dp
internal val UP_NEXT_PANEL_SHAPE = RoundedCornerShape(TvDesign.CardRadius)
internal val UP_NEXT_LABEL_GAP = 10.dp
internal val UP_NEXT_TITLE_META_GAP = 4.dp
internal val UP_NEXT_THUMB_RADIUS = TvDesign.ControlRadius
internal val UP_NEXT_LABEL_STYLE = EYEBROW_STYLE
internal val UP_NEXT_TITLE_STYLE = DETAIL_META_LINE_STYLE.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
internal val UP_NEXT_META_STYLE = EYEBROW_STYLE.copy(fontWeight = FontWeight.Normal)

/**
 * §C.1: "UP NEXT" label, then one row of (thumb, 11dp gap, title-over-meta column) -- no
 * fixed height anywhere, so the panel hugs exactly what it draws. It's the right cell of
 * [EpisodeDetailScreen]'s lower-band Row, not a screen-relative overlay.
 */
@Composable
private fun UpNextPanel(nextEpisode: Card, onClick: () -> Unit, memory: FocusMemory, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    // Computed inline, not remembered, so a refreshed nextEpisode recomputes instead of staying
    // stale.
    val artSource = CardFormatting.railArtSource(nextEpisode)
    val metaLine = DetailFormatting.runtimeAndDateLine(rememberUiStrings(), nextEpisode.runtimeTicks, nextEpisode.premiereDate)
    val density = LocalDensity.current
    val thumbImageWidth = remember(density) {
        CardFormatting.bucketedImageWidth(with(density) { UP_NEXT_THUMB_WIDTH.roundToPx() })
    }
    val thumbImageUrl = remember(thumbImageWidth) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, thumbImageWidth) }
    }

    Column(
        modifier = modifier
            .focusKey(memory, "up-next")
            .width(UP_NEXT_PANEL_WIDTH)
            .tvControlLift(isFocused, UP_NEXT_PANEL_SHAPE)
            .focusRing(isFocused = isFocused, cornerRadius = TvDesign.CardRadius, color = TvDesign.FocusRingColor)
            .background(if (isFocused) JellybeamTheme.GlassSelected else JellybeamTheme.GlassSurface, UP_NEXT_PANEL_SHAPE)
            .border(1.dp, JellybeamTheme.GlassBorder, UP_NEXT_PANEL_SHAPE)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(UP_NEXT_PANEL_PADDING),
        verticalArrangement = Arrangement.spacedBy(UP_NEXT_LABEL_GAP),
    ) {
        BasicText(
            text = stringResource(R.string.detail_up_next),
            style = UP_NEXT_LABEL_STYLE,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(UP_NEXT_THUMB_TITLE_GAP)) {
            Box(
                modifier = Modifier
                    .size(UP_NEXT_THUMB_WIDTH, UP_NEXT_THUMB_HEIGHT)
                    .clip(RoundedCornerShape(UP_NEXT_THUMB_RADIUS))
                    .background(JellybeamTheme.SurfaceRaised),
            ) {
                CardArtImage(
                    source = artSource,
                    imageUrl = thumbImageUrl,
                    itemName = nextEpisode.name,
                    contentAlpha = 1f,
                    blurhash = nextEpisode.blurhash,
                    modifier = Modifier.fillMaxSize(),
                    aspect = WIDE_ART_ASPECT,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UP_NEXT_TITLE_META_GAP)) {
                BasicText(
                    text = nextEpisode.name,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                    style = UP_NEXT_TITLE_STYLE,
                )
                metaLine?.let {
                    BasicText(text = it, style = UP_NEXT_META_STYLE)
                }
            }
        }
    }
}

// SERIES (spec §3)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeriesDetailScreen(
    card: Card,
    detail: ItemDetail?,
    itemDetailLoaded: Boolean,
    libraryName: String?,
    libraryNameLoaded: Boolean,
    /** Already index-number sorted; Specials (index 0) sorts first, matching the chip row. */
    seasons: List<Card>,
    seasonsSettled: Boolean,
    selectedSeasonId: String?,
    /** docs/15 §5: false while a season switch reads, so focus stays on the chip. */
    shelfEnterable: Boolean,
    episodes: List<Card>,
    seasonStats: List<SeasonStats>,
    showVirtualEpisodes: Boolean,
    seriesPlay: SeriesPlayTarget?,
    primaryHasSources: Boolean,
    summarySettled: Boolean,
    listError: Boolean,
    similar: List<Card>,
    similarLoaded: Boolean,
    viewModel: DetailViewModel,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean,
    memory: FocusMemory,
    contentEndInset: Dp,
    contentWidth: Dp,
    panelOpen: Boolean,
) {
    val focusGate = LocalFocusGate.current
    // docs/19 §1.5 FIX D: whole-cards-only windowing is only active while the panel is open.
    val cardWindowActive = contentEndInset > 0.dp
    val selectedSeason = remember(seasons, selectedSeasonId) { seasons.firstOrNull { it.id == selectedSeasonId } }
    val strings = rememberUiStrings()
    val primaryAction = remember(strings, card, seriesPlay) { DetailFormatting.resolvePrimaryAction(strings, card, seriesPlay) }
    val hasPrimaryButton = DetailFormatting.primaryTakesFocus(primaryAction)
    val hasChips = seasons.size > 1
    val castMembers = remember(detail) { DetailFormatting.castMembers(detail?.people.orEmpty()) }

    val initialFocusRequester = remember(card.id) { FocusRequester() }
    val selectedChipFocusRequester = remember(card.id) { FocusRequester() }
    val doorFocusRequester = remember(card.id) { FocusRequester() }
    // Scrolls the newly-selected chip into view without requesting focus:
    // [BringIntoViewRequester.bringIntoView] only moves the page's [verticalScroll] container,
    // independent of the focus/seed machinery.
    val selectedChipBringIntoViewRequester = remember(card.id) { BringIntoViewRequester() }
    LaunchedEffect(selectedSeasonId) {
        if (selectedSeasonId != null) selectedChipBringIntoViewRequester.bringIntoView()
    }

    // docs/15 §2 rule 3: the primary pill wins whenever the series has one; [seedDecision] is null
    // until that is knowable, so the separately-fetched season chips cannot win the race.
    val seedDecision = remember(card.id, hasPrimaryButton, summarySettled, hasChips, seasonsSettled) {
        DetailFormatting.resolveSeriesSeed(hasPrimaryButton, summarySettled, hasChips, seasonsSettled)
    }
    val seedTarget = seedDecision ?: DetailFormatting.FocusSeedTarget.NONE
    // docs/19-detail-action-menu.md's door renders unconditionally (position two, even with no
    // primary action), so a series with neither a primary pill nor chips falls to the door.
    val seedFocusRequester = when (seedTarget) {
        DetailFormatting.FocusSeedTarget.PRIMARY -> initialFocusRequester
        DetailFormatting.FocusSeedTarget.SECONDARY -> selectedChipFocusRequester
        DetailFormatting.FocusSeedTarget.NONE -> doorFocusRequester
    }

    // docs/15 §5: one shared restore mechanism. [selectedKey] (§2 rule 2) yields to the primary
    // pill on a fresh entry (§2 rule 3); the chip is the target only when no pill exists.
    // Hoisted so [FocusRestorer] (becoming-top) and the refresh guard below (same-composition)
    // share one §2-rule-3 fallback.
    val seriesFallback: () -> FocusTarget? = { seedFocusRequester.asFocusTarget() }
    FocusRestorer(
        memory = memory,
        isTop = isTop,
        ready = seedDecision != null,
        selectedKey = {
            if (seedDecision == DetailFormatting.FocusSeedTarget.PRIMARY) null
            else selectedSeasonId?.let { "season:$it" }
        },
        fallback = seriesFallback,
        tag = "detail-series",
    )

    // docs/15 §5: [FocusMemory.scrollTo] for this screen's three lazy lists. [episodeListState] is
    // keyed on [selectedSeasonId] so a season switch starts fresh and a return restores the
    // right list.
    val episodeListState = remember(selectedSeasonId) { LazyListState() }
    val castListState = remember(card.id) { LazyListState() }
    val similarListState = remember(card.id) { LazyListState() }
    SideEffect {
        memory.scrollTo = { key ->
            when {
                key.startsWith("episode:") -> {
                    val index = episodes.indexOfFirst { it.id == key.removePrefix("episode:") }
                    if (index >= 0) { episodeListState.scrollToItem(index); true } else false
                }
                key.startsWith("person:") -> {
                    val index = castMembers.indexOfFirst { it.id == key.removePrefix("person:") }
                    if (index >= 0) { castListState.scrollToItem(index); true } else false
                }
                key.startsWith("similar:") -> {
                    val index = similar.indexOfFirst { it.id == key.removePrefix("similar:") }
                    if (index >= 0) { similarListState.scrollToItem(index); true } else false
                }
                else -> false
            }
        }
    }
    // docs/23-detail-layout-rules.md Rule 2's full-synopsis panel.
    var synopsisOpen by remember(card.id) { mutableStateOf(false) }
    val synopsisScope = rememberCoroutineScope()

    // Same REFRESH-STEALS-FOCUS guard as [EpisodeDetailScreen] (docs/15 §3): a live refresh can
    // replace [card]/[seasons]/[episodes]/[castMembers]/[similar], all keyed rows,
    // dropping the focused key with nothing re-placing it. Unlike Episode/Movie, this screen has a
    // §2 rule 2 "selected item" (the season chip), passed to [FocusRestorer] as `selectedKey` so
    // `restoreNow` tries `[lastKey, selectedKey]` before `fallback`. [seriesRefreshFallback] runs
    // only once both have missed: it tries the episode shelf's first visible cell before
    // [seriesFallback].
    val lifecycleOwner = LocalLifecycleOwner.current
    var seriesHasFocus by remember(card.id) { mutableStateOf(false) }
    // docs/10-perf-logging.md `detail.focus`: one-shot per push, the moment initial focus lands.
    val seriesFocusMarked = remember(card.id) { booleanArrayOf(false) }
    // Same [RefreshRestoreOwner] shape as [EpisodeDetailScreen]; [restoreOnRefresh] wires the
    // shared predicate.
    val refreshOwner = rememberRefreshRestoreOwner(isTop)
    // docs/15 §3: focus on the music bar or the drawer is still held; a refresh never takes it back.
    val seat = LocalFocusSeat.current
    val latestIsTop by rememberUpdatedState(isTop)
    LaunchedEffect(panelOpen) {
        // The panel holds focus outside the page; its close needs no release (docs/15 §5).
        if (panelOpen) refreshOwner.ownershipLost()
    }
    // P2-b: same shape as [EpisodeDetailScreen]'s identical fix.
    var drawerOpen by remember(card.id) { mutableStateOf(false) }
    var returningFromDrawer by remember(card.id) { mutableStateOf(false) }
    val drawerFocusCoordinator = LocalDrawerFocusCoordinator.current
    if (drawerFocusCoordinator != null) {
        SideEffect {
            drawerFocusCoordinator.onDrawerOpened = {
                returningFromDrawer = false
                drawerOpen = true
                refreshOwner.ownershipLost()
            }
            drawerFocusCoordinator.onDrawerClosed = { navigatingAway ->
                drawerOpen = false
                returningFromDrawer = !navigatingAway
                returningFromDrawer
            }
        }
    }
    LaunchedEffect(returningFromDrawer, isTop, panelOpen) {
        if (returningFromDrawer && isTop && !panelOpen) {
            memory.restoreNow(focusGate, fallback = seriesFallback, tag = "detail-series-drawer")
            returningFromDrawer = false
        }
    }
    val latestPanelOpen by rememberUpdatedState(panelOpen)
    // [listError]: a good Retry removes the focused Retry chip; the guard then lands on the
    // selected season chip (docs/15 §3).
    LaunchedEffect(card, seasons, episodes, castMembers, similar, listError, hasPrimaryButton) {
        refreshOwner.restoreOnRefresh(
            scope = synopsisScope,
            memory = memory,
            lifecycle = lifecycleOwner.lifecycle,
            seat = seat,
            isTop = { latestIsTop },
            screenHasFocus = { seriesHasFocus },
            blocked = { latestPanelOpen || drawerOpen },
            restore = {
                memory.restoreNow(
                    focusGate,
                    selectedKey = { selectedSeasonId?.let { "season:$it" } },
                    fallback = { seriesRefreshFallback(memory, episodes, episodeListState, seriesFallback) },
                    tag = "detail-series-refresh",
                )
            },
        )
    }

    // Same frame rule as Movie ([frameBringIntoViewSpec]): the resume season's chip taking focus
    // on a fresh entry used to make the TV pivot scroll the hero off the top with a visible jolt.
    // The chip lives inside the first viewport, so the frame rule keeps the page at the top.
    val seriesScrollState = rememberScrollState()
    val seriesBringIntoViewSpec = remember(seriesScrollState) { frameBringIntoViewSpec(seriesScrollState) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Tracks [seriesHasFocus] for the refresh guard above; wraps the synopsis panel too, no
            // extra flag needed.
            .onFocusChanged {
                seriesHasFocus = it.hasFocus
                markDetailFocusOnce(seriesFocusMarked, it)
            },
    ) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides seriesBringIntoViewSpec) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JellybeamTheme.Notte)
            .verticalScroll(seriesScrollState)
            .latestBringIntoView(seriesScrollState),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Computed inline, not remembered, so a refreshed Card recomputes instead of staying
            // stale.
            val artSource = CardFormatting.backdropArtSource(card)
            DetailBackdropImage(card = card, artSource = artSource, height = SERIES_BACKDROP_HEIGHT)
            BackdropScrim(
                modifier = Modifier.fillMaxWidth().height(SERIES_BACKDROP_HEIGHT),
                textColumnSide = Alignment.Start,
                horizontalStops = DETAIL_HORIZONTAL_SCRIM_STOPS,
                verticalStops = DETAIL_VERTICAL_SCRIM_STOPS,
            )

            // docs/23-detail-layout-rules.md Rule 1: one flow column, no absolute content below
            // the backdrop/scrim pair.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = DETAIL_CONTENT_TOP)
                    // docs/19 §1.5: the page's reflow while the panel is open -- content only,
                    // never the backdrop/scrim.
                    .padding(end = contentEndInset),
            ) {
                Row(
                    // docs/19 §1.5 FIX A: `end = PAGE_MARGIN` wraps the text column 40dp short of
                    // the panel edge while
                    // open; closed-state neutral since 40+150+gap+510 < 960-40.
                    modifier = Modifier.padding(start = PAGE_MARGIN, end = PAGE_MARGIN),
                    horizontalArrangement = Arrangement.spacedBy(HERO_POSTER_GAP),
                    verticalAlignment = Alignment.Top,
                ) {
                    HeroPoster(card)
                    Column(
                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 510.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        RegionReveal(
                            show = regionShow(libraryNameLoaded, libraryName != null),
                            skeleton = { EyebrowSkeleton() },
                            content = { libraryName?.let { EyebrowText(it) } },
                        )
                        BasicText(
                            text = card.name,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = DETAIL_TITLE_STYLE,
                        )
                        // Computed inline, not remembered, so a refreshed card/detail field
                        // recomputes instead of staying stale.
                        val headerItems = DetailFormatting.seriesHeaderItems(
                            strings,
                            // detail first: a View-Series synthesized Card has no year
                            productionYear = detail?.productionYear ?: card.productionYear,
                            endYear = detail?.endYear,
                            status = detail?.status,
                            seasonCount = detail?.childCount,
                            episodeCount = detail?.recursiveItemCount,
                            officialRating = detail?.officialRating,
                            genres = detail?.genres.orEmpty(),
                        )
                        RegionReveal(
                            show = regionShow(itemDetailLoaded, headerItems.isNotEmpty()),
                            skeleton = { MetaLineSkeleton() },
                            content = {
                                // docs/19 §1.5 FIX B: drops whole trailing items as the panel
                                // reflow narrows this column.
                                ItemBoundaryLine(
                                    items = headerItems,
                                    separator = DetailFormatting.META_SEPARATOR,
                                    style = DETAIL_META_LINE_STYLE,
                                )
                            },
                        )
                        SeriesActionRow(
                            onChooseSource = if (primaryHasSources && seriesPlay != null) {
                                { onOpenDetail(seriesPlay.episode) }
                            } else null,
                            action = primaryAction,
                            primaryPending = !summarySettled,
                            focusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.PRIMARY) initialFocusRequester else null,
                            doorFocusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.NONE) doorFocusRequester else null,
                            memory = memory,
                            onOpenMenu = { memory.captureInvoker(); viewModel.openMenu() },
                        )
                        // Same order as Movie/Episode: actions then overview, so Down from the
                        // primary pill reaches the MORE stop.
                        OverviewBlock(
                            text = DetailFormatting.overview(card, detail),
                            color = JellybeamTheme.Panna,
                            memory = memory,
                            moreKey = OVERVIEW_MORE_KEY,
                            onMore = { synopsisOpen = true },
                        )
                        CreditsRegion(strings, itemDetailLoaded, detail?.directors, detail?.writers, detail?.studios)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                // docs/07 §5: a failed season/episode read is not an empty series.
                if (listError) {
                    DiscoverErrorMessage(
                        text = stringResource(R.string.detail_lists_error),
                        onRetry = viewModel::retryLists,
                        modifier = Modifier.padding(horizontal = PAGE_MARGIN - DISCOVER_PAGE_MARGIN),
                        retryModifier = Modifier.focusKey(memory, LISTS_RETRY_KEY),
                    )
                }
                // docs/11 §Loading state: the chip row and the shelf keep their final heights
                // while seasons and the resume season's episodes load.
                RegionReveal(
                    show = seasonChipsShow(seasonsSettled, seasons.size, detail?.childCount),
                    skeleton = { SeasonChipsSkeleton(Modifier.fillMaxWidth()) },
                    content = {
                        SeasonSelectorSection(
                            seasons = seasons,
                            selectedSeasonId = selectedSeasonId,
                            selectedSeason = selectedSeason,
                            episodes = episodes,
                            seasonStats = seasonStats,
                            showVirtualEpisodes = showVirtualEpisodes,
                            onSelect = viewModel::selectSeason,
                            memory = memory,
                            selectedChipFocusRequester = selectedChipFocusRequester,
                            selectedChipBringIntoViewRequester = selectedChipBringIntoViewRequester,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )

                Spacer(modifier = Modifier.height(16.dp))
                RegionReveal(
                    show = episodeShelfShow(
                        seasonsSettled = seasonsSettled,
                        hasSeasons = seasons.isNotEmpty(),
                        hasSelectedSeason = selectedSeasonId != null,
                        hasEpisodes = episodes.isNotEmpty(),
                    ),
                    skeleton = { EpisodeShelfSkeleton(Modifier.fillMaxWidth()) },
                    content = {
                        SeasonEpisodeShelf(
                            episodes = episodes,
                            currentEpisodeId = (primaryAction as? DetailFormatting.PrimaryAction.Playable)?.targetId,
                            enterable = shelfEnterable,
                            onOpenDetail = onOpenDetail,
                            memory = memory,
                            listState = episodeListState,
                            contentWidth = contentWidth,
                            active = cardWindowActive,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
            }
        }

        // docs/19 §1.5: these rows are siblings of the flow column above, so they carry the panel
        // inset themselves.
        RegionReveal(
            show = regionShow(itemDetailLoaded, castMembers.isNotEmpty()),
            skeleton = {
                Box(modifier = Modifier.padding(top = SECTION_TOP_GAP, end = contentEndInset)) {
                    CastRowSkeleton(showHeader = true, showRole = true, contentWidth = contentWidth)
                }
            },
            content = {
                Box(modifier = Modifier.padding(top = SECTION_TOP_GAP, end = contentEndInset)) {
                    CastRow(
                        members = castMembers,
                        onOpenPerson = onOpenPerson,
                        memory = memory,
                        listState = castListState,
                        showHeader = true,
                        showRole = true,
                        contentWidth = contentWidth,
                        active = cardWindowActive,
                    )
                }
            },
        )

        if (similarLoaded && similar.isNotEmpty()) {
            Box(modifier = Modifier.padding(top = SECTION_TOP_GAP, end = contentEndInset)) {
                SimilarRow(
                    items = similar,
                    onOpenDetail = onOpenDetail,
                    memory = memory,
                    listState = similarListState,
                    contentWidth = contentWidth,
                    active = cardWindowActive,
                )
            }
        }

        Box(modifier = Modifier.height(32.dp))
    }
    }
    if (synopsisOpen) {
        SynopsisPanel(
            title = card.name,
            overview = DetailFormatting.overview(card, detail).orEmpty(),
            open = synopsisOpen,
            onClose = {
                synopsisOpen = false
                synopsisScope.launch { memory.placeByKeys(listOf(OVERVIEW_MORE_KEY), focusGate) }
            },
            isTop = isTop,
        )
    }
    }
}

/**
 * docs/15 §3's rule-2-then-3 tail for the Series refresh guard: by the time this runs,
 * `restoreNow` has already missed on both [FocusMemory.lastKey] and the selected season chip's
 * key. Tries the episode shelf's first visible cell next (same "stale key -> first visible"
 * corollary as Home/Library's fallbacks) before falling through to [seriesFallback].
 */
private fun seriesRefreshFallback(
    memory: FocusMemory,
    episodes: List<Card>,
    episodeListState: LazyListState,
    seriesFallback: () -> FocusTarget?,
): FocusTarget? {
    if (episodes.isNotEmpty()) {
        val index = episodeListState.firstVisibleItemIndex.coerceIn(0, episodes.lastIndex)
        memory.target("episode:${episodes[index].id}")?.let { return it }
    }
    return seriesFallback()
}

/** §3 item 5's Series button row: "Resume S3 E2"/Play, then the `···` door at position two (docs/19
 * rules 1-2). The door renders even with no primary action, so this row is never empty.
 */
@Composable
private fun SeriesActionRow(
    onChooseSource: (() -> Unit)?,
    action: DetailFormatting.PrimaryAction,
    primaryPending: Boolean,
    focusRequester: FocusRequester?,
    doorFocusRequester: FocusRequester?,
    memory: FocusMemory,
    onOpenMenu: () -> Unit,
) {
    // No vertical margin (unlike Episode's row): the hero column's 11dp gap already clears the ring
    // outset.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(TvDesign.RowGap),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (action == DetailFormatting.PrimaryAction.None && primaryPending) {
            // docs/11 §Loading state: the slot holds the row's height and the common "Play" width
            // until the series' episodes resolve it; a longer "Resume S3 E2" label still widens it.
            SkeletonBlock(
                rememberSkeletonPulseAlpha(),
                ACTION_BUTTON_HEIGHT / 2,
                Modifier.size(ACTION_BUTTON_MIN_WIDTH, ACTION_BUTTON_HEIGHT),
            )
        }
        if (action != DetailFormatting.PrimaryAction.None) {
            val label = when (action) {
                is DetailFormatting.PrimaryAction.Playable -> action.label
                is DetailFormatting.PrimaryAction.Unavailable -> action.label
                DetailFormatting.PrimaryAction.None -> ""
            }
            PrimaryPillButton(
                label = label,
                enabled = action is DetailFormatting.PrimaryAction.Playable,
                onClick = {
                    if (onChooseSource != null) {
                        onChooseSource()
                    } else if (action is DetailFormatting.PrimaryAction.Playable) {
                        PerfLog.markStartup("playback.click")
                        PlaybackActivity.launch(action.targetId)
                    }
                },
                memory = memory,
                key = "action:primary",
                focusRequester = focusRequester,
                preloadItemId = (action as? DetailFormatting.PrimaryAction.Playable)?.targetId?.takeIf { onChooseSource == null },
            )
        }
        MenuDoorPill(
            onOpen = onOpenMenu,
            memory = memory,
            focusRequester = doorFocusRequester,
        )
    }
}

/**
 * §D.5: "SEASONS" label, chip row, and right-aligned summary all land on one row. docs/19
 * §1.5 FIX C: the chip row is a plain [Row] inside [Modifier.horizontalScroll] (not a wrapping
 * [FlowRow]), so it scrolls instead of wrapping to a second line. Layout priority left to right:
 * label (fixed width), chips (intrinsic width, scroll once they exceed what's left), then the
 * summary ([ItemBoundaryLine] in a `weight(1f)` Box) which absorbs whatever's left and drops its
 * own items end-first rather than wrapping. Chips always win the room fight.
 * [DetailFormatting.showSeasonsLabel] drops the "SEASONS" label past a season-count threshold
 * (a count heuristic, not a measured fit check) to leave the chip row more room.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SeasonSelectorSection(
    seasons: List<Card>,
    selectedSeasonId: String?,
    selectedSeason: Card?,
    episodes: List<Card>,
    seasonStats: List<SeasonStats>,
    showVirtualEpisodes: Boolean,
    onSelect: (String) -> Unit,
    memory: FocusMemory,
    selectedChipFocusRequester: FocusRequester,
    selectedChipBringIntoViewRequester: BringIntoViewRequester,
    modifier: Modifier = Modifier,
) {
    val strings = rememberUiStrings()
    val summaryItems = selectedSeason?.let { DetailFormatting.seasonSummaryItems(strings, it.name, episodes) }.orEmpty()
    val showLabel = DetailFormatting.showSeasonsLabel(seasons.size)
    // docs/11 §12: markers only while "Show missing episodes" is on; off, no chip changes.
    val availabilities = remember(seasons, seasonStats, showVirtualEpisodes) {
        if (!showVirtualEpisodes) {
            emptyMap()
        } else {
            val byId = seasonStats.associateBy { it.seasonId }
            seasons.associate { it.id to DetailFormatting.seasonAvailability(it, byId[it.id]) }
        }
    }

    Row(
        modifier = modifier.padding(start = PAGE_MARGIN, end = PAGE_MARGIN),
        horizontalArrangement = Arrangement.spacedBy(SEASON_ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLabel) {
            BasicText(
                text = stringResource(R.string.detail_seasons),
                style = CAST_HEADER_STYLE,
            )
        }
        // Its own spec: the page's vertical one reads the page's scroll, so Left onto an off-screen chip never scrolled.
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberEdgeMarginBringIntoViewSpec(SEASON_CHIP_RING_ROOM)) {
        Row(
            // docs/15 §2 applies to entering a group, not only a screen: D-pad entry into this row
            // (Down from the pills, Up from the shelf) lands on the selected chip, never whichever
            // chip sits spatially nearest.
            modifier = Modifier
                // The scroll container clips on its own axis, and the focus lift/shadow draws
                // outside the chip; reserve horizontal and vertical room inside the clip, offset
                // back out horizontally so the first chip still sits on the page margin.
                .offset(x = -SEASON_CHIP_RING_ROOM)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = SEASON_CHIP_RING_ROOM, vertical = 6.dp)
                .focusProperties {
                    // Yields during a programmatic restore ([memory.frozen] spans exactly that
                    // window): rule 1 (the chip the viewer left) must beat rule 2 there.
                    enter = { if (selectedSeasonId != null && !memory.frozen) selectedChipFocusRequester else FocusRequester.Default }
                }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(SEASON_CHIP_GAP),
        ) {
            seasons.forEach { season ->
                val isSpecial = DetailFormatting.isSpecialSeason(season)
                SeasonChip(
                    label = if (isSpecial) stringResource(R.string.detail_season_specials_chip) else season.indexNumber?.toString() ?: season.name,
                    dimmed = isSpecial,
                    availability = availabilities[season.id],
                    isSelected = season.id == selectedSeasonId,
                    onSelect = { onSelect(season.id) },
                    memory = memory,
                    key = "season:${season.id}",
                    focusRequester = if (season.id == selectedSeasonId) selectedChipFocusRequester else null,
                    bringIntoViewRequester = if (season.id == selectedSeasonId) selectedChipBringIntoViewRequester else null,
                )
            }
        }
        }
        if (summaryItems.isNotEmpty()) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                ItemBoundaryLine(
                    items = summaryItems,
                    separator = " · ",
                    style = EYEBROW_STYLE,
                    alignEnd = true,
                )
            }
        }
    }
}

internal val SEASON_CHIP_MIN_WIDTH = 36.dp

/** Reserves horizontal room for the lift in the scrolling chip row. */
private val SEASON_CHIP_RING_ROOM = 5.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonChip(
    label: String,
    dimmed: Boolean,
    availability: SeasonAvailability?,
    isSelected: Boolean,
    onSelect: () -> Unit,
    memory: FocusMemory,
    key: String,
    focusRequester: FocusRequester?,
    bringIntoViewRequester: BringIntoViewRequester?,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    // docs/11 §12: All and unknown (flag off, Specials) are the plain chip.
    val fill = availability?.fill ?: SeasonFill.All
    val isNone = fill == SeasonFill.None
    val isSome = fill == SeasonFill.Some
    val background = when {
        isFocused -> JellybeamTheme.Panna
        isSelected -> JellybeamTheme.GlassSelected
        else -> JellybeamTheme.GlassSurface
    }
    val textColor = when {
        isFocused -> JellybeamTheme.Notte
        isSelected -> JellybeamTheme.Panna
        isNone -> JellybeamTheme.SeasonNoneLabel
        dimmed -> JellybeamTheme.Grigio
        else -> JellybeamTheme.Panna
    }
    val textStyle = SEASON_CHIP_STYLE.copy(
        color = textColor,
        fontWeight = if (isNone && !isSelected) FontWeight.Medium else SEASON_CHIP_STYLE.fontWeight,
    )
    val tankColor = if (isFocused) JellybeamTheme.Notte.copy(alpha = 0.25f) else JellybeamTheme.GlassSelected
    val dashColor = if (isFocused) JellybeamTheme.Notte.copy(alpha = 0.55f) else JellybeamTheme.SeasonNoneDash

    Box(modifier = Modifier.tvControlLift(isFocused, PILL_SHAPE)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .focusKey(memory, key)
                .widthIn(min = SEASON_CHIP_MIN_WIDTH)
                .clip(PILL_SHAPE)
                .background(background)
                // The marker is drawn, never laid out, so chip size is the same in every state.
                .drawBehind {
                    when (fill) {
                        SeasonFill.All -> Unit
                        // A hard split at the tank fraction; the pill clip above rounds its ends.
                        SeasonFill.Some -> drawRect(tankColor, size = Size(size.width * (availability?.tankFraction ?: 0f), size.height))
                        SeasonFill.None -> {
                            val stroke = 1.dp.toPx()
                            val dash = SEASON_DASH.toPx()
                            drawRoundRect(
                                color = dashColor,
                                topLeft = Offset(stroke / 2, stroke / 2),
                                size = Size(size.width - stroke, size.height - stroke),
                                cornerRadius = CornerRadius((size.height - stroke) / 2),
                                style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
                            )
                        }
                    }
                }
                .let { if (isNone || isFocused) it else it.border(1.dp, JellybeamTheme.GlassBorder, PILL_SHAPE) }
                .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                .let { if (bringIntoViewRequester != null) it.bringIntoViewRequester(bringIntoViewRequester) else it }
                .clickable(interactionSource = interactionSource, indication = null, onClick = onSelect)
                .padding(horizontal = 10.dp, vertical = SEASON_CHIP_VPAD),
        ) {
            BasicText(text = label, style = textStyle)
        }
    }
}

private val SEASON_DASH = 3.dp

// docs/19 §1.5 FIX D: "slice before render", not clipping -- while the panel is open, a below-fold
// LazyRow must show only whole cards. [CardWindow] is the sliced view a shelf renders;
// [rememberCardWindow] is how each shelf builds one.
internal class CardWindow<T>(val items: List<T>, val startIndex: Int)

/**
 * [active] false: the identity window, no slicing. [active] true: [startIndex] is latched once at
 * activation (`remember(active)`), never re-derived from [listState] while active -- re-reading it
 * would see the sliced list's reset `firstVisibleItemIndex` of 0 and re-slice from the start every
 * frame of the panel's slide. The visible count, in contrast, is recomputed every recomposition
 * since [contentWidth] itself is what's animating.
 */
@Composable
internal fun <T> rememberCardWindow(
    items: List<T>,
    listState: LazyListState,
    contentWidth: Dp,
    cardWidth: Dp,
    gap: Dp,
    active: Boolean,
): CardWindow<T> {
    if (!active) return CardWindow(items, 0)
    // Keyed on [active] alone, not [items]: a mark-watched mid-open hands a fresh list instance,
    // and re-latching then would read the already-reset index 0.
    val startIndex = remember(active) {
        val firstFullyVisible = listState.firstVisibleItemIndex + if (listState.firstVisibleItemScrollOffset > 0) 1 else 0
        firstFullyVisible.coerceIn(0, items.size)
    }
    val visibleCount = DetailFormatting.wholeCardCount(
        contentWidthDp = contentWidth.value,
        startMarginDp = PAGE_MARGIN.value,
        cardWidthDp = cardWidth.value,
        gapDp = gap.value,
    )
    // The latch outlives a refresh, so a list that shrank mid-open clamps it rather than invert the slice.
    val start = startIndex.coerceAtMost(items.size)
    val endIndex = (start + visibleCount).coerceAtMost(items.size)
    return CardWindow(items.subList(start, endIndex), start)
}

/** §3 item 7's season episode shelf: a horizontal, per-season row of [EpisodeGridCard]s (not a
 * wrapping grid).
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SeasonEpisodeShelf(
    episodes: List<Card>,
    currentEpisodeId: String?,
    /** docs/15 §5: false while a season switch reads; entry is cancelled, so focus stays where it was. */
    enterable: Boolean,
    onOpenDetail: (Card) -> Unit,
    memory: FocusMemory,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    contentWidth: Dp = 0.dp,
    active: Boolean = false,
) {
    val density = LocalDensity.current
    val episodeImageWidth = remember(density) {
        CardFormatting.bucketedImageWidth(with(density) { EPISODE_CARD_WIDTH.roundToPx() })
    }
    val episodeImageUrl = remember(episodeImageWidth) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, episodeImageWidth) }
    }

    Box(modifier = modifier) {
        if (episodes.isNotEmpty()) {
            // docs/19 §1.5 FIX D: whole episode cards only while the panel is open -- see
            // [rememberCardWindow].
            val window = rememberCardWindow(episodes, listState, contentWidth, EPISODE_CARD_WIDTH, EPISODE_SHELF_GAP, active)
            val shelfEntry = remember { ShelfEntry() }
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShelfBringIntoViewSpec(startMargin = PAGE_MARGIN)) {
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(EPISODE_SHELF_GAP),
                    contentPadding = PaddingValues(horizontal = PAGE_MARGIN, vertical = DETAIL_SHELF_FOCUS_ROOM),
                    modifier = Modifier
                        .focusProperties { enter = { if (enterable) shelfEntry.target(memory, listState, window.items.size) else FocusRequester.Cancel } }
                        .focusGroup(),
                ) {
                    itemsIndexed(window.items, key = { _, episode -> episode.id }) { index, episode ->
                        val requester = shelfEntry.requester(index)
                        var isFocused by remember(episode.id) { mutableStateOf(false) }
                        EpisodeShelfCard(
                            card = episode,
                            isFocused = isFocused,
                            isCurrent = episode.id == currentEpisodeId,
                            imageUrl = episodeImageUrl,
                            onClick = { onOpenDetail(episode) },
                            modifier = Modifier.focusKey(memory, "episode:${episode.id}").focusRequester(requester).onFocusChanged { focusState ->
                                isFocused = focusState.isFocused
                                // docs/13 focus-dwell preload; Rust's preload_playback no-ops on a
                                // virtual episode.
                                if (focusState.isFocused) {
                                    PreloadOnDwell.default.onCardFocused(episode.id, episode.itemType)
                                } else {
                                    PreloadOnDwell.default.onCardUnfocused(episode.id)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

// MOVIE (spec §4) -- also this screen's fallback layout for any other non-Series/non-Episode item
// type.

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MovieDetailScreen(
    card: Card,
    detail: ItemDetail?,
    itemDetailLoaded: Boolean,
    libraryName: String?,
    libraryNameLoaded: Boolean,
    similar: List<Card>,
    similarLoaded: Boolean,
    /** docs/19 §1.3: whether the Trailer pill shows. */
    showTrailer: Boolean,
    viewModel: DetailViewModel,
    onOpenDetail: (Card) -> Unit,
    onOpenPerson: (PersonInfo) -> Unit,
    isTop: Boolean,
    memory: FocusMemory,
    contentEndInset: Dp,
    contentWidth: Dp,
    panelOpen: Boolean,
    sources: PhysicalSources,
) {
    val focusGate = LocalFocusGate.current
    // docs/19 §1.5 FIX D: whole-cards-only windowing is only active while the panel is open.
    val cardWindowActive = contentEndInset > 0.dp
    val strings = rememberUiStrings()
    // Keyed on the whole live [card], so a refreshed Card recomputes instead of staying stale.
    val primaryAction = remember(strings, card, sources.blockedLabel) {
        if (sources.blockedLabel != null) DetailFormatting.PrimaryAction.Unavailable(strings.get(sources.blockedLabel))
        else if (card.itemType == "TvChannel") DetailFormatting.PrimaryAction.Playable(strings.get(R.string.detail_play_live), card.id, false)
        else DetailFormatting.resolvePrimaryAction(strings, card, null)
    }
    val hasPrimaryButton = DetailFormatting.primaryTakesFocus(primaryAction)
    val castMembers = remember(detail) { DetailFormatting.castMembers(detail?.people.orEmpty()) }
    // docs/10 `detail.content`: the frame the live record's regions first paint.
    LaunchedEffect(itemDetailLoaded) {
        if (itemDetailLoaded) {
            withFrameNanos { }
            PerfLog.markDetailPhase("detail.content")
        }
    }
    val specFields = remember(strings, detail) {
        DetailFormatting.specCapsuleFields(
            strings,
            detail,
            extraFields = DetailFormatting.formatFileSize(detail?.sizeBytes)
                ?.let { listOf(DetailFormatting.SpecField(it, DetailFormatting.SpecWeight.BASELINE)) }
                .orEmpty(),
        )
    }

    // [hasPrimaryButton] resolves synchronously from [card]'s own fields (no FFI round trip like
    // Series'), but a single un-retried `requestFocus()` could still lose the race against this
    // screen's layout on a freshly pushed composition -- [FocusRestorer] below is the multi-frame
    // retry guard. The door renders unconditionally, so `hasSecondary` is always true.
    val seedTarget = remember(card.id, hasPrimaryButton) {
        DetailFormatting.resolveFocusSeedTarget(hasPrimaryButton, hasSecondary = true)
    }
    val initialFocusRequester = remember(card.id) { FocusRequester() }
    val doorFocusRequester = remember(card.id) { FocusRequester() }
    // Hoisted so [FocusRestorer] and the refresh guard below share one fallback.
    val movieFallback: () -> FocusTarget? = {
        (if (seedTarget == DetailFormatting.FocusSeedTarget.PRIMARY) initialFocusRequester else doorFocusRequester).asFocusTarget()
    }
    // docs/15 §5: one shared restore mechanism. No "selected" item on this screen, so
    // [selectedKey] stays the default; restore falls straight from rule 1 to rule 3's fallback.
    FocusRestorer(
        memory = memory,
        isTop = isTop,
        ready = sourceFocusReady(sources),
        fallback = movieFallback,
        tag = "detail-movie",
    )

    val castListState = remember(card.id) { LazyListState() }
    val similarListState = remember(card.id) { LazyListState() }
    SideEffect {
        memory.scrollTo = { key ->
            when {
                key.startsWith("person:") -> {
                    val index = castMembers.indexOfFirst { it.id == key.removePrefix("person:") }
                    if (index >= 0) { castListState.scrollToItem(index); true } else false
                }
                key.startsWith("similar:") -> {
                    val index = similar.indexOfFirst { it.id == key.removePrefix("similar:") }
                    if (index >= 0) { similarListState.scrollToItem(index); true } else false
                }
                else -> false
            }
        }
    }
    // docs/23-detail-layout-rules.md Rule 2's full-synopsis panel.
    var synopsisOpen by remember(card.id) { mutableStateOf(false) }
    val synopsisScope = rememberCoroutineScope()
    var sourceDetailsOpen by remember(card.id) { mutableStateOf(false) }

    // Same REFRESH-STEALS-FOCUS guard as [EpisodeDetailScreen] (docs/15 §3): a live refresh can
    // replace [card]/[castMembers]/[similar], both keyed rows, dropping the focused key with
    // nothing re-placing it. No selected item on this screen, so `restoreNow` tries
    // [FocusMemory.lastKey] then falls straight to [movieFallback].
    val lifecycleOwner = LocalLifecycleOwner.current
    var movieHasFocus by remember(card.id) { mutableStateOf(false) }
    // docs/10-perf-logging.md `detail.focus`: one-shot per push, the moment initial focus lands.
    val movieFocusMarked = remember(card.id) { booleanArrayOf(false) }
    // Same [RefreshRestoreOwner] shape as [EpisodeDetailScreen]; [restoreOnRefresh] wires the
    // shared predicate.
    val refreshOwner = rememberRefreshRestoreOwner(isTop)
    // docs/15 §3: focus on the music bar or the drawer is still held; a refresh never takes it back.
    val seat = LocalFocusSeat.current
    val latestIsTop by rememberUpdatedState(isTop)
    LaunchedEffect(panelOpen) {
        // The panel holds focus outside the page; its close needs no release (docs/15 §5).
        if (panelOpen) refreshOwner.ownershipLost()
    }
    // P2-b: same shape as [EpisodeDetailScreen]'s identical fix.
    var drawerOpen by remember(card.id) { mutableStateOf(false) }
    var returningFromDrawer by remember(card.id) { mutableStateOf(false) }
    val drawerFocusCoordinator = LocalDrawerFocusCoordinator.current
    if (drawerFocusCoordinator != null) {
        SideEffect {
            drawerFocusCoordinator.onDrawerOpened = {
                returningFromDrawer = false
                drawerOpen = true
                refreshOwner.ownershipLost()
            }
            drawerFocusCoordinator.onDrawerClosed = { navigatingAway ->
                drawerOpen = false
                returningFromDrawer = !navigatingAway
                returningFromDrawer
            }
        }
    }
    LaunchedEffect(returningFromDrawer, isTop, panelOpen) {
        if (returningFromDrawer && isTop && !panelOpen) {
            memory.restoreNow(focusGate, fallback = movieFallback, tag = "detail-movie-drawer")
            returningFromDrawer = false
        }
    }
    val latestPanelOpen by rememberUpdatedState(panelOpen)
    LaunchedEffect(card, castMembers, similar, hasPrimaryButton, sources.choices) {
        refreshOwner.restoreOnRefresh(
            scope = synopsisScope,
            memory = memory,
            lifecycle = lifecycleOwner.lifecycle,
            seat = seat,
            isTop = { latestIsTop },
            screenHasFocus = { movieHasFocus },
            blocked = { latestPanelOpen || drawerOpen },
            restore = {
                memory.restoreNow(focusGate, fallback = movieFallback, tag = "detail-movie-refresh")
            },
        )
    }

    // BoxWithConstraints is the outermost node so [viewportHeight] is the real on-screen viewport,
    // not the unbounded height of the verticalScroll Column it constrains.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Tracks [movieHasFocus] for the refresh guard above; wraps the synopsis panel too,
                // no extra flag needed.
                .onFocusChanged {
                    movieHasFocus = it.hasFocus
                    markDetailFocusOnce(movieFocusMarked, it)
                },
        ) {
        // The frame IS the viewport -- see [frameBringIntoViewSpec].
        val movieScrollState = rememberScrollState()
        val movieBringIntoViewSpec = remember(movieScrollState) { frameBringIntoViewSpec(movieScrollState) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides movieBringIntoViewSpec) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(JellybeamTheme.Notte)
                .verticalScroll(movieScrollState)
                .latestBringIntoView(movieScrollState),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Computed inline, not remembered, so a refreshed Card recomputes instead of
                // staying stale.
                val artSource = CardFormatting.backdropArtSource(card)
                DetailBackdropImage(card = card, artSource = artSource, height = MOVIE_BACKDROP_HEIGHT)
                BackdropScrim(
                    modifier = Modifier.fillMaxWidth().height(MOVIE_BACKDROP_HEIGHT),
                    textColumnSide = Alignment.Start,
                    horizontalStops = DETAIL_HORIZONTAL_SCRIM_STOPS,
                    verticalStops = DETAIL_VERTICAL_SCRIM_STOPS,
                )

                // docs/23-detail-layout-rules.md Rule 1: one flow column, no absolute content
                // below the backdrop/scrim pair. At least one viewport tall so the cast band's
                // bottom anchor (the weighted Spacer below) has room on a short page.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .padding(top = 42.dp, bottom = 32.dp)
                        // docs/19 §1.5: the page's reflow while the panel is open -- content only,
                        // never the backdrop/scrim.
                        .padding(end = contentEndInset),
                ) {
                    Column(modifier = Modifier.padding(start = PAGE_MARGIN, end = PAGE_MARGIN)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(HERO_POSTER_GAP),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // With the capsule's 8dp this clears the poster by the cast band's
                            // 22dp; a taller text column is unaffected, so dense pages keep their height.
                            HeroPoster(card, Modifier.padding(bottom = 14.dp))
                            Column(
                                modifier = Modifier.weight(1f, fill = false).widthIn(max = 510.dp),
                                verticalArrangement = Arrangement.spacedBy(11.dp),
                            ) {
                                MovieEyebrowRegion(
                                    card = card,
                                    libraryName = libraryName,
                                    libraryNameLoaded = libraryNameLoaded,
                                    dateCreated = detail?.dateCreated,
                                    itemDetailLoaded = itemDetailLoaded,
                                )
                                BasicText(
                                    text = card.name,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = DETAIL_TITLE_STYLE,
                                )
                                MovieMetadataRow(card = card, detail = detail, detailLoaded = itemDetailLoaded)
                                // Same resume row as the Episode page: a bar and "{n} left" once a position is saved.
                                val resumeFraction = CardFormatting.watchProgress(card)
                                if (primaryAction is DetailFormatting.PrimaryAction.Playable && primaryAction.hasProgress && resumeFraction != null) {
                                    ResumeProgressRow(
                                        fraction = resumeFraction,
                                        remainingLabel = CardFormatting.remainingLabel(strings, card.runtimeTicks, card.positionTicks),
                                    )
                                }
                                MovieActionRow(
                                    card = card,
                                    action = primaryAction,
                                    focusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.PRIMARY) initialFocusRequester else null,
                                    doorFocusRequester = if (seedTarget == DetailFormatting.FocusSeedTarget.SECONDARY) doorFocusRequester else null,
                                    memory = memory,
                                    onOpenMenu = { memory.captureInvoker(); viewModel.openMenu(allowPlayback = sources.blockedLabel == null) },
                                    showTrailer = showTrailer,
                                    onTrailer = viewModel::playPillTrailer,
                                    onPlayStarted = viewModel::cancelTrailerLookup,
                                )
                                OverviewBlock(
                                    text = DetailFormatting.overview(card, detail),
                                    color = JellybeamTheme.Panna,
                                    memory = memory,
                                    moreKey = OVERVIEW_MORE_KEY,
                                    onMore = { synopsisOpen = true },
                                )
                                CreditsRegion(strings, itemDetailLoaded, detail?.directors, detail?.writers, detail?.studios)
                                SourceRow(sources, memory, onOpenDetails = { sourceDetailsOpen = true })
                            }
                        }
                    }

                    // docs/23 Rule 4: the capsule follows the content at a fixed 8dp (the docs/11
                    // height budget) and only the cast is pinned to the bottom, so whether a cast
                    // exists cannot move it.
                    val bandGap = 22.dp
                    val specModifier = Modifier.padding(start = PAGE_MARGIN, top = 8.dp)
                    RegionReveal(
                        show = regionShow(itemDetailLoaded, specFields.isNotEmpty()),
                        skeleton = { SpecStripSkeleton(specModifier) },
                        content = { SpecStripRow(fields = specFields, modifier = specModifier) },
                    )

                    // The cast band's margin-top: auto, a direct child of this Column; [bandGap]
                    // inside the band is its fixed minimum.
                    Spacer(modifier = Modifier.weight(1f))
                    // [CastRow]'s own LazyRow already carries a PAGE_MARGIN `contentPadding`, so
                    // adding padding here too would double the left margin.
                    RegionReveal(
                        show = regionShow(itemDetailLoaded, castMembers.isNotEmpty()),
                        skeleton = {
                            Column {
                                Spacer(modifier = Modifier.height(bandGap))
                                CastRowSkeleton(showHeader = true, showRole = true, contentWidth = contentWidth)
                            }
                        },
                        content = {
                            Column {
                                Spacer(modifier = Modifier.height(bandGap))
                                CastRow(
                                    members = castMembers,
                                    onOpenPerson = onOpenPerson,
                                    memory = memory,
                                    listState = castListState,
                                    showHeader = true,
                                    showRole = true,
                                    contentWidth = contentWidth,
                                    active = cardWindowActive,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        },
                    )
                }
            }

            // docs/19 §1.5: a sibling of the inset frame above, so it carries the panel inset
            // itself.
            if (similarLoaded && similar.isNotEmpty()) {
                Box(modifier = Modifier.padding(top = SECTION_TOP_GAP, end = contentEndInset)) {
                    SimilarRow(
                        items = similar,
                        onOpenDetail = onOpenDetail,
                        memory = memory,
                        listState = similarListState,
                        contentWidth = contentWidth,
                        active = cardWindowActive,
                    )
                }
            }

            Box(modifier = Modifier.height(32.dp))
        }
        }
        if (synopsisOpen) {
            SynopsisPanel(
                title = card.name,
                overview = DetailFormatting.overview(card, detail).orEmpty(),
                open = synopsisOpen,
                onClose = {
                    synopsisOpen = false
                    synopsisScope.launch { memory.placeByKeys(listOf(OVERVIEW_MORE_KEY), focusGate) }
                },
                isTop = isTop,
            )
        } else if (sourceDetailsOpen) {
            SourceDetailsSheet(card.id, isTop) {
                sourceDetailsOpen = false
                synopsisScope.launch { memory.placeByKeys(listOf(SOURCE_DETAILS_KEY), focusGate) }
            }
        }
        }
    }
}

/**
 * The Movie page's scroll rule: the frame is the first viewport-height of content, so a target
 * inside it (pills, MORE, cast) scrolls the page back to the top, never partway. A target below
 * the frame scrolls only as far as needed. Compose's TV default pivots every focused child to a
 * fixed viewport fraction instead, which dragged the title away the moment MORE took focus.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun frameBringIntoViewSpec(scrollState: ScrollState): BringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val contentTop = offset + scrollState.value
        return when {
            contentTop + size <= containerSize -> -scrollState.value.toFloat()
            offset < 0f -> offset
            offset + size > containerSize -> offset + size - containerSize
            else -> 0f
        }
    }
}

/**
 * §4 item 4's metadata row: "{year} · {runtime}", a boxed rating badge, then up to 3 genre chips.
 * The row keeps a genre chip's height while the chips load (docs/11 §Loading state), so their
 * arrival changes no height; each chip fades in on the shared region fade.
 */
@Composable
private fun MovieMetadataRow(card: Card, detail: ItemDetail?, detailLoaded: Boolean) {
    // Computed inline, not remembered, so a refreshed Card recomputes instead of staying stale.
    val metaLine = DetailFormatting.movieMetaLine(rememberUiStrings(), card.productionYear, card.runtimeTicks)
    val rating = detail?.officialRating?.takeIf { it.isNotBlank() }
    val genres = detail?.genres.orEmpty().filter { it.isNotBlank() }.take(3)
    val chipsShow = movieChipsShow(detailLoaded, rating != null, genres.size)
    if (metaLine == null && chipsShow == RegionShow.GONE) return

    val fade = rememberRegionAlpha(chipsShow)
    val chipHeight = rememberTextLineHeight(GENRE_CHIP_STYLE) + GENRE_CHIP_VPAD * 2
    FlowRow(
        modifier = Modifier.heightIn(min = if (chipsShow == RegionShow.GONE) 0.dp else chipHeight),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        metaLine?.let {
            BasicText(text = it, modifier = Modifier.align(Alignment.CenterVertically), style = DETAIL_META_LINE_STYLE)
        }
        when (chipsShow) {
            RegionShow.SKELETON -> {
                val pulse = rememberSkeletonPulseAlpha()
                GenreChipSkeleton(pulse, width = 56.dp)
                GenreChipSkeleton(pulse, width = 64.dp)
            }
            RegionShow.CONTENT -> {
                val fadeLayer = Modifier.graphicsLayer {
                    alpha = fade.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                rating?.let { RatingBadge(it, fadeLayer.align(Alignment.CenterVertically)) }
                genres.forEach { GenreChip(it, fadeLayer.align(Alignment.CenterVertically)) }
            }
            RegionShow.GONE -> Unit
        }
    }
}

@Composable
private fun RatingBadge(rating: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.background(JellybeamTheme.GlassSelected, PILL_SHAPE).padding(horizontal = 10.dp, vertical = GENRE_CHIP_VPAD)) {
        BasicText(text = rating, style = GENRE_CHIP_STYLE)
    }
}

@Composable
private fun GenreChip(name: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(JellybeamTheme.GlassSurface, PILL_SHAPE)
            .border(1.dp, JellybeamTheme.GlassBorder, PILL_SHAPE)
            .padding(horizontal = 10.dp, vertical = GENRE_CHIP_VPAD),
    ) {
        BasicText(text = name, style = GENRE_CHIP_STYLE)
    }
}

/** §4 item 5's Movie button row: Play/Resume, then the `···` door at position two (docs/19 rules
 * 1-2), then the outlined Trailer pill when [showTrailer] (docs/19 §1.3). The door renders even
 * with no primary action, so this row is never empty.
 */
@Composable
private fun MovieActionRow(
    card: Card,
    action: DetailFormatting.PrimaryAction,
    focusRequester: FocusRequester?,
    doorFocusRequester: FocusRequester?,
    memory: FocusMemory,
    onOpenMenu: () -> Unit,
    showTrailer: Boolean,
    onTrailer: () -> Unit,
    onPlayStarted: () -> Unit,
) {
    val context = LocalContext.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(TvDesign.RowGap),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (action != DetailFormatting.PrimaryAction.None) {
            val label = when (action) {
                is DetailFormatting.PrimaryAction.Playable -> action.label
                is DetailFormatting.PrimaryAction.Unavailable -> action.label
                DetailFormatting.PrimaryAction.None -> ""
            }
            PrimaryPillButton(
                label = label,
                enabled = action is DetailFormatting.PrimaryAction.Playable,
                onClick = {
                    if (action is DetailFormatting.PrimaryAction.Playable) {
                        onPlayStarted()
                        PerfLog.markStartup("playback.click")
                        if (card.itemType == "TvChannel") {
                            context.startActivity(android.content.Intent(context, tv.jellybeam.player.LiveChannelActivity::class.java)
                                .putExtra("channel", card.id).putExtra("name", card.name))
                        } else PlaybackActivity.launch(action.targetId)
                    }
                },
                memory = memory,
                key = "action:primary",
                focusRequester = focusRequester,
                preloadItemId = (action as? DetailFormatting.PrimaryAction.Playable)?.targetId?.takeUnless { card.itemType == "TvChannel" },
            )
        }
        MenuDoorPill(
            onOpen = onOpenMenu,
            memory = memory,
            focusRequester = doorFocusRequester,
        )
        if (showTrailer) {
            PrimaryPillButton(
                label = stringResource(R.string.discover_action_trailer),
                enabled = true,
                onClick = onTrailer,
                memory = memory,
                key = "action:trailer",
                primary = false,
            )
        }
    }
}

// Shared building blocks

/**
 * docs/23-detail-layout-rules.md Rule 2's hard clamp: 4 lines, ellipsized, with a focusable
 * [MoreStop] appearing only when the clamp actually bit (`hasVisualOverflow`, not a line-count
 * guess).
 */
@Composable
internal fun OverviewBlock(text: String?, color: Color, memory: FocusMemory, moreKey: String, onMore: () -> Unit) {
    if (text.isNullOrBlank()) return
    var clamped by remember(text) { mutableStateOf(false) }
    // The stop is part of the overview, not a sibling row: 4dp under the text, so the caller's own
    // row gap applies once.
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(
            text = text,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { clamped = it.hasVisualOverflow },
            style = TextStyle(fontFamily = JellybeamTheme.Archivo, fontWeight = FontWeight.Normal, color = color, fontSize = TvDesign.Body, lineHeight = 23.sp),
        )
        if (clamped) {
            MoreStop(memory = memory, moreKey = moreKey, onMore = onMore)
        }
    }
}

/** [OverviewBlock]'s own "MORE ↓" focus stop -- opens [SynopsisPanel]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MoreStop(memory: FocusMemory, moreKey: String, onMore: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    Pill(
        label = stringResource(R.string.detail_more),
        focused = isFocused,
        metrics = PillMetrics(30.dp, 12.dp, 0.dp, 0.dp, TvDesign.Caption),
        modifier = Modifier.focusKey(memory, moreKey),
        action = Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onMore),
    )
}

/**
 * The credits region: a one-line skeleton while the detail record loads, the prose line when it has
 * a director, writer or studio, nothing otherwise (docs/11 §Loading state).
 */
@Composable
private fun CreditsRegion(
    strings: UiStrings,
    itemDetailLoaded: Boolean,
    directors: List<String>?,
    writers: List<String>?,
    studios: List<String>?,
) {
    val lines = remember(strings, directors, writers, studios) { DetailFormatting.creditsLines(strings, directors, writers, studios) }
    RegionReveal(
        show = regionShow(itemDetailLoaded, !lines.isEmpty),
        skeleton = { CreditsSkeleton() },
        content = { CreditsLine(lines) },
    )
}

/**
 * docs/23-detail-layout-rules.md Rule 3: director/writer/studio as one non-wrapping prose line of
 * whole names, the rest counted as "+N"; the pick is [DetailFormatting.creditsFit] over measured
 * widths. Segments take their natural width; only when one name each overflows do they share the
 * row by [creditsWeight] and ellipsize.
 */
@Composable
private fun CreditsLine(lines: DetailFormatting.CreditsLines) {
    if (lines.isEmpty) return
    val directedBy = stringResource(R.string.detail_directed_by)
    val writtenBy = stringResource(R.string.detail_written_by)
    val resources = LocalContext.current.resources
    val moreText: (Int) -> String = { hidden -> resources.getString(R.string.detail_people_more, hidden) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints {
        val maxWidthPx = constraints.maxWidth
        val fit = remember(lines, maxWidthPx, measurer, density) {
            if (maxWidthPx == Constraints.Infinity) {
                DetailFormatting.CreditsFit(lines.directors.size, lines.writers.size, lines.studio != null)
            } else {
                fun width(text: String, style: TextStyle) = measurer.measure(text = text, style = style).size.width.toFloat()
                val gap = with(density) { CREDITS_LABEL_GAP.toPx() }
                fun group(label: String, names: List<String>) =
                    DetailFormatting.CreditsGroupWidths(width(label, CREDITS_LABEL_STYLE) + gap, names.map { width(it, CREDITS_NAMES_STYLE) })
                DetailFormatting.creditsFit(
                    directors = group(directedBy, lines.directors),
                    writers = group(writtenBy, lines.writers),
                    studio = lines.studio?.let { width(it, CREDITS_STUDIO_STYLE) },
                    comma = width(", ", CREDITS_NAMES_STYLE),
                    separator = width(BOX_SEPARATOR, CREDITS_SEPARATOR_STYLE),
                    more = { width(moreText(it), CREDITS_NAMES_STYLE) },
                    maxWidth = maxWidthPx.toFloat(),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            var needsSeparator = false
            listOf(directedBy to (lines.directors to fit.directors), writtenBy to (lines.writers to fit.writers)).forEach { (label, group) ->
                val (names, shown) = group
                if (shown == 0) return@forEach
                if (needsSeparator) CreditsSeparator()
                needsSeparator = true
                val text = DetailFormatting.creditsNames(names, shown, moreText)
                Row(modifier = if (fit.fits) Modifier else Modifier.weight(creditsWeight(text), fill = false), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(text = label, style = CREDITS_LABEL_STYLE)
                    Box(modifier = Modifier.width(CREDITS_LABEL_GAP))
                    BasicText(
                        text = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                        style = CREDITS_NAMES_STYLE,
                    )
                }
            }
            val studio = lines.studio
            if (studio != null && fit.studio) {
                if (needsSeparator) CreditsSeparator()
                BasicText(
                    text = studio,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (fit.fits) Modifier else Modifier.weight(creditsWeight(studio), fill = false),
                    style = CREDITS_STUDIO_STYLE,
                )
            }
        }
    }
}

private val CREDITS_LABEL_GAP = 6.dp

/** A segment's row share is proportional to its text length: equal weights would hand a short name
 * a third of the row it can't use, and Compose never redistributes a weighted child's unused share.
 */
private fun creditsWeight(text: String): Float = (text.length + 12).toFloat()

@Composable
private fun CreditsSeparator() {
    BasicText(text = BOX_SEPARATOR, style = CREDITS_SEPARATOR_STYLE)
}

/**
 * The full-synopsis panel [MoreStop] opens: a full-screen scrim, D-pad Up/Down scrolls the
 * overview, Left/Right/Select are swallowed, and Back closes it -- [onClose] returns focus to the
 * [MoreStop] that opened it via [tv.jellybeam.ui.focus.placeByKeys].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SynopsisPanel(
    title: String,
    overview: String,
    open: Boolean,
    onClose: () -> Unit,
    isTop: Boolean,
) {
    val focusGate = LocalFocusGate.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val requester = remember { FocusRequester() }
    val density = LocalDensity.current
    val scrollStepPx = with(density) { 80.dp.toPx() }

    // docs/19 §1.5: the panel owns Left, so the drawer's "focus can't move left" open gesture
    // stands down while it is composed (every caller composes it only while shown).
    OwnDrawerLeft()

    LaunchedEffect(open) {
        if (open) requestFocusWithRetry(focusGate) { requester.requestFocus() }
    }
    BackHandler(enabled = isTop && open) { onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JellybeamTheme.Notte.copy(alpha = 0.72f))
            .padding(horizontal = TvDesign.SafeHorizontal, vertical = TvDesign.SafeVertical)
            .focusRequester(requester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { scope.launch { scrollState.animateScrollBy(-scrollStepPx) }; true }
                    Key.DirectionDown -> { scope.launch { scrollState.animateScrollBy(scrollStepPx) }; true }
                    Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter -> true
                    else -> false
                }
            },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .width(620.dp)
                .detailFrostedPanel()
                .padding(26.dp),
        ) {
            BasicText(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = DETAIL_TITLE_STYLE.copy(fontSize = TvDesign.Title, lineHeight = 31.sp),
            )
            Box(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scrollState),
            ) {
                BasicText(
                    text = overview,
                    style = TextStyle(fontFamily = JellybeamTheme.Archivo, color = JellybeamTheme.Panna2, fontSize = TvDesign.Body, lineHeight = 24.sp),
                )
            }
        }
    }
}

/** docs/23: Series and Episode pages share one structure, so their content starts at one inset. */
private val DETAIL_CONTENT_TOP = 48.dp

private const val DETAIL_BACKDROP_WIDTH_PX = 1280u

/**
 * The full-bleed backdrop image every screen above uses. [CardArtImage]'s no-art fallback
 * ([tv.jellybeam.ui.cards.PlaceholderTile]) renders the item's name centered on the tile, which would
 * duplicate the real title already overlaid in the text column -- so a missing backdrop renders a
 * flat panel with no text instead, same special-case [HeroPoster] uses.
 */
@Composable
internal fun DetailBackdropImage(card: Card, artSource: ArtSource, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        // A fixed 960 px rendition, not the full-width bucket: the left third sits under a
        // near-opaque scrim, so the extra pixels buy nothing but decode time.
        val widthPx = DETAIL_BACKDROP_WIDTH_PX
        val backdropImageUrl = remember(widthPx) {
            { itemId: String, kind: ImageKind, tag: String ->
                // docs/10-perf-logging.md `detail.backdrop`: arms on the exact URL this
                // request will resolve to, so its own successful Coil decode -- reported
                // globally by PerfImageEventListener -- fires the mark.
                AppGraph.gateway.imageUrl(itemId, kind, tag, widthPx)
                    ?.also { PerfLog.armDetailImageMark("detail.backdrop", it) }
            }
        }
        if (artSource == ArtSource.None) {
            Box(modifier = Modifier.fillMaxSize().background(JellybeamTheme.SurfacePanel))
        } else {
            CardArtImage(
                source = artSource,
                imageUrl = backdropImageUrl,
                itemName = card.name,
                contentAlpha = if (card.isVirtual) 0.4f else 1f,
                blurhash = card.blurhash,
                placeholderDimAlpha = BACKDROP_PLACEHOLDER_DIM,
                modifier = Modifier.fillMaxSize(),
                aspect = WIDE_ART_ASPECT,
                fadeFromDisk = true,
            )
        }
    }
}

/** Series/Movie hero poster: 2:3, 3dp radius, drop shadow. Missing art is a flat SURFACE_PANEL rect
 * -- no name text, same reasoning as [DetailBackdropImage].
 */
@Composable
private fun HeroPoster(card: Card, modifier: Modifier = Modifier) {
    // Computed inline, not remembered, so a refreshed Card recomputes instead of staying stale.
    val artSource = DetailFormatting.heroPosterArtSource(card)
    val density = LocalDensity.current
    val posterWidthPx = remember(density) { CardFormatting.bucketedImageWidth(with(density) { HERO_POSTER_WIDTH.roundToPx() }) }
    val posterImageUrl = remember(posterWidthPx) {
        { itemId: String, kind: ImageKind, tag: String ->
            // docs/10-perf-logging.md `detail.poster`: same arm-by-URL shape as
            // [DetailBackdropImage]'s `detail.backdrop`.
            AppGraph.gateway.imageUrl(itemId, kind, tag, posterWidthPx)
                ?.also { PerfLog.armDetailImageMark("detail.poster", it) }
        }
    }
    // Home's POSTER shelf and the library grid both request this item's poster at the shared 240
    // bucket (docs/07 §1); reusing that URL as a memory-cache key shows the already-resident
    // bitmap immediately instead of a blurhash while the sharper 360 rendition loads in.
    val placeholderMemoryCacheKey = remember(artSource) {
        artSource?.let { source ->
            CardFormatting.resolveArtUrl(source) { itemId, kind, tag -> AppGraph.gateway.imageUrl(itemId, kind, tag, 240u) }
        }?.let { MemoryCache.Key(it) }
    }

    Box(
        modifier = modifier
            .size(HERO_POSTER_WIDTH, HERO_POSTER_HEIGHT)
            .clip(RoundedCornerShape(HERO_POSTER_RADIUS)),
    ) {
        if (artSource == null || artSource == ArtSource.None) {
            Box(modifier = Modifier.fillMaxSize().background(JellybeamTheme.SurfacePanel))
        } else {
            CardArtImage(
                source = artSource,
                imageUrl = posterImageUrl,
                itemName = card.name,
                contentAlpha = 1f,
                blurhash = card.blurhash,
                placeholderDimAlpha = BACKDROP_PLACEHOLDER_DIM,
                placeholderMemoryCacheKey = placeholderMemoryCacheKey,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * docs/11 §4 item 3: the Movie eyebrow, `LIBRARY │ ENDS 11:24 PM │ ADDED 2 DAYS AGO`. It owns the
 * minute clock so only this region recomposes when the finish time moves.
 */
@Composable
private fun MovieEyebrowRegion(
    card: Card,
    libraryName: String?,
    libraryNameLoaded: Boolean,
    dateCreated: String?,
    itemDetailLoaded: Boolean,
) {
    val strings = rememberUiStrings()
    val context = LocalContext.current
    val nowMillis = rememberMinuteClock()
    val timeFormat = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val parts = remember(strings, card.id, libraryName, dateCreated, nowMillis, card.runtimeTicks, card.positionTicks, timeFormat) {
        val endsAt = endsAtLabel(card.runtimeTicks, card.positionTicks, nowMillis, ZoneId.systemDefault()) { timeFormat.format(Date(it)) }
        DetailFormatting.movieEyebrow(strings, libraryName, endsAt, dateCreated, Instant.ofEpochMilli(nowMillis))
    }
    RegionReveal(
        show = movieEyebrowShow(libraryNameLoaded, itemDetailLoaded, parts.isNotEmpty()),
        skeleton = { EyebrowSkeleton() },
        content = { EyebrowParts(parts) },
    )
}

/** One-line eyebrow: library name (shrinks and ellipsizes first), then each status part behind a Hairline `│` with 7dp each side. */
@Composable
private fun EyebrowParts(parts: List<EyebrowPart>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { index, part ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = EYEBROW_DIVIDER_GAP)
                        .size(width = 1.dp, height = EYEBROW_DIVIDER_HEIGHT)
                        .background(JellybeamTheme.Hairline),
                )
            }
            val isLibrary = part.kind == EyebrowKind.LIBRARY
            BasicText(
                text = part.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isLibrary) Modifier.weight(1f, fill = false) else Modifier,
                style = if (isLibrary) GENRE_CHIP_STYLE else EYEBROW_STYLE,
            )
        }
    }
}

private val EYEBROW_DIVIDER_GAP = 7.dp
private val EYEBROW_DIVIDER_HEIGHT = 12.dp

@Composable
internal fun EyebrowText(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        style = EYEBROW_STYLE,
    )
}

/** A resumable item's progress bar and remaining time. */
@Composable
private fun ResumeProgressRow(fraction: Float, remainingLabel: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .width(220.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(JellybeamTheme.GlassSelected),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(JellybeamTheme.Panna),
            )
        }
        remainingLabel?.let {
            BasicText(text = it, style = EYEBROW_STYLE)
        }
    }
}

@Composable
internal fun PrimaryPillButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    memory: FocusMemory,
    key: String,
    focusRequester: FocusRequester? = null,
    preloadItemId: String? = null,
    /** `false` draws the compact glass secondary action (docs/19 §1.3's Trailer). */
    primary: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val focused = enabled && isFocused
    var pressed by remember { mutableStateOf(false) }
    if (!focused && pressed) pressed = false
    val fill = when {
        focused -> JellybeamTheme.Panna
        enabled && primary -> JellybeamTheme.GlassSelected
        else -> JellybeamTheme.GlassSurface
    }
    val ink = when {
        focused -> JellybeamTheme.Notte
        enabled -> JellybeamTheme.Panna
        else -> JellybeamTheme.Panna2
    }
    val borderColor = if (enabled && primary) JellybeamTheme.HairlineStrong else JellybeamTheme.GlassBorder
    val height = if (primary) ACTION_BUTTON_HEIGHT else SECONDARY_ACTION_HEIGHT

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .focusKey(memory, key)
            .heightIn(min = height)
            .widthIn(min = if (primary) ACTION_BUTTON_MIN_WIDTH else 0.dp)
            .let { if (enabled) it.tvPressTracker(onPressedChange = { p -> pressed = p }) else it }
            .tvControlLift(focused, PILL_SHAPE, pressed = pressed)
            .background(fill, PILL_SHAPE)
            .let { if (!focused) it.border(1.dp, borderColor, PILL_SHAPE) else it }
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .onFocusChanged { focusState ->
                preloadItemId?.let { itemId ->
                    if (enabled && focusState.isFocused) {
                        PreloadOnDwell.default.onPlayableActionFocused(itemId)
                    } else {
                        PreloadOnDwell.default.onCardUnfocused(itemId)
                    }
                }
            }
            .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (primary) ACTION_BUTTON_HPADDING else 15.dp, vertical = 4.dp),
    ) {
        if (enabled && primary) GlyphIcon(PlayGlyph, ink, 17.dp)
        BasicText(
            text = label,
            maxLines = if (enabled) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = JellybeamTheme.Archivo,
                fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
                color = ink,
                fontSize = if (primary) TvDesign.Body else TvDesign.Caption,
            ),
        )
    }
}

private fun specWeightColor(weight: DetailFormatting.SpecWeight): Color = when (weight) {
    DetailFormatting.SpecWeight.BASELINE -> JellybeamTheme.Panna2
    DetailFormatting.SpecWeight.NOTABLE, DetailFormatting.SpecWeight.BEST_IN_CLASS -> JellybeamTheme.Panna
    DetailFormatting.SpecWeight.WARNING -> JellybeamTheme.Ambra
}

/**
 * §2 item 4 / §4 item 7's spec strip keeps each media field together when the panel narrows the page.
 */
@Composable
private fun SpecStripRow(fields: List<DetailFormatting.SpecField>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier
            .background(JellybeamTheme.GlassSurface, UP_NEXT_PANEL_SHAPE)
            .border(1.dp, JellybeamTheme.GlassBorder, UP_NEXT_PANEL_SHAPE)
            .padding(horizontal = SPEC_PILL_HPAD, vertical = SPEC_PILL_VPAD),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        fields.forEach { field ->
            BasicText(
                text = field.value,
                style = SPEC_TEXT_STYLE.copy(color = specWeightColor(field.weight)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val EDGE_FADE_WIDTH = 48.dp
private val EDGE_FADE_LEFT_BRUSH = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(JellybeamTheme.Notte, Color.Transparent))
private val EDGE_FADE_RIGHT_BRUSH = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, JellybeamTheme.Notte))

@Composable
internal fun EdgeFadedLazyRow(listState: LazyListState, height: Dp, content: @Composable () -> Unit) {
    val showLeftFade by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
    val showRightFade by remember(listState) { derivedStateOf { listState.canScrollForward } }

    Box(modifier = Modifier.fillMaxWidth()) {
        content()
        if (showLeftFade) {
            Box(modifier = Modifier.align(Alignment.CenterStart).width(EDGE_FADE_WIDTH).height(height).background(EDGE_FADE_LEFT_BRUSH))
        }
        if (showRightFade) {
            Box(modifier = Modifier.align(Alignment.CenterEnd).width(EDGE_FADE_WIDTH).height(height).background(EDGE_FADE_RIGHT_BRUSH))
        }
    }
}

@Composable
internal fun SectionHeader(textRes: Int) {
    // At the page margin, where the row's content padding puts its first card and CastRow puts
    // its own label.
    BasicText(
        text = stringResource(textRes),
        modifier = Modifier.padding(start = PAGE_MARGIN),
        style = TextStyle(fontFamily = JellybeamTheme.Archivo, fontWeight = FontWeight.SemiBold, color = JellybeamTheme.Panna, fontSize = TvDesign.Section),
    )
}

// docs/23-detail-layout-rules.md Rule 5's own [CastRow] figure.
internal val CAST_CARD_WIDTH = 84.dp
internal val CAST_AVATAR_SIZE = 64.dp
internal val CAST_ROW_GAP = 22.dp

/**
 * The Cast row: one treatment for all three screens (docs/23-detail-layout-rules.md Rule 5's
 * fixed-size, truncating cards). [showHeader] is Series/Movie's "CAST" label; [showRole] is
 * Series/Movie's role line (Episode has neither).
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun CastRow(
    members: List<PersonInfo>,
    onOpenPerson: (PersonInfo) -> Unit,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    showRole: Boolean = true,
    showHeader: Boolean = false,
    // docs/19 §1.5 FIX D: defaults mean "no slicing", keeping any other/future caller safe.
    contentWidth: Dp = 0.dp,
    active: Boolean = false,
) {
    if (members.isEmpty()) return
    // FIX D: whole cast cards only while the panel is open (see [rememberCardWindow]).
    // [window.startIndex] widens each rendered item's key so scroll-position-by-key survives a
    // close; [ShelfEntry] stays keyed by the composed (rendered-relative) index since `enter`
    // reads [listState] in that same space.
    val window = rememberCardWindow(members, listState, contentWidth, CAST_CARD_WIDTH, CAST_ROW_GAP, active)

    // docs/11 §Loading state: the role line's height is reserved on every card of a role-showing
    // row, so the row's height does not depend on which portraits are composed.
    val lines = rememberLineHeights()
    val roleLineHeight = lines.of(CAST_ROLE_STYLE)
    // The row's own height (docs/23 Rule 5): the edge fades are sized to it, so showing one can
    // never make the row taller than its skeleton.
    val rowHeight = DETAIL_SHELF_FOCUS_ROOM * 2 + CAST_AVATAR_SIZE + CAST_NAME_GAP + lines.of(CAST_NAME_STYLE) +
        if (showRole) CAST_ROLE_GAP + roleLineHeight else 0.dp
    val density = LocalDensity.current
    val avatarWidthPx = remember(density) { CardFormatting.bucketedImageWidth(with(density) { CAST_AVATAR_SIZE.roundToPx() }) }
    val avatarImageUrl = remember(avatarWidthPx) {
        { itemId: String, kind: ImageKind, tag: String ->
            AppGraph.gateway.imageUrl(itemId, kind, tag, avatarWidthPx)
                ?.also { PerfLog.armDetailImageMarkMember("detail.castArt", it) }
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(CAST_HEADER_GAP)) {
        if (showHeader) {
            BasicText(
                text = stringResource(R.string.detail_cast).uppercaseUi(),
                modifier = Modifier.padding(start = PAGE_MARGIN),
                style = CAST_HEADER_STYLE,
            )
        }
        // Same shelf scroll rule as the episode shelf and Home's rows: the focused portrait pins
        // at the page margin; entry follows [ShelfEntry].
        val shelfEntry = remember { ShelfEntry() }
        EdgeFadedLazyRow(listState = listState, height = rowHeight) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShelfBringIntoViewSpec(startMargin = PAGE_MARGIN)) {
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(CAST_ROW_GAP),
                    contentPadding = PaddingValues(horizontal = PAGE_MARGIN, vertical = DETAIL_SHELF_FOCUS_ROOM),
                    modifier = Modifier
                        .focusProperties { enter = { shelfEntry.target(memory, listState, window.items.size) } }
                        .focusGroup(),
                ) {
                    itemsIndexed(window.items, key = { index, person -> "${window.startIndex + index}-${person.id}" }) { index, person ->
                        val requester = shelfEntry.requester(index)
                        CastPortrait(
                            person = person,
                            imageUrl = avatarImageUrl,
                            memory = memory,
                            key = "person:${person.id}",
                            showRole = showRole,
                            roleLineHeight = roleLineHeight,
                            focusRequester = requester,
                            onClick = { onOpenPerson(person) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CastPortrait(
    person: PersonInfo,
    imageUrl: (itemId: String, kind: ImageKind, tag: String) -> String?,
    memory: FocusMemory,
    key: String,
    showRole: Boolean,
    roleLineHeight: Dp,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    // The whole card is the focus target (the ring still draws on the portrait): the shelf scroll
    // rule pins the focused node's leading edge at the page margin, and a centered portrait would
    // nudge the row.
    Column(
        modifier = Modifier
            .width(CAST_CARD_WIDTH)
            .focusKey(memory, key)
            .focusRequester(focusRequester)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(CAST_AVATAR_SIZE)
                .tvControlLift(isFocused, CircleShape)
                .focusRing(
                    isFocused = isFocused,
                    cornerRadius = CAST_AVATAR_SIZE / 2,
                    color = TvDesign.FocusRingColor,
                    width = TvDesign.FocusRingWidth,
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(JellybeamTheme.SurfaceRaised),
            ) {
                CardArtImage(
                    source = ArtSource.Own(person.id!!, person.primaryImageTag!!, ImageKind.PRIMARY),
                    imageUrl = imageUrl,
                    itemName = person.name.orEmpty(),
                    contentAlpha = 1f,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(modifier = Modifier.height(CAST_NAME_GAP))
        BasicText(
            text = person.name.orEmpty(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            style = CAST_NAME_STYLE,
        )
        if (showRole) {
            Box(modifier = Modifier.height(CAST_ROLE_GAP))
            Box(modifier = Modifier.fillMaxWidth().height(roleLineHeight)) {
                person.role?.takeIf { it.isNotBlank() }?.let { role ->
                    BasicText(
                        text = role,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                        style = CAST_ROLE_STYLE,
                    )
                }
            }
        }
    }
}

private val SIMILAR_ROW_FADE_HEIGHT = POSTER_CELL_WIDTH * 1.5f + 40.dp

// docs/19 §1.5 FIX D: this row's own card width + gap, for [rememberCardWindow].
internal val SIMILAR_CARD_GAP = 16.dp

/** The "Similar Titles" rail (Series and Movie only -- an Episode page never fetches it, see
 * [DetailViewModel]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimilarRow(
    items: List<Card>,
    onOpenDetail: (Card) -> Unit,
    memory: FocusMemory,
    listState: LazyListState = rememberLazyListState(),
    // docs/19 §1.5 FIX D: defaults mean "no slicing" -- see [CastRow]'s doc on the same pair.
    contentWidth: Dp = 0.dp,
    active: Boolean = false,
) {
    if (items.isEmpty()) return
    val density = LocalDensity.current
    val posterWidthPx = remember(density) { CardFormatting.bucketedImageWidth(with(density) { POSTER_CELL_WIDTH.roundToPx() }) }
    val posterImageUrl = remember(posterWidthPx) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, posterWidthPx) }
    }
    // FIX D: whole poster cards only while the panel is open.
    val window = rememberCardWindow(items, listState, contentWidth, POSTER_CELL_WIDTH, SIMILAR_CARD_GAP, active)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(R.string.detail_similar_titles)
        // Shelf scroll rule, same reason as [CastRow].
        EdgeFadedLazyRow(listState = listState, height = SIMILAR_ROW_FADE_HEIGHT) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShelfBringIntoViewSpec(startMargin = PAGE_MARGIN)) {
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(SIMILAR_CARD_GAP),
                    contentPadding = PaddingValues(horizontal = PAGE_MARGIN, vertical = DETAIL_SHELF_FOCUS_ROOM),
                ) {
                    itemsIndexed(window.items, key = { _, similarCard -> similarCard.id }) { _, item ->
                        var isFocused by remember(item.id) { mutableStateOf(false) }
                        PosterCard(
                            card = item,
                            isFocused = isFocused,
                            imageUrl = posterImageUrl,
                            onClick = { onOpenDetail(item) },
                            modifier = Modifier.focusKey(memory, "similar:${item.id}").onFocusChanged { isFocused = it.isFocused },
                        )
                    }
                }
            }
        }
    }
}

/** docs/10 `detail.focus`: one mark per push, on the first focus gain. */
internal fun markDetailFocusOnce(marked: BooleanArray, state: FocusState) {
    if (state.hasFocus && !marked[0]) {
        marked[0] = true
        PerfLog.markDetailPhase("detail.focus")
    }
}
