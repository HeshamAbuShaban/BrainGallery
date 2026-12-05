package com.brain.gallery.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brain.gallery.ui.theme.Accent
import com.brain.gallery.ui.theme.Text1
import com.brain.gallery.ui.theme.Text2

data class GlassTab(val label: String, val icon: ImageVector)

/** The pill's height, shared with [glassReserve] so the two cannot drift. */
internal val GlassNavHeight = 56.dp

/** Breathing room between the pill and the edge of its tab. */
private val PillInset = 5.dp


/**
 * The nav, expressed purely in terms of the glass material.
 *
 * Everything visual comes from [GlassStyle] and [glass], so the same bar can be
 * dropped into another project by changing the style and the three colours.
 *
 * Selection works the way it does on iOS: one pill of glass travels between the
 * tabs rather than each tab painting itself selected, the icon takes a small pop
 * as it arrives, and the labels crossfade. It also recedes rather than vanishing:
 * at [visible] = 0 it is 82% scale and fully transparent, which reads as stepping
 * aside instead of blinking out.
 */
@Composable
fun GlassNav(
    tabs: List<GlassTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    visible: Float,
    modifier: Modifier = Modifier,
    style: GlassStyle = Glass.pane(Accent),
    selectedColor: Color = Accent,
    idleColor: Color = Text2,
    selectedLabelColor: Color = Text1,
    height: Dp = GlassNavHeight
) {
    if (tabs.isEmpty()) return
    val index = selected.coerceIn(0, tabs.lastIndex)
    // The pill's motion math is LTR (tab 0 at the left edge), while an RTL Row
    // draws tab 0 at the right. Rather than mirror the math, mirror the index
    // and the finger it sees: pill rest for real tab i is slot*(count-1-i),
    // which is exactly where tab i sits in an RTL row.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motionIndex = if (rtl) tabs.lastIndex - index else index

    val alpha = rememberGlassNavAlpha(visible)
    val trackWidth = remember { mutableStateOf(0f) }
    val tabWidths = remember { mutableStateMapOf<Int, Int>() }
    // Non-null only while a finger is actually down and moving. It is the pill's
    // live position in track pixels, and null is what hands control back to the
    // spring.
    val dragX = remember { mutableStateOf<Float?>(null) }
    // Fingers are sampled far more coarsely than a spring runs, so this is
    // smoothed rather than differenced raw — a single jittery frame would
    // otherwise snap the pill out to full stretch and back.
    val dragVelocity = remember { mutableStateOf(0f) }
    val pillShape = RoundedCornerShape(percent = 50)
    val pillStyle = rememberGlassNavIndicatorStyle(style)
    val motion = rememberGlassNavIndicatorMotion(
        selected = motionIndex,
        count = tabs.size,
        trackWidthPx = { trackWidth.value },
        selectedWidthPx = { (tabWidths[index] ?: 0).toFloat() },
        insetPx = with(LocalDensity.current) { PillInset.toPx() },
        dragTargetPx = { dragX.value },
        dragVelocityPx = { dragVelocity.value }
    )

    Box(
        modifier.fillMaxSize().navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            Modifier
                .glassNavReveal { alpha.value }
                .widthIn(min = 248.dp, max = 372.dp)
                .height(height)
                .glass(RoundedCornerShape(style.corner), style)
                .padding(horizontal = 5.dp)
                .pointerInput(tabs.size, onSelect, visible > 0.01f) {
                    // A nav at zero is gone, not transparent. Without this an
                    // invisible pill still swallows taps meant for the photo
                    // viewer or reel controls underneath it.
                    if (visible <= 0.01f) return@pointerInput
                    val slop = viewConfiguration.touchSlop
                    fun mir(x: Float) = if (rtl) trackWidth.value - x else x
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        dragX.value = null
                        dragVelocity.value = 0f
                        var dragging = false
                        var lastIndex = -1
                        var lastT = down.uptimeMillis
                        var lastX = mir(down.position.x)
                        var smoothed = 0f
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (!dragging &&
                                (change.position - down.position).getDistance() > slop
                            ) {
                                dragging = true
                            }
                            if (dragging) {
                                val x = mir(change.position.x)
                                dragX.value = x
                                val w = trackWidth.value
                                if (w > 0f && tabs.isNotEmpty()) {
                                    val slot = w / tabs.size
                                    // Slots per second, the unit the pill's
                                    // deformation is expressed in.
                                    if (slot > 0f) {
                                        val dt = change.uptimeMillis - lastT
                                        if (dt >= 16L) {
                                            val perSec =
                                                (x - lastX) / dt * 1000f / slot
                                            smoothed = smoothed * 0.55f + perSec * 0.45f
                                            dragVelocity.value = smoothed
                                            lastT = change.uptimeMillis
                                            lastX = x
                                        }
                                        val i = (x / slot).toInt()
                                            .coerceIn(0, tabs.lastIndex)
                                        if (i != lastIndex) {
                                            lastIndex = i
                                            onSelect(i)
                                        }
                                    }
                                }
                                change.consume()
                            }
                        }
                        dragX.value = null
                        dragVelocity.value = 0f
                        if (!dragging) {
                            val w = trackWidth.value
                            if (w > 0f && tabs.isNotEmpty()) {
                                val slot = w / tabs.size
                                if (slot > 0f) {
                                    val i = (mir(down.position.x) / slot).toInt()
                                        .coerceIn(0, tabs.lastIndex)
                                    onSelect(i)
                                }
                            }
                        }
                    }
                }
        ) {
            GlassNavIndicatorLayer(
                motion = motion,
                shape = pillShape,
                style = pillStyle,
                verticalInset = glassNavIndicatorVerticalInset(height)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .onSizeChanged { trackWidth.value = it.width.toFloat() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { i, tab ->
                    GlassNavItem(
                        label = tab.label,
                        icon = tab.icon,
                        isSelected = i == index,
                        onClick = { onSelect(i) },
                        onWidth = { tabWidths[i] = it },
                        idleColor = idleColor,
                        selectedColor = selectedColor,
                        selectedLabelColor = selectedLabelColor
                    )
                }
            }
        }
    }
}

