package roundbook.visits

import androidx.activity.enableEdgeToEdge
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

private val ink = Color(0xFF103E37)
private val green = Color(0xFF087963)
private val mint = Color(0xFFC3F5CE)
private val muted = Color(0xFF586C66)
private val paper = Color(0xFFF5F7F2)
private val shape = RoundedCornerShape(20.dp)

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        val db = Visits.get(this)
        if (db.connected.value) db.drain()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val db = Visits.get(this)
        setContent {
            MaterialTheme(lightColorScheme(primary = green, background = paper, onSurface = ink)) {
                Surface(Modifier.fillMaxSize(), color = paper) {
                    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
                        var form by rememberSaveable { mutableStateOf(false) }
                        LaunchedEffect(db) { withContext(Dispatchers.IO) { db.scheduleRecovery() } }
                        if (form) Entry(db) { form = false }
                        else Journal(db) { form = true }
                    }
                }
            }
        }
    }
}

@Composable
private fun Storefront(size: Int) {
    Canvas(Modifier.size(size.dp)) {
        val u = this.size.width / 32
        drawRoundRect(ink, Offset(4*u,10*u), Size(24*u,19*u), CornerRadius(3*u))
        drawRect(mint, Offset(8*u,18*u), Size(8*u,7*u))
        drawRect(mint, Offset(19*u,18*u), Size(5*u,11*u))
        repeat(5) {
            val x = (1+6*it)*u
            val color = if (it%2 == 0) green else Color(0xFF77CEA0)
            drawRect(color, Offset(x,4*u), Size(6*u,8*u))
            drawCircle(color, 3*u, Offset(x+3*u,12*u))
        }
    }
}

@Composable
private fun ColumnScope.Journal(db: Visits, add: () -> Unit) {
    val version by db.changes.collectAsState()
    var day by remember { mutableStateOf(LocalDate.now()) }
    var visits by remember { mutableStateOf(emptyList<Visit>()) }
    val online by db.connected.collectAsState()
    val running by db.running.collectAsState()
    val manual by db.manualSync.collectAsState()
    val problems by db.problems.collectAsState()
    val busy = manual || running.isNotEmpty()
    var total by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { day = LocalDate.now(); delay(10000) }
    }
    LaunchedEffect(day, version) {
        visits = withContext(Dispatchers.IO) { db.rows("day", day.toString()) }
    }
    LaunchedEffect(version) {
        total = withContext(Dispatchers.IO) {
            db.rows("status", "Pending").size + db.rows("status", "Rejected").size
        }
    }
    val pending = visits.count { it.status != Status.Synced }
    Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
        Storefront(30)
        Text("  Roundbook", fontWeight = FontWeight.Bold, fontSize = 21.sp, modifier = Modifier.weight(1f))
        Text(day.format(DateTimeFormatter.ofPattern("EEE, d MMM")), color = muted)
    }
    Column(Modifier.fillMaxWidth().background(ink, shape).padding(22.dp)) {
        Text("TODAY’S VISITS", color = mint, letterSpacing = 2.sp, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(visits.size.toString(), color = Color.White, fontSize = 50.sp, fontWeight = FontWeight.Bold)
        LinearProgressIndicator(progress = { (visits.size-pending).toFloat()/visits.size.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth(), color = mint, trackColor = Color(0xFF376058))
        Spacer(Modifier.height(14.dp))
        Text("${visits.size-pending} synced    •    $pending unsynced", color = Color.White)
    }
    Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Visit log", fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (BuildConfig.SERVER.isNotBlank() && (total > 0 || busy)) {
            TextButton(onClick = { db.drain(true) }, enabled = !busy) {
                Text(if (busy) "Syncing…" else "↻  Sync now")
            }
        }
    }
    if (visits.isEmpty()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.background(mint, CircleShape).padding(18.dp)) { Storefront(42) }
            Spacer(Modifier.height(16.dp))
            Text("No visits yet", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("Log your first shop, even offline.", color = muted)
        }
    } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(visits, key = { it.id }) { visit ->
            Row(Modifier.fillMaxWidth().background(Color.White, shape).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(OffsetDateTime.parse(visit.time).format(DateTimeFormatter.ofPattern("h:mm a")), color = muted, fontSize = 12.sp)
                    Text(visit.shop, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (visit.note.isNotEmpty()) Text(visit.note, color = muted)
                }
                val (label, color) = if (visit.id in running) "Syncing…" to green else when (visit.status) {
                    Status.Pending -> "◷  Pending" to Color(0xFF885200)
                    Status.Synced -> "✓  Synced" to green
                    Status.Rejected -> "!  Failed" to Color(0xFFAC3030)
                }
                Text(label, Modifier.background(color.copy(alpha = .09f), CircleShape).padding(10.dp,6.dp),
                    color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (total > 0) {
        val reason = problems.values.firstOrNull()
        Text(when {
            BuildConfig.SERVER.isBlank() -> "Saved locally. Configure visitServer to enable sync."
            busy -> "Syncing visits • $total remaining"
            !online -> "Offline • $total saved locally. Sync resumes when online."
            reason != null -> "$reason • $total unsynced across all days"
            else -> "Online • $total unsynced across all days. Tap Sync now to retry."
        }, color = muted, fontSize = 13.sp)
    }
    Action("+   Log visit", true, add)
}

@Composable
private fun Action(label: String, enabled: Boolean, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).height(56.dp),
        shape = RoundedCornerShape(16.dp)) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Entry(db: Visits, close: () -> Unit) {
    var shop by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler { if (!saving) close() }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = close, enabled = !saving) { Text("←  Today") }
        Text("Log visit", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("The date and time are recorded when you save.", color = muted)
        OutlinedTextField(shop, { shop = it.take(120) }, Modifier.fillMaxWidth(), enabled = !saving,
            label = { Text("Shop name") }, singleLine = true, shape = shape)
        OutlinedTextField(note, { note = it.take(1000) }, Modifier.fillMaxWidth(), enabled = !saving,
            label = { Text("Notes (optional)") }, minLines = 4, shape = shape)
        Text("Works offline. Visits sync automatically when connected.", color = muted)
        if (error) Text("Couldn’t save on this device. Check available storage and try again.", color = MaterialTheme.colorScheme.error)
        Action(if (saving) "Saving…" else "Save visit", shop.isNotBlank() && !saving) {
            saving = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { db.save(shop.trim(), note.trim()) }
                    close()
                } catch (_: android.database.SQLException) { error = true }
                finally { saving = false }
            }
        }
    }
}
