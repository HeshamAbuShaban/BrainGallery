package com.brain.gallery.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role

/**
 * Make one icon-only control ONE named, actionable node for TalkBack.
 *
 * Compose's IconButton does not merge the icon's description into its own
 * clickable node, so the usual `Icon(..., "Share")` leaves an anonymous button
 * next to a labelled, non-clickable child. This replaces that subtree with the
 * button's real name and actions. Pass the same action you gave the pointer
 * handler; it runs once.
 */
fun Modifier.namedButton(
    description: String,
    onClick: () -> Unit,
    role: Role = Role.Button,
    onLongClick: (() -> Unit)? = null
): Modifier = clearAndSetSemantics {
    contentDescription = description
    this.role = role
    onClick {
        onClick()
        true
    }
    if (onLongClick != null) onLongClick {
        onLongClick()
        true
    }
}
