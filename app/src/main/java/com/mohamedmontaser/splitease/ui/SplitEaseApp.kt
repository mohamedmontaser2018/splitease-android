package com.mohamedmontaser.splitease.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mohamedmontaser.splitease.ui.detail.GroupDetailScreen
import com.mohamedmontaser.splitease.ui.group.GroupListScreen

private const val ROUTE_GROUP_LIST = "groups"
private const val ROUTE_GROUP_DETAIL = "group/{groupId}"

@Composable
fun SplitEaseApp(viewModel: SplitEaseViewModel) {
    val navController: NavHostController = rememberNavController()

    NavHost(navController = navController, startDestination = ROUTE_GROUP_LIST) {
        composable(ROUTE_GROUP_LIST) {
            val groups by viewModel.groups.collectAsState()
            GroupListScreen(
                groups = groups,
                onCreateGroup = viewModel::createGroup,
                onOpenGroup = { groupId -> navController.navigate("group/$groupId") }
            )
        }
        composable(ROUTE_GROUP_DETAIL) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getString("groupId")?.toLongOrNull()
            if (groupId != null) {
                GroupDetailScreen(groupId = groupId, viewModel = viewModel, onBack = { navController.popBackStack() })
            }
        }
    }
}
