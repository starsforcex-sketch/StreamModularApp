package com.streammodular.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streammodular.app.model.ModuleType
import com.streammodular.app.ui.AccentPurple
import com.streammodular.app.ui.AccentPurpleDeep
import com.streammodular.app.ui.BgDark
import com.streammodular.app.ui.BorderDark
import com.streammodular.app.ui.CatalogScreen
import com.streammodular.app.ui.FavoritesScreen
import com.streammodular.app.ui.MediaDetailScreen
import com.streammodular.app.ui.ModulesScreen
import com.streammodular.app.ui.PlayerScreen
import com.streammodular.app.ui.ResolversScreen
import com.streammodular.app.ui.ScannerScreen
import com.streammodular.app.ui.StreamViewModel
import com.streammodular.app.ui.TextMuted

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = BgDark,
                    primary = AccentPurple
                )
            ) {
                StreamModularAppRoot()
            }
        }
    }
}

private data class BottomNavTab(
    val label: String,
    val icon: ImageVector
)

@Composable
fun StreamModularAppRoot(
    viewModel: StreamViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showDetailScreen by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val navTabs = remember {
        listOf(
            BottomNavTab("Inicio", Icons.Default.Home),
            BottomNavTab("Escáner", Icons.Default.TravelExplore),
            BottomNavTab("Favoritos", Icons.Default.FavoriteBorder),
            BottomNavTab("Resolvers", Icons.Default.Build),
            BottomNavTab("Config.", Icons.Default.Settings)
        )
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    val playingServer = uiState.playingServer
    if (playingServer != null) {
        PlayerScreen(
            title = uiState.playingTitle,
            currentServer = playingServer,
            availableServers = uiState.activeServers,
            isResolving = uiState.resolvingServerUrl != null,
            onSelectServer = { viewModel.playServer(it, uiState.playingTitle) },
            onResolve = { viewModel.resolvePlayingServer() },
            onBack = { viewModel.closePlayer() }
        )
        return
    }

    val selectedMedia = uiState.selectedMedia
    if (showDetailScreen == 1 && selectedMedia != null) {
        MediaDetailScreen(
            media = selectedMedia,
            servers = uiState.activeServers,
            isLoading = uiState.isLoadingDetails,
            isFavorite = selectedMedia.id in uiState.favoriteIds,
            expandedEpisodeId = uiState.expandedEpisodeId,
            extractingEpisodeIds = uiState.extractingEpisodeIds,
            onToggleFavorite = { viewModel.toggleFavorite(selectedMedia.id) },
            onBack = { showDetailScreen = 0 },
            onSelectEpisode = { ep ->
                viewModel.extractServersForEpisode(ep, selectedMedia.providerId)
            },
            onExtractAllEpisodes = {
                viewModel.extractAllEpisodeServers(selectedMedia.providerId)
            },
            onPlayServer = { server, title ->
                viewModel.playServer(server, title)
            }
        )
        return
    }

    Scaffold(
        containerColor = BgDark,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(modifier = Modifier.background(Color(0xFF12131C))) {
                HorizontalDivider(color = BorderDark, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navTabs.forEachIndexed { index, tab ->
                        val isSelected = selectedTab == index
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = index },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (isSelected) {
                                            Brush.horizontalGradient(listOf(AccentPurpleDeep, AccentPurple))
                                        } else {
                                            Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                        }
                                    )
                            )
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (isSelected) AccentPurple else TextMuted,
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .size(22.dp)
                            )
                            Text(
                                text = tab.label,
                                color = if (isSelected) AccentPurple else TextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> CatalogScreen(
                    uiState = uiState,
                    onSearchChange = viewModel::updateSearchQuery,
                    onRefresh = viewModel::loadCatalogs,
                    onItemClick = { item ->
                        viewModel.openMediaDetails(item)
                        showDetailScreen = 1
                    }
                )
                1 -> ScannerScreen(
                    uiState = uiState,
                    onUrlChange = viewModel::updateScanUrlInput,
                    onScan = { viewModel.scanUrl() },
                    onSaveAsModule = { name, url ->
                        viewModel.addModule(
                            name = name,
                            baseUrl = url,
                            moduleType = ModuleType.HTML_AUTO
                        )
                    },
                    onOpenMedia = { item ->
                        viewModel.openMediaDetails(item)
                        showDetailScreen = 1
                    },
                    onScanEpisodeUrl = { epUrl ->
                        viewModel.scanUrl(epUrl)
                    },
                    onPlayServer = { server, title ->
                        viewModel.playServer(server, title)
                    },
                    onResolveServers = { viewModel.resolveScanServers() }
                )
                2 -> FavoritesScreen(
                    uiState = uiState,
                    onItemClick = { item ->
                        viewModel.openMediaDetails(item)
                        showDetailScreen = 1
                    }
                )
                3 -> ResolversScreen(
                    uiState = uiState,
                    onAddResolver = { name, hosts, script ->
                        viewModel.addResolver(name, hosts, script)
                    },
                    onToggleResolver = viewModel::toggleResolver,
                    onRemoveResolver = viewModel::removeResolver
                )
                4 -> ModulesScreen(
                    uiState = uiState,
                    onToggleModule = viewModel::toggleModule,
                    onActivateModuleForHome = { id ->
                        viewModel.activateModuleForHome(id)
                        selectedTab = 0
                    },
                    onScanSubdomainOrRoute = { targetUrl ->
                        viewModel.scanUrl(targetUrl)
                        selectedTab = 1
                    },
                    onRemoveModule = viewModel::removeModule,
                    onRefresh = viewModel::loadCatalogs,
                    onAddModule = { name, url, type, itemSel, titleSel, linkSel, imgSel, script, spec ->
                        viewModel.addModule(
                            name = name,
                            baseUrl = url,
                            moduleType = type,
                            itemSelector = itemSel,
                            titleSelector = titleSel,
                            linkSelector = linkSel,
                            imageSelector = imgSel,
                            scriptCode = script,
                            specJson = spec
                        )
                    }
                )
            }
        }
    }
}
