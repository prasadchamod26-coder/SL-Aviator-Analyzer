package com.prasadchamod.aviator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import java.util.Locale

class MainActivity : ComponentActivity() {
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

                fun persist() {
                    val array = JSONArray()
                    history.forEach { array.put(it) }
                    getPreferences(MODE_PRIVATE).edit().putString("round_history", array.toString()).apply()
                }

                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("SL Aviator Analyzer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Round history • Local analysis", style = MaterialTheme.typography.bodyMedium)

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

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Round history", fontWeight = FontWeight.SemiBold)
                            Text("Newest first ($count)")
                        }
                        if (history.isEmpty()) {
                            Text("තවම දත්ත නැහැ. Multiplier එකක් ඇතුළත් කර Add ඔබන්න.")
                        } else {
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(history.toList().asReversed()) { index, value ->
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
}
