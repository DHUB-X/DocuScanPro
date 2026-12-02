package com.docuscan.pro

import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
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
import com.docuscan.pro.ui.screens.CropReviewScreen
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
import com.docuscan.pro.ui.screens.SmartCameraScreen
import com.docuscan.pro.ui.screens.ToolsScreen
import com.docuscan.pro.ui.theme.DocuScanTheme
import com.docuscan.pro.ui.viewmodel.MainViewModel
import java.io.File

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
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val isBusy by viewModel.isBusy.collectAsState()
    val busyMessage by viewModel.busyMessage.collectAsState()

    var pendingTargetDocId by remember { mutableStateOf<Long?>(null) }
    var pendingBookMode by remember { mutableStateOf(false) }
    var pendingInstantOcr by remember { mutableStateOf(false) }
    var pendingCapturedFilePath by remember { mutableStateOf<String?>(null) }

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

    // Launches our custom manual-shutter CameraX scanner -> mandatory CropReviewScreen!
    fun launchSmartDocumentScan(
        targetDocumentId: Long? = null,
        bookMode: Boolean = false,
        instantOcr: Boolean = false
    ) {
        pendingTargetDocId = targetDocumentId
        pendingBookMode = bookMode
        pendingInstantOcr = instantOcr
        navController.navigate("camera")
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

                composable("camera") {
                    val label = when {
                        pendingBookMode -> "Mode Buku (2 Halaman)"
                        pendingInstantOcr -> "OCR Cepat (Foto ke Teks)"
                        pendingTargetDocId != null -> "Tambah Halaman"
                        else -> "Pindai Dokumen"
                    }
                    SmartCameraScreen(
                        modeLabel = label,
                        onBack = {
                            pendingTargetDocId = null
                            pendingBookMode = false
                            pendingInstantOcr = false
                            navController.popBackStack()
                        },
                        onCapturedFile = { filePath ->
                            pendingCapturedFilePath = filePath
                            navController.navigate("crop_review")
                        },
                        onPickGallery = {
                            navController.popBackStack()
                            galleryMultiPicker.launch("image/*")
                        }
                    )
                }

                composable("crop_review") {
                    val path = pendingCapturedFilePath
                    if (path == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        CropReviewScreen(
                            imagePath = path,
                            targetDocumentId = pendingTargetDocId,
                            bookMode = pendingBookMode,
                            viewModel = viewModel,
                            onRetake = {
                                runCatching { File(path).delete() }
                                pendingCapturedFilePath = null
                                navController.popBackStack()
                            },
                            onSavedAndScanNext = { docId ->
                                pendingTargetDocId = docId
                                pendingCapturedFilePath = null
                                navController.popBackStack()
                            },
                            onSavedAndFinish = { docId ->
                                val openOcr = pendingInstantOcr
                                val cameFromDoc = pendingTargetDocId != null
                                pendingTargetDocId = null
                                pendingBookMode = false
                                pendingInstantOcr = false
                                pendingCapturedFilePath = null
                                if (openOcr) {
                                    navController.navigate("ocr/$docId/-1") {
                                        popUpTo("camera") { inclusive = true }
                                    }
                                } else if (cameFromDoc) {
                                    navController.popBackStack("camera", inclusive = true)
                                } else {
                                    navController.navigate("document/$docId") {
                                        popUpTo("camera") { inclusive = true }
                                    }
                                }
                            }
                        )
                    }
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
