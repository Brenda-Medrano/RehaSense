package com.rehasense.app.data.remote.firebase

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.rehasense.app.domain.repository.AuthRepository
import com.rehasense.app.domain.repository.CloudUserRepository
import com.rehasense.app.domain.repository.CloudProfileRepository
import com.rehasense.app.domain.repository.PatientDirectoryRepository
import com.rehasense.app.domain.repository.ExerciseCatalogRepository
import com.rehasense.app.domain.repository.RehabProgramRepository
import com.rehasense.app.domain.repository.RehabSessionRepository
import com.rehasense.app.domain.repository.BiomechanicalAnalysisRepository

/** Punto de composición para inyectar Firebase sin alterar RehaSenseGraph ni Room. */
class FirebaseModule(
    auth: FirebaseAuth,
    firestore: FirebaseFirestore
) {
    val authRepository: AuthRepository = FirebaseAuthRepository(auth)
    val exerciseCatalogRepository: ExerciseCatalogRepository = FirebaseExerciseCatalogRepository(auth, firestore)
    val rehabProgramRepository: RehabProgramRepository = FirebaseRehabProgramRepository(auth, firestore, exerciseCatalogRepository)
    val biomechanicalAnalysisRepository: BiomechanicalAnalysisRepository = FirebaseBiomechanicalAnalysisRepository(auth, firestore)
    val rehabSessionRepository: RehabSessionRepository = FirebaseRehabSessionRepository(auth, firestore)
    val patientDirectoryRepository: PatientDirectoryRepository = FirebasePatientDirectoryRepository(auth, firestore)
    val profileRepository: CloudProfileRepository = FirebaseProfileRepository(auth, firestore)
    val cloudUserRepository: CloudUserRepository = FirebaseCloudUserRepository(auth, firestore)

    companion object {
        /** Requiere que Google Services haya inicializado FirebaseApp. */
        fun fromDefaultApp(): FirebaseModule {
            val app = FirebaseApp.getInstance()
            return FirebaseModule(
                auth = FirebaseAuth.getInstance(app),
                firestore = FirebaseFirestore.getInstance(app)
            )
        }
    }
}
