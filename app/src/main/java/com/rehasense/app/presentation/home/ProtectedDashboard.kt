package com.rehasense.app.presentation.home

import com.rehasense.app.presentation.pose.CameraAnalysisScreen
import com.rehasense.app.presentation.wearable.WearableDiscoveryScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.rehasense.app.data.remote.firebase.FirebaseModule
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rehasense.app.presentation.profile.CloudProfileScreen
import com.rehasense.app.presentation.profile.CloudProfileViewModel
import com.rehasense.app.presentation.patients.PatientDirectoryScreen
import com.rehasense.app.presentation.patients.PatientDirectoryViewModel
import com.rehasense.app.presentation.exercises.ExerciseCatalogScreen
import com.rehasense.app.presentation.exercises.ExerciseCatalogViewModel
import com.rehasense.app.presentation.programs.RehabProgramsScreen
import com.rehasense.app.presentation.programs.RehabProgramsViewModel
import com.rehasense.app.presentation.sessions.SessionHistoryViewModel
import com.rehasense.app.presentation.sessions.SessionHistoryScreen
import com.rehasense.app.presentation.evolution.ActivityEvolutionScreen
import com.rehasense.app.presentation.evolution.ActivityEvolutionViewModel

private val DeepBlue = Color(0xFF153A5A)
private val LightBlue = Color(0xFFEAF6FC)
private const val HOME = "home"
private const val PROFILE = "profile"
private const val PATIENTS = "patients"
private const val EXERCISES = "exercises"
private const val PROGRAMS = "programs"
private const val SESSIONS = "sessions"
private const val EVOLUTION = "evolution"
private const val SETTINGS = "settings"

private data class Tab(val route: String, val label: String, val symbol: String)
private val basicTabs = listOf(
    Tab(HOME, "Inicio", "I"),
    Tab(EXERCISES, "Ejercicios", "E"),
    Tab(PROGRAMS, "Programas", "Pr"),
    Tab(PROFILE, "Perfil", "P"),
    Tab(SETTINGS, "Ajustes", "A")
)
private val professionalTabs = listOf(
    Tab(HOME, "Inicio", "I"),
    Tab(PATIENTS, "Pacientes", "Pa"),
    Tab(EXERCISES, "Ejercicios", "E"),
    Tab(PROGRAMS, "Programas", "Pr"),
    Tab(PROFILE, "Perfil", "Pe"),
    Tab(SETTINGS, "Ajustes", "A")
)

/** Authentication was resolved by AuthScreen; profile authorization is checked here. */
@Composable
fun ProtectedDashboard(
    uid: String,
    email: String?,
    profileViewModel: CloudProfileViewModel,
    patientDirectoryViewModel: PatientDirectoryViewModel,
    exerciseCatalogViewModel: ExerciseCatalogViewModel,
    rehabProgramsViewModel: RehabProgramsViewModel,
    sessionHistoryViewModel: SessionHistoryViewModel,
    activityEvolutionViewModel: ActivityEvolutionViewModel,
    onSignOut: () -> Unit
) {
    val state by profileViewModel.state.collectAsState()
    val access = ProfileAccessPolicy.resolve(uid, state)

    when (access) {
        ProfileAccess.NO_SESSION -> StatusPage(
            message = "Es necesario iniciar sesión.",
            action = "Volver al acceso",
            onAction = onSignOut
        )
        ProfileAccess.LOADING -> StatusPage(message = "Comprobando el perfil en el servidor…")
        ProfileAccess.RETRY -> StatusPage(
            message = "No se pudo confirmar tu perfil y sus permisos con el servidor. " +
                "Por seguridad, las pantallas protegidas no están disponibles.",
            action = "Reintentar consulta",
            onAction = profileViewModel::refresh,
            onSignOut = onSignOut
        )
        ProfileAccess.CREATE_PROFILE, ProfileAccess.PROFESSIONAL_PENDING -> {
            Column(
                modifier = Modifier.fillMaxSize().background(Color.White)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("RehaSense", color = DeepBlue, style = MaterialTheme.typography.headlineMedium)
                if (access == ProfileAccess.PROFESSIONAL_PENDING) {
                    Text("Acreditación pendiente. No se habilita el panel profesional.")
                }
                CloudProfileScreen(uid, email, profileViewModel, onSignOut)
            }
        }
        ProfileAccess.PATIENT, ProfileAccess.PHYSIOTHERAPIST -> {
            // A different UID or role creates a fresh graph, without a previous back stack.
            key(uid, access) {
                RoleNavHost(uid, email, access, profileViewModel, patientDirectoryViewModel, exerciseCatalogViewModel, rehabProgramsViewModel, sessionHistoryViewModel, activityEvolutionViewModel, onSignOut)
            }
        }
    }
}

