package com.daftari.app

import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.abs

// ======================= الجداول =======================

@Entity(tableName = "customers", indices = [Index(value = ["name"], unique = true)])
data class Customer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false
)

@Entity(tableName = "currencies")
data class CurrencyEntity(
    @PrimaryKey val id: Long,
    val code: String
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = Customer::class,
            parentColumns = ["id"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = CurrencyEntity::class,
            parentColumns = ["id"],
            childColumns = ["currencyId"]
        )
    ],
    indices = [Index("customerId"), Index("currencyId"), Index("dueDate")]
)
data class LedgerEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val currencyId: Long,
    val amount: Long,              // بالهللة/الفلس: 100 = 1.00
    val type: Int,                 // 1 = له ، -1 = عليه
    val note: String? = null,
    val date: Long = System.currentTimeMillis(),
    val dueDate: Long? = null,     // موعد السداد (منتصف الليل UTC من منتقي التاريخ)
    val isClosing: Boolean = false,
    val attachmentUri: String? = null
)

data class CustomerBalance(
    val id: Long,
    val name: String,
    val phone: String?,
    val balance: Long,
    val lastDate: Long?
)

data class DueAlarm(
    val id: Long,
    val name: String,
    val amount: Long,
    val currencyId: Long,
    val type: Int,
    val dueDate: Long
)

data class DueItem(
    val name: String,
    val amount: Long,
    val currencyId: Long
)

// ======================= الاستعلامات =======================

@Dao
abstract class LedgerDao {

    @Query(
        """
        SELECT c.id AS id, c.name AS name, c.phone AS phone,
               COALESCE(SUM(t.amount * t.type), 0) AS balance,
               MAX(t.date) AS lastDate
        FROM customers c
        LEFT JOIN transactions t
          ON t.customerId = c.id AND t.currencyId = :currencyId
        WHERE c.archived = 0
        GROUP BY c.id
        ORDER BY c.name COLLATE NOCASE
        """
    )
    abstract fun customersWithBalance(currencyId: Long): Flow<List<CustomerBalance>>

    @Query(
        """
        SELECT c.id AS id, c.name AS name, c.phone AS phone,
               COALESCE(SUM(t.amount * t.type), 0) AS balance,
               MAX(t.date) AS lastDate
        FROM customers c
        LEFT JOIN transactions t
          ON t.customerId = c.id AND t.currencyId = :currencyId
        WHERE c.archived = 1
        GROUP BY c.id
        ORDER BY c.name COLLATE NOCASE
        """
    )
    abstract fun archivedCustomersWithBalance(currencyId: Long): Flow<List<CustomerBalance>>

    @Query("UPDATE customers SET archived = :archived WHERE id = :id")
    abstract suspend fun setCustomerArchived(id: Long, archived: Boolean)

    @Query("SELECT * FROM customers WHERE id = :id")
    abstract fun customerFlow(id: Long): Flow<Customer?>

    @Query("SELECT * FROM customers WHERE id = :id")
    abstract suspend fun customer(id: Long): Customer?

    @Query(
        """
        SELECT * FROM transactions
        WHERE customerId = :customerId AND currencyId = :currencyId
        ORDER BY date, id
        """
    )
    abstract fun statement(customerId: Long, currencyId: Long): Flow<List<LedgerEntry>>

    @Query(
        """
        SELECT COALESCE(SUM(amount * type), 0) FROM transactions
        WHERE customerId = :customerId AND currencyId = :currencyId
        """
    )
    abstract suspend fun balance(customerId: Long, currencyId: Long): Long

    // ----- العملاء -----
    @Insert
    abstract suspend fun insertCustomer(customer: Customer): Long

    @Update
    abstract suspend fun updateCustomer(customer: Customer)

    @Query("DELETE FROM customers WHERE id = :id")
    abstract suspend fun deleteCustomerRow(id: Long)

    @Query("DELETE FROM transactions WHERE customerId = :id")
    abstract suspend fun deleteEntriesOf(id: Long)

