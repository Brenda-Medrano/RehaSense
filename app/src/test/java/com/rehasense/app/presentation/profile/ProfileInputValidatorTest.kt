package com.rehasense.app.presentation.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileInputValidatorTest {
    @Test fun `accepts a meaningful name`() {
        assertNull(ProfileInputValidator.name("  Ana Ruiz  "))
    }
    @Test fun `rejects blank and excessively long names`() {
        assertEquals("Escribe un nombre de 2 a 70 caracteres.", ProfileInputValidator.name("A"))
        assertEquals("Escribe un nombre de 2 a 70 caracteres.", ProfileInputValidator.name("x".repeat(71)))
    }
    @Test fun `accepts identifiers and rejects unsafe paths`() {
        assertNull(ProfileInputValidator.uid("fisioterapeuta_123"))
        assertEquals("Identificador de usuario no valido.", ProfileInputValidator.uid("../users/admin"))
    }
    @Test fun `rejects an invalid license number`() {
        assertNull(ProfileInputValidator.license("REG-12345"))
        assertEquals("Introduce un registro profesional de 3 a 60 caracteres.", ProfileInputValidator.license("x"))
    }
}
