package com.rehasense.app.domain.exercises

import com.rehasense.app.domain.model.CloudProfileStatus
import com.rehasense.app.domain.model.CloudUserProfile
import com.rehasense.app.domain.model.CloudUserRole
import com.rehasense.app.domain.model.CloudUserSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseCatalogPolicyTest {
    private fun profile(role: CloudUserRole, status: CloudProfileStatus, cache: Boolean = false) =
        CloudUserSnapshot(CloudUserProfile("uid-01", "Usuario", role, status), cache, false)

    @Test fun `confirmed patient may consult published exercises`() {
        assertTrue(ExerciseCatalogPolicy.canBrowse("uid-01", profile(CloudUserRole.PATIENT, CloudProfileStatus.ACTIVE)))
    }

    @Test fun `only verified professional may consult catalogue`() {
        assertTrue(ExerciseCatalogPolicy.canBrowse("uid-01", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.VERIFIED)))
        assertFalse(ExerciseCatalogPolicy.canBrowse("uid-01", profile(CloudUserRole.PHYSIOTHERAPIST, CloudProfileStatus.ACTIVE)))
    }

    @Test fun `cache pending writes and mismatched account must fail closed`() {
        val valid = profile(CloudUserRole.PATIENT, CloudProfileStatus.ACTIVE)
        assertFalse(ExerciseCatalogPolicy.canBrowse(null, valid))
        assertFalse(ExerciseCatalogPolicy.canBrowse("another-uid", valid))
        assertFalse(ExerciseCatalogPolicy.canBrowse("uid-01", valid.copy(fromCache = true)))
        assertFalse(ExerciseCatalogPolicy.canBrowse("uid-01", valid.copy(hasPendingWrites = true)))
    }

    @Test fun `only published and complete exercises are accepted`() {
        val ok = ExerciseCatalogPolicy.parse(
            "exercise-01", "Movilidad suave", "Movilidad", "Ejercicio supervisado",
            listOf("Colócate en una postura cómoda", "Detén el ejercicio ante molestias"), 5, "PUBLISHED"
        )
        assertEquals("Movilidad suave", ok?.title)
        assertNull(ExerciseCatalogPolicy.parse("exercise-01", "Borrador", "Movilidad", "Texto", listOf("Paso"), 5, "DRAFT"))
        assertNull(ExerciseCatalogPolicy.parse("exercise-01", "", "Movilidad", "Texto", listOf("Paso"), 5, "PUBLISHED"))
        assertNull(ExerciseCatalogPolicy.parse("exercise-01", "Ejercicio", "Movilidad", "Texto", emptyList(), 5, "PUBLISHED"))
        assertNull(ExerciseCatalogPolicy.parse("exercise-01", "Ejercicio", "Movilidad", "Texto", listOf("Paso"), -1, "PUBLISHED"))
    }

    @Test fun `search filters titles and categories without exposing unpublished records`() {
        val items = listOfNotNull(
            ExerciseCatalogPolicy.parse("one", "Movilidad de hombros", "Tren superior", "Descripción", listOf("Paso"), 5, "PUBLISHED"),
            ExerciseCatalogPolicy.parse("two", "Marcha asistida", "Tren inferior", "Descripción", listOf("Paso"), 10, "PUBLISHED")
        )
        assertEquals(listOf("one"), ExerciseCatalogPolicy.filter(items, "hombros").map { it.id })
        assertEquals(listOf("two"), ExerciseCatalogPolicy.filter(items, "inferior").map { it.id })
        assertEquals(2, ExerciseCatalogPolicy.filter(items, " ").size)
    }
}
