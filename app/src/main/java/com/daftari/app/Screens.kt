package com.daftari.app

import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import android.net.Uri
import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import java.io.InputStream
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// ======================= عناصر مشتركة =======================

fun arrowAmount(minor: Long): String =
    (if (minor > 0) "↑ " else if (minor < 0) "↓ " else "") + formatAmount(abs(minor))

@Composable
fun ChoiceRow(
    options: List<Pair<Long, String>>,
    selected: Long,
    onSelect: (Long) -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = {
                    Text(
                        label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }
        trailing()
    }
}

@Composable
fun ThemeToggle() {
    val dark = isDarkMode()
    IconButton(onClick = { AppSettings.setTheme(if (dark) 1 else 2) }) {
        Text(if (dark) "☀️" else "🌙", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun Avatar(name: String) {
    Box(
        Modifier
            .size(42.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().take(1).uppercase(),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SummaryCell(label: String, amount: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            amount,
            color = color,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ======================= خلفية الشاشة =======================

/** صورة المستخدم إن وُجدت وأمكنت قراءتها، وإلا الخلفية الافتراضية. تُصغَّر لتجنب نفاد الذاكرة */
fun loadBackground(context: Context, uri: String): ImageBitmap? {
    fun decode(open: () -> InputStream?): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        open()?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
    }.getOrNull()

    val custom = if (uri.isBlank()) null
    else decode { context.contentResolver.openInputStream(Uri.parse(uri)) }
    return custom ?: decode { context.resources.openRawResource(R.drawable.yemeni_background) }
}

// ======================= كشف حساب العميل =======================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LedgerScreen(dao: LedgerDao, customerId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val currencyId by AppSettings.currencyId.collectAsState()
    val customer by remember(customerId) { dao.customerFlow(customerId) }
        .collectAsState(initial = null)
    val entries by remember(customerId, currencyId) { dao.statement(customerId, currencyId) }
        .collectAsState(initial = emptyList())

    var newType by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf<LedgerEntry?>(null) }
    var editing by remember { mutableStateOf<LedgerEntry?>(null) }
    var toDelete by remember { mutableStateOf<LedgerEntry?>(null) }
    var menu by remember { mutableStateOf(false) }
    var editCustomer by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }
    var confirmDeleteCustomer by remember { mutableStateOf(false) }
    var confirmArchiveCustomer by remember { mutableStateOf(false) }
    var shareDialog by remember { mutableStateOf(false) }
    var oldestFirst by rememberSaveable { mutableStateOf(false) }

    val carried = stringResource(R.string.carried_balance)
    val nameExists = stringResource(R.string.name_exists)
    val errorMsg = stringResource(R.string.error)

    val running = remember(entries) {
        entries.runningFold(0L) { acc, e -> acc + e.amount * e.type }.drop(1)
    }
    val balance = running.lastOrNull() ?: 0L

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            customer?.name.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val p = displayPhone(customer?.phone)
                        if (p.isNotEmpty()) Text(p, style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { shareDialog = true }) {
                        Icon(Icons.Default.Share, stringResource(R.string.share_statement))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (oldestFirst) R.string.show_newest_first
                                            else R.string.show_oldest_first
                                        )
                                    )
                                },
                                onClick = { menu = false; oldestFirst = !oldestFirst }
                            )
                            val phone = customer?.phone
                            if (!phone.isNullOrBlank()) DropdownMenuItem(
                                text = { Text(stringResource(R.string.call)) },
                                onClick = { menu = false; dial(context, phone) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.close_account)) },
                                onClick = { menu = false; confirmClose = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edit_customer)) },
                                onClick = { menu = false; editCustomer = true }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(if (customer?.archived == true) R.string.restore_customer else R.string.archive_customer))
                                },
                                onClick = { menu = false; confirmArchiveCustomer = true }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(R.string.delete_customer), color = debitColor())
                                },
                                onClick = { menu = false; confirmDeleteCustomer = true }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { newType = 1 },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = creditColor(),
                            contentColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Text("↑ " + stringResource(R.string.credit), fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { newType = -1 },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = debitColor(),
                            contentColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Text("↓ " + stringResource(R.string.debit), fontWeight = FontWeight.Bold) }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            // بطاقة الإجماليات
            item {
                val credit = entries.filter { it.type > 0 }.sumOf { it.amount }
                val debit = entries.filter { it.type < 0 }.sumOf { it.amount }
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Row(Modifier.padding(vertical = 12.dp, horizontal = 8.dp)) {
                        SummaryCell(
                            stringResource(R.string.total_credit), formatAmount(credit),
                            creditColor(), Modifier.weight(1f)
                        )
                        SummaryCell(
                            stringResource(R.string.total_debit), formatAmount(debit),
                            debitColor(), Modifier.weight(1f)
                        )
                        SummaryCell(
                            stringResource(R.string.net) + " " +
                                stringResource(if (balance >= 0) R.string.credit else R.string.debit),
                            arrowAmount(balance), balanceColor(balance), Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                ChoiceRow(
                    options = CURRENCY_IDS.map { it to currencyFlag(it) + " " + stringResource(currencyShortLabel(it)) },
                    selected = currencyId,
                    onSelect = { AppSettings.setCurrency(it) }
                )
            }

            if (entries.isEmpty()) item {
                Text(
                    stringResource(R.string.empty_entries),
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center
                )
            }

            val ordered = if (oldestFirst) entries else entries.asReversed()
            itemsIndexed(ordered, key = { _, e -> e.id }) { position, e ->
                // موضع العملية في الترتيب الزمني، لحساب الرصيد التراكمي
                val i = if (oldestFirst) position else entries.lastIndex - position
                ListItem(
                    modifier = Modifier.combinedClickable(
                        onClick = { selected = e },
                        onLongClick = { selected = e }
                    ),
                    headlineContent = {
                        Text(
                            e.note ?: "—",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (e.isClosing) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    supportingContent = {
                        Column {
                            Text(
                                formatDate(e.date) + "  •  " + stringResource(R.string.balance) +
                                    ": " + arrowAmount(running.getOrElse(i) { 0L })
                            )
                            val due = e.dueDate
                            if (due != null) Text(
                                stringResource(R.string.due_date) + ": " + formatDateTime(due),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    trailingContent = {
                        Text(
                            (if (e.type > 0) "↑ " else "↓ ") + formatAmount(e.amount),
                            color = if (e.type > 0) creditColor() else debitColor(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                )
                HorizontalDivider()
            }
        }
    }

    // ----- مشاركة الكشف -----
    if (shareDialog) {
        fun export(build: (Customer, List<LedgerEntry>) -> java.io.File) {
            shareDialog = false
            val c = customer ?: return
            val list = entries
            scope.launch {
                val file = runCatching {
                    withContext(Dispatchers.IO) { build(c, list) }
                }.getOrNull()
                if (file != null) StatementExport.share(context, file)
                else snackbar.showSnackbar(errorMsg)
            }
        }
        AlertDialog(
            onDismissRequest = { shareDialog = false },
            title = { Text(stringResource(R.string.share_statement)) },
            text = {
                Column {
                    @Composable
                    fun option(label: Int, onClick: () -> Unit) =
                        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(label))
                        }
                    option(R.string.share_whatsapp) {
                        shareDialog = false
                        customer?.let {
                            openWhatsApp(
                                context, it.phone,
                                buildStatementText(context, it, currencyId, entries)
                            )
                        }
                    }
                    option(R.string.export_pdf) {
                        export { c, list -> PdfExport.create(context, c, currencyId, list) }
                    }
                    option(R.string.export_word) {
                        export { c, list -> StatementExport.word(context, c, currencyId, list) }
                    }
                    option(R.string.export_image) {
                        export { c, list -> StatementExport.image(context, c, currencyId, list) }
                    }
                    option(R.string.export_text) {
                        export { c, list -> StatementExport.text(context, c, currencyId, list) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { shareDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // ----- خيارات العملية: تعديل أو حذف -----
    selected?.let { e ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(formatAmount(e.amount) + " • " + formatDate(e.date)) },
            text = {
                Column {
                    if (!e.attachmentUri.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW
                                ).apply {
                                    setDataAndType(
                                        android.net.Uri.parse(e.attachmentUri),
                                        "image/*"
                                    )
                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                try {
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "تعذر فتح الصورة",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("عرض المرفق") }
                    }
                    customer?.let { c ->
                        TextButton(
                            onClick = {
                                selected = null
                                scope.launch {
                                    val file = withContext(Dispatchers.IO) {
                                        StatementExport.receipt(context, c, e, currencyId)
                                    }
                                    StatementExport.share(context, file)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.payment_receipt)) }
                        if (e.dueDate != null) {
                            TextButton(
                                onClick = {
                                    selected = null
                                    val message = context.getString(
                                        R.string.manual_reminder_message,
                                        c.name,
                                        formatAmount(e.amount),
                                        currencyCode(e.currencyId),
                                        formatDateTime(e.dueDate)
                                    )
                                    openWhatsApp(context, c.phone, message)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(R.string.manual_reminder)) }
                        }
                    }
                    TextButton(
                        onClick = { editing = e; selected = null },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.edit)) }
                    TextButton(
                        onClick = { toDelete = e; selected = null },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.delete), color = debitColor()) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // ----- إضافة عملية -----
    newType?.let { t ->
        EntryDialog(
            currencyId = currencyId,
            initialType = t,
            onDismiss = { newType = null },
            onSave = { type, amount, date, due, note, attachmentUri ->
                newType = null
                scope.launch {
                    dao.insertEntry(
                        LedgerEntry(
                            customerId = customerId,
                            currencyId = currencyId,
                            amount = amount,
                            type = type,
                            date = date,
                            note = note,
                            dueDate = due,
                            attachmentUri = attachmentUri
                        )
                    )
                }
            }
        )
    }

    // ----- تعديل عملية -----
    editing?.let { e ->
        EntryDialog(
            currencyId = currencyId,
            isEdit = true,
            initialType = e.type,
            initialAmount = e.amount,
            initialDate = e.date,
            initialDueDate = e.dueDate,
            initialNote = e.note,
            initialAttachmentUri = e.attachmentUri,
            onDismiss = { editing = null },
            onSave = { type, amount, date, due, note, attachmentUri ->
                editing = null
                scope.launch {
                    dao.updateEntry(
                        e.copy(amount = amount, type = type, date = date, note = note, dueDate = due, attachmentUri = attachmentUri)
                    )
                }
            }
        )
    }

    // ----- حذف عملية -----
    toDelete?.let { e ->
        ConfirmDialog(
            message = stringResource(R.string.delete_confirm),
            onDismiss = { toDelete = null },
            onConfirm = {
                toDelete = null
                scope.launch { dao.deleteEntry(e) }
            }
        )
    }

    // ----- إقفال الحساب -----
    if (confirmClose) ConfirmDialog(
        message = stringResource(R.string.close_confirm),
        onDismiss = { confirmClose = false },
        onConfirm = {
            confirmClose = false
            scope.launch { dao.closeAccount(customerId, currencyId, carried) }
        }
    )

    // ----- تعديل العميل -----
    if (editCustomer) customer?.let { c ->
        CustomerDialog(
            initialName = c.name,
            initialPhone = c.phone,
            isEdit = true,
            onDismiss = { editCustomer = false },
            onSave = { name, phone ->
                scope.launch {
                    try {
                        dao.updateCustomer(c.copy(name = name, phone = phone))
                        editCustomer = false
                    } catch (ex: Exception) {
                        snackbar.showSnackbar(nameExists)
                    }
                }
            }
        )
    }

    // ----- أرشفة العميل أو استعادته دون حذف بياناته -----
    if (confirmArchiveCustomer) ConfirmDialog(
        message = stringResource(if (customer?.archived == true) R.string.restore_customer_confirm else R.string.archive_customer_confirm),
        onDismiss = { confirmArchiveCustomer = false },
        onConfirm = {
            confirmArchiveCustomer = false
            scope.launch {
                dao.setCustomerArchived(customerId, customer?.archived != true)
                onBack()
            }
        }
    )

    // ----- حذف العميل -----
    if (confirmDeleteCustomer) ConfirmDialog(
        message = stringResource(R.string.delete_customer_confirm),
        onDismiss = { confirmDeleteCustomer = false },
        onConfirm = {
            confirmDeleteCustomer = false
            scope.launch {
                dao.deleteCustomer(customerId)
                onBack()
            }
        }
    )
}

// ======================= شاشة القفل والسؤال السري =======================

@Composable
fun LockScreen(security: SecurityStore, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val biometricOn by AppSettings.biometric.collectAsState()
    val canBio = remember { canUseBiometric(context) }

    var recovering by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var failures by remember { mutableIntStateOf(0) }
    var blockedUntil by remember { mutableLongStateOf(0L) }
    var busy by remember { mutableStateOf(false) }

    val wrongPass = stringResource(R.string.wrong_password)
    val wrongAnswer = stringResource(R.string.wrong_answer)
    val wait = stringResource(R.string.too_many_attempts)
    val tooShort = stringResource(R.string.password_too_short)
    val mismatch = stringResource(R.string.passwords_mismatch)
    val unlockTitle = stringResource(R.string.unlock)
    val unlockSub = stringResource(R.string.unlock_subtitle)

    // منع لقطات الشاشة أثناء القفل
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // فتح نافذة البصمة تلقائياً
    LaunchedEffect(Unit) {
        if (biometricOn && canBio && activity != null) {
            showBiometric(activity, unlockTitle, unlockSub, onUnlocked)
        }
    }

    // بعد كل 5 محاولات خاطئة: انتظار 30 ثانية
    fun attempt(check: suspend () -> Boolean, wrongMsg: String) {
        if (busy) return
        if (SystemClock.elapsedRealtime() < blockedUntil) {
            error = wait
            return
        }
        busy = true
        scope.launch {
            val ok = check()
            busy = false
            if (ok) {
                onUnlocked()
            } else {
                failures++
                error = wrongMsg
                if (failures % 5 == 0) {
                    blockedUntil = SystemClock.elapsedRealtime() + 30_000
                    error = wait
                }
            }
        }
    }

    fun unlock() {
        if (busy || password.isEmpty()) return
        val enteredPassword = password
        attempt(
            check = {
                security.checkPassword(enteredPassword) ||
                    security.checkPassword(enteredPassword.toLatinDigits())
            },
            wrongMsg = wrongPass
        )
        password = ""
    }

    fun recover() {
        when {
            newPassword.length < 4 || !newPassword.all { it.isDigit() } -> error = tooShort
            newPassword != confirmPassword -> error = mismatch
            else -> attempt({ security.resetPassword(answer, newPassword) }, wrongAnswer)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(80.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Lock, null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        if (!recovering) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text(stringResource(R.string.password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { unlock() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { unlock() },
                enabled = password.isNotEmpty() && !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(stringResource(R.string.unlock)) }

            if (biometricOn && canBio && activity != null) OutlinedButton(
                onClick = { showBiometric(activity, unlockTitle, unlockSub, onUnlocked) },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(stringResource(R.string.use_biometric)) }

            TextButton(onClick = { recovering = true; error = null }) {
                Text(stringResource(R.string.forgot_password))
            }
            Text("تطبيق دفتري", style = MaterialTheme.typography.bodyMedium)
            Text("برمجة طارق البحراني", style = MaterialTheme.typography.bodySmall)
            Text("الإصدار ${appVersion(context)}", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                security.question.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it; error = null },
                label = { Text(stringResource(R.string.secret_answer)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newPassword,
                onValueChange = { newPassword = it.filter(Char::isDigit); error = null },
                label = { Text(stringResource(R.string.new_password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it.filter(Char::isDigit); error = null },
                label = { Text(stringResource(R.string.confirm_password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { recover() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { recover() },
                enabled = answer.isNotBlank() && newPassword.isNotEmpty() && !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(stringResource(R.string.save)) }
            TextButton(onClick = { recovering = false; error = null }) {
                Text(stringResource(R.string.back))
            }
        }

        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
    }
}
