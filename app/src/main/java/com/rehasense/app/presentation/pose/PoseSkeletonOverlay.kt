package com.rehasense.app.presentation.pose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.rehasense.app.data.camera.PreviewPoseFrame
import com.rehasense.app.domain.pose.BodyLandmark
import com.rehasense.app.domain.pose.BodySide
import com.rehasense.app.domain.pose.PoseFrame
import kotlin.math.roundToInt

private fun sideColor(side: BodySide): Color = when (side) {
    BodySide.LEFT -> Color(0xFF34D399)
    BodySide.RIGHT -> Color(0xFF38BDF8)
    BodySide.CENTER -> Color(0xFFFBBF24)
}

@Composable
internal fun PoseSkeletonOverlay(pose: PoseFrame?, projected: PreviewPoseFrame?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val data = SkeletonRenderPolicy.build(pose, projected, size.width.roundToInt(), size.height.roundToInt())
        clipRect {
            data.edges.forEach { (first, second) ->
                val a = data.points.getValue(first)
                val b = data.points.getValue(second)
                val color = if (first.side == second.side) sideColor(first.side) else sideColor(BodySide.CENTER)
                val start = Offset(a.x, a.y)
                val end = Offset(b.x, b.y)
                drawLine(Color.Black.copy(alpha = .65f), start, end, 5.dp.toPx(), StrokeCap.Round)
                drawLine(color, start, end, 3.dp.toPx(), StrokeCap.Round)
            }
            data.points.values.forEach { point ->
                val center = Offset(point.x, point.y)
                val radius = if (point.body in BodyLandmark.lowerBody) 5.dp.toPx() else 3.dp.toPx()
                drawCircle(Color.White, radius + 1.dp.toPx(), center)
                drawCircle(sideColor(point.body.side), radius, center)
            }
        }
    }
}
