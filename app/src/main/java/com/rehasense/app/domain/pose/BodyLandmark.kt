package com.rehasense.app.domain.pose

enum class BodySide { LEFT, RIGHT, CENTER }

enum class BodyLandmark(val id: Int, val side: BodySide) {
    NOSE(0, BodySide.CENTER),
    LEFT_EYE_INNER(1, BodySide.LEFT),
    LEFT_EYE(2, BodySide.LEFT),
    LEFT_EYE_OUTER(3, BodySide.LEFT),
    RIGHT_EYE_INNER(4, BodySide.RIGHT),
    RIGHT_EYE(5, BodySide.RIGHT),
    RIGHT_EYE_OUTER(6, BodySide.RIGHT),
    LEFT_EAR(7, BodySide.LEFT),
    RIGHT_EAR(8, BodySide.RIGHT),
    LEFT_MOUTH(9, BodySide.LEFT),
    RIGHT_MOUTH(10, BodySide.RIGHT),
    LEFT_SHOULDER(11, BodySide.LEFT),
    RIGHT_SHOULDER(12, BodySide.RIGHT),
    LEFT_ELBOW(13, BodySide.LEFT),
    RIGHT_ELBOW(14, BodySide.RIGHT),
    LEFT_WRIST(15, BodySide.LEFT),
    RIGHT_WRIST(16, BodySide.RIGHT),
    LEFT_PINKY(17, BodySide.LEFT),
    RIGHT_PINKY(18, BodySide.RIGHT),
    LEFT_INDEX(19, BodySide.LEFT),
    RIGHT_INDEX(20, BodySide.RIGHT),
    LEFT_THUMB(21, BodySide.LEFT),
    RIGHT_THUMB(22, BodySide.RIGHT),
    LEFT_HIP(23, BodySide.LEFT),
    RIGHT_HIP(24, BodySide.RIGHT),
    LEFT_KNEE(25, BodySide.LEFT),
    RIGHT_KNEE(26, BodySide.RIGHT),
    LEFT_ANKLE(27, BodySide.LEFT),
    RIGHT_ANKLE(28, BodySide.RIGHT),
    LEFT_HEEL(29, BodySide.LEFT),
    RIGHT_HEEL(30, BodySide.RIGHT),
    LEFT_FOOT_INDEX(31, BodySide.LEFT),
    RIGHT_FOOT_INDEX(32, BodySide.RIGHT);

    companion object {
        private val byId = values().associateBy { it.id }
        fun fromId(id: Int): BodyLandmark? = byId[id]
        val lowerBody: Set<BodyLandmark> get() = setOf(LEFT_HIP, RIGHT_HIP, LEFT_KNEE, RIGHT_KNEE, LEFT_ANKLE, RIGHT_ANKLE)
    }
}
