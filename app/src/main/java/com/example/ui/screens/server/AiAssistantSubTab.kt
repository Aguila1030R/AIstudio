package com.example.ui.screens.server

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blueserver.AiChatMessage
import com.example.blueserver.LiteRtLocalLlmAgent
import com.example.blueserver.LocalLlmUiState
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun AiAssistantSubTabView(
  messages: List<AiChatMessage>,
  autoExecuteTerminal: Boolean,
  llmState: LocalLlmUiState = LocalLlmUiState(),
  onToggleAutoExecute: (Boolean) -> Unit,
  onSendPrompt: (String) -> Unit,
  onRunSuggestedCommand: (String) -> Unit,
  onClearChat: () -> Unit,
  onSelectLlmOption: (String) -> Unit = {},
  onToggleLlmPreferGpu: (Boolean) -> Unit = {},
  onDownloadLlmModel: () -> Unit = {},
  onCancelLlmDownload: () -> Unit = {},
  onImportLlmFile: () -> Unit = {},
  onLoadLlmFile: (String) -> Unit = {},
  onUnloadLlm: () -> Unit = {},
  onDeleteLlmFile: (String) -> Unit = {},
) {
  var promptInput by remember { mutableStateOf("") }
  var showModelManager by remember { mutableStateOf(false) }
  val listState = rememberLazyListState()

  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  Column(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = MidnightSurface,
      border = BorderStroke(1.dp, MidnightOutline),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              tint = if (llmState.isModelReady) StatusConnected else CyanAccent,
              modifier = Modifier.size(20.dp),
            )
            Column {
              Text(
                text =
                  if (llmState.isModelReady) "BlueAI • ${llmState.activeModelName}"
                  else "BlueAI Local (Híbrido + LiteRT-LM)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = llmState.statusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = if (llmState.isModelReady) StatusConnected else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          IconButton(
            onClick = { showModelManager = !showModelManager },
            modifier = Modifier.testTag("ai_model_manager_toggle"),
          ) {
            Icon(
              imageVector =
                if (showModelManager) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
              contentDescription = "Gestionar modelo local LiteRT-LM",
              tint = CyanAccent,
            )
          }
          IconButton(onClick = onClearChat, modifier = Modifier.testTag("ai_clear_button")) {
            Icon(
              imageVector = Icons.Rounded.DeleteSweep,
              contentDescription = "Limpiar conversación BlueAI",
              tint = TextMuted,
            )
          }
        }

        AnimatedVisibility(visible = showModelManager) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "Modelos gratuitos offline (.litertlm — se ejecutan en este teléfono):",
              style = MaterialTheme.typography.labelMedium,
              color = ElectricBlueBright,
            )
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              LiteRtLocalLlmAgent.MODEL_CATALOG.forEach { opt ->
                FilterChip(
                  selected = llmState.selectedModelId == opt.id,
                  onClick = { onSelectLlmOption(opt.id) },
                  label = { Text("${opt.displayName} (${opt.approxSizeLabel})") },
                )
              }
            }
            val selectedOpt =
              LiteRtLocalLlmAgent.MODEL_CATALOG.firstOrNull { it.id == llmState.selectedModelId }
                ?: LiteRtLocalLlmAgent.MODEL_CATALOG.first()
            Text(
              text = selectedOpt.description,
              style = MaterialTheme.typography.bodySmall,
              color = TextSecondary,
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Aceleración GPU (OpenCL) con respaldo CPU",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
              )
              Switch(
                checked = llmState.preferGpu,
                onCheckedChange = onToggleLlmPreferGpu,
                modifier = Modifier.testTag("ai_gpu_switch"),
              )
            }

            if (llmState.isDownloading) {
              LinearProgressIndicator(
                progress = { llmState.downloadProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = CyanAccent,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text =
                    if (llmState.totalMb > 0L) "${llmState.downloadedMb} / ${llmState.totalMb} MB"
                    else "${llmState.downloadedMb} MB",
                  style = MaterialTheme.typography.labelSmall,
                  color = CyanAccent,
                )
                OutlinedButton(onClick = onCancelLlmDownload) {
                  Text("Cancelar", color = StatusDisconnected)
                }
              }
            } else {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Button(
                  onClick = onDownloadLlmModel,
                  modifier = Modifier.weight(1f).testTag("ai_download_model_button"),
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text("Descargar", maxLines = 1)
                }
                OutlinedButton(
                  onClick = onImportLlmFile,
                  modifier = Modifier.weight(1f).testTag("ai_import_model_button"),
                  border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = CyanAccent,
                  )
                  Spacer(Modifier.width(6.dp))
                  Text("Importar .litertlm", color = CyanAccent, maxLines = 1)
                }
              }
            }

            if (llmState.installedModels.isNotEmpty()) {
              Text(
                text = "Modelos en este teléfono (${llmState.installedModels.size}):",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
              llmState.installedModels.forEach { installed ->
                val isActive = llmState.activeModelPath == installed.filePath && llmState.isModelReady
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MidnightSurfaceHigh,
                  border =
                    BorderStroke(
                      1.dp,
                      if (isActive) StatusConnected.copy(alpha = 0.6f) else MidnightOutline,
                    ),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Memory,
                      contentDescription = null,
                      tint = if (isActive) StatusConnected else CyanAccent,
                      modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = installed.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = "${installed.sizeBytes / (1024L * 1024L)} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                      )
                    }
                    if (isActive) {
                      OutlinedButton(onClick = onUnloadLlm) {
                        Text("Liberar RAM", color = TextSecondary)
                      }
                    } else {
                      Button(
                        onClick = { onLoadLlmFile(installed.filePath) },
                        enabled = !llmState.isLoadingModel,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                      ) {
                        Text(if (llmState.isLoadingModel) "Cargando..." else "Cargar")
                      }
                    }
                    IconButton(onClick = { onDeleteLlmFile(installed.filePath) }) {
                      Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Eliminar modelo ${installed.fileName}",
                        tint = TextMuted,
                      )
                    }
                  }
                }
              }
            }

            llmState.errorMessage?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = StatusDisconnected,
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Ejecutar Terminal automáticamente (Manos)",
            style = MaterialTheme.typography.bodySmall,
            color = if (autoExecuteTerminal) StatusConnected else TextSecondary,
          )
          Switch(
            checked = autoExecuteTerminal,
            onCheckedChange = onToggleAutoExecute,
            modifier = Modifier.testTag("ai_auto_execute_switch"),
          )
        }
      }
    }

    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("ai_chat_list"),
      contentPadding = PaddingValues(vertical = 4.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      items(messages, key = { it.id }) { msg ->
        AiMessageBubble(
          message = msg,
          onRunSuggestedCommand = onRunSuggestedCommand,
          onSelectQuickPrompt = onSendPrompt,
        )
      }
      if (llmState.isGenerating) {
        item {
          Text(
            text = "Modelo neuronal local pensando y ejecutando herramientas...",
            style = MaterialTheme.typography.labelMedium,
            color = CyanAccent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = promptInput,
        onValueChange = { promptInput = it },
        singleLine = true,
        placeholder = { Text("Pregunta o pide una acción (ej. sysinfo)...") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions =
          KeyboardActions(
            onSend = {
              val clean = promptInput.trim()
              if (clean.isNotEmpty() && !llmState.isGenerating) {
                onSendPrompt(clean)
                promptInput = ""
              }
            }
          ),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MidnightSurface,
            unfocusedContainerColor = MidnightSurface,
            focusedBorderColor = ElectricBlue,
            unfocusedBorderColor = MidnightOutline,
          ),
        modifier = Modifier.weight(1f).testTag("ai_prompt_input"),
      )
      Button(
        onClick = {
          val clean = promptInput.trim()
          if (clean.isNotEmpty()) {
            onSendPrompt(clean)
            promptInput = ""
          }
        },
        enabled = !llmState.isGenerating,
        modifier = Modifier.height(52.dp).testTag("ai_send_button"),
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) {
        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Enviar a BlueAI")
      }
    }
  }
}

