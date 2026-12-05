package com.samsung.health.mysteps.presentation.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.samsung.health.mysteps.R
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun ThinkingCorgi(motion: Boolean = ValueAnimator.areAnimatorsEnabled()) {
    val progress = if (motion) {
        val cycle = rememberInfiniteTransition(label = "생각하는 웰코")
        cycle.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "고개 움직임")
    } else remember { mutableFloatStateOf(0f) }
    Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.corgi_face), null, Modifier.size(40.dp).graphicsLayer {
            val wave = sin(progress.value * 2 * PI).toFloat()
            rotationZ = 9 * wave
            translationY = -kotlin.math.abs(wave) * 2.dp.toPx()
        })
        Text("웰코가 생각 중이에요", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(3) { index ->
                Box(Modifier.size(4.dp).graphicsLayer {
                    val lift = if (motion) sin((progress.value - index * .12) * 2 * PI).toFloat().coerceAtLeast(0f) else 0f
                    translationY = -lift * 3.dp.toPx()
                    alpha = .55f + .45f * lift
                }.background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    }
}
