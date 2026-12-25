package com.nuvio.app

import androidx.compose.runtime.Composable
import com.nuvio.app.features.journal.JournalScreen
import com.nuvio.app.features.journal.TitlePickerScreen
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.JournalRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.TitlePickerRoute

@Composable
internal fun JournalDestination(route: JournalRoute, navController: NuvioNavigator) {
    JournalScreen(
        onBack = rememberGuardedPopBackStack(navController, route),
        onOpen = { navController.navigate(DetailRoute(type = it.type, id = it.id, title = it.name)) },
    )
}

@Composable
internal fun TitlePickerDestination(route: TitlePickerRoute, navController: NuvioNavigator) {
    TitlePickerScreen(
        onBack = rememberGuardedPopBackStack(navController, route),
        onOpen = { navController.navigate(DetailRoute(type = it.type, id = it.id, title = it.name)) },
    )
}
