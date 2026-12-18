package com.example.ui.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Calm atmospheric backdrop shell used by top-level and secondary screens.
 * Keeps content comfortably constrained on tablets/foldables.
 */
@Composable
fun BlueScreenShell(
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Box(
    modifier = modifier.fillMaxSize().background(BlueDesignTokens.ScreenBackdropBrush),
    contentAlignment = Alignment.TopCenter,
  ) {
    Box(modifier = Modifier.fillMaxSize().widthIn(max = BlueDesignTokens.AdaptiveMaxWidth)) {
      content()
    }
  }
}

/**
 * Clean, single-row top bar shared across sub-screens and hubs.
 */
@Composable
fun BlueTopBar(
  title: String,
  subtitle: String? = null,
  onBack: (() -> Unit)? = null,
  backTestTag: String? = null,
  actions: @Composable RowScope.() -> Unit = {},
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (onBack != null) {
      IconButton(
        onClick = onBack,
        modifier = if (backTestTag != null) Modifier.testTag(backTestTag) else Modifier,
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = "Volver",
          tint = TextPrimary,
        )
      }
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
      Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Row(verticalAlignment = Alignment.CenterVertically, content = actions)
  }
}

/**
 * Quiet, uppercase section header with optional item count badge and trailing action.
 */
@Composable
fun BlueSectionHeader(
  title: String,
  count: Int? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  actionTestTag: String? = null,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = title.uppercase(),
        style =
          MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
          ),
        color = TextMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (count != null) {
        Surface(
          shape = BlueDesignTokens.PillShape,
          color = MidnightSurfaceHigh,
        ) {
          Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
          )
        }
      }
    }
    if (!actionLabel.isNullOrBlank() && onAction != null) {
      TextButton(
        onClick = onAction,
        modifier =
          Modifier.heightIn(min = BlueDesignTokens.MinTouchTarget).let { m ->
            if (actionTestTag != null) m.testTag(actionTestTag) else m
          },
      ) {
        Text(
          text = actionLabel,
          style = MaterialTheme.typography.labelLarge,
          color = ElectricBlueBright,
        )
      }
    }
  }
}

/**
 * Minimal tonal card with hairline border to avoid noisy bright boxes.
 */
@Composable
fun BlueSurfaceCard(
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  containerColor: Color = MidnightSurface,
  borderColor: Color = MidnightOutlineSubtle,
  borderWidthDp: Boolean = false,
  content: @Composable ColumnScope.() -> Unit,
) {
  val border =
    BorderStroke(
      if (borderWidthDp) BlueDesignTokens.ActiveBorder else BlueDesignTokens.HairlineBorder,
      borderColor,
    )
  if (onClick != null) {
    Surface(
      onClick = onClick,
      modifier = modifier.fillMaxWidth(),
      shape = BlueDesignTokens.CardShape,
      color = containerColor,
      border = border,
    ) {
      Column(
        modifier = Modifier.padding(BlueDesignTokens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(BlueDesignTokens.ElementGap),
        content = content,
      )
    }
  } else {
    Surface(
      modifier = modifier.fillMaxWidth(),
      shape = BlueDesignTokens.CardShape,
      color = containerColor,
      border = border,
    ) {
      Column(
        modifier = Modifier.padding(BlueDesignTokens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(BlueDesignTokens.ElementGap),
        content = content,
      )
    }
  }
}

/**
 * Compact live status pill with tiny indicator dot.
 */
@Composable
fun BlueStatusChip(
  label: String,
  accentColor: Color,
  backgroundColor: Color = accentColor.copy(alpha = 0.14f),
  onClick: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val inner: @Composable () -> Unit = {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accentColor))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = accentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }

  if (onClick != null) {
    Surface(
      onClick = onClick,
      shape = BlueDesignTokens.PillShape,
      color = backgroundColor,
      border = BorderStroke(BlueDesignTokens.HairlineBorder, accentColor.copy(alpha = 0.3f)),
      modifier = modifier.heightIn(min = 32.dp),
    ) {
      inner()
    }
  } else {
    Surface(
      shape = BlueDesignTokens.PillShape,
      color = backgroundColor,
      border = BorderStroke(BlueDesignTokens.HairlineBorder, accentColor.copy(alpha = 0.25f)),
      modifier = modifier,
    ) {
      inner()
    }
  }
}

