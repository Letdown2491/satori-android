package io.github.letdown2491.satori

import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import io.github.letdown2491.satori.repo.InterfacePreferences
import io.github.letdown2491.satori.repo.LocaleRepository
import io.github.letdown2491.satori.ui.component.LocalMediaSettings
import io.github.letdown2491.satori.ui.component.MediaSettings
import io.github.letdown2491.satori.ui.component.PipController
import io.github.letdown2491.satori.ui.theme.SatoriTheme
import io.github.letdown2491.satori.util.Foreground

class MainActivity : FragmentActivity() {
    var deepLinkUri = mutableStateOf<String?>(null)
        private set

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("satori_settings", Context.MODE_PRIVATE)
        val language = prefs.getString("language", "system") ?: "system"
        super.attachBaseContext(LocaleRepository.wrapContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        io.github.letdown2491.satori.ui.component.NsecPasteGuard.setActivity(this)
        enableEdgeToEdge()
        deepLinkUri.value = intent?.data?.toString()
        setContent {
            val prefs = remember { getSharedPreferences("satori_settings", Context.MODE_PRIVATE) }
            val interfacePrefs = remember { InterfacePreferences(this@MainActivity) }
            var isDarkTheme by rememberSaveable { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
            var accentColor by remember { mutableStateOf(Color(interfacePrefs.getAccentColor())) }
            var isLargeText by remember { mutableStateOf(interfacePrefs.isLargeText()) }
            var themeName by remember { mutableStateOf(interfacePrefs.getTheme()) }
            var mediaSettings by remember {
                mutableStateOf(MediaSettings(
                    autoLoadMedia = interfacePrefs.isAutoLoadMedia(),
                    videoAutoPlay = interfacePrefs.isVideoAutoPlay(),
                    mediaLayoutStyle = interfacePrefs.getMediaLayoutStyle()
                ))
            }

            LaunchedEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
            }

            val pipActive by PipController.pipState.collectAsState()
            val effectiveMediaSettings = if (pipActive != null) {
                mediaSettings.copy(videoAutoPlay = false)
            } else {
                mediaSettings
            }

            SatoriTheme(isDarkTheme = isDarkTheme, accentColor = accentColor, isLargeText = isLargeText, themeName = themeName) {
                CompositionLocalProvider(LocalMediaSettings provides effectiveMediaSettings) {
                    SatoriNavHost(
                        deepLinkUri = deepLinkUri.value,
                        onDeepLinkConsumed = { deepLinkUri.value = null },
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = {
                            isDarkTheme = !isDarkTheme
                            prefs.edit { putBoolean("dark_theme", isDarkTheme) }
                        },
                        accentColor = accentColor,
                        isLargeText = isLargeText,
                        onInterfaceChanged = {
                            accentColor = Color(interfacePrefs.getAccentColor())
                            isLargeText = interfacePrefs.isLargeText()
                            themeName = interfacePrefs.getTheme()
                            mediaSettings = MediaSettings(
                                autoLoadMedia = interfacePrefs.isAutoLoadMedia(),
                                videoAutoPlay = interfacePrefs.isVideoAutoPlay(),
                                mediaLayoutStyle = interfacePrefs.getMediaLayoutStyle()
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Foreground.app.entered()
    }

    override fun onPause() {
        super.onPause()
        // Recreated for a theme or language change: it comes straight back, so it never left.
        if (!isChangingConfigurations) Foreground.app.left()
    }

    /** singleTask sends links and launches here while Satori is open, so only one copy runs. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // A plain launch has no link. Don't drop one that's still waiting for the loading screen.
        intent.data?.toString()?.let { deepLinkUri.value = it }
    }
}