@Composable
private fun AiMessageBubble(
  message: AiChatMessage,
  onRunSuggestedCommand: (String) -> Unit,
  onSelectQuickPrompt: (String) -> Unit,
) {
  val isUser = message.isFromUser
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = if (isUser) ElectricBlueContainer else MidnightSurface,
    border =
      BorderStroke(
        1.dp,
        if (isUser) ElectricBlueBright.copy(alpha = 0.55f) else MidnightOutline,
      ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = if (isUser) "Tú" else "BlueAI (Local)",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = if (isUser) CyanAccent else ElectricBlueBright,
      )
      Text(
        text = message.text,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White,
      )

      if (message.executedCommands.isNotEmpty()) {
        message.executedCommands.forEach { cmdOut ->
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF050811),
            border =
              BorderStroke(
                1.dp,
                if (cmdOut.exitCode == 0) StatusConnected.copy(alpha = 0.45f)
                else StatusDisconnected.copy(alpha = 0.7f),
              ),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "$ ${cmdOut.command}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = CyanAccent,
              )
              if (cmdOut.stdout.isNotBlank()) {
                Text(
                  text = cmdOut.stdout,
                  fontFamily = FontFamily.Monospace,
                  fontSize = 11.sp,
                  color = Color.White,
                )
              }
              if (cmdOut.stderr.isNotBlank()) {
                Text(
                  text = cmdOut.stderr,
                  fontFamily = FontFamily.Monospace,
                  fontSize = 11.sp,
                  color = StatusDisconnected,
                )
              }
            }
          }
        }
      }

      if (message.suggestedCommands.isNotEmpty()) {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          message.suggestedCommands.forEach { cmd ->
            Surface(
              onClick = { onRunSuggestedCommand(cmd) },
              shape = RoundedCornerShape(10.dp),
              color = ElectricBlueContainer,
              border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.6f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Terminal,
                  contentDescription = null,
                  tint = CyanAccent,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Ejecutar: $cmd",
                  fontFamily = FontFamily.Monospace,
                  style = MaterialTheme.typography.labelMedium,
                  color = Color.White,
                )
              }
            }
          }
        }
      }

      if (message.quickPrompts.isNotEmpty()) {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          message.quickPrompts.forEach { qp ->
            Surface(
              onClick = { onSelectQuickPrompt(qp) },
              shape = RoundedCornerShape(10.dp),
              color = MidnightSurfaceHigh,
              border = BorderStroke(1.dp, MidnightOutline),
            ) {
              Text(
                text = qp,
                style = MaterialTheme.typography.labelMedium,
                color = CyanAccent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
              )
            }
          }
        }
      }
    }
  }
}
