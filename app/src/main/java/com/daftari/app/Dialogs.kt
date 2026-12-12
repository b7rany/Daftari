package com.daftari.app

import androidx.compose.runtime.remember
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.TimeZone

// ======================= الألوان =======================

private val CreditGreen = Color(0xFF2E7D32)
private val DebitRed = Color(0xFFC62828)

// ======================= جهات الاتصال =======================

/** يقرأ الاسم والرقم من جهة الاتصال المختارة (لا يحتاج صلاحية READ_CONTACTS) */
private fun readPickedContact(context: Context, uri: Uri): Pair<String, String>? = try {
    context.contentResolver.query(
        uri,
        arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        ),
        null, null, null
    )?.use { c ->
        if (c.moveToFirst()) c.getString(0).orEmpty() to c.getString(1).orEmpty() else null
    }
} catch (e: Exception) {
    null
}

// ======================= نافذة العميل =======================

/**
 * إضافة أو تعديل عميل.
 * onSave(الاسم, الهاتف بعد التوحيد أو null)
 */
@Composable
fun CustomerDialog(
    initialName: String = "",
    initialPhone: String? = null,
    isEdit: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String?) -> Unit
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(initialName) }
    var phone by rememberSaveable { mutableStateOf(initialPhone.orEmpty()) }
    var nameError by rememberSaveable { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            readPickedContact(context, uri)?.let { (n, p) ->
                if (name.isBlank() && n.isNotBlank()) name = n
                if (p.isNotBlank()) phone = p.toLatinDigits()
                nameError = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (isEdit) R.string.edit_customer else R.string.add_customer))
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = false },
                    label = { Text(stringResource(R.string.customer_name)) },
                    singleLine = true,
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text(stringResource(R.string.error_name_required)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.phone)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Intent.ACTION_PICK,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                        )
                        try {
                            picker.launch(intent)
                        } catch (e: ActivityNotFoundException) {
                            // لا يوجد تطبيق جهات اتصال
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.pick_contact))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                if (n.isEmpty()) {
                    nameError = true
                } else {
                    val p = normalizePhone(phone).ifBlank { null }
                    onSave(n, p)
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// ======================= نافذة العملية =======================

/**
 * إضافة أو تعديل عملية.
 * type: 1 = له ، -1 = عليه
 * onSave(النوع, المبلغ بالهللة, التاريخ, موعد السداد أو null, الملاحظة أو null)
 * onDelete: يظهر زر الحذف عند التعديل فقط إذا مُرّر
 */
@Composable
fun EntryDialog(
    currencyId: Long,
    isEdit: Boolean = false,
    initialType: Int = -1,
    initialAmount: Long? = null,
    initialDate: Long = System.currentTimeMillis(),
    initialDueDate: Long? = null,
    initialNote: String? = null,
    initialAttachmentUri: String? = null,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (type: Int, amount: Long, date: Long, dueDate: Long?, note: String?, attachmentUri: String?) -> Unit
) {
    var type by rememberSaveable { mutableStateOf(if (initialType > 0) 1 else -1) }
    var amountText by rememberSaveable {
        mutableStateOf(initialAmount?.let { amountToInput(it) }.orEmpty())
    }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var dueDate by rememberSaveable { mutableStateOf(initialDueDate) }
    var note by rememberSaveable { mutableStateOf(initialNote.orEmpty()) }
    var amountError by rememberSaveable { mutableStateOf(false) }
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickDue by rememberSaveable { mutableStateOf(false) }
    var pendingDue by rememberSaveable { mutableStateOf<Long?>(null) }

    var attachmentUri by rememberSaveable {
        mutableStateOf(initialAttachmentUri)
    }
    val context = LocalContext.current
    val attachmentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            attachmentUri = uri.toString()
        }
    }


    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isEdit) R.string.edit_entry else R.string.add_entry)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // له / عليه
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TypeButton(
                        text = stringResource(R.string.credit),
                        selected = type == 1,
                        color = CreditGreen,
                        modifier = Modifier.weight(1f)
                    ) { type = 1 }
                    TypeButton(
                        text = stringResource(R.string.debit),
                        selected = type == -1,
                        color = DebitRed,
                        modifier = Modifier.weight(1f)
                    ) { type = -1 }
                }

                // المبلغ
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; amountError = false },
                    label = { Text(stringResource(R.string.amount)) },
                    suffix = { Text(currencyCode(currencyId)) },
                    singleLine = true,
                    isError = amountError,
                    supportingText = if (amountError) {
                        { Text(stringResource(R.string.error_invalid_amount)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                // التاريخ
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.date) + ": " + formatDate(date))
                }

                // موعد السداد
                Row(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { pickDue = true }, modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.due_date) + ": " +
                                (dueDate?.let { formatDateTime(it) } ?: stringResource(R.string.no_due_date))
                        )
                    }
                    if (dueDate != null) {
                        Spacer(Modifier.width(4.dp))
                        TextButton(onClick = { dueDate = null }) {
                            Text(stringResource(R.string.clear))
                        }
                    }
                }

                dueDate?.let { due ->
                    if (due <= System.currentTimeMillis()) {
                        Text(stringResource(R.string.due_passed), color = DebitRed)
                    } else if (!DueAlarms.canBeExact(context)) {
                        TextButton(onClick = { DueAlarms.openExactSettings(context) }) {
                            Text(stringResource(R.string.allow_exact_alarm))
                        }
                    }
                }

                OutlinedButton(
                    onClick = { attachmentPicker.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (attachmentUri == null) "إرفاق صورة" else "تم اختيار صورة")
                }
                if (attachmentUri != null) {
                    TextButton(onClick = { attachmentUri = null }) {
                        Text("إزالة المرفق")
                    }
                }

                // الملاحظة
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.note)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = parseAmount(amountText)
                if (minor == null) {
                    amountError = true
                } else {
                    onSave(type, minor, date, dueDate, note.trim().ifBlank { null }, attachmentUri)
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (isEdit && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.delete), color = DebitRed)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )

    if (pickDate) {
        DatePickDialog(
            initial = date,
            onDismiss = { pickDate = false },
            onPick = { date = it }
        )
    }
    if (pickDue) {
        DatePickDialog(
            initial = dueDate ?: System.currentTimeMillis(),
            onDismiss = { pickDue = false },
            onPick = { pendingDue = it }
        )
    }
    pendingDue?.let { day ->
        TimePickDialog(
            initial = dueDate ?: System.currentTimeMillis(),
            onDismiss = { pendingDue = null }
        ) { hour, minute ->
            dueDate = Calendar.getInstance().apply {
                timeInMillis = day
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            pendingDue = null
        }
    }
}