@Composable
private fun StatusPage(
    message: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("RehaSense", color = DeepBlue, style = MaterialTheme.typography.headlineMedium)
        if (action == null) CircularProgressIndicator()
        Text(message)
        if (action != null && onAction != null) {
            Button(onClick = onAction) { Text(action) }
        }
        if (onSignOut != null) {
            TextButton(onClick = onSignOut) { Text("Cerrar sesión") }
        }
    }
}

@Composable
private fun RoleNavHost(
    uid: String,
    email: String?,
    access: ProfileAccess,
    profileViewModel: CloudProfileViewModel,
    patientDirectoryViewModel: PatientDirectoryViewModel,
    exerciseCatalogViewModel: ExerciseCatalogViewModel,
    rehabProgramsViewModel: RehabProgramsViewModel,
    sessionHistoryViewModel: SessionHistoryViewModel,
    activityEvolutionViewModel: ActivityEvolutionViewModel,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    val analysisModule = remember(uid) { FirebaseModule.fromDefaultApp() }
    val tabs = if (access == ProfileAccess.PHYSIOTHERAPIST) professionalTabs else basicTabs
    val destination by navController.currentBackStackEntryAsState()
    val currentRoute = destination?.destination?.route

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Text(tab.symbol) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HOME,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(HOME) {
                DashboardHome(
                    isTherapist = access == ProfileAccess.PHYSIOTHERAPIST,
                    onCamera = { navController.navigate("camera_analysis") { launchSingleTop = true } },
                    onWearable = { navController.navigate("wearable_discovery") { launchSingleTop = true } },
                    onProfile = { navController.navigate(PROFILE) { launchSingleTop = true } },
                    onRefresh = profileViewModel::refresh,
                    onSessions = { navController.navigate(SESSIONS) { launchSingleTop = true } },
                    onEvolution = { navController.navigate(EVOLUTION) { launchSingleTop = true } },
                    onPatients = { if (access == ProfileAccess.PHYSIOTHERAPIST) {
                        navController.navigate(PATIENTS) { launchSingleTop = true }
                    } }
                )
            }
            composable("camera_analysis") {
                if (access == ProfileAccess.PATIENT) {
                    CameraAnalysisScreen(onBack = { navController.popBackStack() }, uid = uid,
                        programs = analysisModule.rehabProgramRepository, analysisRepository = analysisModule.biomechanicalAnalysisRepository)
                } else {
                    StatusPage(message = "Area disponible solamente para pacientes confirmados.")
                }
            }
            composable("wearable_discovery") {
                if (access == ProfileAccess.PATIENT) {
                    WearableDiscoveryScreen(onBack = { navController.popBackStack() })
                } else {
                    StatusPage(message = "Área disponible solamente para pacientes confirmados.")
                }
            }
            composable(PATIENTS) {
                if (access == ProfileAccess.PHYSIOTHERAPIST) {
                    PatientDirectoryScreen(uid, patientDirectoryViewModel)
                } else {
                    StatusPage(message = "Área disponible solamente para profesionales verificados.")
                }
            }
            composable(EXERCISES) {
                if (access == ProfileAccess.PATIENT || access == ProfileAccess.PHYSIOTHERAPIST) {
                    ExerciseCatalogScreen(uid, exerciseCatalogViewModel)
                } else {
                    StatusPage(message = "Necesitas un perfil confirmado para acceder al catálogo.")
                }
            }
            composable(PROGRAMS) {
                RehabProgramsScreen(
                    uid, access == ProfileAccess.PHYSIOTHERAPIST, rehabProgramsViewModel
                )
            }
            composable(SESSIONS) {
                SessionHistoryScreen(
                    uid = uid,
                    therapist = access == ProfileAccess.PHYSIOTHERAPIST,
                    viewModel = sessionHistoryViewModel,
                    onBack = { navController.popBackStack() },
                    analysisRepository = analysisModule.biomechanicalAnalysisRepository
                )
            }
            composable(EVOLUTION) {
                ActivityEvolutionScreen(
                    uid = uid,
                    therapist = access == ProfileAccess.PHYSIOTHERAPIST,
                    viewModel = activityEvolutionViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(PROFILE) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    CloudProfileScreen(uid, email, profileViewModel, onSignOut)
                }
            }
            composable(SETTINGS) {
                SettingsPanel(email, access, onRefresh = profileViewModel::refresh, onSignOut = onSignOut)
            }
        }
    }
}

