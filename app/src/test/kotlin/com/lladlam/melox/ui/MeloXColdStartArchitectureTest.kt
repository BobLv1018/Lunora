package com.lladlam.melox.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeloXColdStartArchitectureTest {
    @Test
    fun playbackAndOptionalIntegrationsWaitForFirstDraw() {
        val mainActivity = File("src/main/kotlin/com/lladlam/melox/MainActivity.kt").readText()
        val app = File("src/main/kotlin/com/lladlam/melox/ui/MeloXApp.kt").readText()
        val player = File("src/main/kotlin/com/lladlam/melox/ui/player/MeloXPlayerUi.kt").readText()

        assertTrue(mainActivity.contains("firstDraw.await()"))
        val enableConnection = mainActivity.indexOf("playbackConnectionEnabled = true")
        assertTrue(enableConnection > mainActivity.indexOf("firstDraw.await()"))
        assertTrue(mainActivity.contains("MeloXRemoteConfigRuntime.initializeAndRefresh"))
        assertTrue(player.contains("if (!connectionEnabled) return@DisposableEffect onDispose {}"))
        val compact = app.filterNot(Char::isWhitespace)
        // First draw remains necessary. A new installation must also wait for the
        // listener's last action, while a returning listener can connect immediately.
        assertTrue(compact.contains("valmountHome=onboardingPage<0||preparingSetup"))
        assertTrue(compact.contains("varpreparingSetupbyremember{mutableStateOf(false)}"))
        assertTrue(compact.contains("rememberMeloXPlaybackUiState(connectionEnabled=playbackConnectionEnabled&&connectPlayer&&mountHome)"))
        val begin = compact.substringAfter("funbeginLaunch(").substringBefore("funfinishOnboarding(")
        assertTrue(begin.indexOf("MusicProviderSelectionStore.setSelectedSource(") >= 0)
        assertTrue(begin.indexOf("preparingSetup=true") > begin.indexOf("MusicProviderSelectionStore.setSelectedSource("))
        assertTrue(compact.contains("mutableStateOf(!directSettings||television)"))
        assertTrue(compact.contains("if(directSettings||!autoScanLocal"))
        assertTrue(compact.contains("mutableStateOf(openPreferencesRequest>0&&!television)"))
        assertTrue(compact.contains("directSettings=settingsOnly&&selectedTab==AppTab.Settings&&openNowPlayingRequest==0"))
        assertTrue(compact.contains("if(!directSettings)settingsOnly=false"))
        assertTrue(compact.contains("if(directSettings&&hostContextisActivity&&onboardingPage<0){hostContext.finish()"))
        assertFalse(app.contains("ProviderPlaybackRuntime.initialize(context)"))
        val application = File("src/main/kotlin/com/lladlam/melox/MeloXApplication.kt").readText()
        assertFalse(application.contains("MeloXRemoteConfigRuntime"))
    }

    @Test
    fun homeRecommendationJsonIsNotParsedDuringComposition() {
        val home = File("src/main/kotlin/com/lladlam/melox/ui/discovery/MeloXDiscoveryScreens.kt").readText()

        assertFalse(home.contains("mutableStateOf(LocalRecommendationStore.readRecommendations(context))"))
        assertFalse(home.contains("mutableStateOf(LocalRecommendationStore.readCandidateTracks(context))"))
        assertTrue(home.contains("withContext(Dispatchers.IO)"))
    }
}
