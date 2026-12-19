package tv.jellybeam.ui.home.classic

import tv.jellybeam.TvDesign
import android.util.Log
import android.view.ViewTreeObserver
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import tv.jellybeam.ui.nav.HOME_BRAND_HEIGHT
import tv.jellybeam.ui.nav.HOME_NAV_HEIGHT
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.jellybeam.ui.music.pressPlayOnAlbum
import tv.jellybeam.AppGraph
import tv.jellybeam.JellybeamTheme
import tv.jellybeam.R
import tv.jellybeam.i18n.rememberUiStrings
import tv.jellybeam.perf.PerfLog
import tv.jellybeam.player.PlaybackActivity
import tv.jellybeam.player.music.MusicSource
import tv.jellybeam.ui.music.SQUARE_ART
import tv.jellybeam.ui.music.SquareCard
import tv.jellybeam.ui.music.albumArt
import tv.jellybeam.ui.music.isMusicLibrary
import tv.jellybeam.ui.music.rememberMusicImageUrl
import tv.jellybeam.ui.cards.WIDE_ART_ASPECT
import tv.jellybeam.ui.cards.BACKDROP_PLACEHOLDER_DIM
import tv.jellybeam.ui.cards.CARD_TITLE_BLOCK_HEIGHT
import tv.jellybeam.ui.cards.CardArtImage
import tv.jellybeam.ui.cards.CardFormatting
import tv.jellybeam.ui.cards.POSTER_CELL_WIDTH
import tv.jellybeam.ui.cards.PosterCard
import tv.jellybeam.ui.cards.PreloadOnDwell
import tv.jellybeam.ui.cards.ResumeCard
import tv.jellybeam.ui.cards.rememberShelfBringIntoViewSpec
import tv.jellybeam.ui.cards.SkeletonBlock
import tv.jellybeam.ui.cards.rememberSkeletonPulseAlpha
import tv.jellybeam.ui.common.ActiveWhileTop
import tv.jellybeam.ui.common.Dissolve
import tv.jellybeam.ui.common.NudgeDirection
import tv.jellybeam.ui.common.PILL_SHAPE
import tv.jellybeam.ui.common.Pill
import tv.jellybeam.ui.common.PillMetrics
import tv.jellybeam.ui.common.PlayGlyph
import tv.jellybeam.ui.common.rememberEdgeNudgeState
import tv.jellybeam.ui.common.tvEdgeNudge
import tv.jellybeam.ui.focus.LocalFocusGate
import tv.jellybeam.ui.focus.FocusMemory
import tv.jellybeam.ui.focus.FocusRestorer
import tv.jellybeam.ui.focus.FocusTarget
import tv.jellybeam.ui.focus.RefreshRestoreOwner
import tv.jellybeam.ui.focus.rememberRefreshRestoreOwner
import tv.jellybeam.ui.focus.asFocusTarget
import tv.jellybeam.ui.focus.focusKey
import tv.jellybeam.ui.focus.invokerFor
import tv.jellybeam.ui.focus.LocalFocusSeat
import tv.jellybeam.ui.focus.restoreOnRefresh
import tv.jellybeam.ui.focus.rememberFocusMemory
import tv.jellybeam.ui.focus.ringClearScrollDistance
import tv.jellybeam.ui.focus.restoreNow
import tv.jellybeam.ui.home.common.DrawerFocusRestore
import tv.jellybeam.ui.home.common.EmptyLibraryState
import tv.jellybeam.ui.home.common.HomeClock
import tv.jellybeam.ui.nav.LocalHomeNavRequester
import tv.jellybeam.ui.nav.LocalNavHoldingContent
import tv.jellybeam.ui.home.common.HomeMarks
import tv.jellybeam.ui.home.common.homeRevealStart
import tv.jellybeam.ui.home.common.HomeSyncStatusPill
import tv.jellybeam.ui.theme.BackdropScrim
import tv.jellybeam.ui.theme.JellybeamHeaderLockup
import uniffi.jellybeam_core.Card
import uniffi.jellybeam_core.ImageKind

/** The cross-screen safe area. */
private val PAGE_MARGIN = TvDesign.SafeHorizontal

private val CELL_GAP = TvDesign.RowItemGap
private val SHELF_GAP = TvDesign.SectionGap
private val SHELF_HEADING_GAP = 6.dp

/** [ResumeCard]/[tv.jellybeam.ui.cards.PosterCard]'s shared text-block height below their art, so
 * [EdgeFadedRow]'s left-gutter fade sizes to a scrolled-off card's full height, not just its art.
 */
private val CARD_TEXT_BLOCK_HEIGHT = 4.dp + CARD_TITLE_BLOCK_HEIGHT + 19.dp

/** Bottom clearance for the scrolling Column beyond [SHELF_GAP]: a focused card's ring/scale
 * extends past its own measured bounds (docs/07 §4/§6), so the last shelf needs more room.
 */
private val BOTTOM_CONTENT_PADDING = TvDesign.SafeVertical

/** The hero content below the floating navigation; the artwork also extends behind the chrome. */
private val HERO_HEIGHT = 254.dp
private val HERO_BUTTON_GAP = TvDesign.RowGap
private const val HERO_TEXT_COLUMN_WIDTH_FRACTION = 0.62f
private val HERO_BUTTON = PillMetrics(
    height = 44.dp,
    padding = 20.dp,
    gap = 8.dp,
    glyph = 18.dp,
    text = TvDesign.Body,
)

/** Resume progress bar: fixed width, not `fillMaxWidth`. */
private val HERO_PROGRESS_BAR_WIDTH = 230.dp
private val HERO_PROGRESS_BAR_HEIGHT = 4.dp
private val HERO_PROGRESS_LABEL_GAP = 10.dp

/** docs/07 §4: gradient overlay at a shelf's trailing/right scroll edge -- see
 * [LEFT_GUTTER_FADE_WIDTH] for why the leading edge differs.
 */
private val EDGE_FADE_WIDTH = 48.dp

/**
 * Exactly [PAGE_MARGIN] wide -- full [JellybeamTheme.Notte] at x0, transparent at x40dp -- covering
 * precisely the safe-area gutter a scrolled-off card's cropped edge sits in. The focused card
 * rests flush at the [PAGE_MARGIN] inset (see [tv.jellybeam.ui.cards.rememberShelfBringIntoViewSpec]),
 * so the wider [EDGE_FADE_WIDTH] would dim its leading edge at rest; the trailing edge keeps it.
 */
private val LEFT_GUTTER_FADE_WIDTH = PAGE_MARGIN

/**
 * Hoisted to file scope: these are fixed [JellybeamTheme] colors, so allocating a fresh [Brush] on
 * every recomposition ([EdgeFadedRow]'s edge fades flip on every scroll tick) was pure waste.
 * [tv.jellybeam.ui.theme.BackdropScrim] provides the hero's own two-layer wash;
 * [MASTHEAD_GRADIENT_BRUSH] is a separate, shorter gradient for the floating wordmark.
 */
private val MASTHEAD_GRADIENT_BRUSH = Brush.verticalGradient(
    0f to JellybeamTheme.Notte.copy(alpha = 0.9f),
    1f to Color.Transparent,
)

/** [HeroBackdrop]'s art dissolve duration. */
private const val HERO_ART_DISSOLVE_MS = 380

/**
 * Fades the whole hero+shelves block in as one unit the moment the first snapshot lands, no
 * per-shelf stagger. Duration/easing match [tv.jellybeam.ui.detail.DetailScreen]'s `revealHeight`
 * convention. Read inside the `graphicsLayer` lambda (draw phase), not in composition.
 */
