package app.vidlark

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

// A short entrance each time "key" changes. The content itself is not rebuilt.
@Composable
fun Appear(key: Any?, slide: Float = 0f, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember(key) { Animatable(0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(200)) }
    Column(modifier.graphicsLayer {
        alpha = shown.value
        translationX = (1f - shown.value) * slide * size.width
    }, content = content)
}