    @Transaction
    open suspend fun deleteCustomer(id: Long) {
        deleteEntriesOf(id)
        deleteCustomerRow(id)
    }

    // ----- العمليات -----
    @Insert
    abstract suspend fun insertEntry(entry: LedgerEntry): Long

    @Update
    abstract suspend fun updateEntry(entry: LedgerEntry)

    @Delete
    abstract suspend fun deleteEntry(entry: LedgerEntry)

    @Query("DELETE FROM transactions WHERE customerId = :customerId AND currencyId = :currencyId")
    abstract suspend fun clearEntries(customerId: Long, currencyId: Long)

    /** إقفال الحساب: كل العمليات تصبح قيداً واحداً "رصيد مُرحّل" */
    @Transaction
    open suspend fun closeAccount(customerId: Long, currencyId: Long, note: String) {
        val total = balance(customerId, currencyId)
        clearEntries(customerId, currencyId)
        if (total != 0L) {
            insertEntry(
                LedgerEntry(
                    customerId = customerId,
                    currencyId = currencyId,
                    amount = abs(total),
                    type = if (total > 0) 1 else -1,
                    note = note,
                    isClosing = true
                )
            )
        }
    }

    // ----- التذكير -----
    @Query(
        """
        SELECT c.name AS name, t.amount AS amount, t.currencyId AS currencyId
        FROM transactions t JOIN customers c ON c.id = t.customerId
        WHERE t.dueDate >= :from AND t.dueDate < :to
        ORDER BY c.name
        """
    )
    abstract suspend fun dueBetween(from: Long, to: Long): List<DueItem>

    @Query(
        """
        SELECT t.id AS id, c.name AS name, t.amount AS amount, t.currencyId AS currencyId,
               t.type AS type, t.dueDate AS dueDate
        FROM transactions t JOIN customers c ON c.id = t.customerId
        WHERE t.dueDate IS NOT NULL
        """
    )
    abstract fun dueAlarms(): Flow<List<DueAlarm>>

    // ----- النسخ الاحتياطي -----
    @Query("SELECT * FROM customers")
    abstract suspend fun allCustomers(): List<Customer>

    @Query("SELECT * FROM transactions")
    abstract suspend fun allEntries(): List<LedgerEntry>

    @Insert
    abstract suspend fun insertCustomers(list: List<Customer>)

    @Insert
    abstract suspend fun insertEntries(list: List<LedgerEntry>)

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    abstract suspend fun insertCurrencies(list: List<CurrencyEntity>)

    @Query("SELECT * FROM currencies")
    abstract suspend fun allCurrencies(): List<CurrencyEntity>

    @Query("DELETE FROM transactions")
    abstract suspend fun deleteAllEntries()

    @Query("DELETE FROM customers")
    abstract suspend fun deleteAllCustomers()

    @Transaction
    open suspend fun restoreAll(
        customers: List<Customer>,
        entries: List<LedgerEntry>,
        currencies: List<CurrencyEntity>
    ) {
        deleteAllEntries()
        deleteAllCustomers()
        insertCurrencies(currencies)
        if (customers.isNotEmpty()) insertCustomers(customers)
        if (entries.isNotEmpty()) insertEntries(entries)
    }

    @Transaction
    open suspend fun restore(customers: List<Customer>, entries: List<LedgerEntry>) {
        deleteAllEntries()
        deleteAllCustomers()
        insertCustomers(customers)
        insertEntries(entries)
    }
}

// ======================= قاعدة البيانات =======================

@Database(
    entities = [Customer::class, CurrencyEntity::class, LedgerEntry::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao
}

object Db {
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE transactions ADD COLUMN attachmentUri TEXT")
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE customers ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Volatile
    private var instance: AppDatabase? = null

    fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext, AppDatabase::class.java, "daftari.db"
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("INSERT INTO currencies (id, code) VALUES (1,'YER'),(2,'SAR'),(3,'USD')")
            }
        }).build().also { instance = it }
    }

    fun dao(context: Context): LedgerDao = get(context).ledgerDao()
}

