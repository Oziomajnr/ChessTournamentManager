package com.chunkymonkey.chess.tournament.following

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun BoardRow(event: PublishedEvent, game: Game, selected: Long?) {
    val highlighted = game.involves(selected)
    Row(
        Modifier.fillMaxWidth().background(if (highlighted) MaterialTheme.colorScheme.tertiaryContainer
            else Color.Transparent).padding(12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Text("${game.board}", Modifier.width(36.dp), fontWeight = FontWeight.Bold)
        fun label(id: Long?) = event.player(id)?.let {
            it.name + if (id == selected) " · You" else ""
        }.orEmpty()
        Column(Modifier.weight(1f)) {
            Text("White", style = MaterialTheme.typography.labelSmall)
            Text(label(game.white))
        }
        Text(game.result.label, Modifier.width(76.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            if (game.black != null) {
                Text("Black", style = MaterialTheme.typography.labelSmall)
                Text(label(game.black), textAlign = TextAlign.End)
            } else Text("Bye")
        }
    }
    HorizontalDivider()
}

@Composable
internal fun TableRow(event: PublishedEvent, index: Int, selected: Long?, cross: Boolean, scroll: ScrollState) {
    val p = event.players.getOrNull(index)
    val mine = p != null && p.id == selected
    val colors = MaterialTheme.colorScheme
    val tint = when {
        p == null -> colors.surfaceVariant
        mine -> colors.tertiaryContainer
        else -> Color.Transparent
    }
    val rank = when (index) {
        0 -> Color(0xFFFFD66E)
        1 -> Color(0xFFD7E1E8)
        2 -> Color(0xFFE7AC81)
        else -> Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().background(tint).padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (p == null) "#" else (index + 1).toString(),
            Modifier.width(34.dp).background(rank, MaterialTheme.shapes.small).padding(vertical = 4.dp),
            color = if (index in 0..2) Color.Black else LocalContentColor.current,
            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(p?.name ?: "Player", fontWeight = if (mine || p == null) FontWeight.Bold else FontWeight.Medium)
            if (mine) Text("You", style = MaterialTheme.typography.labelMedium)
            if (p?.withdrawn == true) Text("Withdrawn", style = MaterialTheme.typography.labelSmall)
            if (!cross && p != null && p.fideId.isNotBlank()) {
                Text("FIDE ${p.fideId}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(p?.points?.display() ?: "Pts", Modifier.width(44.dp),
            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        // Pin rank, name and points. All rows share one horizontal scroll position.
        BoxWithConstraints(Modifier.weight(1.2f)) {
            val count = if (cross) event.players.size else 1 + event.tieBreaks.size
            val width = 54.dp
            val pixels = with(LocalDensity.current) { width.roundToPx() }
            val first by remember(scroll, pixels) { derivedStateOf { scroll.value / pixels } }
            val start = first.coerceAtMost(count)
            val end = (start + constraints.maxWidth / pixels + 2).coerceAtMost(count)
            // Measure only visible cells. A spacer for thousands of offscreen opponents
            // can exceed Compose's maximum representable fixed-width constraint.
            Row(Modifier.horizontalScroll(scroll).layout { measurable, limits ->
                val visible = measurable.measure(limits)
                layout(count * pixels, visible.height) { visible.placeRelative(start * pixels, 0) }
            }) {
                for (col in start until end) {
                    val text = when {
                        cross && p == null -> (col + 1).toString()
                        cross -> event.cell(index, col)
                        p == null -> if (col == 0) "Rtg" else event.tieBreaks[col - 1]
                        col == 0 -> p.rating.takeIf { it > 0 }?.toString().orEmpty()
                        else -> p.breaks[col - 1].display()
                    }
                    Text(text.replace(" ", "\n"), Modifier.width(width)
                        .background(if (cross && index == col) colors.surfaceVariant else Color.Transparent),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    HorizontalDivider()
}
