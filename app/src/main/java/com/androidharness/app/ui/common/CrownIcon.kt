package com.androidharness.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * A small gold crown marking the leader of a bot group, so the leader stands
 * out from the other bots everywhere they appear. Drawn directly so it reads
 * at any size and stays the same gold in light and dark themes.
 */
@Composable
fun CrownIcon(modifier: Modifier = Modifier, contentDescription: String? = null) {
    val described = if (contentDescription == null) modifier
        else modifier.semantics { this.contentDescription = contentDescription }
    Canvas(described) {
        val gold = Color(0xFFF2B33D)
        val w = size.width
        val h = size.height
        val body = Path().apply {
            moveTo(w * 0.06f, h * 0.78f)
            lineTo(w * 0.13f, h * 0.34f)
            lineTo(w * 0.35f, h * 0.55f)
            lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.65f, h * 0.55f)
            lineTo(w * 0.87f, h * 0.34f)
            lineTo(w * 0.94f, h * 0.78f)
            close()
        }
        drawPath(body, gold)
        drawRect(gold, topLeft = Offset(w * 0.06f, h * 0.84f), size = Size(w * 0.88f, h * 0.10f))
        for ((x, y) in listOf(0.13f to 0.30f, 0.50f to 0.12f, 0.87f to 0.30f)) {
            drawCircle(gold, radius = w * 0.055f, center = Offset(w * x, h * y))
        }
    }
}
