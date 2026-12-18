package com.example.ui.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MidnightBackground

/**
 * Semantic layout, spacing, shape, and surface tokens shared across BlueChat.
 * Keeping every screen aligned to these values avoids visual clutter and lets
 * future modules blend into the app seamlessly.
 */
object BlueDesignTokens {
  // Spacing scale (8dp rhythm with subtle 4dp micro steps)
  val ScreenPaddingHorizontal = 20.dp
  val ScreenPaddingVertical = 14.dp
  val SectionGap = 20.dp
  val ElementGap = 10.dp
  val TightGap = 6.dp
  val CardPadding = 16.dp
  val CompactCardPadding = 14.dp
  val AdaptiveMaxWidth = 680.dp
  val MinTouchTarget = 48.dp

  // Border widths
  val HairlineBorder = 0.8.dp
  val ActiveBorder = 1.2.dp

  // Shapes
  val CardShape = RoundedCornerShape(20.dp)
  val TileShape = RoundedCornerShape(18.dp)
  val CompactShape = RoundedCornerShape(14.dp)
  val PillShape = RoundedCornerShape(50)

  // Calm midnight atmospheric gradient shared across top-level screens
  val ScreenBackdropBrush: Brush =
    Brush.verticalGradient(
      colors = listOf(Color(0xFF0C162B), MidnightBackground, MidnightBackground),
    )
}
