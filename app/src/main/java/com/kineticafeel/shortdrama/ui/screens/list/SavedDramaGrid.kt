package com.kineticafeel.shortdrama.ui.screens.list

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.ui.components.DramaCard
import kotlinx.coroutines.delay

/** Stable identity and unchanged source order let Undo put a card back in its original slot. */
@Composable
internal fun SavedDramaGrid(
    dramas: List<Drama>,
    pendingIds: Set<String>,
    onRemove: (Drama) -> Unit,
    onOpen: (Drama) -> Unit,
    onImpression: (Drama, Int) -> Unit,
    emptyContent: @Composable () -> Unit,
) {
    val gridState = rememberLazyGridState()
    var hiddenIds by remember { mutableStateOf(pendingIds) }
    // Retain newly removed cards briefly for the exit, then animate the remaining cards into place.
    // Undo immediately makes the original item eligible again, including during its exit.
    LaunchedEffect(pendingIds) {
        delay(180)
        hiddenIds = pendingIds
    }
    val visible = dramas.filterNot { it.id in hiddenIds && it.id in pendingIds }
    if (visible.isEmpty()) {
        emptyContent()
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(6.5.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(visible, key = { _, drama -> drama.id }) { position, drama ->
            val exiting = drama.id in pendingIds
            val scale = remember(drama.id) { Animatable(0.94f) }
            LaunchedEffect(exiting) {
                scale.animateTo(
                    if (exiting) 0.9f else 1f,
                    tween(if (exiting) 180 else 280, easing = if (exiting) FastOutLinearInEasing else LinearOutSlowInEasing),
                )
            }
            val alpha by animateFloatAsState(
                if (exiting) 0f else 1f,
                tween(if (exiting) 180 else 280), label = "savedCardAlpha",
            )
            LaunchedEffect(drama.id, position) { if (!exiting) onImpression(drama, position) }
            DramaCard(
                drama = drama,
                savedStyle = true,
                onClick = { if (!exiting) onOpen(drama) },
                onRemoveFavorite = { if (!exiting) onRemove(drama) },
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = tween(280, easing = LinearOutSlowInEasing),
                        placementSpec = tween(280, easing = FastOutSlowInEasing),
                        fadeOutSpec = null,
                    )
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha
                    },
            )
        }
    }
}
