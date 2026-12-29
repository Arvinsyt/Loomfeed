package com.arvinsyt.loomfeed.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

fun CreationExtras.loomfeedContainer(): AppContainer {
    val application = checkNotNull(this[APPLICATION_KEY]) {
        "APPLICATION_KEY is missing from CreationExtras"
    }
    return (application as LoomfeedApplication).appContainer
}

inline fun <reified VM : ViewModel> loomfeedViewModelFactory(
    crossinline create: CreationExtras.(AppContainer) -> VM,
): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        create(loomfeedContainer())
    }
}
