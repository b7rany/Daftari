package com.daftari.app

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val BrandDark = Color(0xFF05572F)
private val Brand = Color(0xFF14934B)

private const val HIDDEN = "••••"

private fun currencyUnit(id: Long) = if (id == 1L || id == 2L) R.string.unit_riyal else R.string.unit_dollar

// ======================= الرأس الأخضر =======================

@Composable
private fun WaveHeader() {
    // أيقونات شريط الحالة بيضاء فوق الأخضر، وتعود كما كانت عند مغادرة الشاشة
    val view = LocalView.current
    val dark = isDarkMode()
    DisposableEffect(dark) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = false
        onDispose { bars?.isAppearanceLightStatusBars = !dark }
    }

    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            fun wave(shift: Float) = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, h * 0.80f + shift)
                cubicTo(w * 0.80f, h * 0.55f + shift, w * 0.65f, h * 1.05f + shift, w * 0.43f, h * 0.90f + shift)
                cubicTo(w * 0.25f, h * 0.80f + shift, w * 0.15f, h * 0.65f + shift, 0f, h * 0.82f + shift)
                close()
            }
            drawPath(wave(h * 0.08f), Color(0x596CC070))
            drawPath(wave(0f), Brush.horizontalGradient(listOf(BrandDark, Brand)))
        }
        Text(
            stringResource(R.string.app_name),
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(top = 2.dp, bottom = 16.dp)
        )
    }
}

// ======================= الإجماليات =======================

@Composable
private fun Stat(label: Int, value: String, unit: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(label), color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(unit, color = color, fontSize = 10.sp)
    }
}

@Composable
private fun TotalsCard(customers: List<CustomerBalance>, currencyId: Long, hidden: Boolean) {
    val credit = customers.filter { it.balance > 0 }.sumOf { it.balance }
    val debit = -customers.filter { it.balance < 0 }.sumOf { it.balance }
    val unit = stringResource(currencyUnit(currencyId))
    val blue = if (isDarkMode()) Color(0xFF8FB6FF) else Color(0xFF0A2F80)
    fun show(v: Long) = if (hidden) HIDDEN else (if (v < 0) "-" else "") + formatAmount(abs(v))

    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(vertical = 4.dp, horizontal = 4.dp)) {
            Stat(R.string.total_credit, show(credit), unit, creditColor(), Modifier.weight(1f))
            Stat(R.string.total_debit, show(debit), unit, debitColor(), Modifier.weight(1f))
            Stat(R.string.net, show(credit - debit), unit, blue, Modifier.weight(1f))
        }
    }
}

// ======================= العملات =======================

@Composable
private fun Flag(currencyId: Long) {
    Canvas(Modifier.size(26.dp, 17.dp).clip(RoundedCornerShape(3.dp))) {
        val w = size.width
        val h = size.height
        fun stripe(color: Color, top: Float, height: Float) =
            drawRect(color, Offset(0f, top), Size(w, height))
        when (currencyId) {
            1L -> {
                stripe(Color(0xFFCE1126), 0f, h / 3)
                stripe(Color.White, h / 3, h / 3)
                stripe(Color.Black, h * 2 / 3, h / 3)
            }
            2L -> {
                stripe(Color(0xFF006C35), 0f, h)
                drawRect(Color.White, Offset(w * 0.2f, h * 0.68f), Size(w * 0.6f, h * 0.08f))
                drawRect(Color.White, Offset(w * 0.25f, h * 0.3f), Size(w * 0.5f, h * 0.18f))
            }
            else -> {
                stripe(Color.White, 0f, h)
                for (i in 0 until 7) stripe(Color(0xFFB22234), h * i * 2 / 13, h / 13)
                drawRect(Color(0xFF3C3B6E), Offset.Zero, Size(w * 0.45f, h * 7 / 13))
            }
        }
    }
}