/**
 * Compact 2-column grid tile for tools and modules.
 * Designed so new features drop in cleanly without inflating vertical scroll.
 */
@Composable
fun BlueQuickTile(
  title: String,
  subtitle: String,
  icon: ImageVector,
  accentColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  badgeText: String? = null,
  isActive: Boolean = false,
  isPinned: Boolean? = null,
  onTogglePin: (() -> Unit)? = null,
  pinTestTag: String? = null,
) {
  val borderColor =
    if (isActive) accentColor.copy(alpha = 0.55f) else MidnightOutlineSubtle
  val containerColor =
    if (isActive) accentColor.copy(alpha = 0.08f) else MidnightSurface

  Surface(
    onClick = onClick,
    shape = BlueDesignTokens.TileShape,
    color = containerColor,
    border =
      BorderStroke(
        if (isActive) BlueDesignTokens.ActiveBorder else BlueDesignTokens.HairlineBorder,
        borderColor,
      ),
    modifier = modifier.fillMaxWidth().heightIn(min = 96.dp),
  ) {
    Column(
      modifier = Modifier.padding(13.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Surface(
          shape = RoundedCornerShape(11.dp),
          color = accentColor.copy(alpha = 0.16f),
          modifier = Modifier.size(34.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = accentColor,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (!badgeText.isNullOrBlank()) {
            Surface(
              shape = BlueDesignTokens.PillShape,
              color =
                if (isActive) accentColor.copy(alpha = 0.2f) else MidnightSurfaceHigh,
            ) {
              Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = if (isActive) accentColor else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              )
            }
          }
          if (isPinned != null && onTogglePin != null) {
            IconButton(
              onClick = onTogglePin,
              modifier =
                if (pinTestTag != null) Modifier.testTag(pinTestTag) else Modifier,
            ) {
              Icon(
                imageVector = if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (isPinned) "Desfijar de Inicio" else "Fijar en Inicio",
                tint = if (isPinned) CyanAccent else TextMuted,
                modifier = Modifier.size(17.dp),
              )
            }
          }
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          color = TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = if (isActive) accentColor.copy(alpha = 0.92f) else TextSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

/**
 * Progressive-disclosure collapsible block. Keeps secondary controls and
 * diagnostics tucked cleanly out of sight until requested.
 */
@Composable
fun BlueCollapsibleSection(
  title: String,
  expanded: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
  count: Int? = null,
  summary: String? = null,
  headerTestTag: String? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  Surface(
    shape = BlueDesignTokens.CardShape,
    color = MidnightSurface,
    border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Surface(
        onClick = onToggle,
        color = Color.Transparent,
        shape = BlueDesignTokens.CardShape,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = BlueDesignTokens.MinTouchTarget)
            .let { m -> if (headerTestTag != null) m.testTag(headerTestTag) else m },
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (count != null) {
                Surface(
                  shape = BlueDesignTokens.PillShape,
                  color = ElectricBlueContainer.copy(alpha = 0.7f),
                ) {
                  Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricBlueBright,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                  )
                }
              }
            }
            if (!summary.isNullOrBlank() && !expanded) {
              Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Icon(
            imageVector =
              if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (expanded) "Contraer sección" else "Expandir sección",
            tint = TextSecondary,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      AnimatedVisibility(
        visible = expanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
      ) {
        Column(
          modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
          verticalArrangement = Arrangement.spacedBy(BlueDesignTokens.ElementGap),
          content = content,
        )
      }
    }
  }
}

/**
 * Calm, spacious empty state card.
 */
@Composable
fun BlueEmptyState(
  icon: ImageVector,
  title: String,
  message: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = BlueDesignTokens.CardShape,
    color = MidnightSurface,
    border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutline),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightSurfaceHigh,
        modifier = Modifier.size(44.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(22.dp),
          )
        }
      }
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = TextPrimary,
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
      )
      if (!actionLabel.isNullOrBlank() && onAction != null) {
        Spacer(modifier = Modifier.height(2.dp))
        Button(
          onClick = onAction,
          shape = BlueDesignTokens.CompactShape,
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) {
          Text(text = actionLabel, color = Color.White)
        }
      }
    }
  }
}