private const val CONTENT_REVEAL_MS = 220
// The last part of the gutter stays clear of the focused art's scaled white outline.
private val EDGE_FADE_LEFT_BRUSH = Brush.horizontalGradient(0f to JellybeamTheme.Notte, 0.6f to Color.Transparent)
private val EDGE_FADE_RIGHT_BRUSH = Brush.horizontalGradient(listOf(Color.Transparent, JellybeamTheme.Notte))

/**
 * A shelf-shaped skeleton (hero block + pulsing tile rows, geometry borrowed from
 * [HeroBanner]/[Shelf]) fills the void during [tv.jellybeam.ui.home.common.HomeChrome.isLoading], cross-fading against
 * [contentRevealAlpha] as its exact inverse. Tile geometry reuses
 * [CardFormatting.resumeRowHeightDp] and [POSTER_CELL_WIDTH] so nothing visibly reflows when real
 * shelves replace the placeholders.
 */
private const val SKELETON_SHELF_COUNT = 2
private val SKELETON_TITLE_WIDTH = 140.dp
private val SKELETON_TITLE_HEIGHT = 18.dp
private val SKELETON_TITLE_RADIUS = 4.dp
/** Matches [tv.jellybeam.ui.cards.ArtBox]'s `ART_RADIUS`, duplicated since that one is private to
 * CardArt.kt.
 */
private val SKELETON_ART_RADIUS = TvDesign.CardRadius

/**
 * docs/07-home-browse-behavior.md §1-2: the core's shelves in its order ([ClassicContent.shelves]),
 * plus §1's hero banner ([ClassicContent.hero]) and §4's
 * per-shelf edge-fade overlays ([EdgeFadedRow]).
 */
