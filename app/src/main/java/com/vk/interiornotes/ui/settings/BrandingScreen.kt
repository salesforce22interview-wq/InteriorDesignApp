package com.vk.interiornotes.ui.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.ui.common.EmailField
import com.vk.interiornotes.util.Branding
import com.vk.interiornotes.util.DEFAULT_AI_MODEL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The designer's own business details; printed as a letterhead on every PDF and shared image. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrandingScreen(onBack: () -> Unit) {
    val container = appContainer()
    val prefs = container.prefs
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = remember { prefs.branding }
    var studio by remember { mutableStateOf(initial.studioName) }
    var designer by remember { mutableStateOf(initial.designerName) }
    var phone by remember { mutableStateOf(initial.phone) }
    var email by remember { mutableStateOf(initial.email) }
    var website by remember { mutableStateOf(initial.website) }
    var address by remember { mutableStateOf(initial.address) }
    var aiKey by remember { mutableStateOf(prefs.aiKey) }
    var aiModel by remember { mutableStateOf(prefs.aiModel) }
    var grokKey by remember { mutableStateOf(prefs.grokKey) }
    var logoVersion by remember { mutableIntStateOf(0) }
    val logo by produceState<Bitmap?>(null, logoVersion) {
        value = withContext(Dispatchers.IO) {
            prefs.logoFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        }
    }

    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { container.photos.importLogo(uri, prefs.logoFile) }
            if (ok) logoVersion++ else Toast.makeText(context, "Couldn't read that image", Toast.LENGTH_SHORT).show()
        }
    }

    val studioErr = com.vk.interiornotes.util.Validators.optionalName(studio, "Studio name")
    val designerErr = com.vk.interiornotes.util.Validators.optionalName(designer, "Designer name")
    val phoneErr = com.vk.interiornotes.util.Validators.phone(phone)
    val emailErr = com.vk.interiornotes.util.Validators.email(email)
    val websiteErr = com.vk.interiornotes.util.Validators.website(website)
    val canSave = studioErr == null && designerErr == null && phoneErr == null && emailErr == null && websiteErr == null

    fun save() {
        if (!canSave) {
            Toast.makeText(context, studioErr ?: designerErr ?: phoneErr ?: emailErr ?: websiteErr ?: "Fix invalid fields", Toast.LENGTH_SHORT).show()
            return
        }
        prefs.branding = Branding(
            studioName = studio.trim(), designerName = designer.trim(), phone = phone.trim(),
            email = email.trim(), address = address.trim(), website = website.trim(),
        )
        prefs.aiKey = aiKey
        prefs.aiModel = aiModel
        prefs.grokKey = grokKey
        Toast.makeText(context, "Business details saved", Toast.LENGTH_SHORT).show()
        onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My business") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { TextButton(onClick = ::save) { Text("Save") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "These details appear as your letterhead on every PDF and shared sketch image.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(96.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .background(Color.White, RoundedCornerShape(12.dp))
                        .clickable { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = logo
                    if (bmp != null) Image(bmp.asImageBitmap(), "Logo", Modifier.padding(8.dp).fillMaxSize(), contentScale = ContentScale.Fit)
                    else Icon(Icons.Default.AddPhotoAlternate, "Add logo", tint = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text("Logo", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(if (logo == null) "Choose image" else "Change")
                    }
                    if (logo != null) TextButton(onClick = { prefs.logoFile.delete(); logoVersion++ }) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            OutlinedTextField(studio, { studio = it }, label = { Text("Studio / company name") },
                placeholder = { Text("Elegant Interiors") }, singleLine = true, keyboardOptions = words,
                isError = studioErr != null, supportingText = studioErr?.let { e -> { Text(e) } },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(designer, { designer = it }, label = { Text("Designer name") }, singleLine = true,
                isError = designerErr != null, supportingText = designerErr?.let { e -> { Text(e) } },
                keyboardOptions = words, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true,
                isError = phoneErr != null, supportingText = phoneErr?.let { e -> { Text(e) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            EmailField(email, { email = it }, errorText = emailErr, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(website, { website = it }, label = { Text("Website / Instagram (optional)") }, singleLine = true,
                isError = websiteErr != null, supportingText = websiteErr?.let { e -> { Text(e) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(address, { address = it }, label = { Text("Office address") }, minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())

            Text("AI design assistant", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            Text(
                "Optional. With a free Gemini API key (aistudio.google.com → Get API key) the 3D designer understands " +
                    "any phrasing, including Hindi or Telugu. Without it, simple voice commands still work offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(aiKey, { aiKey = it.trim() }, label = { Text("Gemini API key") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(aiModel, { aiModel = it.trim() }, label = { Text("Model") }, singleLine = true,
                supportingText = { Text("Leave as $DEFAULT_AI_MODEL unless Google tells you otherwise") }, modifier = Modifier.fillMaxWidth())
            var testing by remember { mutableStateOf(false) }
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

            Text(
                "Backup: a Grok API key (console.x.ai, paid per use, a few paise per photo) is used whenever Gemini " +
                    "is busy, out of free requests or not set up. Without either key the app works offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            OutlinedTextField(grokKey, { grokKey = it.trim() }, label = { Text("Grok API key (backup)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            var testingGrok by remember { mutableStateOf(false) }
            OutlinedButton(
                enabled = !testingGrok && grokKey.isNotBlank(),
                onClick = {
                    testingGrok = true
                    prefs.grokKey = grokKey
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { container.grok.test() } }
                        testingGrok = false
                        Toast.makeText(
                            context,
                            r.fold({ "Grok connected ✓ (${com.vk.interiornotes.util.GrokClient.MODEL})" }, { "Grok not working: ${it.message}" }),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                },
            ) { Text(if (testingGrok) "Testing…" else "Test Grok connection") }
        }
    }
}
