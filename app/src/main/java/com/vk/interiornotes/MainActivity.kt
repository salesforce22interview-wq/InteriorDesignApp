package com.vk.interiornotes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vk.interiornotes.ui.area.AreaScreen
import com.vk.interiornotes.ui.editor.EditorScreen
import com.vk.interiornotes.ui.project.ProjectScreen
import com.vk.interiornotes.ui.projects.ProjectsScreen
import com.vk.interiornotes.ui.theme.AppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { AppNav() } }
    }
}

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as InteriorApp).container

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val idArg = listOf(navArgument("id") { type = NavType.LongType })
    NavHost(navController = nav, startDestination = "projects") {
        composable("projects") {
            ProjectsScreen(onOpen = { nav.navigate("project/$it") })
        }
        composable("project/{id}", idArg) { entry ->
            ProjectScreen(
                projectId = entry.arguments!!.getLong("id"),
                onBack = { nav.popBackStack() },
                onOpenArea = { nav.navigate("area/$it") },
            )
        }
        composable("area/{id}", idArg) { entry ->
            AreaScreen(
                areaId = entry.arguments!!.getLong("id"),
                onBack = { nav.popBackStack() },
                onOpenItem = { nav.navigate("editor/$it") },
            )
        }
        composable("editor/{id}", idArg) { entry ->
            EditorScreen(
                requirementId = entry.arguments!!.getLong("id"),
                onBack = { nav.popBackStack() },
            )
        }
    }
}
