package com.docuscan.pro

import android.app.Activity
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.docuscan.pro.ui.screens.AppLockScreen
import com.docuscan.pro.ui.screens.DocumentDetailScreen
import com.docuscan.pro.ui.screens.FoldersScreen
import com.docuscan.pro.ui.screens.HomeScreen
import com.docuscan.pro.ui.screens.IdCardScannerScreen
import com.docuscan.pro.ui.screens.OcrResultScreen
import com.docuscan.pro.ui.screens.PageEditorScreen
import com.docuscan.pro.ui.screens.PageMarkupScreen
import com.docuscan.pro.ui.screens.QrScannerScreen
import com.docuscan.pro.ui.screens.SettingsScreen
import com.docuscan.pro.ui.screens.SignatureScreen
import com.docuscan.pro.ui.screens.ToolsScreen
import com.docuscan.pro.ui.theme.DocuScanTheme
import com.docuscan.pro.ui.viewmodel.MainViewModel
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val viewModel: MainViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()
            var isUnlocked by remember { mutableStateOf(false) }

            DocuScanTheme(themeMode = settings.themeMode) {
                if (settings.appLockEnabled && !isUnlocked && settings.pinCode.isNotBlank()) {
                    AppLockScreen(
                        expectedPin = settings.pinCode,
                        onUnlocked = { isUnlocked = true }
                    )
                } else {
                    DocuScanRootApp(viewModel = viewModel)
                }
            }
        }
    }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
