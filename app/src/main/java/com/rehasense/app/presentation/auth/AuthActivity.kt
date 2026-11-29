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

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF168BC4),
                    onPrimary = Color.White,
                    secondary = Color(0xFF153A5A),
                    background = Color.White
                )
            ) {
                AuthScreen(viewModel, profileViewModel, directoryViewModel, exercisesViewModel)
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