// OptIn: LocalBringIntoViewSpec (the hero region's no-op focus-scroll override) is still
// experimental foundation API in 1.10.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClassicHomeScreen(
    onOpenDetail: (Card) -> Unit,
    isTop: Boolean = true,
    /** docs/29 §9 J1: the remote's Play on a focused album plays it. */
    onPlayAlbum: (albumId: String) -> Unit = ::pressPlayOnAlbum,
    viewModel: ClassicHomeViewModel = viewModel(
        factory = ClassicHomeViewModelFactory(AppGraph.gateway, AppGraph.strings, launchWarmup = AppGraph.launchWarmup),
    ),
) {
    val focusGate = LocalFocusGate.current
    val feedState by viewModel.state.collectAsState()
    val chrome = feedState.chrome
    val state = feedState.content
    // Hoisted here rather than down by [shelves] below, so the becoming-top restore effect's
    // hero/no-record branch (which needs to know whether a hero exists before deciding whether to
    // wait on [heroPositioned]) can reference it -- a local `val` isn't visible above its
    // declaration.
    val hero = state.hero
    // Same signal as [shelf0FirstCellPositioned] below, but for the hero region: set by the hero
    // wrapper Box's `onGloballyPositioned` once actually measured/placed. Hoisted with [hero] for
    // the same reason; the becoming-top restore effect's hero/no-record branch reads it.
    var heroPositioned by remember { mutableStateOf(false) }
    // One LazyListState per shelf, keyed by shelf title so a shelf's horizontal scroll position is
    // independent of its position in the shelf list. Declared up here with the other
    // restore-effect dependencies: the becoming-NON-top branch below resets stale shelf offsets
    // while this layer is hidden.
    val shelfListStates = remember { mutableStateMapOf<String, LazyListState>() }

    // This screen enters composition exactly once per signed-in session (see `JellybeamRoot`), so
    // [isTop] -- true only while Home is the visible top of the stack -- is the becoming-top
    // signal, not re-entering composition.
    //
    // Focus: this transition is also the one place a hidden Home's focus needs to be explicitly
    // reclaimed -- Compose doesn't auto-restore focus to a retained subtree just because it becomes
    // visible. docs/15-focus-and-selection.md §2-§5's shared [tv.jellybeam.ui.focus.FocusMemory]/
    // [tv.jellybeam.ui.focus.FocusRestorer] is the becoming-top restore mechanism; [homeFallback] (§2
    // rule 3) is shared with the drawer-close hook below so both fall back identically.
    val homeGroupFocusRequester = remember { FocusRequester() }
    var homeWasTop by remember { mutableStateOf(isTop) }
    // docs/15-focus-and-selection.md §3: whether any descendant of the root focus group holds
    // focus; `false` after a refresh disposes the focused shelf cell with nothing re-placing it.
    var homeHasFocus by remember { mutableStateOf(false) }

    val memory = rememberFocusMemory()
    val heroPrimaryFocusRequester = remember { FocusRequester() }
    val initialFocusRequester = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()
    val homeFallback: () -> FocusTarget? = {
        if (hero != null) heroPrimaryFocusRequester.asFocusTarget() else initialFocusRequester.asFocusTarget()
    }

    // docs/15-focus-and-selection.md §3: [RefreshRestoreOwner] owns the refresh guard's (below)
    // `restoreNow` coroutine.
    val refreshOwner = rememberRefreshRestoreOwner(isTop)
    // docs/15 §3: focus on the music bar or the drawer is still held; a refresh never takes it back.
    val seat = LocalFocusSeat.current
    DrawerFocusRestore(memory, tag = "home-drawer", onOpened = refreshOwner::ownershipLost, fallback = homeFallback)

    LaunchedEffect(isTop) {
        if (!isTop && homeWasTop) {
            // A shelf's horizontal offset is retained across push/pop, but focus only re-enters
            // one shelf (or the hero); every other shelf keeps a scroll position with no focus
            // anchor, so its first cards sit half off-screen. Reset every shelf except the one
            // focus will restore into to item 0 here (invisible while hidden) rather than on the
            // way back in. [memory.lastKey] is parsed back out of `"shelf:<id>/card:<id>"`.
            //
            // `.entries.toList()` snapshots the map before iterating: a structural change to the
            // live SnapshotStateMap during this loop's suspension points would throw
            // ConcurrentModificationException. CancellationException is rethrown, not swallowed, so
            // a becoming-top pass cancelling this same effect mid-loop actually stops it here.
            // [shelfListStates] only holds entries for mounted shelves (docs/07 §1), so a shelf
            // progressive mounting hasn't reached yet is never visited here -- nothing to reset.
            val targetShelfId = shelfIdOf(memory.lastKey)
            shelfListStates.entries.toList().forEach { (shelfId, listState) ->
                if (shelfId != targetShelfId) {
                    try {
                        listState.scrollToItem(0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Best-effort snap; a shelf that can't be reset keeps its stale offset.
                    }
                }
            }
        }
        homeWasTop = isTop
    }

    ActiveWhileTop(isTop, viewModel::setActive)

    val lifecycleOwner = LocalLifecycleOwner.current
    // Plain `remember`, not keyed on [isTop]: Home composes exactly once per session, so this must
    // never reset just because Home was hidden/revealed by navigation. `isLoading` is set false
    // exactly once, permanently, so a later refresh re-observing it is a no-op, never a re-trigger.
    // The effect tests its key, never the live state: a snapshot that lands before the first
    // effect runs must still reveal on the recomposition that carries the content, or the skeleton
    // retires before there is anything to show.
    val isLoading = chrome.isLoading
    // Decided once at first composition: a warm-up seed arrives with isLoading already false, so
    // content draws at once with no skeleton and no fade (docs/10 "Startup phases").
    val revealStart = remember { homeRevealStart(isLoading) }
    var contentRevealed by remember { mutableStateOf(revealStart.contentRevealed) }
    LaunchedEffect(isLoading) {
        if (!isLoading) {
            HomeMarks.dataReady()
            contentRevealed = true
        }
    }
    val contentRevealAlpha by animateFloatAsState(
        targetValue = if (contentRevealed) 1f else 0f,
        animationSpec = tween(CONTENT_REVEAL_MS, easing = FastOutSlowInEasing),
        label = "homeContentReveal",
    )
    // The skeleton stays composed for the whole `isLoading` window plus the cross-fade, then leaves
    // composition so its `rememberInfiniteTransition` pulse stops ticking. A plain timer keyed on
    // the one-shot flip, not the animated alpha (which would recompose every animation frame).
    var showLoadingSkeleton by remember { mutableStateOf(revealStart.showLoadingSkeleton) }
    LaunchedEffect(contentRevealed) {
        if (contentRevealed) {
            // A seeded start never showed the skeleton, so there is no cross-fade to wait out.
            if (showLoadingSkeleton) {
                delay(CONTENT_REVEAL_MS.toLong())
                showLoadingSkeleton = false
            }
            HomeMarks.revealEnd()
        }
    }
    // Set by shelf 0's first cell (`onFirstCellPositioned` in [Shelf]) once actually
    // measured/placed.
    var shelf0FirstCellPositioned by remember { mutableStateOf(false) }
    val homeScrollState = rememberScrollState()
    val continueWatchingTitle = stringResource(R.string.shelf_continue_watching)
    val nextUpTitle = stringResource(R.string.shelf_next_up)
    val favoritesTitle = stringResource(R.string.shelf_favorites)
    val latestInTemplate = stringResource(R.string.shelf_latest_in)
    val resumeArt = chrome.resumeArt
    val musicViewIds = remember(chrome.views) { chrome.views.filter { it.isMusicLibrary }.mapTo(HashSet()) { it.id } }
    val shelves = remember(state.shelves, resumeArt, musicViewIds) {
        buildShelves(state.shelves, continueWatchingTitle, nextUpTitle, favoritesTitle, resumeArt, musicViewIds) { viewName ->
            String.format(latestInTemplate, viewName)
        }
    }

    // docs/07 §1: progressive shelf mounting -- the hero plus shelves[0,1] always compose this
    // frame (shelf 0 carries the initial focus target), then [grownShelfCount] grows one shelf per
    // frame once [initialFocusPlaced], so the rest stop competing with the focus target's own image
    // requests. It only grows -- [mountedCount] clamps to [shelves]' current size without losing
    // that progress if the list briefly shrinks. [mountedShelfCount]/[initialMountCount] are pure
    // and unit-tested (ShelfAssembly.kt).
    var grownShelfCount by remember { mutableIntStateOf(0) }
    val mountedCount = mountedShelfCount(grownShelfCount, shelves.size)
    val navHoldingContent = LocalNavHoldingContent.current
    // One-shot: the moment initial focus lands (either in Home content or in the top nav bar on
    // cold start) -- the signal progressive mounting waits on so shelves aren't stalled behind nav.
    var initialFocusPlaced by remember { mutableStateOf(false) }
    val latestShelfCount by rememberUpdatedState(shelves.size)
    // Keyed on the shelf count too, so a refresh that adds a shelf resumes the trickle.
    LaunchedEffect(initialFocusPlaced, navHoldingContent, chrome.isLoading, shelves.size) {
        if (!initialFocusPlaced && !(navHoldingContent && !chrome.isLoading)) return@LaunchedEffect
        while (mountedShelfCount(grownShelfCount, latestShelfCount) < latestShelfCount) {
            withFrameNanos {}
            grownShelfCount++
        }
    }

    // docs/10-perf-logging.md `home.contentDrawn`: one-shot, the first pre-draw carrying real
    // shelf content -- registered only once [shelves] is non-empty, so it can't fire for the
    // loading skeleton, and self-removing so it never re-arms for a later refresh.
    val localView = LocalView.current
    // Plain holders, not snapshot state: a one-shot flag must not schedule a recomposition
    // inside the frames these marks measure.
    val contentDrawnMarked = remember { booleanArrayOf(false) }
    val shelvesMountedMarked = remember { booleanArrayOf(false) }
    DisposableEffect(shelves.isNotEmpty()) {
        if (!PerfLog.enabled || shelves.isEmpty() || contentDrawnMarked[0]) return@DisposableEffect onDispose {}
        contentDrawnMarked[0] = true
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                localView.viewTreeObserver.removeOnPreDrawListener(this)
                HomeMarks.contentDrawn()
                return true
            }
        }
        localView.viewTreeObserver.addOnPreDrawListener(listener)
        onDispose { localView.viewTreeObserver.removeOnPreDrawListener(listener) }
    }

    // `Modifier.clickable`'s `focusable()` asks its nearest scrollable ancestor to bring the
    // newly-focused node into view the moment it gains focus; if `requestFocus()` fires before
    // shelf 0's first cell (or the hero) is actually measured/placed, that computation reads a
    // transient/wrong position and animates the column to a wrong scroll target. Fix: [ready] stays
    // false -- so `FocusRestorer` places nothing yet -- until whichever of
    // [heroPositioned]/[shelf0FirstCellPositioned] this entry will seed has fired.
    // While top navigation holds initial focus (`navHoldingContent`), keep `FocusRestorer` gated so
    // it doesn't spin in `requestFocusUntilSuccess` against the nav's `enter = Cancel`. Once nav
    // releases focus via Down (`enterContent`), `DrawerFocusRestore`'s `onDrawerClosed` already
    // places focus via `memory.restoreNow` and marks `memory.seeded = true`, so `FocusRestorer`
    // sees a seeded memory and never races it with a second restore.
    val ready = !navHoldingContent &&
        if (shelves.isEmpty()) !chrome.isLoading else if (hero != null) heroPositioned else shelf0FirstCellPositioned

    // docs/15-focus-and-selection.md §5: scroll a not-yet-composed shelf cell into view by id
    // before `FocusRestorer`/`restoreNow` retries the lookup -- the shelf half of a
    // `"shelf:<id>/card:<id>"` key selects which [shelfListStates] entry to scroll; a hero key or a
    // gone shelf/card short-circuits to the fallback.
    memory.scrollTo = scrollTo@{ key ->
        val body = key.removePrefix("shelf:")
        if (body == key) return@scrollTo false
        val (shelfId, cardId) = body.split("/card:", limit = 2).let {
            if (it.size != 2) return@scrollTo false
            it[0] to it[1]
        }
        val targetShelfIndex = shelves.indexOfFirst { it.id == shelfId }
        if (targetShelfIndex < 0) return@scrollTo false
        if (targetShelfIndex >= mountedCount) {
            // The restore target is past progressive mounting's reach (docs/07 §1) -- mount
            // everything now so this shelf's LazyListState and cell keys exist to scroll/focus
            // into, then wait a few frames for it to actually compose.
            grownShelfCount = shelves.size
            var waited = 0
            while (shelfListStates[shelfId] == null && waited < 3) {
                withFrameNanos {}
                waited++
            }
        }
        val spec = shelves[targetShelfIndex]
        val index = spec.items.indexOfFirst { it.id == cardId }
        if (index < 0) return@scrollTo false
        val listState = shelfListStates[shelfId] ?: return@scrollTo false
        listState.scrollToItem(index)
        true
    }

    FocusRestorer(
        memory = memory,
        isTop = isTop,
        ready = ready,
        fallback = homeFallback,
        tag = "home",
    )

    // docs/15 §3: "Content/library refresh -- kept if the key still resolves; otherwise rule 2,
    // then 3. Never index." A live refresh can drop the focused Continue Watching card from the
    // id-keyed LazyRow, clearing focus with nothing re-placing it. [shelves]/[hero] are this
    // screen's refresh signal. One `withFrameNanos` lets Compose apply the new list before this
    // reads [homeHasFocus]; only a refresh that left focus nowhere triggers a restore, and one that
    // moved the still-focused card out of its row (the played item going first) gets a scroll back. Gated to
    // `isTop` so a background refresh under another screen leaves placement to [FocusRestorer]'s
    // becoming-top effect instead.
    //
    // `memory.seeded` guards the case where [shelves]/[hero] change identity while data is still
    // loading, before [ready] flips true -- nothing has focus yet because [ready] isn't met, not
    // because a refresh stole it. An unseeded run here would both fire the scroll-flash [ready]
    // prevents and swallow the real seed.
    //
    // [RefreshRestoreOwner] owns this guard's lifetime: a running refresh restore's own token never
    // blocks its replacement (`frozenBesides`), a drawer or navigation freeze does; `eligible`
    // reads [latestIsTop] live after the frame, so a waiting trigger never outlives a loss.
    val latestIsTop by rememberUpdatedState(isTop)
    // docs/07 §1: head card per shelf as of the last refresh, read by [shelvesToRewind].
    val seenShelfHeads = remember { HashMap<String, String?>() }
    LaunchedEffect(shelves, hero) {
        val heads = shelves.associate { it.id to it.items.firstOrNull()?.id }
        val kept = shelfIdOf(invokerFor(memory.focusedKey, memory.lastKey))
        shelvesToRewind(seenShelfHeads, heads, kept).forEach { id ->
            val listState = shelfListStates[id] ?: return@forEach
            // Screen scope: a newer refresh must not cancel a rewind whose head it already recorded.
            coroutineScope.launch { listState.scrollToItem(0) }
        }
        seenShelfHeads.putAll(heads)
        refreshOwner.restoreOnRefresh(
            scope = coroutineScope,
            memory = memory,
            lifecycle = lifecycleOwner.lifecycle,
            seat = seat,
            isTop = { latestIsTop },
            screenHasFocus = { homeHasFocus },
            keptOutOfView = { keptFocusOutOfView(memory.focusedKey, shelfListStates::visibleCardIds) },
            restore = {
                memory.restoreNow(
                    focusGate,
                    fallback = { homeRefreshFallback(memory, shelves, shelfListStates, homeFallback) },
                    tag = "home-refresh",
                )
            },
        )
    }

    // Compose Foundation's default focus-into-view behavior only scrolls enough to reveal the
    // focused element -- it has no idea the wordmark/hero sit above shelf 0, so landing focus back
    // on shelf 0 doesn't necessarily scroll to the top. Wrapping the top region -- the hero, or
    // shelf 0 when there is no hero (docs/07 §1) -- in `onTopRegionFocusChanged` below gives an
    // explicit "focus re-entered the top" signal and an explicit smooth-scroll to 0, rather than
    // relying on the framework to infer it.
    //
    // Edge-triggered, top-region-only: firing on every FocusState emission relaunched a scroll-to-0
    // on every hero<->shelf-0 move that fought the newly-focused card's own bring-into-view. Only
    // the top region triggers it, and only on the false->true hasFocus edge, so moves within it
    // can't relaunch it.
    val topNavigation = LocalHomeNavRequester.current
    var topRegionHadFocus by remember { mutableStateOf(false) }
    // An organic D-pad move up from a shelf cell enters the hero at scroll=0, then the framework's
    // focus-triggered bring-into-view animates the column to scroll=82 for the Resume button,
    // clipping the masthead. The spec below is provided at the scrolling column: zero scroll
    // distance while focus is anywhere in the top region, default arithmetic otherwise, so shelf
    // cards keep their genuine bring-into-view and [onTopRegionFocusChanged] stays the top
    // region's only scroll authority.
    val shelfFocusClearancePx = with(LocalDensity.current) { (TvDesign.FocusRingGap + TvDesign.FocusRingWidth + 8.dp).toPx() }
    val topAwareBringIntoViewSpec = remember(homeScrollState, shelfFocusClearancePx) {
        @OptIn(ExperimentalFoundationApi::class)
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (topRegionHadFocus) 0f else ringClearScrollDistance(offset, size, containerSize, shelfFocusClearancePx)
        }
    }
    val onTopRegionFocusChanged: (FocusState) -> Unit = remember(homeScrollState, coroutineScope, hero?.id) {
        { focusState ->
            val entered = focusState.hasFocus && !topRegionHadFocus
            val exited = !focusState.hasFocus && topRegionHadFocus
            topRegionHadFocus = focusState.hasFocus
            if (PerfLog.enabled) {
                Log.d(PerfLog.TAG, "focus top hasFocus=${focusState.hasFocus} entered=$entered frozen=${memory.frozen} scroll=${homeScrollState.value}")
            }
            // docs/18 preload: the hero region dwells like any other card once D-pad focus enters it.
            hero?.let { card ->
                if (entered) {
                    PreloadOnDwell.default.onCardFocused(card.id, card.itemType)
                } else if (exited) {
                    PreloadOnDwell.default.onCardUnfocused(card.id)
                }
            }
            // Each hero button's own `focusKey("hero:...")` already records itself as `lastKey` the
            // instant it gains focus, superseding whatever shelf-cell key was there before.
            if (entered && memory.frozen) {
                // `memory.frozen` is true for exactly the window a becoming-top/drawer-close
                // restore is placing focus programmatically; that edge must not scroll-reset. A
                // real D-pad move can never land here while frozen.
            } else if (entered && homeScrollState.value != 0) {
                coroutineScope.launch {
                    // One frame late on purpose: the framework's own focus-triggered
                    // bring-into-view animation starts in the same event and, sharing the default
                    // mutate priority, whichever starts last cancels the other -- ours must start
                    // second. If something still cancels the animated leg, retry once.
                    withFrameNanos { }
                    homeScrollState.animateScrollTo(0)
                    if (homeScrollState.value != 0) homeScrollState.animateScrollTo(0)
                }
            }
        }
    }

    val focusManager = LocalFocusManager.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(JellybeamTheme.Notte)
            // No `focusRestorer` here: a direct request bypasses the retained-layer enter gate, and
            // its saved-child restore failing after a hidden-retained period would stuff focus
            // into shelf 0 cell 0 just before the explicit focus-memory restore's own request,
            // which the focus system then silently drops. [FocusRestorer]'s becoming-top effect is
            // the only restore mechanism.
            .focusRequester(homeGroupFocusRequester)
            .focusGroup()
            // Tracks [homeHasFocus] for the refresh guard below; [onTopRegionFocusChanged] is a
            // separate, narrower listener scoped to the top region only.
            .onFocusChanged {
                homeHasFocus = it.hasFocus
                if (it.hasFocus && !chrome.isLoading) {
                    HomeMarks.focusReady()
                    initialFocusPlaced = true
                }
            }
            // docs/07 §1: while progressive mounting is still short of [shelves], a Down/Up we
            // perform ourselves so a miss (nothing composed yet that way) can mount everything and
            // retry, rather than the platform's default handling silently landing nowhere. Once
            // fully mounted this returns unhandled immediately -- default D-pad handling, unchanged.
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key == Key.DirectionUp && topNavigation != null &&
                    (topRegionHadFocus || (shelves.isEmpty() && hero == null))
                ) {
                    return@onPreviewKeyEvent tv.jellybeam.ui.focus.tryRequestFocus { topNavigation.requestFocus() }
                }
                val direction = when (event.key) {
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionUp -> FocusDirection.Up
                    else -> null
                } ?: return@onPreviewKeyEvent false
                if (mountedCount >= shelves.size) return@onPreviewKeyEvent false
                if (!focusManager.moveFocus(direction)) {
                    grownShelfCount = shelves.size
                    coroutineScope.launch {
                        // Same bounded wait as memory.scrollTo: the newly mounted shelves need
                        // a frame or two to have list states and focusable cells.
                        var waited = 0
                        do {
                            withFrameNanos {}
                            waited++
                        } while (shelfListStates.size < shelves.size && waited < 3)
                        focusManager.moveFocus(direction)
                    }
                }
                true
            },
    ) {
        val screenWidth = maxWidth
        val shelfWidthDp = (screenWidth - PAGE_MARGIN * 2).value
        val chromeHeight = HOME_BRAND_HEIGHT + HOME_NAV_HEIGHT
        val heroHeight = HERO_HEIGHT
        val heroFadePx = with(LocalDensity.current) { heroHeight.toPx().coerceAtLeast(1f) }
        val scrollFade = (1f - (homeScrollState.value / heroFadePx)).coerceIn(0f, 1f)
        if (hero != null) {
            HeroBackdrop(
                hero,
                screenWidth,
                Modifier
                    .fillMaxWidth()
                    .height(chromeHeight + heroHeight)
                    .graphicsLayer {
                        alpha = contentRevealAlpha * scrollFade
                        translationY = -(homeScrollState.value * 0.25f)
                    },
            )
        }

        // Deliberately an eager scrolling Column, not a LazyColumn: a LazyColumn measured worse on
        // the reference hardware (scrolling back up recomposes each returning shelf synchronously
        // in the key-press frame). With ~10 shelves whose LazyRows only compose their visible
        // cards, the eager version's whole-tree cost is bounded; memory cost is absorbed by the
        // RGB_565 + capped-cache Coil setup. Re-measure if Home ever grows beyond one shelf per
        // library.
        // [topAwareBringIntoViewSpec] must wrap the scrollable itself -- verticalScroll reads it.
        CompositionLocalProvider(LocalBringIntoViewSpec provides topAwareBringIntoViewSpec) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(homeScrollState)
                .padding(top = chromeHeight, bottom = BOTTOM_CONTENT_PADDING),
            verticalArrangement = Arrangement.spacedBy(SHELF_GAP),
        ) {
            // Skeleton and shelves share one viewport and cross-fade as the first snapshot arrives.
            Box(modifier = Modifier.fillMaxWidth()) {
                if (showLoadingSkeleton) {
                    HomeLoadingSkeleton(
                        heroHeight = heroHeight,
                        shelfWidthDp = shelfWidthDp,
                        modifier = Modifier.graphicsLayer { alpha = 1f - contentRevealAlpha },
                    )
                }
                Column(
                    modifier = Modifier
                        .graphicsLayer { alpha = contentRevealAlpha }
                        .padding(top = if (hero == null) SHELF_GAP else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(SHELF_GAP),
                ) {
                    if (shelves.isEmpty() && !chrome.isLoading) {
                        LaunchedEffect(Unit) { viewModel.loadServerHost() }
                        EmptyLibraryState(
                            host = chrome.serverHost,
                            libraries = chrome.views.size,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(initialFocusRequester)
                                .focusKey(memory, "home:empty")
                                .focusable(),
                        )
                    }
                    if (hero != null) {
                        // `onGloballyPositioned` sets [heroPositioned] once this region is actually
                        // measured/placed -- the becoming-top restore effect's hero/no-record
                        // branch waits on it before calling `requestFocus()`, same as
                        // [shelf0FirstCellPositioned].
                        Box(
                            modifier = Modifier
                                .onFocusChanged(onTopRegionFocusChanged)
                                .onGloballyPositioned { heroPositioned = true },
                        ) {
                            HeroBanner(
                                card = hero,
                                heightDp = heroHeight,
                                onOpenDetail = onOpenDetail,
                                memory = memory,
                                primaryFocusRequester = heroPrimaryFocusRequester,
                            )
                        }
                    }

                    shelves.forEachIndexed { index, spec ->
                        // docs/07 §1: progressive mounting -- a shelf past [mountedCount] doesn't
                        // compose yet, so it can never be a focus or scroll target (see
                        // [memory.scrollTo] above for the mount-all-and-wait a restore triggers).
                        if (index >= mountedCount) return@forEachIndexed
                        key(spec.id) {
                        // getOrPut against the screen-scoped map, not `remember`, keeps each
                        // shelf's horizontal scroll position stable against shelf-list reordering.
                        val listState = shelfListStates.getOrPut(spec.id) { LazyListState() }
                        if (index == 0) {
                            // Shelf 0 is the top region only without a hero; see [onTopRegionFocusChanged].
                            Box(modifier = if (hero == null) Modifier.onFocusChanged(onTopRegionFocusChanged) else Modifier) {
                                Shelf(
                                    spec = spec,
                                    shelfWidthDp = shelfWidthDp,
                                    listState = listState,
                                    memory = memory,
                                    initialFocusRequester = initialFocusRequester,
                                    onFirstCellPositioned = { shelf0FirstCellPositioned = true },
                                    onOpenDetail = onOpenDetail,
                                    onPlayAlbum = onPlayAlbum,
                                )
                            }
                        } else {
                            Shelf(
                                spec = spec,
                                shelfWidthDp = shelfWidthDp,
                                listState = listState,
                                memory = memory,
                                initialFocusRequester = null,
                                onFirstCellPositioned = null,
                                onOpenDetail = onOpenDetail,
                                onPlayAlbum = onPlayAlbum,
                            )
                        }
                        }
                    }
                    // docs/10-perf-logging.md `home.shelvesMounted`: one-shot, fires once the LAST
                    // shelf mounts (docs/07 §1 progressive mounting can span several frames) -- a
                    // SideEffect placed right after the loop runs after Compose has applied it,
                    // matching that guarantee.
                    if (shelves.isNotEmpty() && mountedCount == shelves.size && !shelvesMountedMarked[0]) {
                        SideEffect {
                            shelvesMountedMarked[0] = true
                            PerfLog.markStartup("home.shelvesMounted")
                        }
                    }
                }

            }
        }
        }

        // Soft top scrim while scrolled so the masthead and TopNavigationBar stay legible over
        // scrolled shelves without a hard backdrop strip or clipped shelf text.
        if (homeScrollState.value > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chromeHeight + 28.dp)
                    .background(
                        Brush.verticalGradient(
                            0.0f to JellybeamTheme.Notte,
                            0.68f to JellybeamTheme.Notte.copy(alpha = 0.92f),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
        }

        val syncingLabel = stringResource(R.string.home_syncing)
        val syncStatusPillText = when {
            chrome.isLoading -> chrome.loadingStatusText
            chrome.isSyncing -> chrome.syncProgressText ?: syncingLabel
            else -> null
        }
        HomeMasthead(showClock = chrome.showClock, syncText = syncStatusPillText)
    }
}

