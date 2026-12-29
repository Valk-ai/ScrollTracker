package com.valkai.scrolltracker.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.valkai.scrolltracker.data.db.ScrollTrackerDatabase
import com.valkai.scrolltracker.data.prefs.UserSettingsRepository
import com.valkai.scrolltracker.data.repository.ScrollRepository
import com.valkai.scrolltracker.ui.MainViewModel

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: ScrollTrackerDatabase by lazy {
        ScrollTrackerDatabase.create(appContext)
    }

    val settingsRepository: UserSettingsRepository by lazy {
        UserSettingsRepository(appContext)
    }

    val scrollRepository: ScrollRepository by lazy {
        ScrollRepository(
            eventDao = database.scrollEventDao(),
            scheduleDao = database.focusScheduleDao(),
        )
    }

    val viewModelFactory: ViewModelProvider.Factory by lazy {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                    return MainViewModel(
                        appContext = appContext,
                        settingsRepository = settingsRepository,
                        scrollRepository = scrollRepository,
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
