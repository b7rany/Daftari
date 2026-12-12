package com.daftari.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

fun isValidName(name: String) = name.trim().length >= 2

fun isValidPhone(phone: String) = phone.toLatinDigits().count { it in '0'..'9' } >= 9

@Composable
private fun Field(
    value: String,
    label: Int,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (keyboard == KeyboardType.NumberPassword)
            PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth()
    )
}

/** شاشة الاشتراك عند أول تشغيل. من لديه كلمة سر سابقة يُدخل الاسم والهاتف فقط */
@Composable
fun RegisterScreen(security: SecurityStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val needPassword = remember { !security.isSet }

    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var question by rememberSaveable { mutableStateOf("") }
    var answer by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun submit() {
        error = when {
            !isValidName(name) -> R.string.enter_name
            !isValidPhone(phone) -> R.string.enter_phone
            needPassword && password.length < 4 -> R.string.password_too_short
            needPassword && password != confirm -> R.string.passwords_mismatch
            needPassword && (question.isBlank() || answer.isBlank()) -> R.string.enter_recovery
            else -> null
        }
        if (error != null || busy) return
        busy = true
        scope.launch {
            if (needPassword) {
                security.setup(password, question.trim(), answer.trim())
                Session.unlocked = true
                AppSettings.setLockEnabled(true)
            }
            AppSettings.setProfile(name.trim(), phone.toLatinDigits().trim())
            scheduleDriveSyncOnChange(context)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.register_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Field(name, R.string.your_name) { name = it; error = null }
        Field(phone, R.string.your_phone, KeyboardType.Phone) { phone = it; error = null }
        if (needPassword) {
            // أرقام فقط، وتُحوَّل الأرقام العربية إلى لاتينية
            fun digits(s: String) = s.toLatinDigits().filter { it in '0'..'9' }
            Field(password, R.string.password_digits, KeyboardType.NumberPassword) {
                password = digits(it); error = null
            }
            Field(confirm, R.string.confirm_password, KeyboardType.NumberPassword) {
                confirm = digits(it); error = null
            }
            Text(stringResource(R.string.recovery_hint), style = MaterialTheme.typography.bodySmall)
            QuestionPicker(question) { question = it; error = null }
            Field(answer, R.string.secret_answer) { answer = it; error = null }
        }
        error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { submit() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) { Text(stringResource(R.string.register)) }
    }
}

/** اختيار السؤال السري من قائمة جاهزة */
@Composable
fun QuestionPicker(question: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(question.ifBlank { stringResource(R.string.choose_question) } + "  ▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            stringArrayResource(R.array.secret_questions).forEach { item ->
                DropdownMenuItem(text = { Text(item) }, onClick = { onPick(item); expanded = false })
            }
        }
    }
}

@Composable
fun ProfileDialog(onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(AppSettings.userName.value) }
    var phone by rememberSaveable { mutableStateOf(AppSettings.userPhone.value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.account)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, R.string.your_name) { name = it }
                Field(phone, R.string.your_phone, KeyboardType.Phone) { phone = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValidName(name) && isValidPhone(phone),
                onClick = {
                    AppSettings.setProfile(name.trim(), phone.toLatinDigits().trim())
                    onDismiss()
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
