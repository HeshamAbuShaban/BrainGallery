package com.brain.gallery.ui.organize

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import android.app.Activity
import androidx.hilt.navigation.compose.hiltViewModel
import com.brain.gallery.R
import com.brain.gallery.data.local.PersonEntity
import com.brain.gallery.domain.organize.Album
import com.brain.gallery.domain.library.CommandResult
import com.brain.gallery.domain.library.LibraryCommand
import com.brain.gallery.domain.library.MediaRef
import com.brain.gallery.domain.library.MediaType
import com.brain.gallery.domain.organize.fmtSize
import com.brain.gallery.domain.organize.GroupKind
import com.brain.gallery.domain.organize.SmartGroup
import com.brain.gallery.engine.PhotoNeighbors
import com.brain.gallery.ui.components.SpotlightPlayer
import com.brain.gallery.ui.components.ShimmerBar
import com.brain.gallery.ui.components.VideoThumb
import com.brain.gallery.ui.glass.Glass
import com.brain.gallery.ui.glass.GlassStatTile
import com.brain.gallery.ui.glass.glass
import com.brain.gallery.ui.glass.GlassStyle
import com.brain.gallery.ui.glass.glassPress
import com.brain.gallery.ui.glass.glassReserve
import com.brain.gallery.ui.hero.ShelfCarousel
import com.brain.gallery.ui.glass.GlassMenuOverlay
import com.brain.gallery.ui.glass.GlassSegmented
import com.brain.gallery.ui.components.MoveToGroupSheet
import com.brain.gallery.ui.spotlight.SpotlightController
import com.brain.gallery.ui.theme.Accent
import com.brain.gallery.ui.theme.Bg
import com.brain.gallery.ui.theme.Surface2
import com.brain.gallery.ui.theme.CardShape
import com.brain.gallery.ui.theme.Cyan
import com.brain.gallery.ui.theme.Green
import com.brain.gallery.ui.theme.Pink
import com.brain.gallery.ui.theme.Text1
import com.brain.gallery.ui.theme.Text2
import com.brain.gallery.ui.theme.Yellow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeScreen(
    spotlight: SpotlightController,
    onOpenGroup: (String) -> Unit,
    onOpenBrain: () -> Unit,
    vm: OrganizeViewModel = hiltViewModel()
) {
    val groups by vm.groupList.collectAsState()
    val stats by vm.stats.collectAsState()
    val loading by vm.loading.collectAsState()
    val customNames by vm.customNames.collectAsState()
    val cfg by vm.settings.collectAsState()
    val albums by vm.albums.collectAsState()
    val photos by vm.photos.collectAsState()
    val photoPending by vm.photoPending.collectAsState()
    val picked by vm.selection.collectAsState()
    val pickedRefs by vm.pickedRefs.collectAsState()
    val viewingPhoto by vm.viewingPhoto.collectAsState()
    var newAlbumOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // Mirror to real storage: pick a tree, confirm, copy.
    val mirrorState by vm.mirror.collectAsState()
    var mirrorTarget by remember { mutableStateOf<android.net.Uri?>(null) }
    val mirrorLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) mirrorTarget = uri
    }
    // Videos or photos: the hub's one switch between the two media.
    var mediaView by remember { mutableStateOf(0) }
    val photoDelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) vm.confirmPhotoDelete()
    }
    val photoDeleteAsk by vm.photoDeleteAsk.collectAsState()
    LaunchedEffect(photoDeleteAsk) {
        photoDeleteAsk?.let {
            photoDelLauncher.launch(IntentSenderRequest.Builder(it).build())
            vm.consumePhotoDeleteAsk()
        }
    }
    // While anything is ticked, the screen becomes a workbench: tap a clip to
    // add or drop it instead of opening it, and one bar moves the whole lot.
    val selecting = picked.isNotEmpty()
    var renameTarget by remember { mutableStateOf<SmartGroup?>(null) }
    val deleteAsk by vm.deleteAsk.collectAsState()
    val haptics = LocalHapticFeedback.current
    // Status bar inset, read once; the overflow pane anchors under its button.
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val delLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) vm.confirmDelete()
    }
    LaunchedEffect(deleteAsk) {
        deleteAsk?.let {
            delLauncher.launch(IntentSenderRequest.Builder(it).build())
            vm.consumeDeleteAsk()
        }
    }

    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            vm.rescan()
            delay(2500)
            refreshing = false
        }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { refreshing = true },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(Modifier.fillMaxSize().background(Bg)) {
            val brainDesc = stringResource(R.string.open_brain)
            val libraryDesc = stringResource(R.string.library_actions)
            // A slim crown, fixed: name the place, then two doors. Export,
            // albums and a rescan used to be three more circles fighting the
            // title for a row that never scrolled; they live in the overflow
            // now and the library gets the width back.
            Row(
                Modifier.fillMaxWidth().statusBarsPadding()
                    .padding(start = 20.dp, top = 12.dp, end = 10.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Library", color = Text1, fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold)
                    Text("Organized by your on-device brain", color = Text2,
                        fontSize = 12.5.sp)
                }
                IconButton(onClick = onOpenBrain,
                    modifier = Modifier.glass(CircleShape, Glass.pane(Accent)).size(40.dp)
                        .clearAndSetSemantics {
                            contentDescription = brainDesc
                            role = Role.Button
                            onClick { onOpenBrain(); true }
                        }) {
                    Icon(Icons.Default.BugReport, null, tint = Text1,
                        modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { menuOpen = true },
                    modifier = Modifier.glass(CircleShape, Glass.pane(Accent)).size(40.dp)
                        .clearAndSetSemantics {
                            contentDescription = libraryDesc
                            role = Role.Button
                            onClick { menuOpen = true; true }
                        }) {
                    Icon(Icons.Default.MoreHoriz, null, tint = Text1,
                        modifier = Modifier.size(18.dp))
                }
            }
            // One switch, two media. It stays put: the thing you are switching
            // between should not move every time the content does.
            GlassSegmented(
                labels = listOf("Videos", "Photos"),
                selectedIndex = mediaView,
                onSelect = { i ->
                    haptics.performHapticFeedback(
                        androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    mediaView = i
                },
                modifier = Modifier.fillMaxWidth().padding(20.dp, 12.dp, 20.dp, 4.dp),
                selectedColor = Accent
            )
            if (mediaView == 1) {
                PhotoLibrary(
                    photos = photos,
                    pending = photoPending,
                    onOpen = { vm.openPhoto(it) },
                    modifier = Modifier.weight(1f),
                    pickedIds = pickedRefs.filter { it.type == MediaType.PHOTO }
                        .map { it.id }.toSet(),
                    onTogglePick = { vm.togglePick(MediaRef(MediaType.PHOTO, it.id)) }
                )
            } else {
                // One grid owns everything that moves: stats, the shelf and
                // the groups. The old stack pinned half the hub above the
                // scroll and left a reserved band under it; now the whole
                // page travels and the content actually reaches the nav.
                LazyVerticalGrid(
                    GridCells.Fixed(2),
                    contentPadding = PaddingValues(
                        start = 20.dp, end = 20.dp, top = 2.dp,
                        bottom = glassReserve() + 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (loading) {
                        item(span = { GridItemSpan(2) }, key = "stats-shimmer") {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                repeat(3) { ShimmerBar(Modifier.weight(1f), 56.dp, 16.dp) }
                            }
                        }
                        item(span = { GridItemSpan(2) }, key = "groups-shimmer") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(3) { ShimmerBar(Modifier.fillMaxWidth(), 120.dp, 20.dp) }
                            }
                        }
                    } else {
                        item(span = { GridItemSpan(2) }, key = "stats") {
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Big numerals read abbreviated once they grow —
                                // 1.3k, not 1328 fighting its own tile.
                                StatCard(fmtCount(stats.total), "videos", Accent,
                                    Modifier.weight(1f))
                                StatCard(fmtCount(stats.memories), "memories", Green,
                                    Modifier.weight(1f))
                                StatCard(fmtCount(stats.clutter), "clutter", Yellow,
                                    Modifier.weight(1f))
                                StatCard(fmtCount(stats.people), "people", Pink,
                                    Modifier.weight(1f))
                            }
                        }
                        // An empty library is the one screen that must not
                        // look like a broken one: the story, in the app's own
                        // voice, before the shelves it will one day hold.
                        if (stats.total == 0) {
                            item(span = { GridItemSpan(2) }, key = "empty-library") {
                                Column(Modifier.fillMaxWidth()
                                    .glass(RoundedCornerShape(20.dp), Glass.pane(Accent))
                                    .padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("The brain has nothing to read here yet",
                                        color = Text1, fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold)
                                    Text("Grant video and photo access and it starts quietly: " +
                                        "faces, labels, duplicates, motion — a reel that finally " +
                                        "knows who is who. No network call, ever.",
                                        color = Text2, fontSize = 12.sp, lineHeight = 17.sp)
                                    Text("then this page becomes shelves, people and memory",
                                        color = Accent, fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (stats.pending > 0) {
                            item(span = { GridItemSpan(2) }, key = "pending") {
                                Column(Modifier.fillMaxWidth()) {
                                    Text("Understanding ${stats.pending} videos…",
                                        color = Text2, fontSize = 11.5.sp)
                                    LinearProgressIndicator(
                                        progress = { stats.understoodPct / 100f },
                                        modifier = Modifier.fillMaxWidth().height(4.dp)
                                            .clip(CircleShape),
                                        color = Cyan, trackColor = Surface2)
                                }
                            }
                        }
                        // The Shelf — mechanic A, the only mechanic on this
                        // screen. Featured groups leaning on the inside of a
                        // cylinder; tap opens the group.
                        val shelf = buildList {
                            groups.firstOrNull { it.kind == GroupKind.MEMORIES }?.let { add(it) }
                            groups.firstOrNull { it.kind == GroupKind.GEMS }?.let { add(it) }
                            groups.firstOrNull { it.kind == GroupKind.FAVORITES }?.let { add(it) }
                            groups.filter { it.kind == GroupKind.PEOPLE }.take(2)
                                .forEach { add(it) }
                            groups.lastOrNull { it.kind == GroupKind.ALBUM }?.let { add(it) }
                        }.distinctBy { it.id }.take(8)
                        if (shelf.isNotEmpty()) {
                            val toggle = {
                                vm.updateSettings(cfg.copy(shelfHidden = !cfg.shelfHidden))
                            }
                            item(span = { GridItemSpan(2) }, key = "shelf-head") {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 2.dp)
                                        .then(
                                            if (cfg.shelfHidden)
                                                Modifier.clickable { toggle() }
                                            else Modifier),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("The shelf",
                                        color = if (cfg.shelfHidden) Text2 else Cyan,
                                        fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                                    Text(if (cfg.shelfHidden) "Show" else "Hide",
                                        color = if (cfg.shelfHidden) Accent else Text2,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable { toggle() }.padding(6.dp))
                                }
                            }
                            if (!cfg.shelfHidden) {
                                item(span = { GridItemSpan(2) }, key = "shelf") {
                                    ShelfCarousel(
                                        items = shelf,
                                        onOpen = { onOpenGroup(it.id) },
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                        // "On this day": not a scoring signal, a door. It used
                        // to share a tile with everything else; now it has the
                        // hub's one wide card, and the shelf misses nothing it
                        // cannot do better than this can.
                        val otd = groups.firstOrNull {
                            it.kind == GroupKind.ON_THIS_DAY && it.videos.isNotEmpty()
                        }
                        if (otd != null) {
                            item(span = { GridItemSpan(2) }, key = "on-this-day") {
                                OnThisDayCard(group = otd,
                                    onOpen = { onOpenGroup(otd.id) })
                            }
                        }
                        itemsIndexed(groups, key = { _, g -> g.id }) { i, g ->
                            val vis = remember {
                                MutableTransitionState(false).apply { targetState = true }
                            }
                            AnimatedVisibility(vis,
                                enter = fadeIn(tween(350, i * 60)) +
                                    slideInVertically(tween(350, i * 60)) { it / 3 }) {
                                GroupCardFull(
                                    group = g,
                                    persons = groups.filter { it.kind == GroupKind.PEOPLE },
                                    onOpen = { onOpenGroup(g.id) },
                                    onDeleteAlbum = if (g.kind == GroupKind.ALBUM) ({
                                        g.id.removePrefix("album_").toLongOrNull()
                                            ?.let { vm.deleteAlbum(it) }
                                    }) else null,
                                    onPlayAll = { spotlight.openPlaylist(g.videos) },
                                    onSimilar = {
                                        g.videos.firstOrNull()?.let { spotlight.open(it, g.videos) }
                                    },
                                    onRename = if (g.kind == GroupKind.ALL) null else ({ renameTarget = g }),
                                    onHide = if (g.kind == GroupKind.ALBUM || g.kind == GroupKind.ALL) null
                                             else ({ vm.hideGroup(g) }),
                                    onMerge = { from, to ->
                                        val f = from.id.removePrefix("person_").toIntOrNull()
                                        val t = to.id.removePrefix("person_").toIntOrNull()
                                        if (f != null && t != null) vm.mergePersons(f, t)
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
    if (selecting) {
        SelectionBar(
            count = pickedRefs.size,
            groups = vm.groupChoices,
            albums = albums,
            onFavorite = { vm.setFavorite(pickedRefs.toList(), true) },
            onMove = { vm.moveSelectionToGroup(it) },
            onMoveToAlbum = { vm.moveSelectionToAlbum(it) },
            onNewAlbumAndMove = { vm.moveSelectionToNewAlbum(it) },
            onClear = { vm.clearPicks() })
    }
    // One line for whatever just happened: every verb answers with counts,
    // so an action can never look like it silently did nothing.
    val lastResult by vm.lastResult.collectAsState()
    LaunchedEffect(lastResult) {
        if (lastResult != null) {
            delay(4500)
            vm.dismissResult()
        }
    }
    lastResult?.let { r ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier.padding(bottom = glassReserve() + 66.dp)
                    .glass(RoundedCornerShape(18.dp), Glass.raised(Accent))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(summarizeCommand(r), color = Text1, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text("OK", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { vm.dismissResult() }.padding(4.dp))
            }
        }
    }
    if (newAlbumOpen) {
        RenameGroupDialog(
            initial = "",
            onDismiss = { newAlbumOpen = false },
            heading = "New album",
            hint = "A shelf of yours. The engine never touches it.",
            placeholder = "e.g. Lectures",
            onSave = { name ->
                newAlbumOpen = false
                vm.createAlbum(name)
            })
    }
    viewingPhoto?.let { p ->
        val similar = remember(p.id, photos) { PhotoNeighbors.of(p, photos) }
        PhotoViewer(
            photo = p,
            similar = similar,
            onPickSimilar = { vm.openPhoto(it) },
            onClose = { vm.closePhoto() },
            onFav = { vm.togglePhotoFav(p.id, it) },
            onDelete = {
                vm.closePhoto()
                vm.requestPhotoDelete(listOf(p.id))
            })
    }
    renameTarget?.let { g ->
        val wasRenamed = customNames.containsKey(g.id)
        RenameGroupDialog(
            initial = g.title,
            onDismiss = { renameTarget = null },
            heading = if (g.kind == GroupKind.PEOPLE) "Name this person" else "Name this group",
            hint = "Your name sticks everywhere and survives a rebuild.",
            placeholder = if (g.kind == GroupKind.PEOPLE) "" else "e.g. My clips",
            onReset = if (wasRenamed) ({ vm.resetGroupName(g.id) }) else null,
            onSave = { name ->
                renameTarget = null
                vm.renameGroup(g.id, name)
            })
    }
    // The hub's overflow, in liquid glass: a pane over the same window with a
    // dismissing scrim, not a platform Popup — what it paints, it actually
    // sits on. Anchored under the overflow button (status bar + the 12dp
    // crown top + the 40dp button).
    GlassMenuOverlay(
        visible = menuOpen,
        onDismiss = { menuOpen = false },
        alignment = Alignment.TopEnd,
        anchorPadding = PaddingValues(top = topInset + 64.dp, end = 10.dp)
    ) {
        item("Export memory", Icons.Default.Save) {
            menuOpen = false; vm.exportMemory()
        }
        item("New album", Icons.Default.CreateNewFolder) {
            menuOpen = false; newAlbumOpen = true
        }
        item("Re-scan library", Icons.Default.Refresh) {
            menuOpen = false; vm.rescan()
        }
        item("Mirror groups to storage…", Icons.Default.FolderOpen) {
            menuOpen = false; mirrorLauncher.launch(null)
        }
    }
    if (mirrorTarget != null || mirrorState != null) {
        MirrorDialog(
            plan = remember(groups) { vm.mirrorPlan() },
            state = mirrorState,
            onStart = {
                mirrorTarget?.let { vm.startMirror(it) }
                mirrorTarget = null
            },
            onCancel = { vm.cancelMirror() },
            onDismiss = { mirrorTarget = null; vm.dismissMirror() }
        )
    }
}

/**
 * One human line for a command's verdict. A partial run never reads as
 * success: what did not happen is always spelled out.
 */
private fun summarizeCommand(r: CommandResult): String {
    val head = when (val c = r.command) {
        is LibraryCommand.SetFavorite ->
            if (c.favorite) "${r.applied} marked favorite" else "${r.applied} unmarked"
        is LibraryCommand.AssignToGroup ->
            if (c.group.isBlank()) "Handed ${r.applied} back to the brain"
            else "Moved ${r.applied} to ${c.group}"
        is LibraryCommand.AssignToAlbum -> "Put ${r.applied} in the album"
        is LibraryCommand.AssignToPerson -> "Moved ${r.applied} to a person"
        is LibraryCommand.Hide -> "Hid ${r.applied} from the reel"
    }
    val rest = buildList {
        if (r.unchanged > 0) add("${r.unchanged} unchanged")
        if (r.missing > 0) add("${r.missing} gone")
        if (r.unsupported > 0) add("${r.unsupported} not supported")
        if (r.failed > 0) add("${r.failed} failed")
    }
    return if (rest.isEmpty()) head else "$head · ${rest.joinToString(" · ")}"
}

/** 1328 -> "1.3k": stat numerals stay oversized and never fight their tile. */internal fun fmtCount(n: Int): String = when {
    n >= 10_000 -> (n / 1000).toString() + "k"
    n >= 1_000 -> {
        val tenths = n / 100
        if (tenths % 10 == 0) (tenths / 10).toString() + "k"
        else (tenths / 10).toString() + "." + (tenths % 10) + "k"
    }
    else -> n.toString()
}

/**
 * One number of the library, told big. Delegates to the design system's
 * stat tile — oversized numerals per the design research — with the hub's
 * semantic colors as accents.
 */
@Composable
private fun StatCard(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    GlassStatTile(
        value = value,
        label = label,
        modifier = modifier,
        accentColor = color,
        valueSize = 24.sp,
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupCardFull(
    group: SmartGroup,
    persons: List<SmartGroup>,
    onOpen: () -> Unit,
    onPlayAll: () -> Unit,
    onSimilar: () -> Unit,
    onRename: (() -> Unit)? = null,
    onMerge: (SmartGroup, SmartGroup) -> Unit,
    onHide: (() -> Unit)? = null,
    /** Only for album cards: deleting a shelf keeps its clips. */
    onDeleteAlbum: (() -> Unit)? = null
) {
    val g = group
    val accent = Color(g.accent)
    val haptics = LocalHapticFeedback.current
    val groupActionsDesc = stringResource(R.string.group_actions)
    var menu by remember { mutableStateOf(false) }
    var merge by remember { mutableStateOf(false) }
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(Modifier
        .fillMaxWidth()
        .aspectRatio(0.86f)
        .glass(CardShape, Glass.pane(Accent))
        .glassPress(press)
        .combinedClickable(
            interactionSource = press,
            indication = androidx.compose.foundation.LocalIndication.current,
            onClick = onOpen,
            onLongClick = {
                menu = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        )) {
        val cover = g.videos.firstOrNull()
        if (cover != null) VideoThumb(cover, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
            startY = 120f)))
        Box(Modifier.align(Alignment.TopStart).padding(10.dp)
            .background(accent.copy(alpha = 0.9f), CircleShape).padding(8.dp, 3.dp)) {
            Text("${g.videos.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        // Visible control affordance, not hidden behind a long-press.
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp)
            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
            .clickable { menu = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
            .clearAndSetSemantics {
                contentDescription = groupActionsDesc
                role = Role.Button
                onClick {
                    menu = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    true
                }
            }
            .size(26.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MoreHoriz, null, tint = Color.White,
                modifier = Modifier.size(16.dp))
        }
        if (g.splitSuggested || g.nameCollision != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 6.dp)
                .background(Yellow, CircleShape).size(18.dp),
                contentAlignment = Alignment.Center) {
                Text("!", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Black)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(g.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(g.subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 2)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
            modifier = Modifier
                .width(220.dp)
                .glass(RoundedCornerShape(20.dp), GlassStyle()) // ENH: liquid glass on context menu
        ) {
            DropdownMenuItem(text = { Text("Open", color = Text1) },
                leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = Text1, modifier = Modifier.size(18.dp)) },
                onClick = { menu = false; onOpen() })
            DropdownMenuItem(text = { Text("Play all", color = Text1) },
                leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = Text1, modifier = Modifier.size(18.dp)) },
                onClick = { menu = false; onPlayAll() })
            DropdownMenuItem(text = { Text("Find more similar", color = Cyan) },
                leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = Cyan, modifier = Modifier.size(18.dp)) },
                onClick = { menu = false; onSimilar() })
            if (onRename != null) {
                val isPerson = group.kind == GroupKind.PEOPLE
                DropdownMenuItem(
                    text = { Text(if (isPerson) "Rename person" else "Rename group", color = Text1) },
                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = Text1, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onRename() })
            }
            if (g.kind == GroupKind.PEOPLE && persons.size > 1) {
                DropdownMenuItem(text = { Text("Merge with another person…", color = Text1) },
                    leadingIcon = { Icon(Icons.Default.Merge, null, tint = Text1, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; merge = true })
            }
            if (onDeleteAlbum != null) {
                DropdownMenuItem(text = { Text("Delete album (clips stay)", color = Text2) },
                    leadingIcon = { Icon(Icons.Default.VisibilityOff, null, tint = Text2, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onDeleteAlbum() })
            } else if (onHide != null) {
                DropdownMenuItem(text = { Text("Hide this group", color = Text2) },
                    leadingIcon = { Icon(Icons.Default.VisibilityOff, null, tint = Text2, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onHide() })
            }
        }
    }
    if (merge) {
        MergePersonDialog(group = g, others = persons.filter { it.id != g.id },
            onDismiss = { merge = false },
            onPick = { other -> merge = false; onMerge(g, other) })
    }
}

@Composable
private fun MergePersonDialog(
    group: SmartGroup, others: List<SmartGroup>,
    onDismiss: () -> Unit, onPick: (SmartGroup) -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.glass(CardShape, Glass.raised(Accent)).padding(20.dp)) {
            Text("Merge \"${group.title}\" into…", color = Text1, fontSize = 15.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Same person split in two? Pick the keeper.", color = Text2, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            others.forEach { o ->
                Row(Modifier.fillMaxWidth().clickable { onPick(o) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val cover = o.videos.firstOrNull()
                    if (cover != null) VideoThumb(cover, Modifier.size(44.dp, 60.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(o.title, color = Text1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(o.subtitle, color = Text2, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

/**
 * The bar that appears while clips are ticked. It sits above the glass nav so
 * the two never stack up, and it is the only place a bulk move is offered:
 * picking is cheap, acting on the selection is one tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    count: Int,
    groups: List<String>,
    albums: List<Album>,
    onFavorite: () -> Unit,
    onMove: (String) -> Unit,
    onMoveToAlbum: (Long) -> Unit,
    onNewAlbumAndMove: (String) -> Unit,
    onClear: () -> Unit
) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var albumOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var newAlbum by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .padding(bottom = glassReserve() - 8.dp)
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(52.dp)
                // Same material as the nav, so the two read as one system.
                .glass(RoundedCornerShape(22.dp), Glass.raised(Accent))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$count selected", color = Text1, fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Favorite", color = Pink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onFavorite() }
                    .padding(horizontal = 10.dp, vertical = 7.dp))
            Spacer(Modifier.width(2.dp))
            Text("Move to", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { open = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp))
            Spacer(Modifier.width(2.dp))
            Text("Album", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { albumOpen = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp))
            Spacer(Modifier.width(6.dp))
            Text("Clear", color = Text2, fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onClear() }
                    .padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }

    if (open) {
        MoveToGroupSheet(
            current = "",
            choices = groups,
            selectedCount = count,
            onDismiss = { open = false },
            onPick = { g -> open = false; if (g.isNotBlank()) onMove(g) }
        )
    }

    if (albumOpen) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { albumOpen = false }) {
            Column(Modifier.glass(CardShape, Glass.raised(Accent)).padding(20.dp)) {
                Text("Add $count to an album", color = Text1, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("Your shelves. The engine stays out of them.", color = Text2, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                albums.forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable {
                        albumOpen = false
                        onMoveToAlbum(a.id)
                    }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, color = Text1, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (albums.isEmpty()) {
                    Text("No albums yet — make your first one below.",
                        color = Text2, fontSize = 12.5.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
                Row(Modifier.fillMaxWidth().clickable {
                    albumOpen = false
                    newAlbum = true
                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CreateNewFolder, null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("New album…", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (newAlbum) {
        RenameGroupDialog(
            initial = "",
            onDismiss = { newAlbum = false },
            heading = "New album",
            hint = "The $count picked clips land in it right away.",
            placeholder = "e.g. Lectures",
            onSave = { name ->
                newAlbum = false
                onNewAlbumAndMove(name)
            })
    }
}

/**
 * The group detail as a destination: resolves the group by its route id from
 * the shared organize state. The library flows emit within the first frames
 * from Room, so a cold restore into this route shows shimmer, never a dead
 * end. All actions go through the same activity-scoped [OrganizeViewModel]
 * the hub uses, so edits here are visible there the moment back is pressed.
 */
@Composable
fun GroupDetailRoute(
    groupId: String,
    spotlight: SpotlightController,
    vm: OrganizeViewModel,
    onBack: () -> Unit
) {
    val groups by vm.groupList.collectAsState()
    val persons by vm.persons.collectAsState()
    val personCounts by vm.personCounts.collectAsState()
    val picked by vm.selection.collectAsState()
    val group = groups.firstOrNull { it.id == groupId }

    if (group == null) {
        Column(Modifier.fillMaxSize().background(Bg).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) { ShimmerBar(Modifier.fillMaxWidth(), 120.dp, 20.dp) }
        }
        return
    }
    GroupDetail(
        group = group,
        person = group.personId.takeIf { it >= 0 }?.let { pid -> persons.firstOrNull { it.id == pid } },
        onBack = onBack, onFav = { vm.toggleFav(it) },
        onDeleteRedundant = { vm.requestDelete(it) }, onPlay = { spotlight.open(it) },
        onDeleteOne = { vm.requestDelete(listOf(it.id)) },
        onSimilar = { spotlight.open(it) },
        onRename = { pid, n -> vm.renameGroup("person_$pid", n) },
        onSplitOut = { pid, vid -> vm.splitVideoOut(pid, vid) },
        onDismissSplit = { vm.dismissSplitWarning(it) },
        onMoveVideo = { vid, target -> vm.moveVideoToPerson(vid, target) },
        pickedIds = picked,
        onTogglePick = { vm.togglePick(it) },
        groupChoices = vm.groupChoices,
        onMoveGroup = { ids, g ->
            // A single clip may not have been ticked, so make the move
            // explicit rather than depending on what the selection holds.
            vm.moveIdsToGroup(ids, g)
            if (g.isNotBlank()) vm.rememberGroupName(g)
        },
        onSwipeNotInterested = { vid -> vm.markNotInterested(vid) },
        persons = persons,
        personCounts = personCounts)
}

/**
 * The hub's one deliberate door: this date, other years. A strip of the day's
 * own covers under one quiet line — a shelf tile was never enough of a reason
 * to open a day the brain kept for you. It replaced its own slot on the
 * shelf, which this card alone now carries.
 */
@Composable
private fun OnThisDayCard(group: SmartGroup, onOpen: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val covers = group.videos.take(5)
    Box(
        Modifier.fillMaxWidth().height(128.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable {
                haptics.performHapticFeedback(
                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                onOpen()
            }
    ) {
        Row(Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            covers.forEach { v -> VideoThumb(v, Modifier.weight(1f).fillMaxHeight()) }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.85f)),
            startY = 0f)))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp, 14.dp)) {
            Text("ON THIS DAY", color = Yellow, fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(3.dp))
            Text("${group.videos.size} clips from this date, across the years",
                color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("from years past, today — tap to wander back",
                color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1)
        }
    }
}

/**
 * The mirror, in one glass sheet: what will be copied, then how it is going.
 * Copy only and inside the chosen tree; the wording says so because a
 * gallery that touches your files owes you that sentence.
 */
@Composable
private fun MirrorDialog(
    plan: Triple<Int, Int, Long>,
    state: MirrorProgress?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (state?.running != true) onDismiss() }
    ) {
        Column(Modifier.glass(CardShape, Glass.raised(Accent)).padding(20.dp)) {
            Text("Mirror groups to storage", color = Text1, fontSize = 15.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (state == null) {
                val (groups, clips, bytes) = plan
                Text("$groups groups · $clips clips · ${fmtSize(bytes)} will be copied " +
                    "into the folder you chose. Copies only — nothing on your phone " +
                    "is moved or deleted.",
                    color = Text2, fontSize = 11.5.sp)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    Text("Cancel", color = Text2, fontSize = 14.sp,
                        modifier = Modifier.clickable { onDismiss() }.padding(10.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mirror", color = Green, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onStart() }.padding(10.dp))
                }
            } else {
                Text(state.message ?: "Copying ${state.filesDone} of ${state.files}…",
                    color = Text2, fontSize = 11.5.sp)
                Spacer(Modifier.height(10.dp))
                val frac = if (state.files > 0)
                    state.filesDone.toFloat() / state.files else 0f
                LinearProgressIndicator(progress = { frac },
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text("${state.groupsDone}/${state.groups} groups · " +
                    "${state.copied} copied · ${state.skipped} already there" +
                    if (state.failed > 0) " · ${state.failed} failed" else "",
                    color = Text2, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    if (state.running) {
                        Text("Stop", color = Yellow, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onCancel() }.padding(10.dp))
                    } else {
                        Text("Done", color = Green, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onDismiss() }.padding(10.dp))
                    }
                }
            }
        }
    }
}
