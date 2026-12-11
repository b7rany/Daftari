package com.daftari.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.room.Dao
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
    val createdAt: Long = System.currentTimeMillis()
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
    val isClosing: Boolean = false
)

data class CustomerBalance(
    val id: Long,
    val name: String,
    val phone: String?,
    val balance: Long,
    val lastDate: Long?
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
        GROUP BY c.id
        ORDER BY c.name COLLATE NOCASE
        """
    )
    abstract fun customersWithBalance(currencyId: Long): Flow<List<CustomerBalance>>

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

    // ----- النسخ الاحتياطي -----
    @Query("SELECT * FROM customers")
    abstract suspend fun allCustomers(): List<Customer>

    @Query("SELECT * FROM transactions")
    abstract suspend fun allEntries(): List<LedgerEntry>

    @Insert
    abstract suspend fun insertCustomers(list: List<Customer>)

    @Insert
    abstract suspend fun insertEntries(list: List<LedgerEntry>)

    @Query("DELETE FROM transactions")
    abstract suspend fun deleteAllEntries()

    @Query("DELETE FROM customers")
    abstract suspend fun deleteAllCustomers()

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
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao
}

object Db {
    @Volatile
    private var instance: AppDatabase? = null

    fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
            context.applicationContext, AppDatabase::class.java, "daftari.db"
        ).addCallback(object : RoomDatabase.Callback() {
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
        _lastBackup.value = prefs.getLong("last_backup", 0L)
        _lastSync.value = prefs.getLong("last_sync", 0L)
        _hideBalances.value = prefs.getBoolean("hide_balances", false)
        _customerSort.value = prefs.getInt("customer_sort", 0)
        _backgroundUri.value = prefs.getString("background_uri", "") ?: ""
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

    suspend fun toJson(dao: LedgerDao): String = withContext(Dispatchers.IO) {
        val customers = JSONArray()
        dao.allCustomers().forEach {
            customers.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("phone", it.phone ?: JSONObject.NULL)
                    .put("createdAt", it.createdAt)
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
            )
        }
        JSONObject()
            .put("app", "daftari")
            .put("format", 1)
            .put("createdAt", System.currentTimeMillis())
            .put("customers", customers)
            .put("entries", entries)
            .toString()
    }

    suspend fun fromJson(dao: LedgerDao, text: String): Unit = withContext(Dispatchers.IO) {
        val root = JSONObject(text)
        val cArr = root.getJSONArray("customers")
        val eArr = root.getJSONArray("entries")

        val customers = (0 until cArr.length()).map { i ->
            val o = cArr.getJSONObject(i)
            Customer(
                id = o.getLong("id"),
                name = o.getString("name"),
                phone = if (o.isNull("phone")) null else o.getString("phone"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis())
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
                isClosing = o.optBoolean("isClosing", false)
            )
        }
        dao.restore(customers, entries)
    }

    suspend fun exportTo(context: Context, dao: LedgerDao, uri: Uri) {
        val json = toJson(dao)
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(json.toByteArray(Charsets.UTF_8))
            } ?: error("cannot open file")
        }
        AppSettings.setLastBackup(System.currentTimeMillis())
    }

    suspend fun importFrom(context: Context, dao: LedgerDao, uri: Uri) {
        val text = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: error("cannot open file")
        }
        fromJson(dao, text)
    }
}