private fun Map<String, LazyListState>.visibleCardIds(shelfId: String): Set<Any>? =
    this[shelfId]?.layoutInfo?.visibleItemsInfo?.mapTo(HashSet()) { it.key }

/**
 * docs/15 §3: a refresh can keep focus on a shelf card yet move it out of its row (Continue
 * Watching puts the played item first); returns that card's key so the guard scrolls it back, else
 * null. A card still partly on screen counts as in view, so a refresh never fights a D-pad scroll.
 */
internal fun keptFocusOutOfView(focusedKey: String?, visibleCardIds: (shelfId: String) -> Set<Any>?): String? {
    val body = focusedKey?.removePrefix("shelf:")?.takeIf { it != focusedKey } ?: return null
    val (shelfId, cardId) = body.split("/card:", limit = 2).takeIf { it.size == 2 } ?: return null
    val visible = visibleCardIds(shelfId) ?: return null
    return focusedKey.takeUnless { cardId in visible }
}

/**
 * docs/15 §3's rule-3 half for the refresh guard: [memory.restoreNow] already tried
 * [FocusMemory.lastKey] and missed, so this resolves the scrolled list's first-visible item before
 * falling through to [homeFallback].
 */
private fun homeRefreshFallback(
    memory: FocusMemory,
    shelves: List<ShelfSpec>,
    shelfListStates: Map<String, LazyListState>,
    homeFallback: () -> FocusTarget?,
): FocusTarget? {
    val shelfId = shelfIdOf(memory.lastKey)
    val spec = shelfId?.let { id -> shelves.find { it.id == id } }
    val listState = shelfId?.let { shelfListStates[it] }
    if (spec != null && listState != null && spec.items.isNotEmpty()) {
        val index = listState.firstVisibleItemIndex.coerceIn(0, spec.items.lastIndex)
        val card = spec.items[index]
        memory.target("shelf:${spec.id}/card:${card.id}")?.let { return it }
    }
    return homeFallback()
}

