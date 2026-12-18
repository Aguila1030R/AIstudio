package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.bluenet.BlueNetMeshRepository
import com.example.bluenet.BlueWebEngine
import com.example.bluenet.OfflineBlueWebClient
import com.example.data.local.WebPageEntity
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BlueWebSection(
  currentDomain: String,
  reloadNonce: Int,
  webPages: List<WebPageEntity>,
  meshRepository: BlueNetMeshRepository,
  onNavigateDomain: (String) -> Unit,
  onPublishPage:
    (
      domain: String,
      title: String,
      description: String,
      category: String,
      html: String,
      css: String,
      js: String,
    ) -> Unit,
  onDeletePage: (String) -> Unit = {},
  onPickImageForHtml: (onHtmlSnippetReady: (String) -> Unit) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var addressInput by remember(currentDomain) { mutableStateOf(currentDomain) }
  var showCreatePageDialog by remember { mutableStateOf(false) }

  Column(
    modifier = modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Address Bar & Publish Page Action
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = addressInput,
        onValueChange = { addressInput = it },
        singleLine = true,
        leadingIcon = {
          Icon(
            imageVector = Icons.Rounded.Language,
            contentDescription = null,
            tint = CyanAccent,
            modifier = Modifier.size(18.dp),
          )
        },
        placeholder = { Text("inicio.bluenet") },
        shape = RoundedCornerShape(14.dp),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MidnightSurface,
            unfocusedContainerColor = MidnightSurface,
            focusedBorderColor = ElectricBlue,
            unfocusedBorderColor = MidnightOutline,
          ),
        modifier = Modifier.weight(1f).testTag("blueweb_address_input"),
      )
      IconButton(
        onClick = { onNavigateDomain(addressInput) },
        modifier = Modifier.testTag("blueweb_go_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.ArrowForward,
          contentDescription = "Ir a dirección BlueWeb",
          tint = ElectricBlueBright,
        )
      }
      Button(
        onClick = { showCreatePageDialog = true },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.testTag("blueweb_create_page_button"),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("Sitio")
      }
    }

    // Quick Saved Local Pages Chips
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      webPages.forEach { page ->
        val selected = page.domain.equals(currentDomain, ignoreCase = true)
        FilterChip(
          selected = selected,
          onClick = {
            addressInput = page.domain
            onNavigateDomain(page.domain)
          },
          label = { Text(page.domain, style = MaterialTheme.typography.labelSmall) },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = ElectricBlueContainer,
              selectedLabelColor = CyanAccent,
              containerColor = MidnightSurface,
              labelColor = TextSecondary,
            ),
        )
      }
    }

    // Offline Sandboxed WebView Surface
    Surface(
      modifier = Modifier.fillMaxWidth().weight(1f),
      shape = RoundedCornerShape(18.dp),
      color = MidnightBackground,
      border = BorderStroke(1.dp, MidnightOutline),
    ) {
      var webViewRef by remember { mutableStateOf<WebView?>(null) }
      val targetUrl = BlueWebEngine.toInternalUrl(currentDomain)

      LaunchedEffect(targetUrl, reloadNonce) {
        webViewRef?.loadUrl(targetUrl)
      }

      AndroidView(
        factory = { context ->
          WebView(context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#080D18"))
            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = false
              allowFileAccess = false
              allowContentAccess = false
              blockNetworkLoads = true
              cacheMode = WebSettings.LOAD_NO_CACHE
            }
            webViewClient =
              OfflineBlueWebClient(
                meshRepository = meshRepository,
                onDomainNavigated = { navigated ->
                  addressInput = navigated
                  onNavigateDomain(navigated)
                },
              )
            loadUrl(targetUrl)
            webViewRef = this
          }
        },
        modifier = Modifier.fillMaxSize().testTag("blueweb_webview"),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Navegador offline *.bluenet • Red externa bloqueada",
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
      )
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (currentDomain.lowercase() !in BlueNetMeshRepository.BUILTIN_DOMAINS) {
          TextButton(
            onClick = { onDeletePage(currentDomain) },
            modifier = Modifier.testTag("blueweb_delete_page_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = null,
              tint = com.example.ui.theme.StatusDisconnected,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Eliminar", color = com.example.ui.theme.StatusDisconnected)
          }
        }
        TextButton(onClick = { onNavigateDomain(currentDomain) }) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            tint = ElectricBlueBright,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text("Recargar", color = ElectricBlueBright)
        }
      }
    }
  }

  if (showCreatePageDialog) {
    CreateBlueWebPageDialog(
      onPickImageForHtml = onPickImageForHtml,
      onDismiss = { showCreatePageDialog = false },
      onPublish = { domain, title, desc, cat, html, css, js ->
        onPublishPage(domain, title, desc, cat, html, css, js)
        showCreatePageDialog = false
      },
    )
  }
}

@Composable
private fun CreateBlueWebPageDialog(
  onPickImageForHtml: (onHtmlSnippetReady: (String) -> Unit) -> Unit,
  onDismiss: () -> Unit,
  onPublish:
    (
      domain: String,
      title: String,
      description: String,
      category: String,
      html: String,
      css: String,
      js: String,
    ) -> Unit,
) {
  var domain by remember { mutableStateOf("mi-nodo.bluenet") }
  var title by remember { mutableStateOf("Mi página BlueNet") }
  var description by remember { mutableStateOf("Página local compartida sin internet") }
  var selectedCategory by remember { mutableStateOf("Personal") }
  var htmlContent by remember { mutableStateOf(BlueWebEngine.STARTER_TEMPLATES.first().third) }
  var cssContent by remember { mutableStateOf("") }
  var jsContent by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = { Text("Publicar sitio BlueWeb") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Plantilla rápida:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          BlueWebEngine.STARTER_TEMPLATES.forEach { (cat, tplTitle, tplHtml) ->
            OutlinedButton(
              onClick = {
                selectedCategory = cat
                title = tplTitle
                htmlContent = tplHtml
              },
              border = BorderStroke(1.dp, MidnightOutline),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text(cat, color = ElectricBlueBright)
            }
          }
        }
        OutlinedTextField(
          value = domain,
          onValueChange = { domain = it },
          label = { Text("Dirección (*.bluenet)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_page_domain_input"),
        )
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Título del sitio") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_page_title_input"),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Descripción corta") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = htmlContent,
          onValueChange = { htmlContent = it },
          label = { Text("Contenido HTML") },
          minLines = 4,
          maxLines = 7,
          modifier = Modifier.fillMaxWidth().testTag("create_page_html_input"),
        )
        OutlinedButton(
          onClick = {
            onPickImageForHtml { snippet -> htmlContent = "$htmlContent\n$snippet" }
          },
          border = BorderStroke(1.dp, MidnightOutline),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth().testTag("create_page_insert_image_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.PhotoLibrary,
            contentDescription = null,
            tint = ElectricBlueBright,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Insertar imagen offline (base64)", color = ElectricBlueBright)
        }
        OutlinedTextField(
          value = cssContent,
          onValueChange = { cssContent = it },
          label = { Text("CSS opcional") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = jsContent,
          onValueChange = { jsContent = it },
          label = { Text("JavaScript opcional") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (title.isNotBlank() && htmlContent.isNotBlank()) {
            onPublish(domain, title, description, selectedCategory, htmlContent, cssContent, jsContent)
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        modifier = Modifier.testTag("publish_page_confirm_button"),
      ) {
        Text("Publicar", color = Color.White)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}
