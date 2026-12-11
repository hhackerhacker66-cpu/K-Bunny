package com.example.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.components.EasyPrintWordmark
import com.example.ui.screens.AppSettingsScreen
import com.example.ui.screens.DocScannerScreen
import com.example.ui.screens.FormsStudioTab
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.IdCardStudioScreen
import com.example.ui.screens.PassportStudioScreen
import com.example.ui.screens.PdfToolMode
import com.example.ui.screens.PdfToolsScreen
import com.example.ui.screens.PhotoStudioScreen
import com.example.ui.screens.PhotocopyScreen
import com.example.ui.screens.PrintHistoryScreen
import com.example.ui.screens.PrintPreviewScreen
import com.example.ui.screens.PrintableTemplatesScreen
import com.example.ui.screens.PrinterScannerScreen
import com.example.ui.screens.PrinterSettingsScreen
import com.example.ui.screens.SavedProjectsScreen
import com.example.ui.theme.StudioCyanLight
import com.example.ui.theme.StudioNavy
import com.example.viewmodel.GopiPrintViewModel
import kotlinx.coroutines.delay

object GopiRoutes {
    const val HOME = "home_dashboard"
    const val PRINTABLE_FORMS = "printable_forms"
    const val PRINTERS = "printer_settings"
    const val PRINTER_SCANNER = "printer_scanner"
    const val HISTORY = "print_history"
    const val SETTINGS = "app_settings"
    const val PHOTO_STUDIO = "photo_studio"
    const val PASSPORT_STUDIO = "passport_studio"
    const val ID_CARD_STUDIO = "id_card_studio"
    const val PHOTOCOPY = "photocopy_studio"
    const val DOC_SCANNER = "doc_scanner"
    const val PDF_TOOLS = "pdf_tools"
    const val PRINT_PREVIEW = "print_preview"
    const val SAVED_PROJECTS = "saved_projects"
}

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(GopiRoutes.HOME, "Home", Icons.Default.Dashboard, "nav_studio"),
    TopLevelDestination(GopiRoutes.PRINTABLE_FORMS, "Forms", Icons.Default.Description, "nav_forms"),
    TopLevelDestination(GopiRoutes.PRINTERS, "Printers", Icons.Default.Print, "nav_printers"),
    TopLevelDestination(GopiRoutes.PRINTER_SCANNER, "Scanner", Icons.Default.Scanner, "nav_scanner"),
    TopLevelDestination(GopiRoutes.SETTINGS, "Settings", Icons.Default.Settings, "nav_settings")
)

@Composable
fun GopiPrintAppRoot(viewModel: GopiPrintViewModel) {
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(850)
        showSplash = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        MainAppShell(viewModel = viewModel)

        AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            GopiPrintSplashOverlay()
        }
    }
}

@Composable
private fun GopiPrintSplashOverlay() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioNavy),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_app_icon_1796987398437),
                contentDescription = "Easy Print Splash Emblem",
                modifier = Modifier
                    .size(112.dp)
                    .clip(RoundedCornerShape(26.dp))
            )
            Spacer(Modifier.height(6.dp))
            EasyPrintWordmark(
                fontSize = 36.sp,
                onDarkBackground = true
            )
            Text(
                text = "Professional Printing & Photo Studio",
                style = MaterialTheme.typography.titleSmall,
                color = StudioCyanLight
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Made by MANIDEEP",
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFF94A3B8)
            )
        }
    }
}

