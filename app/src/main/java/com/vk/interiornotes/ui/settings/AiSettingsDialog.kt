package com.vk.interiornotes.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.util.DEFAULT_AI_MODEL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Gemini key and model used by the 3D design assistant, floor-plan reading and auto-sketch. */
@Composable
fun AiSettingsDialog(onDismiss: () -> Unit) {
    val container = appContainer()
    val prefs = container.prefs
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var aiKey by remember { mutableStateOf(prefs.aiKey) }
    var aiModel by remember { mutableStateOf(prefs.aiModel) }
    var testing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI design assistant") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Optional. With a free Gemini API key (aistudio.google.com → Get API key) the 3D designer understands " +
                        "any phrasing, including Hindi or Telugu. Without it, simple voice commands still work offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    aiKey, { aiKey = it }, label = { Text("Gemini API key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    aiModel, { aiModel = it }, label = { Text("Model") }, singleLine = true,
                    supportingText = { Text("Leave as $DEFAULT_AI_MODEL unless Google tells you otherwise") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !testing && aiKey.isNotBlank(),
                    onClick = {
                        testing = true
                        prefs.aiKey = aiKey
                        prefs.aiModel = aiModel
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { runCatching { container.gemini.test() } }
                            testing = false
                            Toast.makeText(
                                context,
                                r.fold({ "AI connected ✓ (${prefs.aiModel})" }, { "AI not working: ${it.message}" }),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                ) { Text(if (testing) "Testing…" else "Test AI connection") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.aiKey = aiKey
                prefs.aiModel = aiModel
                Toast.makeText(context, "AI settings saved", Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
