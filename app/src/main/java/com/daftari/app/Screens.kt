package com.daftari.app

import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import android.net.Uri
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
    onSelect: (Long) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label, maxLines = 1) }
            )
        }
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

// ======================= الشاشة الرئيسية =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(dao: LedgerDao, onOpenCustomer: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val currencyId by AppSettings.currencyId.collectAsState()
    val hideBalances by AppSettings.hideBalances.collectAsState()
    val customerSort by AppSettings.customerSort.collectAsState()
    val backgroundUri by AppSettings.backgroundUri.collectAsState()
    val backgroundBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null, backgroundUri
    ) {
        value = if (backgroundUri.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(backgroundUri))
                    ?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }


    val lastBackup by AppSettings.lastBackup.collectAsState()
    val lastSync by AppSettings.lastSync.collectAsState()
    val customers by remember(currencyId) { dao.customersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    val nameExists = stringResource(R.string.name_exists)

    val q = query.trim().toLatinDigits()
    val qDigits = q.filter { it in '0'..'9' }.trimStart('0')
    val sortedCustomers = when (customerSort) {
        1 -> customers.sortedByDescending { it.lastDate ?: 0L }
        2 -> customers.sortedByDescending { kotlin.math.abs(it.balance) }
        else -> customers.sortedBy { it.name.lowercase() }
    }
    val shown = if (q.isEmpty()) sortedCustomers else sortedCustomers.filter { c ->
        c.name.contains(q, ignoreCase = true) ||
            (qDigits.isNotEmpty() && c.phone.orEmpty().contains(qDigits))
    }
    val totalCredit = customers.filter { it.balance > 0 }.sumOf { it.balance }
    val totalDebit = -customers.filter { it.balance < 0 }.sumOf { it.balance }
    val net = totalCredit - totalDebit
    val overdue = customers.isNotEmpty() &&
        System.currentTimeMillis() - maxOf(lastBackup, lastSync) > 7L * 24 * 60 * 60 * 1000

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    ThemeToggle()
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings))
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(R.string.add_customer)) }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            backgroundBitmap?.let { bitmap ->
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.20f
                )
            }
            LazyColumn(
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 96.dp
            )
        ) {
            // بطاقة الملخص
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(Modifier.padding(vertical = 16.dp, horizontal = 8.dp)) {
                        SummaryCell(
                            stringResource(R.string.total_credit), if (hideBalances) "••••••" else formatAmount(totalCredit),
                            creditColor(), Modifier.weight(1f)
                        )
                        SummaryCell(
                            stringResource(R.string.total_debit), if (hideBalances) "••••••" else formatAmount(totalDebit),
                            debitColor(), Modifier.weight(1f)
                        )
                        SummaryCell(
                            stringResource(R.string.net), if (hideBalances) "••••••" else arrowAmount(net),
                            balanceColor(net), Modifier.weight(1f)
                        )
                    }
                }
            }

            // العملات
            item {
                ChoiceRow(
                    options = CURRENCY_IDS.map { it to stringResource(currencyLabel(it)) },
                    selected = currencyId,
                    onSelect = { AppSettings.setCurrency(it) }
                )
            }

            // تذكير النسخ الاحتياطي
            if (overdue) item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clickable { onOpenSettings() },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Text(
                        stringResource(R.string.backup_reminder),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // البحث
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (customers.isEmpty()) item {
                Text(
                    stringResource(R.string.empty_customers),
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            items(shown, key = { it.id }) { c ->
                ListItem(
                    modifier = Modifier.clickable { onOpenCustomer(c.id) },
                    leadingContent = { Avatar(c.name) },
                    headlineContent = {
                        Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        val sub = c.lastDate?.let { formatDate(it) } ?: displayPhone(c.phone)
                        if (sub.isNotEmpty()) Text(sub)
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val phone = c.phone
                            if (!phone.isNullOrBlank()) {
                                IconButton(onClick = { dial(context, phone) }) {
                                    Icon(Icons.Default.Call, stringResource(R.string.call))
                                }
                                IconButton(onClick = { openWhatsApp(context, phone, "") }) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        stringResource(R.string.whatsapp)
                                    )
                                }
                            }
                            Text(
                                if (hideBalances) "••••••" else arrowAmount(c.balance),
                                color = balanceColor(c.balance),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )
                HorizontalDivider()
            }
        }
    }

        }
    if (showAdd) CustomerDialog(
        initialName = "",
        initialPhone = null,
        isEdit = false,
        onDismiss = { showAdd = false },
        onSave = { name, phone ->
            scope.launch {
                try {
                    val id = dao.insertCustomer(Customer(name = name, phone = phone))
                    showAdd = false
                    onOpenCustomer(id)
                } catch (e: Exception) {
                    snackbar.showSnackbar(nameExists)
                }
            }
        }
    )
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
                    IconButton(onClick = {
                        customer?.let {
                            openWhatsApp(
                                context, it.phone,
                                buildStatementText(context, it, currencyId, entries)
                            )
                        }
                    }) {
                        Icon(Icons.Default.Share, stringResource(R.string.share_whatsapp))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.options))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_pdf)) },
                                onClick = {
                                    menu = false
                                    val c = customer ?: return@DropdownMenuItem
                                    val list = entries
                                    scope.launch {
                                        val file = runCatching {
                                            withContext(Dispatchers.IO) {
                                                PdfExport.create(context, c, currencyId, list)
                                            }
                                        }.getOrNull()
                                        if (file != null) sharePdf(context, file)
                                        else snackbar.showSnackbar(errorMsg)
                                    }
                                }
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
            // بطاقة الرصيد
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(stringResource(R.string.balance), style = MaterialTheme.typography.labelLarge)
                        Text(
                            arrowAmount(balance),
                            color = balanceColor(balance),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            stringResource(if (balance >= 0) R.string.credit else R.string.debit) +
                                " • " + stringResource(currencyLabel(currencyId)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            item {
                ChoiceRow(
                    options = CURRENCY_IDS.map { it to stringResource(currencyLabel(it)) },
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

            itemsIndexed(entries, key = { _, e -> e.id }) { i, e ->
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
                                stringResource(R.string.due_date) + ": " + formatDate(due),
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
            check = { security.checkPassword(enteredPassword) },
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
