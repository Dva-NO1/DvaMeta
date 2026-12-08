// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import data.AndroidAppStateStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Immutable
data class AppChromeState(
    val colorMode: Int,
    val languageMode: Int,
    val seedIndex: Int,
)

@Immutable
data class HomeScaffoldState(
    val mainSwitchLocation: Int,
    val autoHideNavigationBar: Boolean,
    val navigationBarStyle: Int,
)

val LocalAppStateStore = staticCompositionLocalOf<AndroidAppStateStore> {
    error("No AndroidAppStateStore provided!")
}

val LocalUpdateAppState = staticCompositionLocalOf<((AppState) -> AppState) -> Unit> {
    error("No AppState updater provided!")
}

val LocalAppChromeState = compositionLocalOf<AppChromeState> {
    error("No AppChromeState provided!")
}

@Composable
fun AndroidAppStateStore.collectAppState(): State<AppState> {
    return state.collectAsState()
}

@Composable
fun AndroidAppStateStore.collectAppChromeState(): State<AppChromeState> {
    val flow = remember(this) {
        state.map { it.toAppChromeState() }.distinctUntilChanged()
    }
    val initial = remember(this) { currentAppChromeState() }
    return flow.collectAsState(initial = initial)
}

@Composable
fun AndroidAppStateStore.collectHomeScaffoldState(): State<HomeScaffoldState> {
    val flow = remember(this) {
        state.map { it.toHomeScaffoldState() }.distinctUntilChanged()
    }
    val initial = remember(this) { currentHomeScaffoldState() }
    return flow.collectAsState(initial = initial)
}

@Composable
fun AndroidAppStateStore.collectProxyRunning(): State<Boolean> {
    val flow = remember(this) {
        state.map { it.proxyRunning }.distinctUntilChanged()
    }
    val initial = remember(this) { currentProxyRunning() }
    return flow.collectAsState(initial = initial)
}

private fun AndroidAppStateStore.currentAppChromeState(): AppChromeState =
    state.value.toAppChromeState()

private fun AndroidAppStateStore.currentHomeScaffoldState(): HomeScaffoldState =
    state.value.toHomeScaffoldState()

private fun AndroidAppStateStore.currentProxyRunning(): Boolean =
    state.value.proxyRunning

private fun AppState.toAppChromeState(): AppChromeState {
    return AppChromeState(
        colorMode = colorMode,
        languageMode = languageMode,
        seedIndex = seedIndex,
    )
}

private fun AppState.toHomeScaffoldState(): HomeScaffoldState {
    return HomeScaffoldState(
        mainSwitchLocation = mainSwitchLocation,
        autoHideNavigationBar = autoHideNavigationBar,
        navigationBarStyle = navigationBarStyle,
    )
}
