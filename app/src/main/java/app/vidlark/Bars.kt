package app.vidlark

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
fun Capsule(tab: Int, select: (Int) -> Unit) {
    val x by animateDpAsState(if (tab == 0) 6.dp else 82.dp, label = "circle")
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp, top = 4.dp),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 164.dp, height = 56.dp).clip(CircleShape)
            .background(Color(0xFF2A2A2E))) {
            Box(Modifier.offset(x = x, y = 6.dp).padding(start = 16.dp).size(44.dp)
                .clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                for (i in 0..1) {
                    val tint = if (tab == i) Color(0xFF0D1B2A) else Color(0xFFCCCCCC)
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { select(i) },
                        contentAlignment = Alignment.Center) {
                        if (i == 0) Icon(if (tab == 0) Icons.Filled.Home else Icons.Outlined.Home,
                            "Home", tint = tint)
                        else Icon(painterResource(
                            if (tab == 1) R.drawable.ic_folder else R.drawable.ic_folder_line),
                            "Library", tint = tint)
                    }
                }
            }
        }
    }
}

@Composable
fun Skeleton() {
    val alpha by rememberInfiniteTransition(label = "s").animateFloat(
        0.08f, 0.2f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    val grey = Color.White.copy(alpha = alpha)
    @Composable
    fun block(m: Modifier) = Box(m.clip(RoundedCornerShape(6.dp)).background(grey))
    Column {
        repeat(6) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) {
                block(Modifier.size(140.dp, 79.dp))
                Column(Modifier.padding(start = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    block(Modifier.fillMaxWidth().height(14.dp))
                    block(Modifier.fillMaxWidth(0.7f).height(14.dp))
                    block(Modifier.fillMaxWidth(0.4f).height(10.dp))
                }
            }
        }
    }
}
