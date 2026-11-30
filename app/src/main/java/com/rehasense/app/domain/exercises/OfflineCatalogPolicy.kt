package com.rehasense.app.domain.exercises

/** A cache is never proof of current role, consent, publication or a server commit. */
object OfflineCatalogPolicy {
    /** Only a previously server-confirmed account in this process may see the non-clinical copy. */
    fun canUseCached(
        currentUid: String?,
        serverConfirmedUid: String?,
        fromCache: Boolean,
        hasPendingWrites: Boolean
    ): Boolean = !currentUid.isNullOrBlank() &&
        currentUid == serverConfirmedUid && fromCache && !hasPendingWrites
}