@Composable
private fun TypeButton(
    text: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    if (selected) {
        Button(
            onClick = onClick,
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
            modifier = modifier
        ) { Text(text) }
    } else {
        OutlinedButton(
            onClick = onClick,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
            modifier = modifier
        ) { Text(text) }
    }
}

// ======================= اختيار التاريخ =======================

/** منتقي التاريخ يعمل بتوقيت UTC، فنحوّل اليوم المحلي إليه ثم نعيده مع الحفاظ على الساعة */
private fun localDayToUtc(millis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = millis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun utcDayToLocal(utc: Long, keepTimeOf: Long): Long {
    val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
    return Calendar.getInstance().apply {
        timeInMillis = keepTimeOf
        set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(
    initial: Long,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit
) {
    val state = rememberDatePickerState(initialSelectedDateMillis = localDayToUtc(initial))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(utcDayToLocal(it, initial)) }
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickDialog(initial: Long, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val start = remember { Calendar.getInstance().apply { timeInMillis = initial } }
    val state = rememberTimePickerState(
        initialHour = start.get(Calendar.HOUR_OF_DAY),
        initialMinute = start.get(Calendar.MINUTE),
        is24Hour = false
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alarm_time)) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour, state.minute) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

// ======================= نافذة التأكيد =======================

/** تأكيد عام: حذف عميل، حذف عملية، استعادة نسخة احتياطية... */
@Composable
fun ConfirmDialog(
    title: String = "",
    message: String,
    confirmText: String = stringResource(R.string.ok),
    destructive: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { if (title.isNotBlank()) Text(title) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirmText, color = if (destructive) DebitRed else Color.Unspecified)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** نافذة معلومة بزر واحد */
@Composable
fun InfoDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) }
        }
    )
}
