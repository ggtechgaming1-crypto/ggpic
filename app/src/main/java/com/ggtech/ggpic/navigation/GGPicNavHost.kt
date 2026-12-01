package com.ggtech.ggpic.navigation

import androidx.compose.runtime.Composable
import android.net.Uri
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ggtech.ggpic.ui.editor.EditorScreen
import com.ggtech.ggpic.ui.home.HomeScreen

object Routes {
    const val HOME = "home"
    const val EDITOR = "editor"
    const val ARG_IMAGE_URI = "imageUri"

    fun editor(uri: Uri): String = "$EDITOR?$ARG_IMAGE_URI=${Uri.encode(uri.toString())}"
}

@Composable
fun GGPicNavHost(
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                onImagePicked = { uri ->
                    navController.navigate(Routes.editor(uri))
                }
            )
        }

        composable(
            route = "${Routes.EDITOR}?${Routes.ARG_IMAGE_URI}={${Routes.ARG_IMAGE_URI}}",
            arguments = listOf(
                navArgument(Routes.ARG_IMAGE_URI) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val raw = backStackEntry.arguments?.getString(Routes.ARG_IMAGE_URI)
            val imageUri = raw?.let { Uri.parse(it) }
            EditorScreen(
                imageUri = imageUri,
                onClose = { navController.popBackStack() }
            )
        }
    }
}