@Composable
private fun SquareButton(icon: Int, label: String, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.size(40.dp, 46.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, tint = creditColor())
        }
    }
}

@Composable
private fun CurrencyChips(selected: Long, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CURRENCY_IDS.forEach { id ->
            val on = id == selected
            Surface(
                onClick = { AppSettings.setCurrency(id) },
                modifier = Modifier.weight(1f).height(46.dp),
                shape = RoundedCornerShape(12.dp),
                color = if (on) Color(0xFF0D8040) else MaterialTheme.colorScheme.surface,
                contentColor = if (on) Color.White else MaterialTheme.colorScheme.onSurface
            ) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Flag(id)
                    Text(stringResource(currencyLabel(id)), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit) {
    BasicTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        decorationBox = { field ->
            Row(
                Modifier
                    .height(40.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(
                        stringResource(R.string.search),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    field()
                }
            }
        }
    )
}

private fun List<CustomerBalance>.matching(query: String): List<CustomerBalance> {
    val q = query.trim().toLatinDigits()
    if (q.isEmpty()) return this
    val digits = q.filter { it in '0'..'9' }.trimStart('0')
    return filter {
        it.name.contains(q, ignoreCase = true) ||
            (digits.isNotEmpty() && it.phone.orEmpty().contains(digits))
    }
}

// ======================= بطاقة العميل =======================

@Composable
private fun ContactButtons(phone: String?) {
    if (phone.isNullOrBlank()) return
    val context = LocalContext.current
    Row {
        val small = Modifier.size(36.dp)
        IconButton(onClick = { dial(context, phone) }, modifier = small) {
            Icon(Icons.Default.Call, stringResource(R.string.call), Modifier.size(19.dp), creditColor())
        }
        IconButton(onClick = { sendSms(context, phone) }, modifier = small) {
            Icon(Icons.Default.Email, stringResource(R.string.send_sms), Modifier.size(19.dp), creditColor())
        }
        IconButton(onClick = { openWhatsApp(context, phone, "") }, modifier = small) {
            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.whatsapp), Modifier.size(19.dp), creditColor())
        }
    }
}

@Composable
private fun PersonAvatar(id: Long) {
    val shirt = listOf(Color(0xFF1D2B45), Color(0xFF1B84C6), Color(0xFFE38B2C))[(id % 3).toInt()]
    Canvas(Modifier.size(40.dp).clip(CircleShape)) {
        val s = size.width
        drawRect(Color(0xFFBFDFF5))
        drawOval(shirt, Offset(s * 0.15f, s * 0.65f), Size(s * 0.70f, s * 0.70f))
        drawCircle(Color(0xFF222222), s * 0.22f, Offset(s / 2, s * 0.35f))
        drawCircle(Color(0xFFF2B98F), s * 0.20f, Offset(s / 2, s * 0.41f))
    }
}

@Composable
private fun CustomerCard(
    c: CustomerBalance,
    currencyId: Long,
    hidden: Boolean,
    showBalance: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).clickable(onClick = onClick)) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(c.id)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(c.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showBalance) ContactButtons(c.phone)
            }
            // في الرئيسية: أزرار التواصل على اليسار بدل المبلغ
            if (showBalance) BalancePill(c.balance, currencyId, hidden) else ContactButtons(c.phone)
        }
    }
}

