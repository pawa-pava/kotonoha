package com.pawapava.kotonoha.ui

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pawapava.kotonoha.ui.channel.ChannelScreen
import com.pawapava.kotonoha.ui.home.HomeScreen
import com.pawapava.kotonoha.ui.search.SearchScreen
import com.pawapava.kotonoha.ui.tabs.LibraryTab
import com.pawapava.kotonoha.ui.tabs.StudyTab
import com.pawapava.kotonoha.ui.watch.WatchScreen
import com.pawapava.kotonoha.ui.watch.WatchViewModel
import kotlinx.coroutines.flow.StateFlow

/** Something the app was asked to open from outside: a YouTube link or shared text. */
sealed interface DeepLink {
    data class Video(val id: String) : DeepLink
    data class Search(val query: String) : DeepLink
}

private fun NavHostController.openVideo(id: String) {
    navigate("watch/$id") {
        // One watch page at a time: the previous video's player is released instead of piling up.
        popUpTo("watch/{id}") { inclusive = true }
    }
}

private fun NavHostController.openChannel(url: String) = navigate("channel?url=${Uri.encode(url)}")

@Composable
fun AppRoot(links: StateFlow<DeepLink?>, consumed: () -> Unit) {
    val nav = rememberNavController()
    val link by links.collectAsState()
    LaunchedEffect(link) {
        when (val l = link) {
            is DeepLink.Video -> nav.openVideo(l.id)
            is DeepLink.Search -> nav.navigate("search?q=${Uri.encode(l.query)}")
            null -> return@LaunchedEffect
        }
        consumed()
    }
    NavHost(nav, startDestination = "tabs") {
        composable("tabs") {
            MainTabs(
                onOpenVideo = { nav.openVideo(it) },
                onOpenChannel = { nav.openChannel(it) },
                onSearch = { nav.navigate("search") },
            )
        }
        composable("watch/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val app = LocalContext.current.applicationContext as Application
            val vm: WatchViewModel = viewModel(key = "watch-$id") { WatchViewModel(app, id) }
            WatchScreen(vm, onBack = { nav.popBackStack() }, onOpenVideo = { nav.openVideo(it) }, onOpenChannel = { nav.openChannel(it) })
        }
        composable("search?q={q}", arguments = listOf(navArgument("q") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                SearchScreen(entry.arguments?.getString("q"), { nav.popBackStack() }, { nav.openVideo(it) }, { nav.openChannel(it) })
            }
        }
        composable("channel?url={url}", arguments = listOf(navArgument("url") { type = NavType.StringType })) { entry ->
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                ChannelScreen(entry.arguments?.getString("url").orEmpty(), { nav.popBackStack() }, { nav.openVideo(it) })
            }
        }
    }
}

@Composable
private fun MainTabs(onOpenVideo: (String) -> Unit, onOpenChannel: (String) -> Unit, onSearch: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(if (tab == 0) Icons.Filled.Home else Icons.Outlined.Home, null) }, label = { Text("Главная") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(if (tab == 1) Icons.Filled.School else Icons.Outlined.School, null) }, label = { Text("Учёба") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(if (tab == 2) Icons.Filled.VideoLibrary else Icons.Outlined.VideoLibrary, null) }, label = { Text("Библиотека") })
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> HomeScreen(onOpenVideo, onOpenChannel, onSearch)
                1 -> StudyTab()
                else -> LibraryTab(onOpenVideo)
            }
        }
    }
}