/**
 * One tab. It is the same whatever is selected, which is the point: the pill
 * behind it carries the selection, so switching tabs moves one thing instead of
 * two, and the label never changes width as it gains weight — a re-measured label
 * would drag the pill's target around mid-flight.
 *
 * It deliberately has no `clickable`. Pointer input lives on the bar as a whole
 * so a finger can drag the pill between tabs, and a child that consumed the
 * down event first would take that away. What is left here is the semantics, so
 * TalkBack still announces the tab, its state, and its action.
 */
@Composable
private fun RowScope.GlassNavItem(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    onWidth: (Int) -> Unit,
    idleColor: Color,
    selectedColor: Color,
    selectedLabelColor: Color
) {
    val iconScale = rememberGlassNavIconScale(isSelected)
    val labelAlpha = rememberGlassNavLabelAlpha(isSelected)
    val iconInk by animateColorAsState(
        targetValue = if (isSelected) selectedColor else idleColor,
        animationSpec = GlassMotion.enter(),
        label = "navIconInk"
    )
    val labelInk by animateColorAsState(
        targetValue = if (isSelected) selectedLabelColor else idleColor,
        animationSpec = GlassMotion.enter(),
        label = "navLabelInk"
    )

    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .semantics {
                role = Role.Tab
                selected = isSelected
                contentDescription = label
                onClick(label) {
                    onClick()
                    true
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .padding(horizontal = 6.dp)
                .onSizeChanged { onWidth(it.width) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconInk,
                modifier = Modifier
                    .size(19.dp)
                    .glassNavIconLayer { iconScale.value }
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = labelInk,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.glassNavLabelLayer { labelAlpha.value }
            )
        }
    }
}