@Composable
private fun BalancePill(balance: Long, currencyId: Long, hidden: Boolean) {
    val color = balanceColor(balance)
    val amount = if (hidden) HIDDEN else formatAmount(abs(balance))
    Text(
        stringResource(if (balance >= 0) R.string.credit else R.string.debit) +
            ": " + amount + " " + stringResource(currencyUnit(currencyId)),
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
}

// ======================= الشريط السفلي =======================

@Composable
private fun BottomBar() {
    val current = Nav.screen
    NavigationBar {
        @Composable
        fun RowScope.tab(screen: Screen, label: Int, icon: @Composable () -> Unit) =
            NavigationBarItem(
                selected = current == screen,
                onClick = { Nav.screen = screen },
                icon = icon,
                label = { Text(stringResource(label)) }
            )
        tab(Screen.Home, R.string.tab_home) { Icon(Icons.Default.Home, null) }
        tab(Screen.Customers, R.string.tab_customers) { Icon(painterResource(R.drawable.ic_people), null) }
        tab(Screen.Reports, R.string.tab_reports) { Icon(painterResource(R.drawable.ic_chart), null) }
        tab(Screen.Settings, R.string.settings) { Icon(Icons.Default.Settings, null) }
    }
}

// ======================= الرئيسية =======================

@Composable
fun HomeScreen(dao: LedgerDao, onOpenCustomer: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val currencyId by AppSettings.currencyId.collectAsState()
    val hidden by AppSettings.hideBalances.collectAsState()
    val sort by AppSettings.customerSort.collectAsState()
    val backgroundUri by AppSettings.backgroundUri.collectAsState()
    // تظهر خلفية فقط إذا اختارها المستخدم من الإعدادات
    val background by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, backgroundUri) {
        value = if (backgroundUri.isBlank()) null
        else withContext(Dispatchers.IO) { loadBackground(context, backgroundUri) }
    }
    val lastBackup by AppSettings.lastBackup.collectAsState()
    val lastSync by AppSettings.lastSync.collectAsState()
    val customers by remember(currencyId) { dao.customersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val nameExists = stringResource(R.string.name_exists)

    val sorted = when (sort) {
        1 -> customers.sortedByDescending { it.lastDate ?: 0L }
        2 -> customers.sortedByDescending { abs(it.balance) }
        else -> customers.sortedBy { it.name.lowercase() }
    }
    val overdue = customers.isNotEmpty() &&
        System.currentTimeMillis() - maxOf(lastBackup, lastSync) > 7L * 24 * 60 * 60 * 1000

    Scaffold(
        bottomBar = { BottomBar() },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0)
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            background?.let {
                Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.20f)
            }
            Column {
                WaveHeader()
                LazyColumn(contentPadding = PaddingValues(bottom = 12.dp)) {
                    // تم إخفاء بطاقة الإجماليات من الصفحة الرئيسية فقط.
                    // تبقى بطاقة الإجماليات ظاهرة في شاشة التقارير وكشف حساب العميل.

                    // إخفاء المبالغ على اليمين، ثم العملات، ثم الفرز على اليسار
                    item {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SquareButton(
                                if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye,
                                stringResource(R.string.hide_balances)
                            ) { AppSettings.setHideBalances(!hidden) }
                            CurrencyChips(currencyId, Modifier.weight(1f))
                            Box {
                                SquareButton(R.drawable.ic_sort, stringResource(R.string.sort_customers)) {
                                    sortMenu = true
                                }
                                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                    listOf(R.string.sort_name, R.string.sort_recent, R.string.sort_amount)
                                        .forEachIndexed { i, label ->
                                            DropdownMenuItem(
                                                text = { Text((if (i == sort) "✓ " else "") + stringResource(label)) },
                                                onClick = { AppSettings.setCustomerSort(i); sortMenu = false }
                                            )
                                        }
                                }
                            }
                        }
                    }

                    if (overdue) item {
                        Card(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.backup_reminder), Modifier.padding(12.dp))
                        }
                    }

                    item { SearchBox(query) { query = it } }

                    item {
                        Button(
                            onClick = { showAdd = true },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(42.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B7A3E), contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.add_customer), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                    }

                    if (customers.isEmpty()) item {
                        Text(
                            stringResource(R.string.empty_customers),
                            Modifier.fillMaxWidth().padding(32.dp),
                            textAlign = TextAlign.Center
                        )
                    }

                    items(sorted.matching(query), key = { it.id }) { c ->
                        CustomerCard(c, currencyId, hidden, showBalance = false) { onOpenCustomer(c.id) }
                    }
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