/** The pinned brand row shares the hero backdrop with the navigation directly below it. */
@Composable
private fun HomeMasthead(
    showClock: Boolean,
    syncText: String?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(HOME_BRAND_HEIGHT)
            .background(MASTHEAD_GRADIENT_BRUSH).padding(horizontal = PAGE_MARGIN),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        JellybeamHeaderLockup()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (syncText != null) HomeSyncStatusPill(text = syncText)
            if (showClock) HomeClock()
        }
    }
}

/**
 * A hero-shaped block plus [SKELETON_SHELF_COUNT] + 1 shelf-shaped rows of pulsing tiles, filling
 * the region [ClassicHomeScreen]'s real hero+shelves content occupies once it arrives. Every size is
 * borrowed from the real layout it stands in for -- [heroHeight] is the exact value [ClassicHomeScreen]
 * computes for [HeroBanner], the first shelf's tiles use [CardFormatting.resumeRowHeightDp], and
 * the rest use [POSTER_CELL_WIDTH] -- so nothing visibly shifts when real content cross-fades in.
 *
 * Not focusable by construction: every shape is a plain [Box] with a background, so it can never
 * be reached by D-pad navigation or the becoming-top restore machinery.
 */
@Composable
private fun HomeLoadingSkeleton(heroHeight: Dp, shelfWidthDp: Float, modifier: Modifier = Modifier) {
    // One shared pulse drives every shape below (see [rememberSkeletonPulseAlpha]): a [State] read
    // only
    // inside each shape's `graphicsLayer{}` lambda, never in composition.
    val pulseAlpha = rememberSkeletonPulseAlpha()
    val resumeTileWidth = remember(shelfWidthDp) { CardFormatting.resumeCardWidthDp(shelfWidthDp, CELL_GAP.value).dp }
    val resumeTileHeight = remember(shelfWidthDp) { CardFormatting.resumeRowHeightDp(shelfWidthDp, CELL_GAP.value).dp }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(SHELF_GAP)) {
        Box(
            Modifier.fillMaxWidth().height(heroHeight)
                .padding(horizontal = PAGE_MARGIN, vertical = TvDesign.SafeVertical),
        ) {
            Column(Modifier.fillMaxWidth(HERO_TEXT_COLUMN_WIDTH_FRACTION), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonBlock(pulseAlpha, SKELETON_TITLE_RADIUS, Modifier.width(96.dp).height(12.dp))
                SkeletonBlock(pulseAlpha, SKELETON_TITLE_RADIUS, Modifier.width(340.dp).height(40.dp))
                SkeletonBlock(pulseAlpha, SKELETON_TITLE_RADIUS, Modifier.width(180.dp).height(14.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(HERO_BUTTON_GAP)) {
                    SkeletonBlock(pulseAlpha, HERO_BUTTON.height / 2, Modifier.width(124.dp).height(HERO_BUTTON.height))
                    SkeletonBlock(pulseAlpha, HERO_BUTTON.height / 2, Modifier.width(104.dp).height(HERO_BUTTON.height))
                }
            }
        }
        SkeletonShelf(pulseAlpha = pulseAlpha, tileWidth = resumeTileWidth, tileHeight = resumeTileHeight, shelfWidthDp = shelfWidthDp)
        repeat(SKELETON_SHELF_COUNT) {
            SkeletonShelf(pulseAlpha = pulseAlpha, tileWidth = POSTER_CELL_WIDTH, tileHeight = POSTER_CELL_WIDTH * 1.5f, shelfWidthDp = shelfWidthDp)
        }
    }
}

