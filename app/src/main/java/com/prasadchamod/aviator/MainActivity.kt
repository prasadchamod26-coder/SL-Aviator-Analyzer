package com.prasadchamod.aviator

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private data class AppUpdate(val version: String, val apkUrl: String)
private data class ExternalRound(val multiplier: Double, val timeUtc: String)
private data class ForecastRecord(
    val createdAt: Long,
    val predicted: Double,
    val sampleCount: Int,
    val actual: Double? = null,
    val settledAt: Long? = null
)

class MainActivity : ComponentActivity() {
    private var downloadMonitorJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val stored = getPreferences(MODE_PRIVATE).getString("round_history", "[]") ?: "[]"
        val initial = runCatching {
            val array = JSONArray(stored)
            List(array.length()) { array.getDouble(it) }.filter { it.isFinite() && it >= 1.0 }
        }.getOrDefault(emptyList())

        setContent {
            MaterialTheme {
                val history = remember { mutableStateListOf<Double>().apply { addAll(initial) } }
                var entry by remember { mutableStateOf("") }
                var error by remember { mutableStateOf<String?>(null) }
                var update by remember { mutableStateOf<AppUpdate?>(null) }
                var updateStatus by remember { mutableStateOf("යාවත්කාලීන පරීක්ෂා කරමින්…") }
                var checking by remember { mutableStateOf(true) }
                var externalRounds by remember { mutableStateOf<List<ExternalRound>>(emptyList()) }
                var externalStatus by remember { mutableStateOf("බාහිර දත්ත ලබාගෙන නැහැ.") }
                var externalLoading by remember { mutableStateOf(false) }
                val forecastHistory = remember { mutableStateListOf<ForecastRecord>().apply { addAll(loadForecasts()) } }
                var actualEntry by remember { mutableStateOf("") }
                var forecastMessage by remember { mutableStateOf<String?>(null) }

                suspend fun refreshExternalHistory() {
                    externalLoading = true
                    externalStatus = "GameData365 වෙතින් දත්ත ලබාගනිමින්…"
                    try {
                        val fetched = withContext(Dispatchers.IO) {
                            val connection = URL("https://gamedata365.com/games/aviator_1x").openConnection() as HttpURLConnection
                            try {
                                connection.requestMethod = "GET"
                                connection.connectTimeout = 12000
                                connection.readTimeout = 12000
                                connection.setRequestProperty("User-Agent", "SL-Aviator-Analyzer/0.1")
                                connection.setRequestProperty("Accept", "text/html")
                                if (connection.responseCode != 200) error("HTTP " + connection.responseCode)
                                val html = connection.inputStream.bufferedReader().use { it.readText() }
                                val grid = Regex("""(?s)<ol class="cr2-tiles"[^>]*>(.*?)</ol>""").find(html)?.groupValues?.get(1)
                                    ?: error("Public history section not found")
                                val tilePattern = Regex("title=\"([0-9]+(?:\\.[0-9]+)?)×\\s*·\\s*([0-9:]+)\"")
                                val rounds = tilePattern.findAll(grid).mapNotNull { match ->
                                    val multiplier = match.groupValues[1].toDoubleOrNull()
                                    val time = match.groupValues[2]
                                    if (multiplier != null && multiplier >= 1.0) ExternalRound(multiplier, time) else null
                                }.toList()
                                if (rounds.isEmpty()) error("No rounds found in public history")
                                rounds
                            } finally { connection.disconnect() }
                        }
                        externalRounds = fetched
                        externalStatus = "සාර්ථකයි: " + fetched.size + " rounds • UTC වේලාවන්"
                    } catch (e: Exception) {
                        externalStatus = "දත්ත ලබාගැනීම අසාර්ථකයි: " + (e.message ?: "Internet පරීක්ෂා කරන්න")
                    } finally { externalLoading = false }
                }

                fun persist() {
                    val array = JSONArray()
                    history.forEach { array.put(it) }
                    getPreferences(MODE_PRIVATE).edit().putString("round_history", array.toString()).apply()
                }

                suspend fun checkUpdate() {
                    checking = true
                    updateStatus = "යාවත්කාලීන පරීක්ෂා කරමින්…"
                    try {
                        val latest = withContext(Dispatchers.IO) {
                            val connection = URL("https://api.github.com/repos/prasadchamod26-coder/SL-Aviator-Analyzer/releases/latest")
                                .openConnection() as HttpURLConnection
                            try {
                                connection.requestMethod = "GET"
                                connection.connectTimeout = 10000
                                connection.readTimeout = 10000
                                connection.setRequestProperty("Accept", "application/vnd.github+json")
                                connection.setRequestProperty("User-Agent", "SL-Aviator-Analyzer")
                                if (connection.responseCode != 200) return@withContext null
                                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                                val version = json.optString("tag_name").removePrefix("v")
                                val assets = json.optJSONArray("assets") ?: JSONArray()
                                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                                    .firstOrNull { it.optString("name") == "app-release.apk" }
                                if (version.isBlank() || apk == null) null
                                else AppUpdate(version, apk.getString("browser_download_url"))
                            } finally {
                                connection.disconnect()
                            }
                        }
                        update = latest?.takeIf { isNewerVersion(it.version, BuildConfig.VERSION_NAME) }
                        updateStatus = when {
                            latest == null -> "දැනට පරීක්ෂා කළ නොහැක. පසුව නැවත උත්සාහ කරන්න."
                            update != null -> "නව version එකක් තිබේ: ${update!!.version}"
                            else -> "ඔබ භාවිතා කරන්නේ නවතම version එකයි."
                        }
                    } catch (_: Exception) {
                        updateStatus = "Update පරීක්ෂා කිරීම අසාර්ථකයි. Internet සම්බන්ධතාව පරීක්ෂා කරන්න."
                    } finally {
                        checking = false
                    }
                }

                LaunchedEffect(Unit) { checkUpdate(); refreshExternalHistory() }

                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("SL Aviator Analyzer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Version ${BuildConfig.VERSION_NAME} • Round history • Local analysis", style = MaterialTheme.typography.bodyMedium)

                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("App Update", fontWeight = FontWeight.SemiBold)
                                Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { lifecycleScope.launch { checkUpdate() } }, enabled = !checking) {
                                        Text("Check updates")
                                    }
                                    update?.let { available ->
                                        Button(onClick = { downloadAndInstall(available.apkUrl) }) {
                                            Text("Update ${available.version}")
                                        }
                                    }
                                }
                            }
                        }

                        Card {
                            Column(Modifier.padding(14.dp)) {
                                Text("දත්ත සටහන් කරන්න", fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = entry,
                                        onValueChange = { entry = it; error = null },
                                        label = { Text("Multiplier (උදා: 1.25)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(onClick = {
                                        val value = entry.trim().replace(',', '.').toDoubleOrNull()
                                        if (value == null || !value.isFinite() || value < 1.0) {
                                            error = "1.00 හෝ ඊට වැඩි නිවැරදි අගයක් ඇතුළත් කරන්න."
                                        } else {
                                            history.add(value)
                                            persist()
                                            entry = ""
                                            error = null
                                        }
                                    }, modifier = Modifier.padding(top = 8.dp)) { Text("Add") }
                                }
                                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        }

                        val count = history.size
                        val average = if (count > 0) history.average() else 0.0
                        val underTwo = if (count > 0) history.count { it < 2.0 }.toDouble() / count * 100 else 0.0
                        Card {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("සංඛ්‍යාන සාරාංශය", fontWeight = FontWeight.SemiBold)
                                Text("Rounds: $count")
                                Text("Average: " + String.format(Locale.US, "%.2fx", average))
                                Text("Below 2x: " + String.format(Locale.US, "%.1f%%", underTwo))
                                Text("2x–5x: " + history.count { it >= 2.0 && it < 5.0 } +
                                    "  •  5x–10x: " + history.count { it >= 5.0 && it < 10.0 } +
                                    "  •  10x+: " + history.count { it >= 10.0 })
                            }
                        }

                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("බාහිර 1XBET Aviator දත්ත", fontWeight = FontWeight.SemiBold)
                                Text("මූලාශ්‍රය: GameData365 • Spribe 1xBet Aviator • අවසන් rounds 50", style = MaterialTheme.typography.bodySmall)
                                Text("මෙය 1XBET හි ඔබේම table එක නොවිය හැක. ඔබේ පුද්ගලික Round History එකට එකතු නොකර වෙනම පෙන්වයි.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { lifecycleScope.launch { refreshExternalHistory() } }, enabled = !externalLoading) { Text(if (externalLoading) "Loading…" else "Refresh public data") }
                                    Text(externalStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                }
                                if (externalRounds.isNotEmpty()) {
                                    val externalAverage = externalRounds.map { it.multiplier }.average()
                                    Text("Loaded: " + externalRounds.size + " • Average: " + String.format(Locale.US, "%.2fx", externalAverage), style = MaterialTheme.typography.bodySmall)
                                    externalRounds.take(10).forEachIndexed { index, round ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("#" + (index + 1) + " • " + round.timeUtc + " UTC", style = MaterialTheme.typography.bodySmall)
                                            Text(String.format(Locale.US, "%.2fx", round.multiplier), fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                                if (externalRounds.isNotEmpty()) {
                                    val patterns = analyzeExternalPatterns(externalRounds)
                                    Text("රටා විශ්ලේෂණය", fontWeight = FontWeight.SemiBold)
                                    Text("සාමාන්‍යය: " + String.format(Locale.US, "%.2fx", patterns.average) +
                                        " • මධ්‍ය අගය: " + String.format(Locale.US, "%.2fx", patterns.median) +
                                        " • උපරිමය: " + String.format(Locale.US, "%.2fx", patterns.maximum),
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("Multiplier පරාස: <2x " + patterns.below2 +
                                        " (" + percentText(patterns.below2Rate) + ")" +
                                        " • 2–5x " + patterns.from2To5 +
                                        " • 5–10x " + patterns.from5To10 +
                                        " • 10x+ " + patterns.atLeast10,
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("අලුත්ම " + patterns.recentCount + " rounds: 2x ට අඩු " +
                                        percentText(patterns.recentBelow2Rate) +
                                        " • සම්පූර්ණ දත්ත: " + percentText(patterns.below2Rate),
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("අලුත්ම round සිට 2x ට අඩු අනුක්‍රමය: " + patterns.currentBelow2Streak +
                                        " • දත්ත තුළ දිගම අනුක්‍රමය: " + patterns.longestBelow2Streak,
                                        style = MaterialTheme.typography.bodySmall)
                                    val difference = patterns.recentBelow2Rate - patterns.below2Rate
                                    val observation = when {
                                        difference >= 0.10 -> "අලුත්ම rounds වල 2x ට අඩු ප්‍රතිශතය සම්පූර්ණ sample එකට වඩා වැඩියි."
                                        difference <= -0.10 -> "අලුත්ම rounds වල 2x ට අඩු ප්‍රතිශතය සම්පූර්ණ sample එකට වඩා අඩුයි."
                                        else -> "අලුත්ම rounds සහ සම්පූර්ණ sample එක අතර විශාල වෙනසක් නොපෙනේ."
                                    }
                                    Text("නිරීක්ෂණය: " + observation, style = MaterialTheme.typography.bodySmall)
                                    Text("මෙය පසුගිය rounds වල සංඛ්‍යාන රටාවක් පමණයි; ඊළඟ round එකේ ප්‍රතිඵලය කියාදෙන්නේ නැහැ.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)

                                    Divider()
                                    Text("ඊළඟ Round Multiplier අනුමානය", fontWeight = FontWeight.SemiBold)
                                    Text("අවසන් rounds 30 හෝ තිබෙන සියලු rounds වල median අගය මත පදනම් වූ baseline estimate එකක්. මෙය ජයග්‍රහණ සංඥාවක් නොවේ.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val pendingForecast = forecastHistory.firstOrNull { it.actual == null }
                                    if (pendingForecast == null) {
                                        Button(
                                            onClick = {
                                                val sample = externalRounds.take(30).map { it.multiplier }.sorted()
                                                if (sample.size < 10) {
                                                    forecastMessage = "අනුමානයක් සෑදීමට අවම වශයෙන් rounds 10ක් අවශ්‍යයි."
                                                } else {
                                                    val middle = sample.size / 2
                                                    val estimate = if (sample.size % 2 == 0) {
                                                        (sample[middle - 1] + sample[middle]) / 2.0
                                                    } else sample[middle]
                                                    forecastHistory.add(0, ForecastRecord(System.currentTimeMillis(), estimate, sample.size))
                                                    while (forecastHistory.size > 200) forecastHistory.removeAt(forecastHistory.lastIndex)
                                                    saveForecasts(forecastHistory.toList())
                                                    forecastMessage = "අනුමානය සුරැකුවා. Round එක අවසන් වූ පසු සැබෑ multiplier එක ඇතුළත් කරන්න."
                                                }
                                            },
                                            enabled = !externalLoading
                                        ) { Text("ඊළඟ Round එක අනුමාන කරන්න") }
                                    } else {
                                        Text("සුරැකි අනුමානය: " + String.format(Locale.US, "%.2fx", pendingForecast.predicted),
                                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("දත්ත sample: ${pendingForecast.sampleCount} rounds • අනුමානය වෙනස් නොකර සුරැකී ඇත.",
                                            style = MaterialTheme.typography.bodySmall)
                                        OutlinedTextField(
                                            value = actualEntry,
                                            onValueChange = { actualEntry = it; forecastMessage = null },
                                            label = { Text("Round එකේ සැබෑ multiplier එක") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Button(onClick = {
                                            val actual = actualEntry.trim().replace(',', '.').toDoubleOrNull()
                                            if (actual == null || !actual.isFinite() || actual < 1.0) {
                                                forecastMessage = "1.00 හෝ ඊට වැඩි නිවැරදි multiplier එකක් ඇතුළත් කරන්න."
                                            } else {
                                                val index = forecastHistory.indexOfFirst { it.actual == null }
                                                if (index >= 0) {
                                                    forecastHistory[index] = forecastHistory[index].copy(actual = actual, settledAt = System.currentTimeMillis())
                                                    saveForecasts(forecastHistory.toList())
                                                    actualEntry = ""
                                                    forecastMessage = "Round ප්‍රතිඵලය සුරැකුවා. ඊළඟ අනුමානය දැන් සෑදිය හැක."
                                                }
                                            }
                                        }) { Text("ප්‍රතිඵලය සසඳන්න") }
                                    }
                                    forecastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    val completedForecasts = forecastHistory.filter { it.actual != null }
                                    if (completedForecasts.isNotEmpty()) {
                                        val meanAbsoluteError = completedForecasts.map { kotlin.math.abs(it.predicted - (it.actual ?: it.predicted)) }.average()
                                        val within10 = completedForecasts.count {
                                            val actual = it.actual ?: it.predicted
                                            kotlin.math.abs(it.predicted - actual) / actual <= 0.10
                                        }
                                        val within25 = completedForecasts.count {
                                            val actual = it.actual ?: it.predicted
                                            kotlin.math.abs(it.predicted - actual) / actual <= 0.25
                                        }
                                        Text("අනුමාන නිරවද්‍යතා වාර්තාව", fontWeight = FontWeight.SemiBold)
                                        Text("සසඳා අවසන් rounds: ${completedForecasts.size} • සාමාන්‍ය absolute error: " +
                                            String.format(Locale.US, "%.2fx", meanAbsoluteError), style = MaterialTheme.typography.bodySmall)
                                        Text("සැබෑ අගයට 10% ඇතුළත: $within10 • 25% ඇතුළත: $within25",
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (forecastHistory.isNotEmpty()) {
                                        Text("අවසන් අනුමාන", fontWeight = FontWeight.SemiBold)
                                        forecastHistory.take(5).forEach { record ->
                                            val actual = record.actual
                                            val resultText = if (actual == null) "ප්‍රතිඵලය බලාපොරොත්තුවෙන්" else {
                                                val diff = kotlin.math.abs(record.predicted - actual)
                                                "සැබෑ ${String.format(Locale.US, "%.2fx", actual)} • වෙනස ${String.format(Locale.US, "%.2fx", diff)}"
                                            }
                                            Text("අනුමානය ${String.format(Locale.US, "%.2fx", record.predicted)} → $resultText",
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Round history", fontWeight = FontWeight.SemiBold)
                            Text("Newest first ($count)")
                        }
                        if (history.isEmpty()) {
                            Text("තවම දත්ත නැහැ. Multiplier එකක් ඇතුළත් කර Add ඔබන්න.")
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                history.toList().asReversed().forEachIndexed { index, value ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("#" + (count - index))
                                        Text(String.format(Locale.US, "%.2fx", value), fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        Text(
                            "සටහන: මෙය ඉතිහාස දත්ත විශ්ලේෂණයක් පමණයි. ඊළඟ round එක නිවැරදිව කියාදීමට හෝ ජයග්‍රහණ සහතික කිරීමට නොහැක.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    private fun loadForecasts(): List<ForecastRecord> {
        val raw = getPreferences(MODE_PRIVATE).getString("forecast_history", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                val actualValue = item.optDouble("actual", Double.NaN)
                val settledValue = item.optLong("settledAt", 0L)
                ForecastRecord(
                    createdAt = item.optLong("createdAt"),
                    predicted = item.getDouble("predicted"),
                    sampleCount = item.optInt("sampleCount"),
                    actual = actualValue.takeIf { it.isFinite() },
                    settledAt = settledValue.takeIf { it > 0L }
                )
            }.filter { it.predicted.isFinite() && it.predicted >= 1.0 && it.sampleCount >= 1 }
        }.getOrDefault(emptyList())
    }

    private fun saveForecasts(records: List<ForecastRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(JSONObject().apply {
                put("createdAt", record.createdAt)
                put("predicted", record.predicted)
                put("sampleCount", record.sampleCount)
                put("actual", record.actual ?: JSONObject.NULL)
                put("settledAt", record.settledAt ?: JSONObject.NULL)
            })
        }
        getPreferences(MODE_PRIVATE).edit().putString("forecast_history", array.toString()).apply()
    }

    private fun downloadAndInstall(apkUrl: String) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            getPreferences(MODE_PRIVATE).edit().putString("pending_update_url", apkUrl).apply()
            val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            startActivity(settingsIntent)
            return
        }
        enqueueUpdateDownload(apkUrl)
    }

    private fun enqueueUpdateDownload(apkUrl: String) {
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("SL Aviator Analyzer update")
            .setDescription("Downloading app update…")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "sl-aviator-update.apk")
        val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = manager.enqueue(request)
        getPreferences(MODE_PRIVATE).edit()
            .putLong("pending_update_download", downloadId)
            .remove("pending_update_url")
            .apply()
    }

    override fun onResume() {
        super.onResume()
        val prefs = getPreferences(MODE_PRIVATE)
        val waitingUrl = prefs.getString("pending_update_url", null)
        if (waitingUrl != null &&
            (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())
        ) {
            enqueueUpdateDownload(waitingUrl)
        }

        downloadMonitorJob?.cancel()
        downloadMonitorJob = lifecycleScope.launch {
            while (isActive) {
                val downloadId = prefs.getLong("pending_update_download", -1L)
                if (downloadId != -1L) {
                    val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val query = DownloadManager.Query().setFilterById(downloadId)
                    manager.query(query).use { cursor ->
                        if (cursor.moveToFirst()) {
                            when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                                DownloadManager.STATUS_SUCCESSFUL -> {
                                    val apkUri = manager.getUriForDownloadedFile(downloadId)
                                    prefs.edit().remove("pending_update_download").apply()
                                    if (apkUri != null) {
                                        val install = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        startActivity(install)
                                    }
                                    return@launch
                                }
                                DownloadManager.STATUS_FAILED -> {
                                    prefs.edit().remove("pending_update_download").apply()
                                    return@launch
                                }
                            }
                        } else {
                            prefs.edit().remove("pending_update_download").apply()
                            return@launch
                        }
                    }
                }
                delay(1000)
            }
        }
    }

    override fun onPause() {
        downloadMonitorJob?.cancel()
        downloadMonitorJob = null
        super.onPause()
    }
}


private data class ExternalPatternStats(
    val average: Double,
    val median: Double,
    val maximum: Double,
    val below2: Int,
    val from2To5: Int,
    val from5To10: Int,
    val atLeast10: Int,
    val below2Rate: Double,
    val recentCount: Int,
    val recentBelow2Rate: Double,
    val currentBelow2Streak: Int,
    val longestBelow2Streak: Int
)

private fun analyzeExternalPatterns(roundsNewestFirst: List<ExternalRound>): ExternalPatternStats {
    require(roundsNewestFirst.isNotEmpty())
    val values = roundsNewestFirst.map { it.multiplier }
    val sorted = values.sorted()
    val middle = sorted.size / 2
    val median = if (sorted.size % 2 == 0) {
        (sorted[middle - 1] + sorted[middle]) / 2.0
    } else sorted[middle]
    val below2 = values.count { it < 2.0 }
    val recent = roundsNewestFirst.take(10)
    var longest = 0
    var current = 0
    roundsNewestFirst.asReversed().forEach { round ->
        if (round.multiplier < 2.0) {
            current += 1
            longest = maxOf(longest, current)
        } else {
            current = 0
        }
    }
    val newestStreak = roundsNewestFirst.takeWhile { it.multiplier < 2.0 }.size
    return ExternalPatternStats(
        average = values.average(),
        median = median,
        maximum = values.maxOrNull() ?: 0.0,
        below2 = below2,
        from2To5 = values.count { it >= 2.0 && it < 5.0 },
        from5To10 = values.count { it >= 5.0 && it < 10.0 },
        atLeast10 = values.count { it >= 10.0 },
        below2Rate = below2.toDouble() / values.size,
        recentCount = recent.size,
        recentBelow2Rate = recent.count { it.multiplier < 2.0 }.toDouble() / recent.size,
        currentBelow2Streak = newestStreak,
        longestBelow2Streak = longest
    )
}

private fun percentText(rate: Double): String = String.format(Locale.US, "%.1f%%", rate * 100.0)


private fun isNewerVersion(remote: String, current: String): Boolean {
    val remoteParts = remote.split('.').map { it.toIntOrNull() ?: 0 }
    val currentParts = current.split('.').map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(remoteParts.size, currentParts.size)) {
        val r = remoteParts.getOrElse(index) { 0 }
        val c = currentParts.getOrElse(index) { 0 }
        if (r != c) return r > c
    }
    return false
}
