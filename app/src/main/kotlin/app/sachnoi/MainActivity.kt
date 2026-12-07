package app.sachnoi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.sachnoi.core.data.UiSettings
import app.sachnoi.core.designsystem.SachNoiTheme
import app.sachnoi.core.designsystem.ThemeMode
import app.sachnoi.feature.library.BookInsightsScreen
import app.sachnoi.feature.library.DiscoverScreen
import app.sachnoi.feature.library.FolderScreen
import app.sachnoi.feature.library.HomeScreen
import app.sachnoi.feature.library.ImportScreen
import app.sachnoi.feature.library.LibraryScreen
import app.sachnoi.feature.library.LibrarySearchScreen
import app.sachnoi.feature.library.Shelf
import app.sachnoi.feature.reader.BookDictionaryScreen
import app.sachnoi.feature.reader.MiniPlayer
import app.sachnoi.feature.reader.NowPlayingViewModel
import app.sachnoi.feature.reader.PlayerScreen
import app.sachnoi.feature.reader.ReaderScreen
import app.sachnoi.feature.reader.quote.QuotesScreen
import app.sachnoi.feature.settings.AiSettingsScreen
import app.sachnoi.feature.settings.HistoryScreen
import app.sachnoi.feature.settings.ProfileScreen
import app.sachnoi.feature.settings.SettingsScreen
import app.sachnoi.feature.settings.StatsScreen
import app.sachnoi.feature.settings.StorageScreen
import app.sachnoi.feature.settings.SubScreen
import app.sachnoi.feature.voices.VoiceLabScreen
import app.sachnoi.feature.voices.VoicesScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable
import javax.inject.Inject
import kotlin.reflect.KClass

// Tabs.
@Serializable
object HomeRoute

/** [shelf] and [format] pre-select the library filters (home shortcuts, Khám phá). */
@Serializable
data class LibraryRoute(
    val shelf: String? = null,
    val format: String? = null,
)

@Serializable
object DiscoverRoute

@Serializable
object ProfileRoute

// Full screens.

/** `bookId` lands in the reader's SavedStateHandle under the same name. */
@Serializable
data class ReaderRoute(
    val bookId: String,
    /** A saved quote's place: open at this chapter and sentence (-1: where the book was left). */
    val chapter: Int = -1,
    val sentence: Int = 0,
)

@Serializable
object QuotesRoute

@Serializable
object StorageRoute

/** `query` lands in the search screen's SavedStateHandle (the words typed in the library's search field). */
@Serializable
data class LibrarySearchRoute(
    val query: String = "",
)

@Serializable
object PlayerRoute

/** `bookId` lands in the dictionary's SavedStateHandle. */
@Serializable
data class BookDictionaryRoute(
    val bookId: String,
)

/** `folderId` lands in the folder screen's SavedStateHandle. */
@Serializable
data class FolderRoute(
    val folderId: Long,
)

/** `bookId` lands in the analysis screen's SavedStateHandle. */
@Serializable
data class BookInsightsRoute(
    val bookId: String,
)

@Serializable
object ImportRoute

@Serializable
object VoicesRoute

@Serializable
object SettingsRoute

@Serializable
object VoiceLabRoute

@Serializable
object HistoryRoute

@Serializable
object AiSettingsRoute

@Serializable
object StatsRoute

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var uiSettings: UiSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mode by uiSettings.themeMode.collectAsStateWithLifecycle()
            SachNoiTheme(runCatching { ThemeMode.valueOf(mode) }.getOrDefault(ThemeMode.SYSTEM)) { SachNoiApp() }
        }
    }
}

