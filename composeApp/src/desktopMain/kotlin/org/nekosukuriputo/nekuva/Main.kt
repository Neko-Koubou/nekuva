package org.nekosukuriputo.nekuva

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import javax.swing.UIManager
import org.koin.core.context.GlobalContext
import org.nekosukuriputo.nekuva.core.prefs.AppSettings
import org.nekosukuriputo.nekuva.di.initKoin

fun main() {
    System.setProperty("awt.app.name", "Nekuva")
    // Install Conscrypt as the top JSSE provider so Desktop uses the same modern TLS stack as Android.
    // The stock Linux JVM's default TLS can lack ciphers/ALPN that some manga CDNs require, making a
    // source fail on Linux Desktop while working on Windows + Android. Best-effort: if Conscrypt can't
    // load, fall back to the platform default rather than crashing startup.
    runCatching {
        java.security.Security.insertProviderAt(org.conscrypt.Conscrypt.newProvider(), 1)
    }
    // Use the OS look & feel for Swing dialogs (the download folder chooser). On Windows this gives the
    // native dialog, which resolves redirected known folders (e.g. OneDrive "Documents") and lets the
    // user create new folders — the cross-platform Metal L&F fails ("Error creating new folder") there.
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    initKoin()
    // One-time cleanup: Desktop no longer uses the OkHttp HTTP response cache (it could store source-site
    // ad/redirect JS that Windows Defender flags as Trojan:JS/Redirector). Remove any stale ~/.nekuva/http_cache
    // off the main thread so cold startup is never blocked before opening the window.
    Thread {
        runCatching {
            val stale = File(File(System.getProperty("user.home"), ".nekuva"), "http_cache")
            if (stale.exists()) stale.deleteRecursively()
        }
    }.apply {
        isDaemon = true
        name = "nekuva-cache-cleanup"
        start()
    }
    // Global crash reporter (Doki ACRA replacement): log uncaught exceptions to ~/.nekuva/crash.
    org.nekosukuriputo.nekuva.core.diagnostics.CrashReporter.install()
    // Kick off the embedded-Chromium (KCEF) download/init in the background so JS-based sources and the
    // in-app browser are ready when needed. First run downloads ~150 MB into ~/.nekuva/kcef.
    runCatching { org.nekosukuriputo.nekuva.core.network.webview.KcefManager.start() }
    // Apply the user's chosen app language BEFORE Compose initialises, so Compose Resources picks the
    // right `values-<lang>` folder. On Desktop the JVM default locale is the OS *regional format* (which
    // can be English even when the display language is not), so an explicit choice is the reliable fix.
    // Empty = follow the JVM/system default. Takes effect on restart.
    runCatching {
        val tag = GlobalContext.get().get<AppSettings>().appLocales
        if (tag.isNotEmpty()) Locale.setDefault(Locale.forLanguageTag(tag))
    }
    application {
        // App/window icon from the generated PNG on the classpath (desktopMain/resources/nekuva_icon.png).
        val appIcon = painterResource("nekuva_icon.png")
        // Splash window (Doki splash parity on Desktop): a brief branded window shown on launch, then the app.
        var splashDone by remember { mutableStateOf(false) }
        if (!splashDone) {
            Window(
                onCloseRequest = ::exitApplication,
                title = "Nekuva",
                icon = appIcon,
                undecorated = true,
                resizable = false,
                state = rememberWindowState(size = DpSize(360.dp, 360.dp), position = WindowPosition(Alignment.Center)),
            ) {
                LaunchedEffect(Unit) {
                    delay(1500)
                    splashDone = true
                }
                SplashContent(appIcon)
            }
            return@application
        }
        val windowState = rememberWindowState()
        
        Window(
            onCloseRequest = ::exitApplication,
            title = "Nekuva",
            icon = appIcon,
            state = windowState,
        ) {
            LaunchedEffect(Unit) {
                org.nekosukuriputo.nekuva.core.events.DesktopEvents.bringToFront.collect {
                    windowState.isMinimized = false
                    window.toFront()
                    window.requestFocus()
                }
            }
            App()
        }
        // Standalone reader windows (Doki reader_multitask): one per open entry, closeable independently.
        for (entry in org.nekosukuriputo.nekuva.reader.ui.DesktopReaderWindows.windows) {
            androidx.compose.runtime.key(entry.id) {
                Window(
                    onCloseRequest = { org.nekosukuriputo.nekuva.reader.ui.DesktopReaderWindows.close(entry) },
                    title = "Nekuva — Reader",
                    icon = appIcon,
                ) {
                    org.nekosukuriputo.nekuva.reader.ui.ReaderWindowHost(
                        args = entry.args,
                        onClose = { org.nekosukuriputo.nekuva.reader.ui.DesktopReaderWindows.close(entry) },
                    )
                }
            }
        }
    }
}

/** Desktop splash content: the app logo + name on a dark background (shown briefly on launch). */
@Composable
private fun SplashContent(icon: Painter) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0F0F12)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Fit (not crop) so the square logo shows whole; 1024px source keeps it crisp.
            Image(
                painter = icon,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.size(160.dp),
            )
            Text("Nekuva", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}
