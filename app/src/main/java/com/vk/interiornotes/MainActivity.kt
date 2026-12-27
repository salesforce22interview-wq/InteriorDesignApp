package com.vk.interiornotes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.ui.area.AreaScreen
import com.vk.interiornotes.ui.design.DesignScreen
import com.vk.interiornotes.ui.editor.EditorScreen
import com.vk.interiornotes.ui.project.ProjectScreen
import com.vk.interiornotes.ui.projects.ProjectDialog
import com.vk.interiornotes.ui.projects.ProjectsScreen
import com.vk.interiornotes.ui.settings.BrandingScreen
import com.vk.interiornotes.ui.theme.AppTheme
import com.vk.interiornotes.util.SharedPlace
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent { AppTheme { AppNav() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        (application as InteriorApp).container.onSharedText(text)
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
            ProjectsScreen(onOpen = { nav.navigate("project/$it") }, onBranding = { nav.navigate("branding") })
        }
        composable("branding") {
            BrandingScreen(onBack = { nav.popBackStack() })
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
                onOpenDesign = { nav.navigate("design/$it") },
            )
        }
        composable("design/{id}", idArg) { entry ->
            DesignScreen(areaId = entry.arguments!!.getLong("id"), onBack = { nav.popBackStack() })
        }
        composable("editor/{id}", idArg) { entry ->
            EditorScreen(
                requirementId = entry.arguments!!.getLong("id"),
                onBack = { nav.popBackStack() },
            )
        }
    }
    SharedPlaceHandler(nav)
}

/** A place shared from Google Maps while no project form is open: choose which project gets it. */
@Composable
private fun SharedPlaceHandler(nav: NavHostController) {
    val container = appContainer()
    val repo = container.repository
    val scope = rememberCoroutineScope()
    var newProject by remember { mutableStateOf<ProjectEntity?>(null) }
    val place = container.sharedPlace

    if (place != null && !container.projectFormOpen && newProject == null) {
        val projects by remember { repo.observeProjects() }.collectAsState(initial = emptyList())
        AlertDialog(
            onDismissRequest = { container.sharedPlace = null },
            title = { Text("Save location to project") },
            text = {
                Column {
                    Text(
                        listOfNotNull(place.name, place.point?.display() ?: place.link).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(projects, key = { it.id }) { p ->
                            Text(
                                p.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    container.sharedPlace = null
                                    scope.launch {
                                        repo.getProject(p.id)?.let { repo.saveProject(it.withPlace(place)) }
                                        nav.navigate("project/${p.id}")
                                    }
                                }.padding(vertical = 12.dp),
                            )
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    container.sharedPlace = null
                    newProject = ProjectEntity(name = "").withPlace(place)
                }) { Text("New project") }
            },
            dismissButton = { TextButton(onClick = { container.sharedPlace = null }) { Text("Cancel") } },
        )
    }

    newProject?.let { initial ->
        ProjectDialog(initial, onDismiss = { newProject = null }, onSave = { p ->
            newProject = null
            scope.launch { nav.navigate("project/${repo.saveProject(p)}") }
        })
    }
}

private fun ProjectEntity.withPlace(place: SharedPlace) = copy(
    site = site.ifBlank { place.name.orEmpty() },
    mapLat = place.point?.lat ?: mapLat,
    mapLng = place.point?.lng ?: mapLng,
    mapLink = place.link ?: mapLink,
)
