package app.vidlark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

class Action(val title: String, val detail: String, val icon: ImageVector, val run: () -> Unit)

// A menu that grows out of its button into a dark rounded card.
@Composable
fun MorphMenu(open: Boolean, close: () -> Unit, actions: List<Action>) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (!state.currentState && !state.targetState) return
    Popup(alignment = Alignment.TopEnd, onDismissRequest = close,
        properties = PopupProperties(focusable = true)) {
        val corner = TransformOrigin(1f, 0f)
        AnimatedVisibility(state,
            enter = scaleIn(spring(dampingRatio = 0.75f, stiffness = 500f), 0.15f, corner) + fadeIn(),
            exit = scaleOut(targetScale = 0.15f, transformOrigin = corner) + fadeOut()) {
            Surface(Modifier.padding(8.dp).width(270.dp), shape = RoundedCornerShape(28.dp),
                color = Color.Black, contentColor = Color.White, shadowElevation = 8.dp) {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp)) {
                    actions.forEach { action ->
                        Row(Modifier.fillMaxWidth().clickable { action.run() }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(38.dp).background(Color.White, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Icon(action.icon, null, Modifier.size(20.dp), tint = Color.Black)
                            }
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(action.title, style = MaterialTheme.typography.titleSmall)
                                if (action.detail.isNotEmpty()) Text(action.detail, color = Color.Gray,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