/**
 * One skeleton shelf: a title-shaped bar plus a row of [tileWidth] x [tileHeight] tiles spaced by
 * [CELL_GAP]. [tileCount] floor-divides to fit within [shelfWidthDp] so the row never overflows the
 * real
 * shelf's right edge -- this is a plain `Row`, not lazy, with no scroll container to clip it.
 */
@Composable
private fun SkeletonShelf(pulseAlpha: State<Float>, tileWidth: Dp, tileHeight: Dp, shelfWidthDp: Float) {
    val tileCount = remember(shelfWidthDp, tileWidth) {
        ((shelfWidthDp + CELL_GAP.value) / (tileWidth.value + CELL_GAP.value)).toInt().coerceAtLeast(1)
    }
    Column(verticalArrangement = Arrangement.spacedBy(SHELF_HEADING_GAP)) {
        SkeletonBlock(
            pulseAlpha = pulseAlpha,
            cornerRadius = SKELETON_TITLE_RADIUS,
            modifier = Modifier
                .padding(horizontal = PAGE_MARGIN)
                .width(SKELETON_TITLE_WIDTH)
                .height(SKELETON_TITLE_HEIGHT),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
            modifier = Modifier.padding(horizontal = PAGE_MARGIN, vertical = shelfFocusClearance(tileHeight)),
        ) {
            repeat(tileCount) {
                SkeletonBlock(pulseAlpha = pulseAlpha, cornerRadius = SKELETON_ART_RADIUS, modifier = Modifier.width(tileWidth).height(tileHeight))
            }
        }
    }
}

@Composable
private fun HeroBackdrop(card: Card, widthDp: Dp, modifier: Modifier) {
    val density = LocalDensity.current
    val backdropWidth = remember(widthDp, density) {
        CardFormatting.bucketedImageWidth(with(density) { widthDp.roundToPx() })
    }
    val backdropImageUrl = remember(backdropWidth) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, backdropWidth) }
    }
    Box(modifier) {
        Dissolve(
            targetState = card,
            durationMs = HERO_ART_DISSOLVE_MS,
            label = "HeroBackdropDissolve",
        ) { targetCard ->
            CardArtImage(
                source = CardFormatting.backdropArtSource(targetCard),
                imageUrl = backdropImageUrl,
                itemName = targetCard.name,
                contentAlpha = 1f,
                blurhash = targetCard.blurhash,
                placeholderDimAlpha = BACKDROP_PLACEHOLDER_DIM,
                modifier = Modifier.fillMaxSize(),
                placeholderGraceMs = 0L,
                aspect = WIDE_ART_ASPECT,
            )
        }
        // Two-layer scrim: near-opaque under the (Start-aligned) text column, clear over the art's
        // right-hand third.
        BackdropScrim(textColumnSide = Alignment.Start)
    }
}

