package app.tela.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

val LocalTvViewModelScope = staticCompositionLocalOf { "application" }

@Composable
inline fun <reified VM : ViewModel> telaViewModel(crossinline create: () -> VM): VM =
    viewModel(
        key = "${VM::class.java.name}:${LocalTvViewModelScope.current}",
        factory = viewModelFactory { initializer { create() } },
    )
