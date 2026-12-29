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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
private data class ExternalRound(val roundId: String, val multiplier: Double, val timeUtc: String)
private data class ForecastRecord(
    val createdAt: Long,
    val predicted: Double,
    val sampleCount: Int,
    val actual: Double? = null,
    val settledAt: Long? = null,
    val sourceRoundId: String? = null,
    val targetRoundId: String? = null,
    val method: String = "Legacy baseline",
    val baselinePredicted: Double? = null,
    val confidenceScore: Int? = null,
    val confidenceLabel: String? = null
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
                var autoSyncEnabled by remember { mutableStateOf(getPreferences(MODE_PRIVATE).getBoolean("crashon_auto_sync", true)) }
                val forecastHistory = remember { mutableStateListOf<ForecastRecord>().apply { addAll(loadForecasts()) } }
                val coloronRounds = remember { mutableStateListOf<ColoronRound>().apply { addAll(loadColoronRounds()) } }
                var coloronPeriod by remember { mutableStateOf("") }
                var coloronPrice by remember { mutableStateOf("") }
                var coloronNumber by remember { mutableStateOf("") }
                var coloronEntryError by remember { mutableStateOf<String?>(null) }
                var forecastMessage by remember { mutableStateOf<String?>(null) }

                suspend fun refreshExternalHistory() {
                    if (externalLoading) return
                    externalLoading = true
                    externalStatus = "GameOnWorld Crashon දත්ත ලබාගනිමින්…"
                    try {
                        val fetched = withContext(Dispatchers.IO) {
                            val connection = URL("https://crash.gameonworld.ai/api/game/current").openConnection() as HttpURLConnection
                            try {
                                connection.requestMethod = "GET"
                                connection.connectTimeout = 10000
                                connection.readTimeout = 10000
                                connection.setRequestProperty("Accept", "application/json")
                                connection.setRequestProperty("Cache-Control", "no-cache")
                                connection.setRequestProperty("User-Agent", "SL-Crashon-Analyzer/" + BuildConfig.VERSION_NAME)
                                val code = connection.responseCode
                                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                                    ?.bufferedReader()?.use { it.readText() } ?: ""
                                if (code !in 200..299) error("Crashon HTTP " + code)
                                val live = JSONObject(body)
                                val roundsJson = live.optJSONArray("recent")
                                    ?: error("Crashon response එකේ recent rounds list එක නැහැ.")
                                val rounds = (0 until roundsJson.length()).mapNotNull { index ->
                                    val item = roundsJson.optJSONObject(index) ?: return@mapNotNull null
                                    val id = item.optString("roundId")
                                    val multiplier = item.optDouble("crashPoint", Double.NaN)
                                    val rawTime = item.opt("crashedAt")
                                    val timestamp = normalizeApiTimestampMillis(rawTime)
                                    val time = if (timestamp > 0L)
                                        java.time.Instant.ofEpochMilli(timestamp).toString() else ""
                                    if (id.isNotBlank() && multiplier.isFinite() && multiplier >= 1.0)
                                        ExternalRound(id, multiplier, time) else null
                                }.distinctBy { it.roundId }
                                    .sortedByDescending { parseUtcMillis(it.timeUtc) }
                                if (rounds.isEmpty()) error("Crashon recent rounds දත්ත හිස්.")
                                rounds
                            } finally {
                                connection.disconnect()
                            }
                        }
                        val archive = mergeRoundArchive(fetched)
                        externalRounds = archive
                        val pendingIndex = forecastHistory.indexOfFirst { it.actual == null && it.sourceRoundId != null }
                        if (pendingIndex >= 0) {
                            val pending = forecastHistory[pendingIndex]
                            val sourceIndex = fetched.indexOfFirst { it.roundId == pending.sourceRoundId }
                            // The API returns recent rounds newest-first. Prefer round order over device/API clocks.
                            val afterForecast = if (sourceIndex > 0) {
                                fetched[sourceIndex - 1]
                            } else {
                                fetched.filter { it.roundId != pending.sourceRoundId }
                                    .filter { round -> parseUtcMillis(round.timeUtc) > pending.createdAt }
                                    .minByOrNull { parseUtcMillis(it.timeUtc) }
                            }
                            if (afterForecast != null) {
                                forecastHistory[pendingIndex] = pending.copy(
                                    actual = afterForecast.multiplier,
                                    settledAt = System.currentTimeMillis(),
                                    targetRoundId = afterForecast.roundId
                                )
                                saveForecasts(forecastHistory.toList())
                                val accuracy = forecastAccuracyPercent(pending.predicted, afterForecast.multiplier)
                                forecastMessage = "Round " + afterForecast.roundId + " ප්‍රතිඵලය ලැබුණා • අනුමාන ගැළපීම: " +
                                    String.format(Locale.US, "%.1f%%", accuracy)
                            }
                        }
                        val hasPendingForecast = forecastHistory.any { it.actual == null && it.sourceRoundId != null }
                        val latestRound = fetched.first()
                        val alreadyForecastForLatest = forecastHistory.any { it.sourceRoundId == latestRound.roundId }
                        if (!hasPendingForecast && !alreadyForecastForLatest) {
                            val unified = UnifiedForecastEngine.analyze(archive.map { it.multiplier })
                            if (unified != null && !unified.shouldAbstain) {
                                forecastHistory.add(0, ForecastRecord(
                                    createdAt = System.currentTimeMillis(),
                                    predicted = unified.prediction,
                                    sampleCount = archive.size,
                                    sourceRoundId = latestRound.roundId,
                                    method = "Unified: ${unified.selectedModule} / ${unified.selectedMethod}",
                                    baselinePredicted = unified.baselinePrediction,
                                    confidenceScore = unified.confidenceScore,
                                    confidenceLabel = unified.confidenceLabel
                                ))
                                while (forecastHistory.size > 200) forecastHistory.removeAt(forecastHistory.lastIndex)
                                saveForecasts(forecastHistory.toList())
                                forecastMessage = "Unified Forecast: " + unified.selectedModule +
                                    " • " + (if (unified.accepted) "validated candidate" else "baseline fallback") +
                                    " • " + unified.confidenceLabel + " diagnostics" +
                                    " • Round " + latestRound.roundId + " ට පසු ඊළඟ round එක සඳහා."
                            } else {
                                forecastMessage = if (unified?.shouldAbstain == true)
                                    "අඩු diagnostics confidence නිසා Unified Engine අනුමානය නිකුත් කළේ නැහැ (abstain)."
                                else "විශ්ලේෂණයට අවම rounds 100ක් සහ ප්‍රමාණවත් holdout දත්ත අවශ්‍යයි. දත්ත එකතු වෙමින් පවතී."
                            }
                        } else if (hasPendingForecast && pendingIndex >= 0 &&
                            forecastHistory[pendingIndex].actual == null) {
                            forecastMessage = "Round " + forecastHistory[pendingIndex].sourceRoundId +
                                " ට පසු ඊළඟ round එකේ ප්‍රතිඵලය තවම ලැබී නැහැ."
                        }
                        externalStatus = "සාර්ථකයි: GameOnWorld Crashon • " + fetched.size + " rounds • සජීවී දත්ත"
                    } catch (e: Exception) {
                        externalStatus = "Crashon දත්ත ලබාගැනීම අසාර්ථකයි: " +
                            (e.message ?: "Internet සම්බන්ධතාව පරීක්ෂා කරන්න")
                    } finally {
                        externalLoading = false
                    }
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

                LaunchedEffect(Unit) { checkUpdate() }

                LaunchedEffect(autoSyncEnabled) {
                    if (autoSyncEnabled) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                            while (isActive) {
                                refreshExternalHistory()
                                // Poll once per second while the app is in the foreground.
                                // The next poll starts after the previous request completes.
                                delay(1_000L)
                            }
                        }
                    }
                }

                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("SL Crashon Analyzer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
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
                                Text("GameOnWorld CRASHON දත්ත", fontWeight = FontWeight.SemiBold)
                                Text("මූලාශ්‍රය: Crashon public live endpoint • අවසන් rounds 25 ලබාගෙන දුරකථනයේ දිගුකාලීනව සුරකියි.", style = MaterialTheme.typography.bodySmall)
                                Text("API key එකක් අවශ්‍ය නැහැ. Auto Sync ක්‍රියාත්මක වන්නේ app එක ඉදිරියේ විවෘතව තිබෙන විට පමණයි.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Switch(checked = autoSyncEnabled,
                                        onCheckedChange = {
                                            autoSyncEnabled = it
                                            getPreferences(MODE_PRIVATE).edit().putBoolean("crashon_auto_sync", it).apply()
                                        })
                                    Column(Modifier.weight(1f)) {
                                        Text("ස්වයංක්‍රීය දත්ත ලබාගැනීම", fontWeight = FontWeight.Medium)
                                        Text(if (autoSyncEnabled) "ON • තත්පර 10කට වරක් දත්ත යාවත්කාලීන වේ."
                                            else "OFF • අවශ්‍ය විට අතින් යාවත්කාලීන කරන්න.",
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Text("සටහන: app එක වසා දැමූ විට හෝ පසුබිමේ තිබෙන විට Auto Sync නවතී. දත්ත මූලාශ්‍රයේ සීමා/වෙනස්කම් නිසා sync අසාර්ථක විය හැක.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { lifecycleScope.launch { refreshExternalHistory() } },
                                        enabled = !externalLoading) {
                                        Text(if (externalLoading) "Loading…" else "දත්ත යාවත්කාලීන කරන්න")
                                    }
                                    Text(externalStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                }
                                if (externalRounds.isNotEmpty()) {
                                    val externalAverage = externalRounds.map { it.multiplier }.average()
                                    Text("දුරකථනයේ සුරැකි rounds: " + externalRounds.size + " • Average: " + String.format(Locale.US, "%.2fx", externalAverage), style = MaterialTheme.typography.bodySmall)
                                    externalRounds.take(10).forEachIndexed { index, round ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("#" + (index + 1) + " • " + formatSriLankaTime(round.timeUtc) + " SLT", style = MaterialTheme.typography.bodySmall)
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
                                    Text("අවම rounds 100ක් සුරැකි පසු, walk-forward පරීක්ෂණයෙන් තෝරාගත් ක්‍රමය භාවිත කරන පර්යේෂණාත්මක අනුමානයක් පමණයි. මෙය ජයග්‍රහණ සංඥාවක් හෝ සහතිකයක් නොවේ.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    val pendingForecast = forecastHistory.firstOrNull { it.actual == null && it.sourceRoundId != null }
                                    if (pendingForecast == null) {
                                        Text(
                                            if (externalRounds.isEmpty()) "Crashon දත්ත ලැබුණු පසු baseline අනුමානය සකස් වේ."
                                            else "ඊළඟ අනුමානය සකස් කිරීමට අලුත් Crashon round එකක් බලාපොරොත්තුවෙන්.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    } else {
                                        Text("ස්වයංක්‍රීය අනුමානය: " + String.format(Locale.US, "%.2fx", pendingForecast.predicted),
                                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("අදාළ round එක: Round ID " + pendingForecast.sourceRoundId + " ට පසුව එන පළමු round එක.",
                                            style = MaterialTheme.typography.bodySmall)
                                        Text("ඉලක්ක round ID එක API ප්‍රතිඵලය ලැබුණු පසු තහවුරු වේ • දත්ත sample: " +
                                            pendingForecast.sampleCount + " rounds.",
                                            style = MaterialTheme.typography.bodySmall)
                                        pendingForecast.confidenceLabel?.let { label ->
                                            Text("Diagnostic confidence: $label (" + (pendingForecast.confidenceScore ?: 0) + "/100) • මෙය ජයග්‍රහණ සම්භාවිතාවක් නොවේ.", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    val onDeviceMlReport = OnDeviceMlResearch.analyze(externalRounds.map { it.multiplier })
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("On-device ML Research • ස්වයංක්‍රීය පුහුණුව", fontWeight = FontWeight.SemiBold)
                                            if (onDeviceMlReport == null) {
                                                Text("ML පරීක්ෂණයට rounds 100ක් සහ ප්‍රමාණවත් chronological holdout දත්ත අවශ්‍යයි. Auto Sync දත්ත ලැබෙන විට app එකම නැවත පුහුණු/පරීක්ෂා කරයි.", style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                Text("දත්ත: " + onDeviceMlReport.sampleCount + " rounds • Holdout: " + onDeviceMlReport.holdoutCount + " tests", style = MaterialTheme.typography.bodySmall)
                                                Text("තෝරාගත් ක්‍රමය: " + if (onDeviceMlReport.accepted) "Ridge ML model" else "Baseline (ML සමත් නැහැ)")
                                                Text("ML log-MAE: " + String.format(Locale.US, "%.4f", onDeviceMlReport.modelLogMae) +
                                                    " • Baseline log-MAE: " + String.format(Locale.US, "%.4f", onDeviceMlReport.baselineLogMae), style = MaterialTheme.typography.bodySmall)
                                                Text(onDeviceMlReport.message, style = MaterialTheme.typography.bodySmall)
                                            }
                                            Text("මෙය app එකේම සුරැකි Auto Sync rounds භාවිත කරයි. CSV හෝ upload අවශ්‍ය නැහැ. ප්‍රතිඵලය ඓතිහාසික පරීක්ෂණයක් පමණයි; ඊළඟ multiplier එක සහතික නොකරයි.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    val learningReport = AdaptiveForecasting.analyze(externalRounds.map { it.multiplier })
                                    val intelligenceReport = ForecastIntelligence.analyze(externalRounds.map { it.multiplier })
                                    val unifiedReport = UnifiedForecastEngine.analyze(externalRounds.map { it.multiplier })
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("Unified Forecast Engine • ඒකාබද්ධ විශ්ලේෂණය", fontWeight = FontWeight.SemiBold)
                                            if (unifiedReport == null) {
                                                Text("අවම rounds 100ක් සහ ප්‍රමාණවත් chronological holdout දත්ත අවශ්‍යයි.", style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                Text("තෝරාගත් මොඩියුලය: ${unifiedReport.selectedModule} • ${unifiedReport.selectedMethod}", fontWeight = FontWeight.Medium)
                                                Text("තත්ත්වය: " + if (unifiedReport.accepted) "Holdout gate සමත්" else "Baseline fallback", style = MaterialTheme.typography.bodySmall)
                                                Text("Diagnostic confidence: ${unifiedReport.confidenceLabel} (${unifiedReport.confidenceScore}/100) • ${unifiedReport.sampleCount} rounds", style = MaterialTheme.typography.bodySmall)
                                                unifiedReport.candidates.forEach { candidate ->
                                                    Text(candidate.module + ": " +
                                                        String.format(Locale.US, "%.2f%%", candidate.improvementPercent) +
                                                        " holdout improvement • " + if (candidate.passed) "සමත්" else "තෝරා නොගත්තා",
                                                        style = MaterialTheme.typography.bodySmall)
                                                }
                                                Text(unifiedReport.message, style = MaterialTheme.typography.bodySmall)
                                            }
                                            Text("එක් එක් මොඩියුලය තමන්ගේ chronological holdout පරීක්ෂණයෙන් අවම 3%ක් හොඳ විය යුතුයි. Holdout කාල පරාස වෙනස් විය හැක; මෙය ජයග්‍රහණ සම්භාවිතාවක් නොවේ.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("Adaptive Learning • ක්‍රමය වැඩිදියුණු කිරීම", fontWeight = FontWeight.SemiBold)
                                            if (learningReport == null) {
                                                Text("Walk-forward calibration සහ ස්වාධීන holdout validation සඳහා ප්‍රමාණවත් rounds තවම නැහැ. අලුත් අනුමානයක් සෑදීමට සුරැකි rounds 100ක් අවශ්‍යයි.", style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                Text("තෝරාගත් ක්‍රමය: " + learningReport.selectedMethod, fontWeight = FontWeight.Medium)
                                                Text("Calibration tests: " + learningReport.observations +
                                                    " • Baseline log-error: " + String.format(Locale.US, "%.3f", learningReport.baselineRelativeError) +
                                                    " • Selected log-error: " + String.format(Locale.US, "%.3f", learningReport.selectedRelativeError),
                                                    style = MaterialTheme.typography.bodySmall)
                                                Text("ස්වාධීන Holdout: " + learningReport.validationObservations + " tests • Baseline " +
                                                    String.format(Locale.US, "%.3f", learningReport.validationBaselineError) +
                                                    " • Selected " + String.format(Locale.US, "%.3f", learningReport.validationSelectedError) +
                                                    " • " + if (learningReport.validationPassed) "පරීක්ෂණය සමත්" else "baseline තෝරාගත්තා",
                                                    style = MaterialTheme.typography.bodySmall)
                                                Text("Calibration වෙනස: " + String.format(Locale.US, "%.1f%%", learningReport.improvementPercent) +
                                                    " • දෝෂය = mean absolute log-ratio; අඩු අගය වඩා හොඳයි.",
                                                    style = MaterialTheme.typography.bodySmall)
                                                learningReport.candidateResults.forEach { candidate ->
                                                    Text(candidate.method + ": " +
                                                        String.format(Locale.US, "%.1f%%", candidate.relativeError * 100.0) +
                                                        " error / " + candidate.observations + " tests",
                                                        style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                            Text("අලුත් ක්‍රමයක් calibration කොටසෙත්, වෙනම නොදුටු holdout කොටසෙත් baseline එකට වඩා අවම 3%කින් හොඳ නොවුණොත් baseline එකම භාවිත කරයි.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (intelligenceReport != null) {
                                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text("Forecast Intelligence v0.4 • Smart Ensemble", fontWeight = FontWeight.SemiBold)
                                                Text("තෝරාගත් ක්‍රමය: " + intelligenceReport.selectedMethod + " • " + if (intelligenceReport.ensembleAccepted) "Ensemble holdout සමත්" else "Baseline fallback", style = MaterialTheme.typography.bodySmall)
                                                Text("Calibration log-error: " + String.format(Locale.US, "%.3f", intelligenceReport.calibrationLogError) +
                                                    " • Holdout log-error: " + String.format(Locale.US, "%.3f", intelligenceReport.holdoutLogError) +
                                                    " • Baseline holdout: " + String.format(Locale.US, "%.3f", intelligenceReport.baselineHoldoutLogError), style = MaterialTheme.typography.bodySmall)
                                                Text("Diagnostic confidence: " + intelligenceReport.confidenceLabel + " (" + intelligenceReport.confidenceScore + "/100)" +
                                                    " • " + (if (intelligenceReport.shouldAbstain) "අනුමානය නිකුත් නොකරයි" else "අනුමානය සකස් කළ හැක") +
                                                    " • Model disagreement: " + String.format(Locale.US, "%.3f", intelligenceReport.ensembleDispersion), style = MaterialTheme.typography.bodySmall)
                                                Text("Trend / drift: " + intelligenceReport.drift.message +
                                                    " • පෙර <2x: " + percentText(intelligenceReport.drift.priorBelow2Rate) +
                                                    " • අලුත් <2x: " + percentText(intelligenceReport.drift.recentBelow2Rate), style = MaterialTheme.typography.bodySmall)
                                                Text("Ensemble weights (calibration errors අනුව):", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                                                intelligenceReport.weights.forEach { weight ->
                                                    Text(weight.method + ": " + String.format(Locale.US, "%.1f%%", weight.weight * 100.0) +
                                                        " • log-error " + String.format(Locale.US, "%.3f", weight.calibrationLogError), style = MaterialTheme.typography.bodySmall)
                                                }
                                                Text("මෙම confidence ලකුණ sample ප්‍රමාණය, holdout, model එකඟතාව සහ drift මත පදනම් වූ diagnostics පමණයි; ඊළඟ round එකේ ජයග්‍රහණ සම්භාවිතාවක් නොවේ.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    val calibration = AccuracyAnalytics.analyze(externalRounds.map { it.multiplier })
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Historical Probability Calibration", fontWeight = FontWeight.SemiBold)
                                            if (calibration == null) {
                                                Text("සංඛ්‍යාන විශ්ලේෂණයට දත්ත නැහැ.", style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                Text("සුරැකි වලංගු rounds: ${calibration.sampleCount}", style = MaterialTheme.typography.bodySmall)
                                                calibration.bands.forEach { band ->
                                                    Text(
                                                        "${band.label}: ${percentText(band.probability)} observed • 95% interval ${percentText(band.lower95)}–${percentText(band.upper95)} (${band.count})",
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                                Text(
                                                    if (calibration.sufficientlySampled) "Historical frequency only; not a next-round probability."
                                                    else "දත්ත තවම ප්‍රමාණවත් නැහැ (අවම 100). මේවා පසුගිය දත්තවල ප්‍රතිශත පමණයි.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    forecastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    val completedForecasts = forecastHistory.filter { it.actual != null }
                                    if (completedForecasts.isNotEmpty()) {
                                        val meanAbsoluteError = completedForecasts.map { kotlin.math.abs(it.predicted - (it.actual ?: it.predicted)) }.average()
                                        val meanLogError = completedForecasts.map { kotlin.math.abs(kotlin.math.ln(it.predicted / (it.actual ?: it.predicted))) }.average()
                                        val comparableBaseline = completedForecasts.filter { it.baselinePredicted != null }
                                        val baselineMeanLogError = comparableBaseline.map { kotlin.math.abs(kotlin.math.ln((it.baselinePredicted ?: it.predicted) / (it.actual ?: it.predicted))) }.average()
                                        val pairedSelectedMeanLogError = comparableBaseline.map { kotlin.math.abs(kotlin.math.ln(it.predicted / (it.actual ?: it.predicted))) }.average()
                                        val meanAccuracy = completedForecasts.map { forecastAccuracyPercent(it.predicted, it.actual ?: it.predicted) }.average()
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
                                            String.format(Locale.US, "%.2fx", meanAbsoluteError) + " • mean log-error: " + String.format(Locale.US, "%.3f", meanLogError), style = MaterialTheme.typography.bodySmall)
                                        if (comparableBaseline.isNotEmpty()) {
                                            Text("Live paired benchmark • selected: " + String.format(Locale.US, "%.3f", pairedSelectedMeanLogError) +
                                                " • expanding baseline: " + String.format(Locale.US, "%.3f", baselineMeanLogError) +
                                                " • paired forecasts: " + comparableBaseline.size, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("සාමාන්‍ය round ගැළපීම: " + String.format(Locale.US, "%.1f%%", meanAccuracy) +
                                            " • 10% ඇතුළත: $within10 • 25% ඇතුළත: $within25",
                                            style = MaterialTheme.typography.bodySmall)
                                        Text("ගැළපීම = 100% − සැබෑ අගයට සාපේක්ෂ දෝෂය (අවම 0%). මෙය ජයග්‍රහණ සම්භාවිතාවක් නොවේ.",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (forecastHistory.isNotEmpty()) {
                                        Text("අවසන් අනුමාන", fontWeight = FontWeight.SemiBold)
                                        forecastHistory.take(5).forEach { record ->
                                            val actual = record.actual
                                            val resultText = if (actual == null) {
                                                "ප්‍රතිඵලය බලාපොරොත්තුවෙන්"
                                            } else {
                                                val diff = kotlin.math.abs(record.predicted - actual)
                                                val accuracy = forecastAccuracyPercent(record.predicted, actual)
                                                "Round ID " + (record.targetRoundId ?: "නොදනී") + " • සැබෑ " +
                                                    String.format(Locale.US, "%.2fx", actual) + " • දෝෂය " +
                                                    String.format(Locale.US, "%.2fx", diff) + " • ගැළපීම " +
                                                    String.format(Locale.US, "%.1f%%", accuracy)
                                            }
                                            Text("Source Round " + (record.sourceRoundId ?: "නොදනී") + " • අනුමානය " +
                                                String.format(Locale.US, "%.2fx", record.predicted),
                                                style = MaterialTheme.typography.bodySmall)
                                            Text(resultText, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("GameOnWorld COLORON • වෙනම දත්ත පද්ධතිය", fontWeight = FontWeight.SemiBold)
                                Text("Crashon දත්ත සමඟ මිශ්‍ර නොකර Coloron Period, Price, Number සහ ප්‍රතිඵල වර්ණය වෙනම දුරකථනයේ සුරකියි.",
                                    style = MaterialTheme.typography.bodySmall)
                                Text("Coloron site: colorx.gameonworld.ai • Screenshot එකේ දක්නට ලැබෙන වර්ණ නීතිය අනුව 0 = Violet/Red, 5 = Violet/Green, 1/3/7/9 = Green, 2/4/6/8 = Red.",
                                    style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(value = coloronPeriod, onValueChange = { coloronPeriod = it; coloronEntryError = null },
                                    label = { Text("Period ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = coloronPrice, onValueChange = { coloronPrice = it; coloronEntryError = null },
                                        label = { Text("Price") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = coloronNumber, onValueChange = { coloronNumber = it; coloronEntryError = null },
                                        label = { Text("Number 0–9") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Text("Result: " + (ColoronResearch.colorFor(coloronNumber.toIntOrNull() ?: -1) ?: "Number එක ඇතුළත් කරන්න"),
                                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        val round = ColoronResearch.validate(coloronPeriod, coloronPrice, coloronNumber)
                                        when {
                                            round == null -> coloronEntryError = "Period ID, ධන Price අගයක් සහ 0–9 Number එක නිවැරදිව ඇතුළත් කරන්න."
                                            coloronRounds.any { it.period == round.period } -> coloronEntryError = "මෙම Period ID එක දැනටමත් සුරකියි."
                                            else -> {
                                                coloronRounds.add(0, round)
                                                while (coloronRounds.size > 5000) coloronRounds.removeAt(coloronRounds.lastIndex)
                                                saveColoronRounds(coloronRounds.toList())
                                                coloronPeriod = ""; coloronPrice = ""; coloronNumber = ""
                                                coloronEntryError = null
                                            }
                                        }
                                    }) { Text("Save Coloron result") }
                                    OutlinedButton(onClick = {
                                        coloronPeriod = ""; coloronPrice = ""; coloronNumber = ""; coloronEntryError = null
                                    }) { Text("Clear") }
                                }
                                coloronEntryError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                Divider()
                                Text("Coloron History • \${coloronRounds.size} rounds", fontWeight = FontWeight.SemiBold)
                                val coloronAnalysis = ColoronResearch.analyze(coloronRounds.toList())
                                if (coloronAnalysis == null) {
                                    Text("වර්ණ/අංක සංඛ්‍යාන විශ්ලේෂණයට අවම unique rounds 100ක් අවශ්‍යයි. දැනට \${coloronRounds.size}යි.",
                                        style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text("Most frequent historical result: \${coloronAnalysis.mostCommonColor} (\${String.format(Locale.US, "%.1f%%", coloronAnalysis.colorShare * 100)})",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("Most frequent historical number: \${coloronAnalysis.mostCommonNumber} (\${String.format(Locale.US, "%.1f%%", coloronAnalysis.numberShare * 100)})",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(coloronAnalysis.note, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("Automatic live sync තවම සක්‍රිය කර නැහැ. Coloron frontend එක Socket.IO + MessagePack භාවිත කරන අතර public guest-session endpoint එක සාර්ථකව තහවුරු කරගත නොහැකි වූ නිසා ව්‍යාජ API එකක් යොදා නොගනී. මේ අතර results අතින් ඇතුළත් කළ හැක.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                coloronRounds.take(15).forEach { round ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text(round.period, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                            Text("Price \${round.price} • \${round.resultColor}", style = MaterialTheme.typography.labelSmall)
                                        }
                                        Text(round.number.toString(), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        val syncedCount = externalRounds.size
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Round history • Auto Sync", fontWeight = FontWeight.SemiBold)
                            Text("Newest first ($syncedCount)")
                        }
                        if (externalRounds.isEmpty()) {
                            Text("ස්වයංක්‍රීය rounds තවම ලැබී නැහැ. Internet සම්බන්ධතාව පරීක්ෂා කර දත්ත යාවත්කාලීන කරන්න.")
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                externalRounds.forEachIndexed { index, round ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text("#" + (index + 1) + " • " + round.roundId, style = MaterialTheme.typography.bodySmall)
                                            Text(formatSriLankaTime(round.timeUtc) + " SLT", style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text(String.format(Locale.US, "%.2fx", round.multiplier), fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        if (history.isNotEmpty()) {
                            Divider()
                            Text("Manual entries ($count)", fontWeight = FontWeight.SemiBold)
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

    private fun mergeRoundArchive(incoming: List<ExternalRound>): List<ExternalRound> {
        val prefs = getPreferences(MODE_PRIVATE)
        val existingRaw = prefs.getString("round_archive", "[]") ?: "[]"
        val merged = linkedMapOf<String, ExternalRound>()
        runCatching {
            val array = JSONArray(existingRaw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("roundId")
                val multiplier = item.optDouble("multiplier", Double.NaN)
                if (id.isNotBlank() && multiplier.isFinite() && multiplier >= 1.0) {
                    merged[id] = ExternalRound(id, multiplier, item.optString("timeUtc"))
                }
            }
        }
        incoming.forEach { round -> merged[round.roundId] = round }
        val archive = merged.values
            .sortedWith(compareByDescending<ExternalRound> { parseUtcMillis(it.timeUtc) }.thenByDescending { it.roundId })
            .take(5000)
        val array = JSONArray()
        archive.forEach { round ->
            array.put(JSONObject().apply {
                put("roundId", round.roundId)
                put("multiplier", round.multiplier)
                put("timeUtc", round.timeUtc)
            })
        }
        prefs.edit().putString("round_archive", array.toString()).apply()
        return archive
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
                    settledAt = settledValue.takeIf { it > 0L },
                    sourceRoundId = item.optString("sourceRoundId").takeIf { it.isNotBlank() },
                    targetRoundId = (item.optString("targetRoundId").takeIf { it.isNotBlank() }
                        ?: item.optString("actualRoundId").takeIf { it.isNotBlank() }),
                    method = item.optString("method", "Legacy baseline"),
                    baselinePredicted = item.optDouble("baselinePredicted", Double.NaN).takeIf { it.isFinite() && it >= 1.0 },
                    confidenceScore = item.optInt("confidenceScore", -1).takeIf { it >= 0 },
                    confidenceLabel = item.optString("confidenceLabel").takeIf { it.isNotBlank() }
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
                put("sourceRoundId", record.sourceRoundId ?: JSONObject.NULL)
                put("targetRoundId", record.targetRoundId ?: JSONObject.NULL)
                put("method", record.method)
                put("baselinePredicted", record.baselinePredicted ?: JSONObject.NULL)
                put("confidenceScore", record.confidenceScore ?: JSONObject.NULL)
                put("confidenceLabel", record.confidenceLabel ?: JSONObject.NULL)
            })
        }
        getPreferences(MODE_PRIVATE).edit().putString("forecast_history", array.toString()).apply()
    }

    private fun loadColoronRounds(): List<ColoronRound> {
        val raw = getPreferences(MODE_PRIVATE).getString("coloron_round_archive", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                val period = item.optString("period")
                val price = item.optLong("price", -1L)
                val number = item.optInt("number", -1)
                val color = item.optString("resultColor")
                ColoronRound(period, price, number, color, item.optLong("recordedAt"))
            }.filter {
                it.period.isNotBlank() && it.price > 0L && it.number in 0..9 &&
                    ColoronResearch.colorFor(it.number) == it.resultColor
            }.distinctBy { it.period }.sortedByDescending { it.period }
        }.getOrDefault(emptyList())
    }

    private fun saveColoronRounds(rounds: List<ColoronRound>) {
        val array = JSONArray()
        rounds.forEach { round ->
            array.put(JSONObject().apply {
                put("period", round.period)
                put("price", round.price)
                put("number", round.number)
                put("resultColor", round.resultColor)
                put("recordedAt", round.recordedAt)
            })
        }
        getPreferences(MODE_PRIVATE).edit().putString("coloron_round_archive", array.toString()).apply()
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

private fun forecastAccuracyPercent(predicted: Double, actual: Double): Double {
    if (!predicted.isFinite() || !actual.isFinite() || predicted < 1.0 || actual < 1.0) return 0.0
    val relativeError = kotlin.math.abs(predicted - actual) / actual
    return ((1.0 - relativeError) * 100.0).coerceIn(0.0, 100.0)
}

private fun normalizeApiTimestampMillis(value: Any?): Long {
    val numeric = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }
    if (numeric != null) {
        // Crashon may return Unix seconds or milliseconds.
        return if (numeric in 1L..99_999_999_999L) numeric * 1000L else numeric
    }
    return (value as? String)?.let { parseApiTimestamp(it)?.toEpochMilli() } ?: 0L
}

private fun parseApiTimestamp(value: String): java.time.Instant? {
    val normalized = value.trim().replace(" ", "T")
    return runCatching { java.time.Instant.parse(normalized) }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(normalized).toInstant() }.getOrNull()
        ?: runCatching { java.time.LocalDateTime.parse(normalized).toInstant(java.time.ZoneOffset.UTC) }.getOrNull()
}

private fun formatSriLankaTime(value: String): String {
    val instant = parseApiTimestamp(value) ?: return value
    val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
        .withZone(java.time.ZoneId.of("Asia/Colombo"))
    return formatter.format(instant)
}

private fun parseUtcMillis(value: String): Long =
    parseApiTimestamp(value)?.toEpochMilli() ?: 0L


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
