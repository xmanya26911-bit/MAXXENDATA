package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.VaultViewModel
import com.example.ui.screens.BackupStatusScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.SettingsPairingScreen
import com.example.ui.screens.ThemeStudioScreen
import com.example.ui.screens.TimelineScreen
import com.example.ui.screens.VaultLockScreen
import com.example.ui.theme.LiquidGlassBackdrop
import com.example.ui.theme.LocalVaultGlassStyle
import com.example.ui.theme.MaxxendataTheme
import javax.crypto.Cipher

private enum class VaultTab(
    val route: String,
    val label: String
) {
    TIMELINE("timeline", "Timeline"),
    BACKUP("backup", "Backup"),
    SETTINGS("settings", "Settings")
}

class MainActivity : FragmentActivity() {

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass
            val useNavRail = widthSizeClass != WindowWidthSizeClass.Compact
            val vm: VaultViewModel = viewModel(factory = VaultViewModel.Factory(application))
            val themeConfig by vm.themeConfig.collectAsStateWithLifecycle()

            MaxxendataTheme(themeConfig = themeConfig) {
                LiquidGlassBackdrop {
                    MaxxendataRoot(
                        activity = this@MainActivity,
                        viewModel = vm,
                        useNavRail = useNavRail
                    )
                }
            }
        }
    }

    fun launchBiometricPrompt(
        title: String,
        subtitle: String,
        cipher: Cipher,
        onSuccess: (Cipher) -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authedCipher = result.cryptoObject?.cipher
                    if (authedCipher != null) {
                        onSuccess(authedCipher)
                    } else {
                        onError("Missing keystore crypto cipher")
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}

@Composable
private fun MaxxendataRoot(
    activity: MainActivity,
    viewModel: VaultViewModel,
    useNavRail: Boolean
) {
    val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isUnlocking by viewModel.isUnlocking.collectAsStateWithLifecycle()
    val lockError by viewModel.lockError.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val pendingMediaStoreDelete by viewModel.pendingMediaStoreDelete.collectAsStateWithLifecycle()
    val otaState by viewModel.otaState.collectAsStateWithLifecycle()

    var showPreUnlockQrScanner by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    val mediaStoreDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onMediaStoreDeleteResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingMediaStoreDelete) {
        val pending = pendingMediaStoreDelete ?: return@LaunchedEffect
        mediaStoreDeleteLauncher.launch(IntentSenderRequest.Builder(pending.first).build())
    }

    val otaRelease = otaState.availableRelease
    if (otaRelease != null && !otaState.dismissed) {
        AlertDialog(
            onDismissRequest = { if (!otaState.downloading) viewModel.dismissUpdateDialog() },
            title = { Text("Update Available: v${otaRelease.versionName}") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(
                        "Build ${otaRelease.versionCode} is ready from your Vercel OTA feed." +
                            if (otaRelease.releaseNotes.isNotBlank()) "\n\n${otaRelease.releaseNotes}" else ""
                    )
                    if (otaState.downloading) {
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 12.dp))
                        LinearProgressIndicator(
                            progress = { otaState.downloadProgress / 100f }
                        )
                        Text("Downloading & verifying SHA-256: ${otaState.downloadProgress}%")
                    }
                    otaState.error?.let { err ->
                        Text("\nError: $err")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !otaState.downloading,
                    onClick = { viewModel.downloadAndInstallUpdate() }
                ) {
                    Text(if (otaState.downloading) "Downloading…" else "Update Now")
                }
            },
            dismissButton = {
                if (!otaState.downloading) {
                    TextButton(onClick = { viewModel.dismissUpdateDialog() }) {
                        Text("Later")
                    }
                }
            }
        )
    }

    if (!isUnlocked) {
        if (showPreUnlockQrScanner) {
            QrScannerScreen(
                onQrScanned = { qr ->
                    viewModel.applyPairingJson(qr)
                    showPreUnlockQrScanner = false
                },
                onClose = { showPreUnlockQrScanner = false }
            )
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    VaultLockScreen(
                        settings = settings,
                        isUnlocking = isUnlocking,
                        errorMessage = lockError,
                        biometricAvailable = viewModel.isBiometricHardwareReady(),
                        onUnlockPassphrase = { pass, isNew ->
                            viewModel.unlockWithPassphrase(pass, isNew)
                        },
                        onRequestBiometricUnlock = {
                            val cipher = viewModel.createBiometricDecryptCipher()
                            if (cipher != null) {
                                activity.launchBiometricPrompt(
                                    title = "Unlock MAXXENDATA",
                                    subtitle = "Unwrap zero-knowledge session key",
                                    cipher = cipher,
                                    onSuccess = { viewModel.unlockWithBiometricCipher(it) },
                                    onError = { /* handled on screen if needed */ }
                                )
                            }
                        },
                        onOpenQrPairing = { showPreUnlockQrScanner = true },
                        onImportPairingJson = { viewModel.applyPairingJson(it) }
                    )
                }
            }
        }
        return
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val showChrome = currentRoute == VaultTab.TIMELINE.route ||
        currentRoute == VaultTab.BACKUP.route ||
        currentRoute == VaultTab.SETTINGS.route

    val glass = LocalVaultGlassStyle.current

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (showChrome && !useNavRail) {
                NavigationBar(
                    containerColor = glass.cardContainerColor,
                    tonalElevation = 0.dp,
                    modifier = Modifier.drawBehind {
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (glass.isDark) 0.24f else 0.7f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 2f
                        )
                    }
                ) {
                    VaultTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(VaultTab.TIMELINE.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { TabIcon(tab, selected) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("nav_tab_${tab.route}")
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (showChrome && useNavRail) {
                NavigationRail(containerColor = glass.cardContainerColor) {
                    VaultTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(VaultTab.TIMELINE.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { TabIcon(tab, selected) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("nav_rail_${tab.route}")
                        )
                    }
                }
            }

            NavHost(
                navController = navController,
                startDestination = VaultTab.TIMELINE.route,
                modifier = Modifier.weight(1f)
            ) {
                composable(VaultTab.TIMELINE.route) {
                    TimelineScreen(
                        viewModel = viewModel,
                        onMediaClick = { uuid ->
                            navController.navigate("viewer/$uuid")
                        },
                        onOpenThemeStudio = { navController.navigate("theme_studio") }
                    )
                }
                composable(VaultTab.BACKUP.route) {
                    BackupStatusScreen(viewModel = viewModel)
                }
                composable(VaultTab.SETTINGS.route) {
                    SettingsPairingScreen(
                        viewModel = viewModel,
                        onOpenQrScanner = { navController.navigate("qr_scanner") },
                        onOpenThemeStudio = { navController.navigate("theme_studio") },
                        onRequestBiometricEnroll = {
                            val cipher = viewModel.createBiometricEncryptCipher()
                            if (cipher != null) {
                                activity.launchBiometricPrompt(
                                    title = "Enable Biometric Unlock",
                                    subtitle = "Wrap your derived 256-bit Master Key in Android Keystore",
                                    cipher = cipher,
                                    onSuccess = { viewModel.enrollBiometric(it) },
                                    onError = { /* User cancelled or error */ }
                                )
                            }
                        }
                    )
                }
                composable("theme_studio") {
                    ThemeStudioScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
                composable("qr_scanner") {
                    QrScannerScreen(
                        onQrScanned = { qr ->
                            viewModel.applyPairingJson(qr)
                            navController.popBackStack()
                        },
                        onClose = { navController.popBackStack() }
                    )
                }
                composable(
                    route = "viewer/{uuid}",
                    arguments = listOf(navArgument("uuid") { type = NavType.StringType })
                ) { backStackEntry ->
                    val uuid = backStackEntry.arguments?.getString("uuid").orEmpty()
                    MediaViewerScreen(
                        uuid = uuid,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: VaultTab, selected: Boolean) {
    val icon = when (tab) {
        VaultTab.TIMELINE -> if (selected) Icons.Filled.PhotoLibrary else Icons.Outlined.PhotoLibrary
        VaultTab.BACKUP -> if (selected) Icons.Filled.CloudSync else Icons.Outlined.CloudSync
        VaultTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
    }
    Icon(imageVector = icon, contentDescription = tab.label)
}
