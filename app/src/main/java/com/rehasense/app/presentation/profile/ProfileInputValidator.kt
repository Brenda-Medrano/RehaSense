package com.rehasense.app.presentation.profile

/** Pure form validation. Server authorization is enforced by Firestore rules. */
object ProfileInputValidator {
    fun name(raw: String): String? =
        if (raw.trim().length in 2..70) null else "Escribe un nombre de 2 a 70 caracteres."

    fun uid(raw: String): String? =
        if (raw.trim().matches(Regex("[A-Za-z0-9_-]{6,128}"))) null
        else "Identificador de usuario no valido."

    fun license(raw: String): String? =
        if (raw.trim().length in 3..60) null
        else "Introduce un registro profesional de 3 a 60 caracteres."
}