@Composable
private fun MainAppShell(viewModel: GopiPrintViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: GopiRoutes.HOME
    val isTopLevel = TopLevelDestinations.any { it.route == currentRoute }

    var activePdfMode by remember { mutableStateOf(PdfToolMode.IMG_TO_PDF) }
    var activeFormsTab by remember { mutableStateOf(FormsStudioTab.PAPER_FORMS) }
    val snackbarHostState = remember { SnackbarHostState() }
    val bannerMsg by viewModel.statusBanner.collectAsStateWithLifecycle()

    LaunchedEffect(bannerMsg) {
        val msg = bannerMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail && isTopLevel) {
                NavigationRail {
                    Spacer(Modifier.height(12.dp))
                    TopLevelDestinations.forEach { dest ->
                        NavigationRailItem(
                            selected = currentRoute == dest.route,
                            onClick = { navigateTopLevel(dest.route) },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            modifier = Modifier.testTag(dest.tag)
                        )
                    }
                }
            }

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail && isTopLevel) {
                        NavigationBar(windowInsets = WindowInsets.navigationBars) {
                            TopLevelDestinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag(dest.tag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = GopiRoutes.HOME,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable(GopiRoutes.HOME) {
                        HomeDashboardScreen(
                            viewModel = viewModel,
                            onNavigatePhotoStudio = { navController.navigate(GopiRoutes.PHOTO_STUDIO) },
                            onNavigatePassportStudio = { navController.navigate(GopiRoutes.PASSPORT_STUDIO) },
                            onNavigateIdCardStudio = { navController.navigate(GopiRoutes.ID_CARD_STUDIO) },
                            onNavigatePhotocopyStudio = { navController.navigate(GopiRoutes.PHOTOCOPY) },
                            onNavigatePrintableForms = { tab ->
                                activeFormsTab = tab
                                navigateTopLevel(GopiRoutes.PRINTABLE_FORMS)
                            },
                            onNavigateDocScanner = { navController.navigate(GopiRoutes.DOC_SCANNER) },
                            onNavigatePrinterScanner = { navigateTopLevel(GopiRoutes.PRINTER_SCANNER) },
                            onNavigatePdfTools = { mode ->
                                activePdfMode = mode
                                navController.navigate(GopiRoutes.PDF_TOOLS)
                            },
                            onNavigatePrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) },
                            onNavigatePrintHistory = { navController.navigate(GopiRoutes.HISTORY) },
                            onNavigateSavedProjects = { navController.navigate(GopiRoutes.SAVED_PROJECTS) },
                            onNavigatePrinterSettings = { navigateTopLevel(GopiRoutes.PRINTERS) },
                            onNavigateAppSettings = { navigateTopLevel(GopiRoutes.SETTINGS) }
                        )
                    }
                    composable(GopiRoutes.PRINTABLE_FORMS) {
                        PrintableTemplatesScreen(
                            viewModel = viewModel,
                            initialTab = activeFormsTab,
                            onBack = null,
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.PHOTOCOPY) {
                        PhotocopyScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) },
                            onOpenHardwareScanner = { navigateTopLevel(GopiRoutes.PRINTER_SCANNER) }
                        )
                    }
                    composable(GopiRoutes.PRINTERS) {
                        PrinterSettingsScreen(viewModel = viewModel)
                    }
                    composable(GopiRoutes.PRINTER_SCANNER) {
                        PrinterScannerScreen(
                            viewModel = viewModel,
                            onBack = { navigateTopLevel(GopiRoutes.HOME) },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.HISTORY) {
                        PrintHistoryScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.SETTINGS) {
                        AppSettingsScreen(viewModel = viewModel)
                    }
                    composable(GopiRoutes.PHOTO_STUDIO) {
                        PhotoStudioScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.PASSPORT_STUDIO) {
                        PassportStudioScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.ID_CARD_STUDIO) {
                        IdCardStudioScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.DOC_SCANNER) {
                        DocScannerScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.PDF_TOOLS) {
                        PdfToolsScreen(
                            viewModel = viewModel,
                            initialMode = activePdfMode,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                    composable(GopiRoutes.PRINT_PREVIEW) {
                        PrintPreviewScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrinterSettings = { navigateTopLevel(GopiRoutes.PRINTERS) }
                        )
                    }
                    composable(GopiRoutes.SAVED_PROJECTS) {
                        SavedProjectsScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenPrintPreview = { navController.navigate(GopiRoutes.PRINT_PREVIEW) }
                        )
                    }
                }
            }
        }
    }
}
