package com.gobshite.satnav

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.os.Build
import com.gobshite.satnav.drive.DriveViewModel
import com.gobshite.satnav.navigation.NavState
import com.gobshite.satnav.search.Place
import com.gobshite.satnav.ui.NavigateScreen
import com.gobshite.satnav.ui.PlaceListScreen
import com.gobshite.satnav.ui.AboutScreen
import com.gobshite.satnav.ui.ComedyScreen
import com.gobshite.satnav.ui.DriveScreen
import com.gobshite.satnav.ui.MainMenu
import com.gobshite.satnav.ui.MapSettingsScreen
import com.gobshite.satnav.ui.Screen
import com.gobshite.satnav.ui.SpeedScreen
import com.gobshite.satnav.ui.VoiceScreen
import com.gobshite.satnav.ui.theme.GColors
import com.gobshite.satnav.ui.theme.GobshiteTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as GobshiteApp
        setContent {
            GobshiteTheme {
                val vm: DriveViewModel = viewModel { DriveViewModel(app) }
                var granted by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                            PackageManager.PERMISSION_GRANTED
                    )
                }
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
                    granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true
                }
                if (!granted) {
                    PermissionScreen {
                        launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                } else {
                    LaunchedEffect(Unit) { vm.start() }
                    AppContent(vm)
                }
            }
        }
    }
}

@Composable
private fun AppContent(vm: DriveViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val voiceStatus by vm.voiceStatus.collectAsStateWithLifecycle()
    val voices by vm.voices.collectAsStateWithLifecycle()
    val britishVoices by vm.britishVoices.collectAsStateWithLifecycle()
    val nav by vm.nav.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf(Screen.DRIVE) }
    val micState by vm.micState.collectAsStateWithLifecycle()

    // Talking to Mouthy: ask for the microphone once, then listen for "Mouthy" while the app is open.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val app = ctx.applicationContext as GobshiteApp
    var micGranted by remember { mutableStateOf(app.voiceControl.hasMicPermission()) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> micGranted = ok }
    LaunchedEffect(Unit) { if (!micGranted) micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, micGranted, settings.wakeWord) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (micGranted && settings.wakeWord) app.voiceControl.startWakeWord()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> app.voiceControl.stopWakeWord()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        if (micGranted && settings.wakeWord && lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) app.voiceControl.startWakeWord()
        else app.voiceControl.stopWakeWord()
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // Android 13+: the ongoing "navigating" notification needs permission. Navigation works either way.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val startNav = {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.startNavigation()
    }

    BackHandler(enabled = screen != Screen.DRIVE || nav is NavState.Previewing) {
        screen = when {
            screen == Screen.DRIVE -> { vm.endNavigation(); Screen.DRIVE }
            screen == Screen.MENU -> Screen.DRIVE
            else -> Screen.MENU
        }
    }
    val toMenu = { screen = Screen.MENU }
    val pick: (Place) -> Unit = { place ->
        vm.previewRoute(place)
        vm.clearSearch()
        screen = Screen.DRIVE
    }

    Box(Modifier.fillMaxSize()) {
        // The drive screen (and its map) stays alive underneath every other screen.
        DriveScreen(
            state = state, settings = settings, nav = nav, favourites = favourites,
            onOpenMenu = toMenu,
            onOpenSearch = { screen = Screen.NAVIGATE },
            onSelectRoute = vm::selectRoute,
            onStart = startNav,
            onEnd = vm::endNavigation,
            onSetAvoid = vm::setAvoid,
            onToggleFavourite = vm::toggleFavourite,
            onReport = vm::sendReport,
            onLongPress = vm::dropPin,
            micState = micState,
            onTalk = { if (micGranted) vm.talk() else micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
        )
        when (screen) {
            Screen.DRIVE -> Unit
            Screen.MENU -> MainMenu(onBack = { screen = Screen.DRIVE }, onOpen = { screen = it })
            Screen.NAVIGATE -> NavigateScreen(search, favourites, recents, vm::runSearch, pick, vm::toggleFavourite, toMenu)
            Screen.FAVOURITES -> PlaceListScreen(
                "Favourites", "No favourites yet. Tap the star on any place to add it.",
                favourites, favourites, pick, vm::toggleFavourite, toMenu,
            )
            Screen.RECENTS -> PlaceListScreen(
                "Recent journeys", "No journeys yet.",
                recents, favourites, pick, vm::toggleFavourite, toMenu, onRemove = vm::removeRecent,
            )
            Screen.VOICE -> VoiceScreen(
                settings, voiceStatus, voices, britishVoices, vm::updateSettings, { vm.testLine() },
                vm::chooseVoice, vm::choosePersonality, vm::setMatchVoice, vm::setVoiceStyle, vm::downloadVoice, vm::deleteVoice, toMenu,
                onChooseMouthy = vm::chooseMouthyVoice,
            )
            Screen.COMEDY -> ComedyScreen(settings, vm::updateSettings, { vm.testLine(it) }, toMenu)
            Screen.SPEED -> SpeedScreen(settings, vm::updateSettings, toMenu)
            Screen.MAP -> {
                val offline by vm.offlineSearchStatus.collectAsStateWithLifecycle()
                MapSettingsScreen(settings, vm::updateSettings, toMenu, offline, vm::downloadOfflineSearch, vm::deleteOfflineSearch)
            }
            Screen.ABOUT -> AboutScreen(toMenu)
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(GColors.Background).safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Mouthy Maps", style = MaterialTheme.typography.headlineLarge, color = GColors.Accent)
        Text(
            "I need your location to show your speed, the road's limit and cameras ahead. " +
                "It stays on your phone, apart from asking OpenStreetMap for the roads around you.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        Text(
            "Not a substitute for reading the signs. Don't fiddle with your phone while driving.",
            color = GColors.TextDim, modifier = Modifier.padding(bottom = 24.dp),
        )
        Button(
            onClick = onRequest, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            colors = ButtonDefaults.buttonColors(containerColor = GColors.Accent, contentColor = Color.Black),
        ) { Text("Allow location") }
    }
}
