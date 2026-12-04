package com.rehasense.app.domain.biomechanics.model

/** Structural exercise metadata only. Phase thresholds and clinical goals are not set here. */
class ExerciseDefinition(
    val id: String,
    val name: String,
    val primaryJoint: JointType,
    requiredJoints: Set<JointType>,
    val primaryConvention: AngleConvention
) {
    val requiredJoints: Set<JointType> = requiredJoints.toSet()

    init {
        require(id.isNotBlank()) { "Exercise id must not be blank" }
        require(name.isNotBlank()) { "Exercise name must not be blank" }
        require(primaryJoint in this.requiredJoints) { "Primary joint must be required" }
        require(primaryConvention.supports(primaryJoint)) { "Unsupported primary convention" }
    }
}