// ======================= العملاء =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomersScreen(dao: LedgerDao, onOpenCustomer: (Long) -> Unit) {
    val currencyId by AppSettings.currencyId.collectAsState()
    val hidden by AppSettings.hideBalances.collectAsState()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val active by remember(currencyId) { dao.customersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())
    val archived by remember(currencyId) { dao.archivedCustomersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    val customers = if (showArchived) archived else active

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_customers)) }) },
        bottomBar = { BottomBar() }
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !showArchived,
                        onClick = { showArchived = false },
                        label = { Text(stringResource(R.string.active_customers)) }
                    )
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = true },
                        label = { Text(stringResource(R.string.archived_customers)) }
                    )
                }
            }
            item { CurrencyChips(currencyId, Modifier.padding(horizontal = 16.dp)) }
            item { SearchBox(query) { query = it } }
            if (customers.isEmpty()) item {
                Text(
                    stringResource(if (showArchived) R.string.no_archived_customers else R.string.empty_customers),
                    Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center
                )
            }
            items(customers.sortedBy { it.name.lowercase() }.matching(query), key = { it.id }) { c ->
                CustomerCard(c, currencyId, hidden) { onOpenCustomer(c.id) }
            }
        }
    }
}

// ======================= التقارير =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(dao: LedgerDao) {
    val currencyId by AppSettings.currencyId.collectAsState()
    val hidden by AppSettings.hideBalances.collectAsState()
    val customers by remember(currencyId) { dao.customersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())
    val archived by remember(currencyId) { dao.archivedCustomersWithBalance(currencyId) }
        .collectAsState(initial = emptyList())
    val allCustomers = customers + archived
    val entries by produceState(initialValue = emptyList<LedgerEntry>(), currencyId) {
        value = dao.allEntries().filter { it.currencyId == currencyId }
    }
    var period by rememberSaveable { mutableStateOf(1) }
    val today = java.time.LocalDate.now()
    val periodEntries = entries.filter { entry ->
        val date = java.time.Instant.ofEpochMilli(entry.date)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        when (period) {
            0 -> date == today
            2 -> date.year == today.year
            else -> date.year == today.year && date.month == today.month
        }
    }
    val credit = periodEntries.filter { it.type > 0 }.sumOf { it.amount }
    val debit = periodEntries.filter { it.type < 0 }.sumOf { it.amount }
    val top = allCustomers.filter { it.balance < 0 }.sortedBy { it.balance }.take(5)
    val mask = "••••"

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_reports)) }) },
        bottomBar = { BottomBar() }
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item { CurrencyChips(currencyId, Modifier.padding(16.dp)) }
            item { TotalsCard(allCustomers, currencyId, hidden) }
            item {
                Text(
                    stringResource(R.string.report_period),
                    Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp),
                    fontWeight = FontWeight.Bold
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = period == 0, onClick = { period = 0 }, label = { Text(stringResource(R.string.report_daily)) })
                    FilterChip(selected = period == 1, onClick = { period = 1 }, label = { Text(stringResource(R.string.report_monthly)) })
                    FilterChip(selected = period == 2, onClick = { period = 2 }, label = { Text(stringResource(R.string.report_yearly)) })
                }
            }
            item {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.report_credit_period))
                            Text(if (hidden) mask else formatAmount(credit), color = creditColor(), fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.report_debit_period))
                            Text(if (hidden) mask else formatAmount(debit), color = debitColor(), fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.net), fontWeight = FontWeight.Bold)
                            val net = credit - debit
                            Text(if (hidden) mask else arrowAmount(net), color = balanceColor(net), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.top_debtors),
                    Modifier.padding(16.dp),
                    fontWeight = FontWeight.Bold
                )
            }
            items(top, key = { it.id }) { c ->
                CustomerCard(c, currencyId, hidden) { Nav.screen = Screen.Ledger(c.id) }
            }
        }
    }
}