@Composable
private fun DashboardHome(
    isTherapist: Boolean,
    onCamera: () -> Unit,
    onWearable: () -> Unit,
    onProfile: () -> Unit,
    onRefresh: () -> Unit,
    onSessions: () -> Unit,
    onEvolution: () -> Unit,
    onPatients: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White)
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("RehaSense", color = DeepBlue, style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold)
        Text(if (isTherapist) "Panel del fisioterapeuta" else "Panel del paciente",
            style = MaterialTheme.typography.titleLarge, color = DeepBlue)
        Card(colors = CardDefaults.cardColors(containerColor = LightBlue)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Cuenta confirmada", fontWeight = FontWeight.SemiBold)
                Text(
                    if (isTherapist)
                        "Tu perfil profesional fue verificado en el servidor. " +
                            "Puedes consultar pacientes con consentimiento activo. Los datos clínicos siguen bloqueados."
                    else
                        "Tu perfil de paciente fue confirmado en el servidor. " +
                            "Puedes consultar tus programas y registrar sesiones realizadas."
                )
                Button(onClick = onProfile, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isTherapist) "Gestionar solicitudes y perfil" else "Ver perfil y vinculaciones")
                }
                if (isTherapist) {
                    Button(onClick = onPatients, modifier = Modifier.fillMaxWidth()) {
                        Text("Consultar pacientes vinculados")
                    }
                }
                if (!isTherapist) {
                    Button(onClick = onCamera, modifier = Modifier.fillMaxWidth()) {
                        Text("Análisis corporal")
                    }
                    Button(onClick = onWearable, modifier = Modifier.fillMaxWidth()) {
                        Text("Buscar wearable")
                    }
                }
                Button(onClick = onSessions, modifier = Modifier.fillMaxWidth()) {
                    Text("Ver historial de sesiones")
                }
                Button(onClick = onEvolution, modifier = Modifier.fillMaxWidth()) {
                    Text("Ver actividad de las últimas cuatro semanas")
                }
                TextButton(onClick = onRefresh) { Text("Actualizar permisos del servidor") }
            }
        }
        Text("No se muestran diagnósticos ni datos de sensores en este módulo.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsPanel(
    email: String?,
    access: ProfileAccess,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Configuración", style = MaterialTheme.typography.headlineMedium, color = DeepBlue)
        Text("Cuenta: ${email ?: "sin correo disponible"}")
        Text("Perfil: ${if (access == ProfileAccess.PHYSIOTHERAPIST) "Fisioterapeuta verificado" else "Paciente"}")
        Button(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
            Text("Actualizar perfil y permisos")
        }
        Button(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
            Text("Cerrar sesión")
        }
    }
}