// ======================= الإعدادات =======================

object AppSettings {
    private lateinit var prefs: SharedPreferences

    private val _theme = MutableStateFlow(0)              // 0 حسب النظام، 1 نهاري، 2 ليلي
    val theme: StateFlow<Int> = _theme

    private val _currencyId = MutableStateFlow(1L)        // 1 يمني، 2 سعودي، 3 دولار
    val currencyId: StateFlow<Long> = _currencyId
    // اسم متوافق مع شاشة الإعدادات
    val defaultCurrency: StateFlow<Long> = _currencyId

    private val _lockEnabled = MutableStateFlow(false)
    val lockEnabled: StateFlow<Boolean> = _lockEnabled

    private val _biometric = MutableStateFlow(false)
    val biometric: StateFlow<Boolean> = _biometric

    private val _countryCode = MutableStateFlow("967")
    val countryCode: StateFlow<String> = _countryCode

    private val _reminders = MutableStateFlow(true)
    val reminders: StateFlow<Boolean> = _reminders

    private val _driveAuto = MutableStateFlow(false)
    val driveAuto: StateFlow<Boolean> = _driveAuto

    private val _localAuto = MutableStateFlow(false)
    val localAuto: StateFlow<Boolean> = _localAuto

    private val _lastBackup = MutableStateFlow(0L)
    val lastBackup: StateFlow<Long> = _lastBackup

    private val _lastSync = MutableStateFlow(0L)
    val lastSync: StateFlow<Long> = _lastSync

    private val _hideBalances = MutableStateFlow(false)
    val hideBalances: StateFlow<Boolean> = _hideBalances

    private val _customerSort = MutableStateFlow(0)
    val customerSort: StateFlow<Int> = _customerSort

    private val _backgroundUri = MutableStateFlow("")
    val backgroundUri: StateFlow<String> = _backgroundUri

    private val _userName = MutableStateFlow("")
    val userName: StateFlow<String> = _userName

    private val _userPhone = MutableStateFlow("")
    val userPhone: StateFlow<String> = _userPhone

    fun setProfile(name: String, phone: String) {
        prefs.edit().putString("user_name", name).putString("user_phone", phone).apply()
        _userPhone.value = phone
        _userName.value = name
    }

    fun initBackupSettings() {
        if (!::prefs.isInitialized) return
    }