private data class Tab(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val TABS =
    listOf(
        Tab(HomeRoute, HomeRoute::class, "Trang chủ", Icons.Outlined.Home, Icons.Filled.Home),
        Tab(
            LibraryRoute(),
            LibraryRoute::class,
            "Thư viện",
            Icons.AutoMirrored.Outlined.LibraryBooks,
            Icons.AutoMirrored.Filled.LibraryBooks,
        ),
        Tab(DiscoverRoute, DiscoverRoute::class, "Khám phá", Icons.Outlined.Explore, Icons.Filled.Explore),
        Tab(ProfileRoute, ProfileRoute::class, "Cá nhân", Icons.Outlined.Person, Icons.Filled.Person),
    )

@Composable
private fun SachNoiApp() {
    val nav = rememberNavController()
    // One player view for the whole app: the mini player and the listening screen share it.
    val nowPlaying: NowPlayingViewModel = hiltViewModel()
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val onTab = TABS.any { tab -> destination?.hasRoute(tab.routeClass) == true }
    // Bumped by every change of tab from the bottom bar: the library's search field is emptied by it.
    var tabSwitches by rememberSaveable { mutableIntStateOf(0) }

    val listen: (String) -> Unit = { bookId ->
        nowPlaying.resume(bookId)
        nav.navigate(PlayerRoute)
    }
    val openBook: (String) -> Unit = { nav.navigate(ReaderRoute(it)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (onTab) {
                Column {
                    MiniPlayer(nowPlaying, onOpen = { nav.navigate(PlayerRoute) })
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        TABS.forEach { tab ->
                            val selected = destination?.hasRoute(tab.routeClass) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) tabSwitches++
                                    nav.openTab(tab.route)
                                },
                                icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                                label = { Text(tab.label) },
                                colors =
                                    NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier.padding(
                if (onTab) {
                    padding
                } else {
                    androidx.compose.foundation.layout
                        .PaddingValues()
                },
            ),
        ) {
            NavHost(navController = nav, startDestination = HomeRoute) {
                composable<HomeRoute> {
                    HomeScreen(
                        onResume = listen,
                        onOpenBook = openBook,
                        onOpenShelf = { shelf ->
                            nav.openLibrary(LibraryRoute(shelf = shelf.name))
                        },
                        onSearch = { nav.openTab(LibraryRoute()) },
                        onDiscover = { nav.openTab(DiscoverRoute) },
                        onProfile = { nav.openTab(ProfileRoute) },
                        onImport = { nav.navigate(ImportRoute) },
                    )
                }
                composable<LibraryRoute> {
                    LibraryScreen(
                        onOpenBook = openBook,
                        onListen = listen,
                        onImport = { nav.navigate(ImportRoute) },
                        onOpenFolder = { nav.navigate(FolderRoute(it)) },
                        onSearchContent = { nav.navigate(LibrarySearchRoute(it)) },
                        onOpenAiSettings = { nav.navigate(AiSettingsRoute) },
                        tabSwitches = tabSwitches,
                    )
                }
                composable<FolderRoute> {
                    FolderScreen(onBack = { nav.popBackStack() }, onOpenBook = openBook, onListen = listen)
                }
                composable<DiscoverRoute> {
                    DiscoverScreen(
                        onOpenBook = openBook,
                        onOpenFormat = { format ->
                            nav.openLibrary(LibraryRoute(format = format.name))
                        },
                        onOpenInsights = { nav.navigate(BookInsightsRoute(it)) },
                    )
                }
                composable<BookInsightsRoute> {
                    SubScreen("Phân tích sách bằng AI", onBack = { nav.popBackStack() }) {
                        BookInsightsScreen(
                            onOpenAiSettings = { nav.navigate(AiSettingsRoute) },
                            onRead = openBook,
                            modifier = it,
                        )
                    }
                }
                composable<ProfileRoute> {
                    ProfileScreen(
                        onHistory = { nav.navigate(HistoryRoute) },
                        onFavorites = {
                            nav.openLibrary(LibraryRoute(shelf = Shelf.FAVORITE.name))
                        },
                        onStats = { nav.navigate(StatsRoute) },
                        onVoiceSettings = { nav.navigate(SettingsRoute) },
                        onVoices = { nav.navigate(VoicesRoute) },
                        onAiSettings = { nav.navigate(AiSettingsRoute) },
                        onQuotes = { nav.navigate(QuotesRoute) },
                        onStorage = { nav.navigate(StorageRoute) },
                    )
                }
                composable<LibrarySearchRoute> {
                    SubScreen("Tìm trong mọi sách", onBack = { nav.popBackStack() }) {
                        LibrarySearchScreen(
                            onOpen = {
                                bookId,
                                chapter,
                                sentence,
                                ->
                                nav.navigate(ReaderRoute(bookId, chapter, sentence))
                            },
                            modifier = it,
                        )
                    }
                }
                composable<StorageRoute> {
                    SubScreen("Dọn dung lượng", onBack = { nav.popBackStack() }) { StorageScreen(it) }
                }
                composable<QuotesRoute> {
                    QuotesScreen(
                        onBack = { nav.popBackStack() },
                        onOpenInBook = { q -> nav.navigate(ReaderRoute(q.bookId, q.chapterIndex, q.sentenceIndex)) },
                    )
                }
                composable<ReaderRoute> {
                    ReaderScreen(
                        onBack = { nav.popBackStack() },
                        onOpenDictionary = { nav.navigate(BookDictionaryRoute(it)) },
                        onOpenAiSettings = { nav.navigate(AiSettingsRoute) },
                    )
                }
                composable<PlayerRoute> {
                    PlayerScreen(
                        nowPlaying,
                        onClose = { nav.popBackStack() },
                        onOpenText = { bookId ->
                            nav.popBackStack()
                            openBook(bookId)
                        },
                        onOpenVoiceSettings = { nav.navigate(SettingsRoute) },
                    )
                }
                composable<BookDictionaryRoute> {
                    BookDictionaryScreen(
                        onBack = { nav.popBackStack() },
                        onOpenAiSettings = { nav.navigate(AiSettingsRoute) },
                    )
                }
                composable<ImportRoute> {
                    ImportScreen(onBack = { nav.popBackStack() }, onOpenBook = openBook)
                }
                composable<AiSettingsRoute> {
                    SubScreen("Trợ lý AI (OpenRouter)", onBack = {
                        nav.popBackStack()
                    }) { AiSettingsScreen(it) }
                }
                composable<HistoryRoute> {
                    HistoryScreen(onBack = { nav.popBackStack() }, onOpenBook = openBook)
                }
                composable<StatsRoute> {
                    StatsScreen(onBack = { nav.popBackStack() })
                }
                composable<VoicesRoute> {
                    SubScreen("Quản lý giọng đọc", onBack = { nav.popBackStack() }) {
                        VoicesScreen(onOpenLab = { nav.navigate(VoiceLabRoute) }, modifier = it)
                    }
                }
                composable<VoiceLabRoute> {
                    SubScreen("Đo hiệu năng giọng", onBack = { nav.popBackStack() }) { VoiceLabScreen(it) }
                }
                composable<SettingsRoute> {
                    SubScreen("Cài đặt giọng đọc", onBack = {
                        nav.popBackStack()
                    }) { SettingsScreen(it, onOpenAi = { nav.navigate(AiSettingsRoute) }) }
                }
            }
        }
    }
}

/**
 * Opens the Thư viện tab with a filter (a shelf or format shortcut on another tab). It switches tab
 * like [openTab] but does not restore the tab's last screen, so the filter given applies; pushing
 * the library onto the other tab's stack instead would bring it back whenever that tab is tapped.
 */
private fun NavHostController.openLibrary(route: LibraryRoute) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
    }
}

/** Switches tab keeping each tab's own state (scroll, filters), like the system's bottom bars. */
private fun NavHostController.openTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
