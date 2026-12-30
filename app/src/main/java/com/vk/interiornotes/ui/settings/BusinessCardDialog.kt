package com.vk.interiornotes.ui.settings

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.util.BusinessCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Preview of the branded visiting card with Share (same share sheet as quotations) and Close. */
@Composable
fun BusinessCardDialog(onDismiss: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    val card by produceState<Bitmap?>(null) {
        value = withContext(Dispatchers.Default) { BusinessCard.render(container.prefs.branding) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Business card") },
        text = {
            Box(
                Modifier.fillMaxWidth().aspectRatio(BusinessCard.WIDTH.toFloat() / BusinessCard.HEIGHT)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = card
                if (bmp == null) CircularProgressIndicator()
                else Image(bmp.asImageBitmap(), "Business card", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
            }
        },
        confirmButton = {
            TextButton(
                enabled = card != null && !sharing,
                onClick = {
                    sharing = true
                    scope.launch {
                        val file = withContext(Dispatchers.IO) { runCatching { container.pdf.exportBusinessCard() }.getOrNull() }
                        sharing = false
                        if (file != null) container.pdf.share(file)
                        else Toast.makeText(context, "Couldn't create the business card", Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text(if (sharing) "Preparing…" else "Share") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
