package com.quillandcell.portableden.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.quillandcell.portableden.data.ReviewPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Shows the one-time Play review card on the home or library screen when it's due. Never in a game. */
@Composable
fun ReviewPromptEffect() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        val due = withContext(Dispatchers.IO) { ReviewPrompt.shouldAsk(ctx) }
        if (!due) return@LaunchedEffect
        delay(1500)   // let the screen settle first
        ctx.findActivity()?.let { ReviewPrompt.launch(it) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