/**
 * docs/07 §1's hero banner: full-bleed backdrop ([CardFormatting.backdropArtSource], the same
 * chain Detail's header uses) with [BackdropScrim] so the title and playback actions read while
 * the art stays visible on the trailing side.
 */
@Composable
private fun HeroBanner(
    card: Card,
    heightDp: Dp,
    onOpenDetail: (Card) -> Unit,
    /** docs/15-focus-and-selection.md §5 -- both buttons register under
     * `"hero:primary"`/`"hero:secondary"`.
     */
    memory: FocusMemory,
    /** Attached to the primary (Resume/Play) button -- §2 rule 3's declared fallback when there is
     * no restore key.
     */
    primaryFocusRequester: FocusRequester,
) {
    val strings = rememberUiStrings()
    val metaLine = CardFormatting.heroMetaLine(strings, card)
    val isResumable = CardFormatting.heroIsResumable(card)
    val progress = CardFormatting.watchProgress(card)
    val timingLabel = CardFormatting.resumeTimingLabel(strings, card)
    val isEpisode = card.itemType == "Episode"
    val seriesName = card.seriesName
    // "CONTINUE · <SERIES NAME>" for an episode, bare "CONTINUE" otherwise -- the hero is always
    // sourced from the core's [ClassicContent.hero].
    val continueEyebrow = stringResource(R.string.home_continue_eyebrow)
    val eyebrowText = if (isEpisode && !seriesName.isNullOrBlank()) {
        "$continueEyebrow · $seriesName"
    } else {
        continueEyebrow
    }
    val primaryLabel = stringResource(if (isResumable) R.string.hero_resume else R.string.hero_play)
    val moreInfoLabel = stringResource(R.string.hero_more_info)
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = heightDp)
            .padding(start = PAGE_MARGIN, top = TvDesign.SafeVertical, end = PAGE_MARGIN, bottom = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(HERO_TEXT_COLUMN_WIDTH_FRACTION),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(
                text = eyebrowText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = JellybeamTheme.Archivo,
                    fontWeight = FontWeight.SemiBold,
                    color = JellybeamTheme.PannaTertiary,
                    fontSize = TvDesign.Caption,
                ),
            )
            BasicText(
                text = card.name,
                modifier = Modifier.semantics { heading() },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = JellybeamTheme.Archivo,
                    fontWeight = FontWeight.Bold,
                    color = JellybeamTheme.Panna,
                    fontSize = TvDesign.Hero,
                    lineHeight = 42.sp,
                ),
            )
            metaLine?.let {
                BasicText(
                    text = it,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = JellybeamTheme.Archivo, color = JellybeamTheme.Panna2, fontSize = TvDesign.Body),
                )
            }
            // Only when the hero actually has progress to show.
            if (isResumable && progress != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HERO_PROGRESS_LABEL_GAP)) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .width(HERO_PROGRESS_BAR_WIDTH)
                            .height(HERO_PROGRESS_BAR_HEIGHT)
                            .clip(PILL_SHAPE)
                            .background(JellybeamTheme.GlassSelected),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .background(JellybeamTheme.Panna),
                        )
                    }
                    timingLabel?.let {
                        BasicText(
                            text = it,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = JellybeamTheme.Archivo, color = JellybeamTheme.Panna2, fontSize = TvDesign.Caption),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(HERO_BUTTON_GAP),
            ) {
                HeroButton(
                    label = primaryLabel,
                    isPrimary = true,
                    onClick = { PlaybackActivity.launch(card.id) },
                    // docs/15-focus-and-selection.md §5: the key doubles as §2 rule 3's fallback
                    // via the
                    // plain [primaryFocusRequester] -- FocusRestorer needs a direct requester since
                    // a fresh
                    // entry has no key to resolve.
                    modifier = Modifier
                        .focusKey(memory, "hero:primary")
                        .focusRequester(primaryFocusRequester),
                )
                HeroButton(
                    label = moreInfoLabel,
                    isPrimary = false,
                    onClick = { onOpenDetail(card) },
                    modifier = Modifier.focusKey(memory, "hero:secondary"),
                )
            }
        }
    }
}

/** Give playback stronger glass and a play mark; reserve opaque white for the actual focus. */
@Composable
private fun HeroButton(label: String, isPrimary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Pill(
        label = label,
        focused = focused,
        metrics = HERO_BUTTON,
        modifier = modifier,
        action = Modifier.clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick),
        primary = isPrimary,
        selected = isPrimary,
        glyph = if (isPrimary) PlayGlyph else null,
        weight = if (isPrimary) FontWeight.Bold else FontWeight.SemiBold,
    )
}

private fun shelfFocusClearance(artHeight: Dp): Dp =
    artHeight * ((TvDesign.FocusScale - 1f) / 2f) + TvDesign.FocusRingWidth + TvDesign.FocusRingGap + 2.dp

