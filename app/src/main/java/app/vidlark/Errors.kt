package app.vidlark

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class Problem(val text: String, val retry: Boolean = true)

fun problem(error: String): Problem {
    fun has(vararg words: String) = words.any { error.contains(it, ignoreCase = true) }
    return when {
        has("PaidContent", "MusicPremium", "members-only", "members only") ->
            Problem("This is a paid video. Vidlark can't play it", false)
        has("SignInConfirmNotBot", "ReCaptcha") ->
            Problem("YouTube blocked your network. Try a VPN or another network")
        has("UnknownHost", "ConnectException", "SocketTimeout", "SocketException", "NETWORK_CONNECTION") ->
            Problem("Check your connection")
        has("BAD_HTTP_STATUS") -> Problem("YouTube refused the stream")
        has("ContentNotAvailable", "AgeRestricted", "PrivateContent", "GeographicRestriction") ->
            Problem("This video isn't available", false)
        else -> Problem("Something went wrong")
    }
}

@Composable
fun ErrorBox(error: String, title: String, modifier: Modifier, retry: () -> Unit) {
    val found = problem(error)
    var details by remember { mutableStateOf(false) }
    Column(modifier, Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(found.text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (found.retry) Button(retry) { Text("Retry") }
            TextButton({ details = true }) { Text("Details") }
        }
    }
    if (details) {
        val report = "$error\nVidlark ${BuildConfig.VERSION_NAME}\nExtractor ${BuildConfig.EXTRACTOR}"
        val clipboard = LocalClipboardManager.current
        AlertDialog({ details = false },
            confirmButton = { TextButton({ clipboard.setText(AnnotatedString(report)) }) { Text("Copy") } },
            dismissButton = { TextButton({ details = false }) { Text("Close") } },
            title = { Text("Error details") },
            text = { SelectionContainer { Text(report.take(600)) } })
    }
}
