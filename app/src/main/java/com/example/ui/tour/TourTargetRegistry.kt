package com.example.ui.tour

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

@Stable
class TourTargetRegistry {
    private val _bounds = mutableStateMapOf<TourTargetId, Rect>()

    fun updateBounds(id: TourTargetId, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) {
            _bounds[id] = rect
        }
    }

    fun removeBounds(id: TourTargetId) {
        _bounds.remove(id)
    }

    fun getBounds(id: TourTargetId): Rect? = _bounds[id]
}

val LocalTourTargetRegistry = compositionLocalOf<TourTargetRegistry?> { null }

fun Modifier.tourTarget(id: TourTargetId): Modifier = composed {
    val registry = LocalTourTargetRegistry.current
    DisposableEffect(registry, id) {
        onDispose {
            registry?.removeBounds(id)
        }
    }
    if (registry == null) {
        this
    } else {
        onGloballyPositioned { coordinates ->
            if (coordinates.isAttached &&
                coordinates.size.width > 0 &&
                coordinates.size.height > 0
            ) {
                val topLeft = coordinates.positionInRoot()
                registry.updateBounds(
                    id,
                    Rect(
                        left = topLeft.x,
                        top = topLeft.y,
                        right = topLeft.x + coordinates.size.width.toFloat(),
                        bottom = topLeft.y + coordinates.size.height.toFloat()
                    )
                )
            }
        }
    }
}