// OptIn: LocalBringIntoViewSpec/BringIntoViewSpec ([rememberShelfBringIntoViewSpec], the per-shelf
// horizontal spec around this function's LazyRow) are still experimental foundation API in 1.10,
// same as
// [ClassicHomeScreen]'s vertical `topAwareBringIntoViewSpec`.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Shelf(
    spec: ShelfSpec,
    shelfWidthDp: Float,
    listState: LazyListState,
    /** docs/15 §5: each cell registers `"shelf:<spec.id>/card:<card.id>"` -- HomeScreen's
     * becoming-top/drawer-close restore resolves and scrolls to it directly, no per-cell restore
     * requester needed.
     */
    memory: FocusMemory,
    initialFocusRequester: FocusRequester?,
    onFirstCellPositioned: (() -> Unit)?,
    onOpenDetail: (Card) -> Unit,
    onPlayAlbum: (albumId: String) -> Unit,
) {
    // CELL_GAP passed explicitly so this can never silently drift from the gap the LazyRow below
    // actually
    // lays cards out with.
    val rowHeight = remember(shelfWidthDp) { CardFormatting.resumeRowHeightDp(shelfWidthDp, CELL_GAP.value).dp }
    val artHeight = when (spec.kind) {
        ShelfKind.RESUME -> rowHeight
        ShelfKind.POSTER -> POSTER_CELL_WIDTH * 1.5f
        ShelfKind.SQUARE -> SQUARE_ART
    }
    val squareImageUrl = rememberMusicImageUrl(SQUARE_ART)
    // Bucketed to the cell's actual drawn width (docs/07 §1) so Home shares a rendition with the
    // library grid and Detail's placeholder instead of fetching a flat, cache-fragmenting size.
    val density = LocalDensity.current
    val posterImageWidth = remember(density) {
        CardFormatting.bucketedImageWidth(with(density) { POSTER_CELL_WIDTH.roundToPx() })
    }
    val posterImageUrl = remember(posterImageWidth) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, posterImageWidth) }
    }
    val resumeImageWidth = remember(shelfWidthDp, density) {
        val widthDp = CardFormatting.resumeCardWidthDp(shelfWidthDp, CELL_GAP.value)
        CardFormatting.bucketedImageWidth(with(density) { widthDp.dp.roundToPx() })
    }
    val resumeImageUrl = remember(resumeImageWidth) {
        { itemId: String, kind: ImageKind, tag: String -> AppGraph.gateway.imageUrl(itemId, kind, tag, resumeImageWidth) }
    }

    val focusClearance = shelfFocusClearance(artHeight)
    val hasTopNav = LocalHomeNavRequester.current != null
    val lastIndex = spec.items.lastIndex
    Column(verticalArrangement = Arrangement.spacedBy(SHELF_HEADING_GAP)) {
        // Row header, with an optional item count in mono beside it.
        Row(
            modifier = Modifier.padding(horizontal = PAGE_MARGIN),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(
                text = spec.title,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = JellybeamTheme.Archivo,
                    fontWeight = FontWeight.Bold,
                    color = JellybeamTheme.Panna,
                    fontSize = TvDesign.Section,
                ),
            )
            if (spec.items.isNotEmpty()) {
                BasicText(
                    text = spec.items.size.toString(),
                    style = TextStyle(
                        fontFamily = JellybeamTheme.MartianMono,
                        color = JellybeamTheme.Grigio,
                        fontSize = TvDesign.Caption,
                        letterSpacing = (-0.02).em,
                    ),
                )
            }
        }
        // leftFadeHeight covers the whole card (art + title text), not just artHeight -- see
        // [CARD_TEXT_BLOCK_HEIGHT].
        EdgeFadedRow(
            listState = listState,
            artHeight = artHeight + focusClearance,
            leftFadeHeight = artHeight + focusClearance + CARD_TEXT_BLOCK_HEIGHT,
        ) {
            // An inner provider around this shelf's LazyRow, pinning its focused item at
            // [PAGE_MARGIN] --
            // the same margin `contentPadding` below lays out item 0 against while unscrolled. A
            // provider
            // only reaches composition below where it's declared, so this cannot touch the outer
            // column's
            // own vertical spec (HomeScreen's `topAwareBringIntoViewSpec`).
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShelfBringIntoViewSpec(startMargin = PAGE_MARGIN)) {
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
                contentPadding = PaddingValues(start = PAGE_MARGIN, end = PAGE_MARGIN, top = focusClearance, bottom = focusClearance),
            ) {
                itemsIndexed(spec.items, key = { _, card -> card.id }, contentType = { _, _ -> spec.kind }) { index, card ->
                    // docs/07 §4: per-cell state keyed by card id, so a press recomposes only the two
                    // cells that flip and the ring moves with its card when a refresh reorders the row.
                    var isFocused by remember { mutableStateOf(false) }
                    val isStartEdge = index == 0 && hasTopNav
                    val isEndEdge = index == lastIndex
                    val edgeNudge = if (isStartEdge || isEndEdge) rememberEdgeNudgeState() else null

                    // docs/15-focus-and-selection.md §5: [focusKey] first in the chain -- it must
                    // sit above
                    // the modifier that actually creates the focus target (see
                    // [tv.jellybeam.ui.focus.focusKey]
                    // for why order matters). `animateItem` second: without it, a post-playback
                    // refresh
                    // reordering Continue Watching teleports the row to the new order in one frame
                    // instead
                    // of sliding/fading.
                    var cellModifier = Modifier
                        .focusKey(memory, "shelf:${spec.id}/card:${card.id}")
                        .animateItem()
                        .onFocusChanged { focusState ->
                            isFocused = focusState.isFocused
                            if (focusState.isFocused) {
                                PreloadOnDwell.default.onCardFocused(card.id, card.itemType)
                            } else {
                                PreloadOnDwell.default.onCardUnfocused(card.id)
                            }
                        }
                    if (edgeNudge != null) {
                        cellModifier = cellModifier
                            .tvEdgeNudge(edgeNudge)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) {
                                    return@onPreviewKeyEvent false
                                }
                                when {
                                    isStartEdge && event.key == Key.DirectionLeft -> {
                                        edgeNudge.trigger(NudgeDirection.Left)
                                        true
                                    }
                                    isEndEdge && event.key == Key.DirectionRight -> {
                                        edgeNudge.trigger(NudgeDirection.Right)
                                        true
                                    }
                                    else -> false
                                }
                            }
                    }
                    if (index == 0 && initialFocusRequester != null) {
                        // §2 rule 3's declared fallback (shelf 0 cell 0, when there's no hero): a
                        // plain requester since FocusRestorer needs a direct target for a fresh
                        // entry.
                        cellModifier = cellModifier.focusRequester(initialFocusRequester)
                    }
                    if (index == 0 && onFirstCellPositioned != null) {
                        // The readiness signal gating when it's safe to call `requestFocus()`
                        // without
                        // racing Compose's own focus-triggered bring-into-view scroll.
                        cellModifier = cellModifier.onGloballyPositioned { onFirstCellPositioned() }
                    }

                    when (spec.kind) {
                        ShelfKind.POSTER -> PosterCard(
                            card = card,
                            isFocused = isFocused,
                            imageUrl = posterImageUrl,
                            onClick = { onOpenDetail(card) },
                            modifier = cellModifier,
                            width = POSTER_CELL_WIDTH,
                        )

                        ShelfKind.RESUME -> {
                            // Uniform 16:9 (see CardFormatting.resumeArtSource): every resume card,
                            // movie
                            // or episode, requests the same width.
                            ResumeCard(
                                card = card,
                                isFocused = isFocused,
                                rowHeight = rowHeight,
                                imageUrl = resumeImageUrl,
                                onClick = { onOpenDetail(card) },
                                modifier = cellModifier,
                                art = spec.art,
                            )
                        }

                        ShelfKind.SQUARE -> SquareCard(
                            title = card.name,
                            subline = card.albumArtist,
                            art = albumArt(card),
                            imageUrl = squareImageUrl,
                            onClick = { onOpenDetail(card) },
                            modifier = cellModifier.onKeyEvent { event ->
                                when (albumPlayKey(event.key, event.type, event.nativeKeyEvent.repeatCount)) {
                                    AlbumKey.PLAY -> {
                                        onPlayAlbum(card.id)
                                        true
                                    }
                                    AlbumKey.CONSUME -> true
                                    AlbumKey.PASS -> false
                                }
                            },
                        )
                    }
                }
            }
            }
        }
    }
}

/**
 * docs/07 §4: gradient overlays at a shelf's scroll edges -- left only once scrolled past the
 * start,
 * right only while more content remains ([LazyListState.canScrollForward]). Wraps [content] in a
 * `Box`
 * so the fades layer on top without affecting layout/scrolling; neither fade `Box` carries a
 * `clickable`/`focusable`/pointer-input modifier, only `background`, so neither can intercept a
 * D-pad
 * move or click.
 *
 * The trailing/right fade is [EDGE_FADE_WIDTH] wide and [artHeight] tall, covering only the art
 * strip a
 * card's focus ring sits against. The leading/left fade is [leftFadeHeight] tall (a scrolled-off
 * card's
 * full height -- see [CARD_TEXT_BLOCK_HEIGHT]) and [LEFT_GUTTER_FADE_WIDTH] wide, not
 * [EDGE_FADE_WIDTH] --
 * see that constant for why the width must match the safe-area gutter.
 */
@Composable
private fun EdgeFadedRow(listState: LazyListState, artHeight: Dp, leftFadeHeight: Dp, content: @Composable () -> Unit) {
    val showLeftFade by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    val showRightFade by remember(listState) { derivedStateOf { listState.canScrollForward } }

    Box(modifier = Modifier.fillMaxWidth()) {
        content()
        if (showLeftFade) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(LEFT_GUTTER_FADE_WIDTH)
                    .height(leftFadeHeight)
                    .background(EDGE_FADE_LEFT_BRUSH),
            )
        }
        if (showRightFade) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .width(EDGE_FADE_WIDTH)
                    .height(artHeight)
                    .background(EDGE_FADE_RIGHT_BRUSH),
            )
        }
    }
}
