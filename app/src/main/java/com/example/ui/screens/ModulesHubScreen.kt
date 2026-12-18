package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueEmptyState
import com.example.ui.designsystem.BlueQuickTile
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.designsystem.BlueTopBar
import com.example.ui.modules.AppModuleCategory
import com.example.ui.modules.AppModuleId
import com.example.ui.modules.AppModuleRegistry
import com.example.ui.modules.AppModuleSpec
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Scalable directory of all current and future BlueChat tools.
 * Keeps Inicio calm by housing secondary modules, search, categories,
 * and Home-pinning controls in one clean destination.
 */
@Composable
fun ModulesHubScreen(
  modules: List<AppModuleSpec>,
  pinnedIds: Set<AppModuleId>,
  onTogglePin: (AppModuleId) -> Unit,
  onOpenModule: (AppModuleId) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  var searchQuery by remember { mutableStateOf("") }
  var selectedCategory by remember { mutableStateOf<AppModuleCategory?>(null) }

  val filteredModules =
    remember(modules, selectedCategory, searchQuery) {
      AppModuleRegistry.filterModules(modules, selectedCategory, searchQuery)
    }

  val groupedModules =
    remember(filteredModules) {
      AppModuleCategory.entries.mapNotNull { cat ->
        val items = filteredModules.filter { it.category == cat }
        if (items.isEmpty()) null else cat to items
      }
    }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    BlueScreenShell(modifier = Modifier.padding(innerPadding)) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("modules_hub_list"),
        contentPadding =
          PaddingValues(
            horizontal = BlueDesignTokens.ScreenPaddingHorizontal,
            vertical = BlueDesignTokens.ScreenPaddingVertical,
          ),
        verticalArrangement = Arrangement.spacedBy(BlueDesignTokens.SectionGap - 4.dp),
      ) {
        item {
          BlueTopBar(
            title = "Herramientas",
            subtitle = "${modules.size} módulos • Fija tus favoritos en Inicio",
            onBack = onBack,
            backTestTag = "modules_hub_back_button",
          )
        }

        // Clean search bar
        item {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = {
              Text(
                text = "Buscar función (ej. puente, IA, cámara…)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
              )
            },
            leadingIcon = {
              Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(20.dp),
              )
            },
            trailingIcon = {
              if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { searchQuery = "" }) {
                  Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Limpiar búsqueda",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            },
            shape = BlueDesignTokens.TileShape,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MidnightSurface,
                unfocusedContainerColor = MidnightSurface,
                focusedBorderColor = ElectricBlueBright.copy(alpha = 0.6f),
                unfocusedBorderColor = MidnightOutlineSubtle,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
              ),
            modifier = Modifier.fillMaxWidth().testTag("modules_hub_search_input"),
          )
        }

        // Category filter chips
        item {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CategoryChip(
              label = "Todas",
              selected = selectedCategory == null,
              onClick = { selectedCategory = null },
              testTag = "modules_filter_all",
            )
            AppModuleCategory.entries.forEach { category ->
              CategoryChip(
                label = category.labelEs,
                selected = selectedCategory == category,
                onClick = {
                  selectedCategory = if (selectedCategory == category) null else category
                },
                testTag = "modules_filter_${category.name.lowercase()}",
              )
            }
          }
        }

        // Grouped 2-column grids
        if (groupedModules.isEmpty()) {
          item {
            BlueEmptyState(
              icon = Icons.Rounded.Widgets,
              title = "Sin coincidencias",
              message = "Prueba otra palabra o limpia el filtro de categoría.",
              actionLabel = "Ver todas",
              onAction = {
                searchQuery = ""
                selectedCategory = null
              },
            )
          }
        } else {
          groupedModules.forEach { (category, categoryModules) ->
            item(key = "cat_header_${category.name}") {
              BlueSectionHeader(title = category.labelEs, count = categoryModules.size)
            }
            item(key = "cat_grid_${category.name}") {
              Column(verticalArrangement = Arrangement.spacedBy(BlueDesignTokens.ElementGap)) {
                categoryModules.chunked(2).forEach { pair ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(BlueDesignTokens.ElementGap),
                  ) {
                    pair.forEach { spec ->
                      val isPinned = spec.id in pinnedIds
                      BlueQuickTile(
                        title = spec.title,
                        subtitle = spec.shortSubtitle,
                        icon = spec.icon,
                        accentColor = spec.accentColor,
                        badgeText = spec.badgeText,
                        isActive = spec.isActive,
                        isPinned = if (spec.canPinToHome) isPinned else null,
                        onTogglePin =
                          if (spec.canPinToHome) {
                            { onTogglePin(spec.id) }
                          } else null,
                        pinTestTag = "pin_module_${spec.id.name.lowercase()}",
                        onClick = { onOpenModule(spec.id) },
                        modifier = Modifier.weight(1f).testTag("hub_${spec.testTag}"),
                      )
                    }
                    if (pair.size == 1) {
                      Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
            }
          }
        }

        // Calm extensibility hint showing how future tools stay organized
        item {
          Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
            shape = BlueDesignTokens.CardShape,
            color = MidnightSurface,
            border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutline),
          ) {
            Row(
              modifier = Modifier.padding(BlueDesignTokens.CompactCardPadding),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = BlueDesignTokens.CompactShape,
                color = ElectricBlueContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(38.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.AddCircleOutline,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "Arquitectura lista para crecer",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = TextPrimary,
                )
                Text(
                  text =
                    "Las futuras funciones se añaden aquí por categoría sin saturar tu pantalla de Inicio ni la barra inferior. Puedes fijar hasta 4 accesos rápidos.",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }
            }
          }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
      }
    }
  }
}

@Composable
private fun CategoryChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    label = {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
      )
    },
    shape = BlueDesignTokens.PillShape,
    colors =
      FilterChipDefaults.filterChipColors(
        containerColor = MidnightSurface,
        labelColor = TextSecondary,
        selectedContainerColor = ElectricBlueContainer,
        selectedLabelColor = ElectricBlueBright,
      ),
    border =
      FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MidnightOutlineSubtle,
        selectedBorderColor = ElectricBlueBright.copy(alpha = 0.5f),
      ),
    modifier = Modifier.heightIn(min = BlueDesignTokens.MinTouchTarget).testTag(testTag),
  )
}