    fun restoreBackupSettings(settings: JSONObject) {
        if (!::prefs.isInitialized) return

        val themeValue = settings.optInt("theme", _theme.value).coerceIn(0, 2)
        val currencyValue = settings.optLong("currency", _currencyId.value).takeIf { it in 1L..3L } ?: 1L
        val countryValue = settings.optString("country", _countryCode.value).takeIf { it.isNotBlank() } ?: "967"
        val remindersValue = settings.optBoolean("reminders", _reminders.value)
        val hideValue = settings.optBoolean("hideBalances", _hideBalances.value)
        val sortValue = settings.optInt("customerSort", _customerSort.value).coerceIn(0, 2)
        val backgroundValue = settings.optString("backgroundUri", _backgroundUri.value)

        prefs.edit()
            .putInt("theme", themeValue)
            .putLong("currency", currencyValue)
            .putString("country", countryValue)
            .putBoolean("reminders", remindersValue)
            .putBoolean("hide_balances", hideValue)
            .putInt("customer_sort", sortValue)
            .putString("background_uri", backgroundValue)
            .apply()

        _theme.value = themeValue
        _currencyId.value = currencyValue
        _countryCode.value = countryValue
        _reminders.value = remindersValue
        _hideBalances.value = hideValue
        _customerSort.value = sortValue
        _backgroundUri.value = backgroundValue
    }

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _theme.value = prefs.getInt("theme", 0)
        _currencyId.value = prefs.getLong("currency", 1L)
        _lockEnabled.value = prefs.getBoolean("lock", false)
        _biometric.value = prefs.getBoolean("biometric", false)
        _countryCode.value = prefs.getString("country", "967") ?: "967"
        _reminders.value = prefs.getBoolean("reminders", true)
        _driveAuto.value = prefs.getBoolean("drive_auto", false)
        _localAuto.value = prefs.getBoolean("local_auto", false)
        _lastBackup.value = prefs.getLong("last_backup", 0L)
        _lastSync.value = prefs.getLong("last_sync", 0L)
        _hideBalances.value = prefs.getBoolean("hide_balances", false)
        _customerSort.value = prefs.getInt("customer_sort", 0)
        _backgroundUri.value = prefs.getString("background_uri", "") ?: ""
        _userName.value = prefs.getString("user_name", "") ?: ""
        _userPhone.value = prefs.getString("user_phone", "") ?: ""
    }

    fun setTheme(v: Int) { prefs.edit().putInt("theme", v).apply(); _theme.value = v }
    fun setCurrency(v: Long) { prefs.edit().putLong("currency", v).apply(); _currencyId.value = v }
    fun setDefaultCurrency(v: Long) = setCurrency(v)
    fun setLockEnabled(v: Boolean) = setLock(v)
    fun setCountryCode(v: String) = setCountry(v)
    fun setLock(v: Boolean) { prefs.edit().putBoolean("lock", v).apply(); _lockEnabled.value = v }
    fun setBiometric(v: Boolean) { prefs.edit().putBoolean("biometric", v).apply(); _biometric.value = v }
    fun setCountry(v: String) { prefs.edit().putString("country", v).apply(); _countryCode.value = v }
    fun setReminders(v: Boolean) { prefs.edit().putBoolean("reminders", v).apply(); _reminders.value = v }
    fun setDriveAuto(v: Boolean) { prefs.edit().putBoolean("drive_auto", v).apply(); _driveAuto.value = v }
    fun setLocalAuto(v: Boolean) { prefs.edit().putBoolean("local_auto", v).apply(); _localAuto.value = v }
    fun setLastBackup(v: Long) { prefs.edit().putLong("last_backup", v).apply(); _lastBackup.value = v }
    fun setLastSync(v: Long) { prefs.edit().putLong("last_sync", v).apply(); _lastSync.value = v }
    fun setHideBalances(v: Boolean) { prefs.edit().putBoolean("hide_balances", v).apply(); _hideBalances.value = v }
    fun setCustomerSort(v: Int) { prefs.edit().putInt("customer_sort", v).apply(); _customerSort.value = v }
    fun setBackgroundUri(v: String) { prefs.edit().putString("background_uri", v).apply(); _backgroundUri.value = v }

    /** لم تُنشأ نسخة (محلية أو Drive) منذ 7 أيام */
    val backupOverdue: Boolean
        get() {
            val last = maxOf(_lastBackup.value, _lastSync.value)
            return System.currentTimeMillis() - last > 7L * 24 * 60 * 60 * 1000
        }
}

// ======================= كلمة السر والسؤال السري =======================

class SecurityStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("security", Context.MODE_PRIVATE)

    val isSet: Boolean get() = prefs.contains(PASS_HASH)
    val question: String? get() = prefs.getString(QUESTION, null)

    suspend fun setup(password: String, question: String, answer: String) =
        withContext(Dispatchers.Default) {
            val e = prefs.edit()
            store(e, password, PASS_SALT, PASS_HASH)
            e.putString(QUESTION, question.trim())
            store(e, normalizeAnswer(answer), ANS_SALT, ANS_HASH)
            e.commit()
            Unit
        }

    suspend fun checkPassword(password: String): Boolean =
        withContext(Dispatchers.Default) { verify(password, PASS_SALT, PASS_HASH) }

    suspend fun checkAnswer(answer: String): Boolean =
        withContext(Dispatchers.Default) { verify(normalizeAnswer(answer), ANS_SALT, ANS_HASH) }

    /** نسيت كلمة السر: إجابة صحيحة ثم كلمة سر جديدة */
    suspend fun resetPassword(answer: String, newPassword: String): Boolean =
        withContext(Dispatchers.Default) {
            if (!verify(normalizeAnswer(answer), ANS_SALT, ANS_HASH)) return@withContext false
            val e = prefs.edit()
            store(e, newPassword, PASS_SALT, PASS_HASH)
            e.commit()
        }

    suspend fun changePassword(oldPassword: String, newPassword: String): Boolean =
        withContext(Dispatchers.Default) {
            if (!verify(oldPassword, PASS_SALT, PASS_HASH)) return@withContext false
            val e = prefs.edit()
            store(e, newPassword, PASS_SALT, PASS_HASH)
            e.commit()
        }

    suspend fun changeQuestion(password: String, question: String, answer: String): Boolean =
        withContext(Dispatchers.Default) {
            if (!verify(password, PASS_SALT, PASS_HASH)) return@withContext false
            val e = prefs.edit()
            e.putString(QUESTION, question.trim())
            store(e, normalizeAnswer(answer), ANS_SALT, ANS_HASH)
            e.commit()
        }

    fun clear() {
        prefs.edit().clear().commit()
    }

    /** يحتفظ بعدّاد المحاولات الخاطئة حتى لا يؤدي إغلاق التطبيق إلى تجاوز المهلة. */
    fun lockoutRemainingMs(): Long =
        (prefs.getLong(LOCKED_UNTIL, 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    fun recordFailedAttempt(): Long {
        val now = System.currentTimeMillis()
        val count = prefs.getInt(FAILED_ATTEMPTS, 0) + 1
        return if (count >= 5) {
            prefs.edit().putInt(FAILED_ATTEMPTS, 0)
                .putLong(LOCKED_UNTIL, now + 30_000L).commit()
            30_000L
        } else {
            prefs.edit().putInt(FAILED_ATTEMPTS, count).commit()
            0L
        }
    }

    fun resetFailedAttempts() {
        prefs.edit().remove(FAILED_ATTEMPTS).remove(LOCKED_UNTIL).apply()
    }

    private fun store(e: SharedPreferences.Editor, value: String, saltKey: String, hashKey: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        e.putString(saltKey, Base64.encodeToString(salt, Base64.NO_WRAP))
        e.putString(hashKey, hash(value, salt))
    }

    private fun verify(value: String, saltKey: String, hashKey: String): Boolean {
        val salt = prefs.getString(saltKey, null) ?: return false
        val stored = prefs.getString(hashKey, null) ?: return false
        val computed = hash(value, Base64.decode(salt, Base64.NO_WRAP))
        return MessageDigest.isEqual(computed.toByteArray(), stored.toByteArray())
    }

    companion object {
        private const val PASS_SALT = "pass_salt"
        private const val PASS_HASH = "pass_hash"
        private const val ANS_SALT = "ans_salt"
        private const val ANS_HASH = "ans_hash"
        private const val QUESTION = "question"
        private const val FAILED_ATTEMPTS = "failed_attempts"
        private const val LOCKED_UNTIL = "locked_until"
        private const val ITERATIONS = 60_000

        private fun hash(value: String, salt: ByteArray): String {
            val spec = PBEKeySpec(value.toCharArray(), salt, ITERATIONS, 256)
            try {
                val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded
                return Base64.encodeToString(bytes, Base64.NO_WRAP)
            } finally {
                spec.clearPassword()
            }
        }

        /** توحيد الإجابة: أحمد = احمد ، مدرسة = مدرسه ، والمسافات والحالة لا تهم */
        fun normalizeAnswer(answer: String): String {
            val sb = StringBuilder()
            for (c in answer.toLatinDigits().trim().lowercase()) {
                when (c) {
                    'أ', 'إ', 'آ' -> sb.append('ا')
                    'ة' -> sb.append('ه')
                    'ى' -> sb.append('ي')
                    in '\u064B'..'\u0652' -> {}   // حذف التشكيل
                    else -> sb.append(c)
                }
            }
            return sb.toString().replace(Regex("\\s+"), " ")
        }
    }
}

// ======================= النسخ الاحتياطي =======================

object Backup {

    private const val FORMAT_VERSION = 3

    suspend fun toJson(dao: LedgerDao): String = withContext(Dispatchers.IO) {
        AppSettings.initBackupSettings()

        val customers = JSONArray()
        dao.allCustomers().forEach {
            customers.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("phone", it.phone ?: JSONObject.NULL)
                    .put("createdAt", it.createdAt)
                    .put("archived", it.archived)
            )
        }

        val entries = JSONArray()
        dao.allEntries().forEach {
            entries.put(
                JSONObject()
                    .put("id", it.id)
                    .put("customerId", it.customerId)
                    .put("currencyId", it.currencyId)
                    .put("amount", it.amount)
                    .put("type", it.type)
                    .put("note", it.note ?: JSONObject.NULL)
                    .put("date", it.date)
                    .put("dueDate", it.dueDate ?: JSONObject.NULL)
                    .put("isClosing", it.isClosing)
                    .put("attachmentUri", it.attachmentUri ?: JSONObject.NULL)
            )
        }

        val currencies = JSONArray()
        currencies.put(JSONObject().put("id", 1).put("code", "YER"))
        currencies.put(JSONObject().put("id", 2).put("code", "SAR"))
        currencies.put(JSONObject().put("id", 3).put("code", "USD"))

        val settings = JSONObject()
            .put("theme", AppSettings.theme.value)
            .put("currency", AppSettings.currencyId.value)
            .put("country", AppSettings.countryCode.value)
            .put("reminders", AppSettings.reminders.value)
            .put("hideBalances", AppSettings.hideBalances.value)
            .put("customerSort", AppSettings.customerSort.value)
            .put("backgroundUri", AppSettings.backgroundUri.value)

        JSONObject()
            .put("app", "daftari")
            .put("format", FORMAT_VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("customers", customers)
            .put("currencies", currencies)
            .put("entries", entries)
            .put("settings", settings)
            .toString()
    }

    /** يضمّن المرفقات داخل JSON حتى تبقى قابلة للاستعادة على جهاز آخر. */
    suspend fun toJson(context: Context, dao: LedgerDao): String = withContext(Dispatchers.IO) {
        val root = JSONObject(toJson(dao))
        val entries = root.getJSONArray("entries")
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            if (item.isNull("attachmentUri")) continue
            val uri = Uri.parse(item.getString("attachmentUri"))
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("تعذر قراءة مرفق الحركة ${item.optLong("id")}")
            item.put("attachmentData", Base64.encodeToString(bytes, Base64.NO_WRAP))
            item.put("attachmentMime", context.contentResolver.getType(uri) ?: "image/jpeg")
        }
        root.toString()
    }

    /** يستعيد المرفقات إلى مساحة التطبيق الخاصة ثم يربطها بسجل العملية. */
    suspend fun fromJson(context: Context, dao: LedgerDao, text: String): Unit = withContext(Dispatchers.IO) {
        val root = JSONObject(text)
        val entries = root.optJSONArray("entries") ?: error("ملف النسخة لا يحتوي على العمليات")
        val directory = File(context.filesDir, "attachments").apply {
            if (!exists() && !mkdirs()) error("تعذر إنشاء مجلد المرفقات")
        }
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            if (!item.has("attachmentData") || item.isNull("attachmentData")) continue
            val bytes = Base64.decode(item.getString("attachmentData"), Base64.DEFAULT)
            val mime = item.optString("attachmentMime", "image/jpeg")
            val extension = when (mime.lowercase()) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> "jpg"
            }
            val file = File(directory, "attachment-${item.getLong("id")}.$extension")
            FileOutputStream(file).use { it.write(bytes) }
            val contentUri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.files", file
            )
            item.put("attachmentUri", contentUri.toString())
            item.remove("attachmentData")
            item.remove("attachmentMime")
        }
        fromJson(dao, root.toString())
    }

    suspend fun fromJson(dao: LedgerDao, text: String): Unit = withContext(Dispatchers.IO) {
        val root = JSONObject(text)

        require(root.optString("app") == "daftari") {
            "ملف النسخة الاحتياطية غير تابع لتطبيق ديوني"
        }

        val format = root.optInt("format", 1)
        require(format in 1..FORMAT_VERSION) {
            "إصدار ملف النسخة غير مدعوم"
        }

        require(root.has("customers") && root.has("entries")) {
            "ملف النسخة ناقص"
        }

        val cArr = root.getJSONArray("customers")
        val eArr = root.getJSONArray("entries")

        val customers = (0 until cArr.length()).map { i ->
            val o = cArr.getJSONObject(i)
            Customer(
                id = o.getLong("id"),
                name = o.getString("name"),
                phone = if (o.isNull("phone")) null else o.getString("phone"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                archived = o.optBoolean("archived", false)
            )
        }

        val entries = (0 until eArr.length()).map { i ->
            val o = eArr.getJSONObject(i)
            LedgerEntry(
                id = o.getLong("id"),
                customerId = o.getLong("customerId"),
                currencyId = o.getLong("currencyId"),
                amount = o.getLong("amount"),
                type = if (o.getInt("type") >= 0) 1 else -1,
                note = if (o.isNull("note")) null else o.getString("note"),
                date = o.getLong("date"),
                dueDate = if (!o.has("dueDate") || o.isNull("dueDate")) null else o.getLong("dueDate"),
                isClosing = o.optBoolean("isClosing", false),
                attachmentUri = o.optString("attachmentUri").takeIf { it.isNotBlank() && it != "null" }
            )
        }

        val customerIds = customers.map { it.id }.toSet()
        require(customers.map { it.id }.distinct().size == customers.size) {
            "يوجد تكرار في أرقام العملاء"
        }
        require(customers.all { it.name.isNotBlank() }) {
            "يوجد عميل بلا اسم"
        }
        require(entries.all { it.customerId in customerIds && it.currencyId in 1L..3L }) {
            "توجد حركة مرتبطة بعميل أو عملة غير صحيحة"
        }
        require(entries.map { it.id }.distinct().size == entries.size) {
            "يوجد تكرار في أرقام الحركات"
        }

        require(customers.all { it.name.isNotBlank() }) {
            "توجد أسماء عملاء فارغة في النسخة"
        }
        require(
            customers.map { it.name.trim().lowercase() }.distinct().size == customers.size
        ) {
            "توجد أسماء عملاء مكررة في النسخة"
        }

        val currencies = if (root.has("currencies")) {
            val array = root.getJSONArray("currencies")
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                CurrencyEntity(item.getLong("id"), item.getString("code"))
            }
        } else {
            listOf(
                CurrencyEntity(1L, "YER"),
                CurrencyEntity(2L, "SAR"),
                CurrencyEntity(3L, "USD")
            )
        }

        require(currencies.map { it.id }.distinct().size == currencies.size) {
            "توجد عملات مكررة في النسخة"
        }
        require(
            currencies.any { it.id == 1L && it.code == "YER" } &&
            currencies.any { it.id == 2L && it.code == "SAR" } &&
            currencies.any { it.id == 3L && it.code == "USD" }
        ) {
            "بيانات العملات غير مكتملة"
        }

        require(entries.all { entry -> currencies.any { it.id == entry.currencyId } }) {
            "توجد عملية مرتبطة بعملة غير موجودة"
        }

        require(entries.all { it.amount > 0L }) {
            "توجد مبالغ غير صالحة في النسخة الاحتياطية"
        }
        require(entries.all { it.type == 1 || it.type == -1 }) {
            "توجد أنواع عمليات غير معروفة في النسخة الاحتياطية"
        }

        dao.restoreAll(customers, entries, currencies)

        if (root.has("settings")) {
            val settings = root.getJSONObject("settings")
            AppSettings.restoreBackupSettings(settings)
        }
    }


    suspend fun exportTo(context: Context, dao: LedgerDao, uri: Uri) {
        val root = JSONObject(toJson(dao))
        val entries = root.getJSONArray("entries")

        withContext(Dispatchers.IO) {
            val attachments = mutableListOf<Pair<String, ByteArray>>()

            for (i in 0 until entries.length()) {
                val item = entries.getJSONObject(i)
                if (item.isNull("attachmentUri")) continue

                val source = Uri.parse(item.getString("attachmentUri"))
                val mime = context.contentResolver.getType(source).orEmpty()
                val ext = when (mime.lowercase()) {
                    "image/png" -> "png"
                    "image/webp" -> "webp"
                    "image/gif" -> "gif"
                    else -> "jpg"
                }

                val name = "attachments/${item.getLong("id")}.$ext"
                val data = context.contentResolver.openInputStream(source)?.use {
                    it.readBytes()
                } ?: error("تعذر قراءة مرفق الحركة ${item.getLong("id")}")

                item.put("attachmentUri", name)
                attachments.add(name to data)
            }

            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                ZipOutputStream(output).use { zip ->
                    zip.putNextEntry(ZipEntry("backup.json"))
                    zip.write(root.toString().toByteArray(Charsets.UTF_8))
                    zip.closeEntry()

                    for ((name, data) in attachments) {
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(data)
                        zip.closeEntry()
                    }
                }
            } ?: error("تعذر إنشاء ملف النسخة الاحتياطية")
        }

        AppSettings.setLastBackup(System.currentTimeMillis())
    }

    suspend fun importFrom(context: Context, dao: LedgerDao, uri: Uri) {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use {
                it.readBytes()
            } ?: error("تعذر قراءة ملف النسخة الاحتياطية")
        }

        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            withContext(Dispatchers.IO) {
                var json: String? = null
                val restored = mutableMapOf<String, File>()
                val directory = File(context.filesDir, "attachments")
                if (!directory.exists()) directory.mkdirs()

                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name

                        val safeName = name == "backup.json" ||
                            (name.startsWith("attachments/") &&
                             name.substringAfter("attachments/").matches(
                                 Regex("[A-Za-z0-9_-]+\\.(jpg|png|webp|gif)")
                             ))
                        require(safeName) {
                            "اسم أو مسار ملف غير آمن داخل النسخة"
                        }

                        val data = zip.readBytes()

                        if (!entry.isDirectory && name == "backup.json") {
                            json = data.toString(Charsets.UTF_8)
                        } else if (!entry.isDirectory && name.startsWith("attachments/")) {
                            val filename = name.substringAfterLast('/')
                            require(filename.isNotBlank()) { "اسم مرفق غير صالح" }
                            val file = File(directory, filename)
                            FileOutputStream(file).use { it.write(data) }
                            restored[name] = file
                        }
                        zip.closeEntry()
                    }
                }

                val text = json ?: error("ملف النسخة لا يحتوي على بيانات")
                val root = JSONObject(text)
                val entries = root.getJSONArray("entries")

                for (i in 0 until entries.length()) {
                    val item = entries.getJSONObject(i)
                    if (item.isNull("attachmentUri")) continue

                    val name = item.getString("attachmentUri")
                    if (!name.startsWith("attachments/")) continue

                    val file = restored[name] ?: error("أحد مرفقات النسخة غير موجود")
                    val contentUri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.files",
                        file
                    )
                    item.put("attachmentUri", contentUri.toString())
                }

                fromJson(dao, root.toString())
            }
        } else {
            fromJson(context, dao, bytes.toString(Charsets.UTF_8))
        }
    }

}
