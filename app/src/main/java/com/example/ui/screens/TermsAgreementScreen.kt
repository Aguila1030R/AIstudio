package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.ui.components.BlueChatLogoMark
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Minimal first-launch onboarding agreement screen.
 * Shows only the app logo, a calm concise summary of Terms & Conditions,
 * a blue clickable link ("todos los terminos y condiciones"), and the Accept button.
 */
@Composable
fun TermsAgreementScreen(
  onAccept: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showFullTermsDialog by remember { mutableStateOf(false) }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    BlueScreenShell(modifier = Modifier.padding(innerPadding)) {
      Column(
        modifier =
          Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 28.dp)
            .testTag("terms_agreement_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Centered iconic logo + calm title
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          BlueChatLogoMark(size = 92.dp)
          Text(
            text = "BlueChat",
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
          Text(
            text = "Mensajería, radio, mapas y red local sin depender de internet.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
          )
        }

        // Calm summary + blue link + Accept button
        Column(
          modifier = Modifier.fillMaxWidth(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          Surface(
            shape = BlueDesignTokens.CardShape,
            color = MidnightSurface,
            border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "Resumen de términos y condiciones",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
              )
              Text(
                text =
                  "• Tus mensajes y archivos se guardan localmente en este dispositivo.\n" +
                    "• Bluetooth, Wi-Fi Direct, ubicación, micrófono y cámara solo se solicitan cuando usas esa función.\n" +
                    "• El envío por internet de cobertura y ranking es opcional y desactivable en cualquier momento.\n" +
                    "• El alcance real de radio depende del hardware; varios kilómetros requieren enlaces en cadena entre puentes.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
              Text(
                text = "todos los terminos y condiciones",
                style =
                  MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                  ),
                color = ElectricBlueBright,
                modifier =
                  Modifier.heightIn(min = BlueDesignTokens.MinTouchTarget)
                    .clickable { showFullTermsDialog = true }
                    .padding(vertical = 12.dp)
                    .testTag("terms_full_link"),
              )
            }
          }

          Button(
            onClick = onAccept,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            modifier = Modifier.fillMaxWidth().height(54.dp).testTag("terms_accept_button"),
          ) {
            Text(
              text = "Aceptar",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = Color.White,
            )
          }

          Text(
            text = "Solo se muestra la primera vez que abres la aplicación.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
          )
        }
      }
    }
  }

  if (showFullTermsDialog) {
    AlertDialog(
      onDismissRequest = { showFullTermsDialog = false },
      containerColor = MidnightSurfaceHigh,
      title = {
        Text(
          text = "Términos y condiciones",
          style = MaterialTheme.typography.titleMedium,
          color = TextPrimary,
        )
      },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          TermsParagraph(
            "1. Privacidad local",
            "BlueChat almacena conversaciones, contactos, colas de envío y archivos dentro de este teléfono. Ningún mensaje privado pasa por servidores obligatorios.",
          )
          TermsParagraph(
            "2. Permisos y hardware",
            "Bluetooth, Wi-Fi Direct, ubicación en primer plano, cámara y micrófono se solicitan únicamente cuando decides utilizar funciones como chat, mapa, walkie-talkie, llamadas o transferencia rápida.",
          )
          TermsParagraph(
            "3. Cobertura y ranking opcional",
            "Si activas la opción de compartir cobertura por internet, la app enviará datos agregados de alcance estimado (tu dispositivo + puentes alcanzados) para construir el mapa y ranking. Puedes desactivarla en cualquier momento.",
          )
          TermsParagraph(
            "4. Alcance y límites reales",
            "Un solo teléfono en Bluetooth o Wi-Fi Direct tiene un alcance físico limitado. Los enlaces de varios kilómetros requieren nodos intermedios o puentes autorizados en cadena, y dependen del entorno y ahorro de batería de Android.",
          )
          TermsParagraph(
            "5. Uso responsable",
            "No uses la aplicación para interceptar comunicaciones sin consentimiento ni para compartir contenido ilegal o peligroso. Las llamadas, cámara, pantalla compartida y puentes requieren autorización explícita.",
          )
        }
      },
      confirmButton = {
        TextButton(onClick = { showFullTermsDialog = false }) {
          Text("Cerrar", color = ElectricBlueBright)
        }
      },
    )
  }
}

@Composable
private fun TermsParagraph(title: String, body: String) {
  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
      color = TextPrimary,
    )
    Text(text = body, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
  }
}
