package com.lala360.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/**
 * Shared Lala360 surface primitive.
 *
 * Keeps Material 3 card behavior intact while providing one reusable entry
 * point and a design-system default shape. Existing call sites may continue
 * to supply explicit shapes and CardColors to preserve their current visuals.
 */
@Composable
internal fun LalaSurfaceCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LalaLayoutTokens.shape24),
    colors: CardColors = CardDefaults.cardColors(),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier,
        shape = shape,
        colors = colors,
        content = content
    )
}
