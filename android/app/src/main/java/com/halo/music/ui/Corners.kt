package com.halo.music.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp

/**
 * Corners for what is cut to a shape on every frame: covers, cards, whole pages. Android clips to these on the graphics
 * chip by itself. The continuous corners of the glass are a path, and clipping to a path draws everything inside it twice.
 */
fun Round(corner: Dp) = RoundedCornerShape(corner)
