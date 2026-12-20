package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.blueserver.AndroidShellRunner
import com.example.blueserver.BlueServerCoordinator
import com.example.blueserver.PreviewKind
import com.example.blueserver.ProjectPreviewResolver
import com.example.blueserver.VirtualHttpRequest
import com.example.data.local.BlueChatDatabase
import com.example.data.local.ServerRuntimeType
import com.example.data.repository.ChatRepository
import com.example.ui.screens.server.PreviewSubTabView
import com.example.ui.theme.BlueChatTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlueServerRealExecutionTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun androidShellRunner_executesRealPipesRedirectsAndExitCodes() = runBlocking {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    val dir = File(ctx.cacheDir, "shell_test_${System.nanoTime()}").apply { mkdirs() }
    try {
      val writeRes =
        AndroidShellRunner.runCommand(
          "mkdir -p sub && echo 'hola bluechat' > sub/msg.txt && cat sub/msg.txt | wc -w",
          dir,
        )
      assertTrue("Expected success, stderr=${writeRes.stderr}", writeRes.success)
      assertEquals("2", writeRes.stdout.trim())
      assertTrue(File(dir, "sub/msg.txt").readText().contains("hola bluechat"))

      val failRes = AndroidShellRunner.runCommand("false", dir)
      assertFalse(failRes.success)
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun terminalEngine_andCoordinator_executeRealShellCommandsAndShScripts() = runBlocking {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(ctx, BlueChatDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val repo = ChatRepository(ctx, db.blueChatDao())
    val coordinator = BlueServerCoordinator(ctx, db.blueServerDao(), repo, "node_test")
    try {
      coordinator.awaitStarterInit()
      val proj = coordinator.createProject("Shell Lab", ServerRuntimeType.PYTHON)
      var subDir = ""

      val mkdirOut =
        coordinator.terminalEngine.executeCommand("mkdir -p demo && echo ok > demo/f.txt", proj, subDir) {
          subDir = it
        }
      assertEquals("stderr=${mkdirOut.stderr}", 0, mkdirOut.exitCode)

      val lsOut =
        coordinator.terminalEngine.executeCommand("ls -la demo", proj, subDir) { subDir = it }
      assertEquals("stderr=${lsOut.stderr}", 0, lsOut.exitCode)
      assertTrue(lsOut.stdout.contains("f.txt"))

      val shRes =
        coordinator.runProjectFile(proj, "run.sh", "#!/system/bin/sh\necho REAL_SHELL_OK\n")
      assertTrue(shRes.success)
      assertTrue(shRes.stdout.contains("REAL_SHELL_OK"))
    } finally {
      coordinator.shutdown()
      db.close()
    }
  }

  @Test
  fun projectPreviewResolver_andDirectRouter_distinguishWebVsScriptProjects() = runBlocking {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(ctx, BlueChatDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val repo = ChatRepository(ctx, db.blueChatDao())
    val coordinator = BlueServerCoordinator(ctx, db.blueServerDao(), repo, "node_preview")
    try {
      coordinator.awaitStarterInit()
      val webProj = coordinator.createProject("Mi Web", ServerRuntimeType.WEB)
      val webResolved =
        ProjectPreviewResolver.resolve(
          webProj,
          coordinator.sandboxManager.getProjectDir(webProj),
          coordinator.sandboxManager,
        )
      assertEquals(PreviewKind.WEB, webResolved.kind)
      assertEquals("index.html", webResolved.htmlEntryPath)

      val webResponse =
        coordinator.httpRouter.handleDirectProjectRequest(
          webProj,
          VirtualHttpRequest("GET", 8080, "/"),
        )
      assertEquals(200, webResponse.statusCode)
      assertEquals("text/html", webResponse.contentType)
      assertTrue(webResponse.bodyText.contains("<!DOCTYPE html>"))

      val pyProj = coordinator.createProject("Mi Script", ServerRuntimeType.PYTHON)
      val pyResolved =
        ProjectPreviewResolver.resolve(
          pyProj,
          coordinator.sandboxManager.getProjectDir(pyProj),
          coordinator.sandboxManager,
        )
      assertEquals(PreviewKind.CONSOLE, pyResolved.kind)
      assertEquals("main.py", pyResolved.scriptEntryPath)

      val pyResponse =
        coordinator.httpRouter.handleDirectProjectRequest(
          pyProj,
          VirtualHttpRequest("GET", 8080, "/"),
        )
      assertEquals("text/html", pyResponse.contentType)
      assertFalse(pyResponse.bodyText.contains("sqlite3.query("))
      assertTrue(pyResponse.bodyText.contains("Consola"))
    } finally {
      coordinator.shutdown()
      db.close()
    }
  }

  @Test
  fun previewSubTabView_showsWebViewForWebProjectAndConsoleForScriptProject() {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(ctx, BlueChatDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val repo = ChatRepository(ctx, db.blueChatDao())
    val coordinator = BlueServerCoordinator(ctx, db.blueServerDao(), repo, "node_ui")
    try {
      val webProj =
        runBlocking {
          coordinator.awaitStarterInit()
          coordinator.createProject("Web UI", ServerRuntimeType.WEB)
        }
      val scriptProj =
        runBlocking { coordinator.createProject("Py Script", ServerRuntimeType.PYTHON) }

      composeTestRule.setContent {
        BlueChatTheme {
          PreviewSubTabView(
            projects = listOf(webProj, scriptProj),
            servers = emptyList(),
            activeProject = webProj,
            activePeers = emptyList(),
            clusterNodes = emptyList(),
            initialPort = 8080,
            initialRemoteNode = null,
            serverCoordinator = coordinator,
            onSelectProject = {},
            onCallVirtualApi = { _, _, _, _, _ ->
              com.example.blueserver.VirtualHttpResponse(200, "application/json", ByteArray(0))
            },
          )
        }
      }
      composeTestRule.onNodeWithTag("preview_webview_container").assertIsDisplayed()
      composeTestRule.onNodeWithTag("preview_mode_web").assertIsDisplayed()
    } finally {
      coordinator.shutdown()
      db.close()
    }
  }

  @Test
  fun previewSubTabView_showsConsoleForScriptOnlyProject() {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    val db =
      Room.inMemoryDatabaseBuilder(ctx, BlueChatDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val repo = ChatRepository(ctx, db.blueChatDao())
    val coordinator = BlueServerCoordinator(ctx, db.blueServerDao(), repo, "node_ui_py")
    try {
      val scriptProj =
        runBlocking {
          coordinator.awaitStarterInit()
          coordinator.createProject("Script Solo", ServerRuntimeType.PYTHON)
        }

      composeTestRule.setContent {
        BlueChatTheme {
          PreviewSubTabView(
            projects = listOf(scriptProj),
            servers = emptyList(),
            activeProject = scriptProj,
            activePeers = emptyList(),
            clusterNodes = emptyList(),
            initialPort = 8080,
            initialRemoteNode = null,
            serverCoordinator = coordinator,
            onSelectProject = {},
            onCallVirtualApi = { _, _, _, _, _ ->
              com.example.blueserver.VirtualHttpResponse(200, "application/json", ByteArray(0))
            },
          )
        }
      }
      composeTestRule.onNodeWithTag("preview_console_container").assertIsDisplayed()
      composeTestRule.onNodeWithTag("preview_mode_console").assertIsDisplayed()
      composeTestRule.onNodeWithTag("preview_console_run_button").assertIsDisplayed()
    } finally {
      coordinator.shutdown()
      db.close()
    }
  }
}
