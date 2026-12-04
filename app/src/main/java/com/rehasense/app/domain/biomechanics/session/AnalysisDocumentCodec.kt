package com.rehasense.app.domain.biomechanics.session

/** Layout v2 of the aggregate (logical summary schema v1 or v2). Pure Kotlin, no SDK dependency. */
internal object AnalysisDocumentCodec {
    val partIds = listOf("HIP", "KNEE", "ANKLE")
    data class Encoded(val header: Map<String, Any?>, val parts: Map<String, Map<String, Any?>>)

    fun encode(fields: Map<String, Any?>, analysisId: String): Encoded {
        require(AnalysisStoragePolicy.validPayload(fields, analysisId)) { "Análisis incompatible" }
        val joints = fields.getValue("joints") as Map<*, *>
        val bilateral = fields.getValue("bilateral") as Map<*, *>
        return Encoded(fields - setOf("joints", "bilateral"), partIds.associateWith { id ->
            mapOf("joints" to mapOf("LEFT_$id" to joints["LEFT_$id"], "RIGHT_$id" to joints["RIGHT_$id"]),
                "bilateral" to mapOf(id to bilateral[id]))
        })
    }

    /** Reject incomplete, incompatible or unexpected fields before exposing an aggregate to the UI. */
    fun decode(header: Map<*, *>, parts: Map<String, Map<*, *>>, analysisId: String): Map<String, Any?>? {
        if (header.keys.any { it !is String } || "joints" in header || "bilateral" in header ||
            parts.keys != partIds.toSet()) return null
        val joints = mutableMapOf<String, Any?>()
        val bilateral = mutableMapOf<String, Any?>()
        for (id in partIds) {
            val entry = parts.getValue(id)
            if (entry.keys != setOf("joints", "bilateral")) return null
            val j = entry["joints"] as? Map<*, *> ?: return null
            val b = entry["bilateral"] as? Map<*, *> ?: return null
            if (j.keys != setOf("LEFT_$id", "RIGHT_$id") || b.keys != setOf(id)) return null
            joints["LEFT_$id"] = j["LEFT_$id"]
            joints["RIGHT_$id"] = j["RIGHT_$id"]
            bilateral[id] = b[id]
        }
        val full = header.entries.associate { (k, v) -> k as String to v } +
            mapOf("joints" to joints, "bilateral" to bilateral)
        return full.takeIf { AnalysisStoragePolicy.validPayload(it, analysisId) }
    }
}
