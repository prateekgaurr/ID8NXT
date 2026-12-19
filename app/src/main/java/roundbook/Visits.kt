package roundbook.visits

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

data class Visit(val id: String, val shop: String, val note: String, val time: String, val status: Status)

class Visits private constructor(context: Context) : SQLiteOpenHelper(context, "visits.db", null, 1) {
    companion object {
        private var instance: Visits? = null
        @Synchronized fun get(context: Context) =
            instance ?: Visits(context.applicationContext).also { instance = it }
    }

    val changes = MutableStateFlow(0)
    private val work = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val network = context.getSystemService(ConnectivityManager::class.java)
    val connected = MutableStateFlow(false)
    val running = MutableStateFlow(emptySet<String>())
    val problems = MutableStateFlow(emptyMap<String, String>())
    val manualSync = MutableStateFlow(false)
    private val locks = Array(32) { Mutex() }

    private fun checkNetwork() {
        val caps = network.getNetworkCapabilities(network.activeNetwork)
        val available = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        if (connected.compareAndSet(!available, available) && available) drain()
    }

    init {
        network.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = checkNetwork()
            override fun onLost(n: Network) = checkNetwork()
        })
        checkNetwork()
    }

    fun drain(manual: Boolean = false) {
        if (BuildConfig.SERVER.isBlank()) return
        if (manual && !manualSync.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (manual) recover(true)
                val pending = rows("status", "Pending")
                pending.chunked(5).forEach { batch ->
                    coroutineScope { batch.forEach { launch { sync(it.id) } } }
                }
            } finally {
                if (manual) manualSync.value = false
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE visits(id TEXT PRIMARY KEY, shop TEXT, note TEXT, stamp TEXT, day TEXT, status TEXT)")
        db.execSQL("CREATE INDEX by_day ON visits(day)")
        db.execSQL("CREATE INDEX by_status ON visits(status)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun rows(field: String, value: String): List<Visit> =
        readableDatabase.rawQuery("SELECT id,shop,note,stamp,status FROM visits WHERE $field=? ORDER BY rowid DESC", arrayOf(value)).use {
            buildList {
                while (it.moveToNext()) add(Visit(it.getString(0), it.getString(1), it.getString(2),
                    it.getString(3), Status.valueOf(it.getString(4))))
            }
        }

    fun save(shop: String, note: String) {
        val id = UUID.randomUUID().toString()
        val now = ZonedDateTime.now()
        writableDatabase.execSQL("INSERT INTO visits VALUES(?,?,?,?,?,?)",
            arrayOf(id, shop, note, now.toOffsetDateTime().toString(), now.toLocalDate().toString(), "Pending"))
        changes.update { it + 1 }
        // A scheduling failure after commit must never prompt a second insert.
        runCatching { enqueue(id) }
        if (connected.value) scope.launch { sync(id) }
    }

    private fun enqueue(id: String) {
        if (BuildConfig.SERVER.isBlank()) return
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf("id" to id))
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(id, ExistingWorkPolicy.KEEP, request)
    }

    fun recover(manual: Boolean = false) {
        if (manual) {
            writableDatabase.execSQL("UPDATE visits SET status='Pending' WHERE status='Rejected'")
            changes.update { it + 1 }
        }
        rows("status", "Pending").forEach { enqueue(it.id) }
    }

    fun scheduleRecovery() {
        if (BuildConfig.SERVER.isBlank()) return
        work.enqueueUniquePeriodicWork("repair", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).build())
        recover()
    }

    suspend fun sync(id: String): Boolean = locks[id.hashCode() and 31].withLock {
        if (BuildConfig.SERVER.isBlank()) return true
        val visit = rows("id", id).singleOrNull() ?: return true
        if (visit.status != Status.Pending) return true
        running.update { it + id }
        try {
            send(visit)
        } catch (e: java.io.IOException) {
            val reason = when (e) {
                is java.net.UnknownHostException -> "Couldn’t resolve server address"
                is java.net.SocketTimeoutException -> "Server timed out"
                is javax.net.ssl.SSLException -> "Secure connection failed"
                else -> "Connection failed (${e.javaClass.simpleName})"
            }
            problems.update { it + (id to reason) }
            false
        } finally {
            running.update { it - id }
        }
    }

    private fun send(visit: Visit): Boolean {
        val id = visit.id
        val body = JSONObject().put("id", id).put("shop", visit.shop)
            .put("note", visit.note).put("visitedAt", visit.time).toString()
        var code = 0
        val status = upload(BuildConfig.SERVER, id, body) { code = it }
        problems.update { if (status == Status.Synced) it - id else it + (id to "Server returned HTTP $code") }
        if (status == Status.Pending) return false
        writableDatabase.execSQL("UPDATE visits SET status=? WHERE id=?", arrayOf(status.name, id))
        changes.update { it + 1 }
        return true
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val db = Visits.get(applicationContext)
            val id = inputData.getString("id")
            if (id == null) db.recover()
            else if (!db.sync(id)) return@withContext Result.retry()
            Result.success()
        } catch (_: java.io.IOException) {
            Result.retry()
        } catch (_: android.database.sqlite.SQLiteException) {
            Result.retry()
        }
    }
}