private fun DocuScanRootApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val isBusy by viewModel.isBusy.collectAsState()
    val busyMessage by viewModel.busyMessage.collectAsState()

    var pendingTargetDocId by remember { mutableStateOf<Long?>(null) }
    var pendingBookMode by remember { mutableStateOf(false) }
    var pendingInstantOcr by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Multi-image gallery picker
    val galleryMultiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val targetId = pendingTargetDocId
            val openOcrAfter = pendingInstantOcr
            if (pendingBookMode) {
                viewModel.createBookSpreadDocument(uris) { newId ->
                    navController.navigate("document/$newId")
                }
            } else if (targetId != null) {
                viewModel.addPagesToDocument(targetId, uris)
            } else {
                viewModel.createDocumentFromUris(uris) { newId ->
                    if (openOcrAfter) navController.navigate("ocr/$newId/-1")
                    else navController.navigate("document/$newId")
                }
            }
        }
        pendingTargetDocId = null
        pendingBookMode = false
        pendingInstantOcr = false
    }

    // PDF Import picker
    val pdfImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importPdfAsDocument(uri) { newId ->
                navController.navigate("document/$newId")
            }
        }
    }

    // Google ML Kit Full Document Scanner Launcher
    val mlKitScannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val uris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) {
                val targetId = pendingTargetDocId
                val openOcrAfter = pendingInstantOcr
                if (pendingBookMode) {
                    viewModel.createBookSpreadDocument(uris) { newId ->
                        navController.navigate("document/$newId")
                    }
                } else if (targetId != null) {
                    viewModel.addPagesToDocument(targetId, uris)
                } else {
                    viewModel.createDocumentFromUris(uris) { newId ->
                        if (openOcrAfter) navController.navigate("ocr/$newId/-1")
                        else navController.navigate("document/$newId")
                    }
                }
            }
        }
        pendingTargetDocId = null
        pendingBookMode = false
        pendingInstantOcr = false
    }

    fun launchSmartDocumentScan(
        targetDocumentId: Long? = null,
        bookMode: Boolean = false,
        instantOcr: Boolean = false
    ) {
        pendingTargetDocId = targetDocumentId
        pendingBookMode = bookMode
        pendingInstantOcr = instantOcr
        val act = activity ?: return
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()

        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(act)
            .addOnSuccessListener { intentSender ->
                mlKitScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                viewModel.emitMessage("Pemindai kamera ML Kit tidak tersedia di perangkat ini; membuka galeri.")
                galleryMultiPicker.launch("image/*")
            }
    }

    val tabs = remember {
        listOf(
            BottomNavTab("home", "Dokumen", Icons.Default.Description),
            BottomNavTab("tools", "Alat PDF", Icons.Default.Build),
            BottomNavTab("folders", "Folder", Icons.Default.Folder),
            BottomNavTab("settings", "Pengaturan", Icons.Default.Settings)
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in tabs.map { it.route }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    if (currentRoute != tab.route) {
                                        navController.navigate(tab.route) {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentRoute == "home" || currentRoute == "tools") {
                    FloatingActionButton(
                        onClick = { launchSmartDocumentScan(null) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Scan Dokumen")
                    }
                }
            }
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(padding)
            ) {
                composable("home") {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenDocument = { id -> navController.navigate("document/$id") },
                        onStartScan = { launchSmartDocumentScan(null, bookMode = false) },
                        onStartBookScan = { launchSmartDocumentScan(null, bookMode = true) },
                        onImportImages = {
                            pendingTargetDocId = null
                            pendingBookMode = false
                            galleryMultiPicker.launch("image/*")
                        },
                        onImportPdf = { pdfImportPicker.launch(arrayOf("application/pdf")) },
                        onOpenIdCard = { navController.navigate("idcard") },
                        onOpenQr = { navController.navigate("qr") }
                    )
                }

                composable("tools") {
                    ToolsScreen(
                        viewModel = viewModel,
                        onStartScan = { launchSmartDocumentScan(null, bookMode = false) },
                        onStartBookScan = { launchSmartDocumentScan(null, bookMode = true) },
                        onStartInstantOcr = { launchSmartDocumentScan(null, bookMode = false, instantOcr = true) },
                        onImportImages = {
                            pendingTargetDocId = null
                            pendingBookMode = false
                            pendingInstantOcr = false
                            galleryMultiPicker.launch("image/*")
                        },
                        onImportPdf = { pdfImportPicker.launch(arrayOf("application/pdf")) },
                        onOpenIdCard = { navController.navigate("idcard") },
                        onOpenSignatures = { navController.navigate("signature/-1") },
                        onOpenQr = { navController.navigate("qr") },
                        onOpenDocument = { id -> navController.navigate("document/$id") }
                    )
                }

                composable("folders") {
                    FoldersScreen(
                        viewModel = viewModel,
                        onOpenDocument = { id -> navController.navigate("document/$id") }
                    )
                }

                composable("settings") {
                    SettingsScreen(viewModel = viewModel)
                }

                composable(
                    route = "document/{docId}",
                    arguments = listOf(navArgument("docId") { type = NavType.LongType })
                ) { entry ->
                    val docId = entry.arguments?.getLong("docId") ?: return@composable
                    DocumentDetailScreen(
                        documentId = docId,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onAddScanPages = { id -> launchSmartDocumentScan(id) },
                        onAddGalleryPages = { id ->
                            pendingTargetDocId = id
                            galleryMultiPicker.launch("image/*")
                        },
                        onEditPage = { pageId -> navController.navigate("editor/$pageId") },
                        onMarkupPage = { pageId -> navController.navigate("markup/$pageId") },
                        onSignPage = { pageId -> navController.navigate("signature/$pageId") },
                        onOpenOcr = { id, pageId ->
                            navController.navigate("ocr/$id/${pageId ?: -1L}")
                        },
                        onOpenDocument = { newId -> navController.navigate("document/$newId") }
                    )
                }

                composable(
                    route = "markup/{pageId}",
                    arguments = listOf(navArgument("pageId") { type = NavType.LongType })
                ) { entry ->
                    val pageId = entry.arguments?.getLong("pageId") ?: return@composable
                    PageMarkupScreen(
                        pageId = pageId,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = "editor/{pageId}",
                    arguments = listOf(navArgument("pageId") { type = NavType.LongType })
                ) { entry ->
                    val pageId = entry.arguments?.getLong("pageId") ?: return@composable
                    PageEditorScreen(
                        pageId = pageId,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = "ocr/{docId}/{pageId}",
                    arguments = listOf(
                        navArgument("docId") { type = NavType.LongType },
                        navArgument("pageId") { type = NavType.LongType }
                    )
                ) { entry ->
                    val docId = entry.arguments?.getLong("docId") ?: return@composable
                    val rawPageId = entry.arguments?.getLong("pageId") ?: -1L
                    OcrResultScreen(
                        documentId = docId,
                        pageId = rawPageId.takeIf { it > 0 },
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("idcard") {
                    IdCardScannerScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onDocumentCreated = { newId ->
                            navController.popBackStack()
                            navController.navigate("document/$newId")
                        }
                    )
                }

                composable(
                    route = "signature/{pageId}",
                    arguments = listOf(navArgument("pageId") { type = NavType.LongType })
                ) { entry ->
                    val rawPageId = entry.arguments?.getLong("pageId") ?: -1L
                    SignatureScreen(
                        pageId = rawPageId.takeIf { it > 0 },
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("qr") {
                    QrScannerScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Global Loading Overlay
        if (isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = busyMessage.ifBlank { "Memproses..." },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}
