package com.example.app_clisa.ui.products

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ProductNoveltyStar(size: Dp, modifier: Modifier = Modifier) {
    Canvas(Modifier.size(size).then(modifier).semantics { contentDescription = "Novedad pendiente" }) {
        val radius = this.size.minDimension / 2f
        val inner = radius * .46f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) radius else inner
            val angle = -PI / 2 + i * PI / 5
            val point = Offset(center.x + (cos(angle) * r).toFloat(), center.y + (sin(angle) * r).toFloat())
            if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        path.close()
        drawPath(path, Color(0xFF35B8FF))
    }
}
