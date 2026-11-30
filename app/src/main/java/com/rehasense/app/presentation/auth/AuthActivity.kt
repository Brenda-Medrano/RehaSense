package com.rehasense.app.presentation.auth

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.rehasense.app.data.remote.firebase.FirebaseModule
import com.rehasense.app.domain.repository.AuthRepository
import com.rehasense.app.domain.repository.CloudProfileRepository
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.ExerciseCatalogRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.RehabSessionRepository
import com.rehasense.app.presentation.sessions.SessionHistoryViewModel
import com.rehasense.app.domain.evolution.ActivityEvolutionLoader
import com.rehasense.app.presentation.evolution.ActivityEvolutionViewModel
import com.rehasense.app.presentation.programs.RehabProgramsViewModel
import com.rehasense.app.presentation.exercises.ExerciseCatalogViewModel
import com.rehasense.app.presentation.patients.PatientDirectoryViewModel
import com.rehasense.app.presentation.profile.CloudProfileViewModel

/** Entrada de autenticación de la Etapa 2; el flujo Room de la Etapa 1 no se elimina. */
class AuthActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val module = FirebaseModule.fromDefaultApp()
        val factory = AuthViewModelFactory(module.authRepository)
        val viewModel = ViewModelProvider(this, factory)[AuthViewModel::class.java]
        val profileFactory = CloudProfileViewModelFactory(module.profileRepository)
        val profileViewModel = ViewModelProvider(this, profileFactory)[CloudProfileViewModel::class.java]

        val directoryFactory = PatientDirectoryViewModelFactory(module.patientDirectoryRepository)
        val directoryViewModel = ViewModelProvider(this, directoryFactory)[PatientDirectoryViewModel::class.java]

        val exercisesFactory = ExerciseCatalogViewModelFactory(module.exerciseCatalogRepository)
        val exercisesViewModel = ViewModelProvider(this, exercisesFactory)[ExerciseCatalogViewModel::class.java]

        val programsFactory = RehabProgramsViewModelFactory(
            module.rehabProgramRepository, module.patientDirectoryRepository, module.exerciseCatalogRepository
        )
        val programsViewModel = ViewModelProvider(this, programsFactory)[RehabProgramsViewModel::class.java]

        val sessionsFactory = SessionHistoryViewModelFactory(
            module.rehabSessionRepository, module.rehabProgramRepository, module.patientDirectoryRepository
        )
        val sessionsViewModel = ViewModelProvider(this, sessionsFactory)[SessionHistoryViewModel::class.java]
        val evolutionFactory = ActivityEvolutionViewModelFactory(
            ActivityEvolutionLoader(module.rehabProgramRepository, module.rehabSessionRepository, module.patientDirectoryRepository)
        )
        val evolutionViewModel = ViewModelProvider(this, evolutionFactory)[ActivityEvolutionViewModel::class.java]

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF168BC4),
                    onPrimary = Color.White,
                    secondary = Color(0xFF153A5A),
                    background = Color.White
                )
            ) {
                AuthScreen(viewModel, profileViewModel, directoryViewModel, exercisesViewModel, programsViewModel, sessionsViewModel, evolutionViewModel)
            }
        }
    }
}

private class AuthViewModelFactory(
    private val repository: AuthRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AuthViewModel::class.java)) {
            "ViewModel desconocido: ${modelClass.name}"
        }
        @Suppress("UNCHECKED_CAST")
        return AuthViewModel(repository) as T
    }
}

private class CloudProfileViewModelFactory(
    private val repository: CloudProfileRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(CloudProfileViewModel::class.java)) {
            "ViewModel desconocido: ${modelClass.name}"
        }
        @Suppress("UNCHECKED_CAST")
        return CloudProfileViewModel(repository) as T
    }
}

private class PatientDirectoryViewModelFactory(
    private val repository: PatientDirectoryRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(PatientDirectoryViewModel::class.java)) {
            "ViewModel desconocido: ${modelClass.name}"
        }
        @Suppress("UNCHECKED_CAST")
        return PatientDirectoryViewModel(repository) as T
    }
}

private class ExerciseCatalogViewModelFactory(
    private val repository: ExerciseCatalogRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ExerciseCatalogViewModel::class.java)) {
            "ViewModel desconocido: ${modelClass.name}"
        }
        @Suppress("UNCHECKED_CAST")
        return ExerciseCatalogViewModel(repository) as T
    }
}

private class RehabProgramsViewModelFactory(
    private val programs: RehabProgramRepository,
    private val directory: PatientDirectoryRepository,
    private val exercises: ExerciseCatalogRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(RehabProgramsViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return RehabProgramsViewModel(programs, directory, exercises) as T
    }
}

private class SessionHistoryViewModelFactory(
    private val sessions: RehabSessionRepository,
    private val programs: RehabProgramRepository,
    private val directory: PatientDirectoryRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(SessionHistoryViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return SessionHistoryViewModel(sessions, programs, directory) as T
    }
}

private class ActivityEvolutionViewModelFactory(
    private val loader: ActivityEvolutionLoader
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ActivityEvolutionViewModel::class.java))
        @Suppress("UNCHECKED_CAST")
        return ActivityEvolutionViewModel(loader) as T
    }
}
