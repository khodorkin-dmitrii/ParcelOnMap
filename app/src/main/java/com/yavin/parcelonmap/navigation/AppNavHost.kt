package com.yavin.parcelonmap.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.yavin.parcelonmap.presentation.create.CreateParcelRoute
import com.yavin.parcelonmap.presentation.list.ParcelListRoute
import com.yavin.parcelonmap.presentation.map.ParcelMapRoute
import com.yavin.parcelonmap.presentation.settings.SettingsRoute
import com.yavin.parcelonmap.presentation.routebuilder.RouteBuilderRoute
import com.yavin.parcelonmap.blurlab.BLUR_LAB_AVAILABLE
import com.yavin.parcelonmap.blurlab.BlurLabAction
import com.yavin.parcelonmap.blurlab.BlurLabDestination

@Composable
fun AppNavHost(
    modifier: Modifier = Modifier
) {
    val backStack = rememberNavBackStack(AppRoute.ParcelList)
    val openLab: (AppRoute) -> Unit = { route ->
        if (backStack.lastOrNull() != route) backStack.add(route)
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        modifier = modifier,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            entry<AppRoute.ParcelList> {
                ParcelListRoute(
                    onParcelClick = { parcelId ->
                        backStack.add(AppRoute.ParcelMap(parcelId))
                    },
                    onSettingsClick = {
                        backStack.add(AppRoute.Settings)
                    },
                    onAddParcelClick = {
                        backStack.add(AppRoute.CreateParcel)
                    },
                    onCreateRouteClick = {
                        backStack.add(AppRoute.RouteBuilder)
                    }
                )
            }

            entry<AppRoute.ParcelMap> { route ->
                ParcelMapRoute(
                    parcelId = route.parcelId,
                    onBackClick = { backStack.removeLastOrNull() },
                    onSettingsClick = {
                        backStack.add(AppRoute.Settings)
                    }
                )
            }

            entry<AppRoute.Settings> {
                SettingsRoute(
                    onBackClick = { backStack.removeLastOrNull() },
                    labAction = { BlurLabAction { openLab(AppRoute.BlurLabHome) } }
                )
            }

            entry<AppRoute.CreateParcel> {
                CreateParcelRoute(
                    onBackClick = { backStack.removeLastOrNull() }
                )
            }

            entry<AppRoute.RouteBuilder> {
                RouteBuilderRoute(onBackClick = { backStack.removeLastOrNull() })
            }
            if (BLUR_LAB_AVAILABLE) {
                entry<AppRoute.BlurLabHome> {
                    BlurLabDestination("home", "", false, { backStack.removeLastOrNull() }, openLab)
                }
                entry<AppRoute.BlurLabImage> { route ->
                    BlurLabDestination("image", route.preset, route.benchmark, { backStack.removeLastOrNull() }, openLab)
                }
                entry<AppRoute.BlurLabList> { route ->
                    BlurLabDestination("list", route.preset, route.benchmark, { backStack.removeLastOrNull() }, openLab)
                }
                entry<AppRoute.BlurLabMap> { route ->
                    BlurLabDestination("map", route.preset, route.benchmark, { backStack.removeLastOrNull() }, openLab)
                }
                entry<AppRoute.BlurLabCalibration> { route ->
                    BlurLabDestination("calibration", route.preset, route.benchmark, { backStack.removeLastOrNull() }, openLab)
                }
            }
        }
    )
}
