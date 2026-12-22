package com.example.flashcardapp.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.flashcardapp.data.entities.SessionRecordEntity
import com.example.flashcardapp.session.StreakCalculator
import com.example.flashcardapp.ui.theme.*
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsTab(
    cardCount: Int,
    sessionRecords: List<SessionRecordEntity>,
    onMenuClicked: () -> Unit
) {
    val currentLanguage by com.example.flashcardapp.data.TranslationManager.currentLanguage.collectAsState()
    val context = LocalContext.current
    val sharedPrefs = remember { context.getSharedPreferences("AnkiPrepProfile", Context.MODE_PRIVATE) }

    var profileName by remember { mutableStateOf(sharedPrefs.getString("profile_name", "Aaryan Sharma") ?: "Aaryan Sharma") }
    var profileGoal by remember { mutableStateOf(sharedPrefs.getString("profile_goal", "Civil Services") ?: "Civil Services") }
    var profileRank by remember { mutableStateOf(sharedPrefs.getString("profile_rank", "Master Rank") ?: "Master Rank") }
    var profileBio by remember { mutableStateOf(sharedPrefs.getString("profile_bio", "Mastering Indian Polity & Ethics for the upcoming UPSC cycle. Focused on high-density information retrieval and consistent mock performance.") ?: "Mastering Indian Polity & Ethics for the upcoming UPSC cycle. Focused on high-density information retrieval and consistent mock performance.") }
    var avatarUriStr by remember { mutableStateOf(sharedPrefs.getString("avatar_uri", null)) }

    DisposableEffect(sharedPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            when (key) {
                "profile_name" -> profileName = prefs.getString("profile_name", "Aaryan Sharma") ?: "Aaryan Sharma"
                "profile_goal" -> profileGoal = prefs.getString("profile_goal", "Civil Services") ?: "Civil Services"
                "profile_rank" -> profileRank = prefs.getString("profile_rank", "Master Rank") ?: "Master Rank"
                "profile_bio" -> profileBio = prefs.getString("profile_bio", "Mastering Indian Polity & Ethics for the upcoming UPSC cycle. Focused on high-density information retrieval and consistent mock performance.") ?: "Mastering Indian Polity & Ethics for the upcoming UPSC cycle. Focused on high-density information retrieval and consistent mock performance."
                "avatar_uri" -> avatarUriStr = prefs.getString("avatar_uri", null)
            }
        }
        sharedPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            sharedPrefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    val avatarUri = remember(avatarUriStr) {
        avatarUriStr?.let { path ->
            if (path.startsWith("/")) {
                java.io.File(path)
            } else {
                Uri.parse(path)
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val file = java.io.File(context.filesDir, "avatar_image.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            file.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        avatarUriStr = file.absolutePath
                        sharedPrefs.edit().putString("avatar_uri", file.absolutePath).apply()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }
    )

    val scrollState = rememberScrollState()
    val streakInfo = remember(sessionRecords) { StreakCalculator.calculate(sessionRecords) }

    val mastery = remember(sessionRecords) {
        val total = sessionRecords.sumOf { it.totalQuestions }
        val correct = sessionRecords.sumOf { it.score }
        if (total > 0) (correct.toFloat() / total * 100) else 0f
    }

    val totalSolved = remember(sessionRecords) { sessionRecords.sumOf { it.totalQuestions } }
    val totalTimeHours = remember(sessionRecords) { sessionRecords.sumOf { it.timeTakenSeconds } / 3600f }
    val level = remember(totalSolved) { (totalSolved / 50).coerceIn(1, 99) }

    val rankLabel = when {
        sessionRecords.isEmpty() -> profileRank
        mastery >= 85f -> "Master Rank"
        mastery >= 65f -> "Gold Rank"
        mastery >= 45f -> "Silver Rank"
        else           -> "Bronze Rank"
    }

    val retentionData = remember(sessionRecords) {
        val todayMs = System.currentTimeMillis()
        val oneDayMs = 86_400_000L
        val totals = IntArray(5) { 0 }
        val corrects = IntArray(5) { 0 }

        sessionRecords.forEach { r ->
            val diffDays = ((todayMs - r.timestamp) / oneDayMs).toInt()
            val rangeIndex = when {
                diffDays == 0 -> 4 // Today
                diffDays in 1..7 -> 3 // Week 4 (last 7 days)
                diffDays in 8..14 -> 2 // Week 3
                diffDays in 15..21 -> 1 // Week 2
                diffDays in 22..28 -> 0 // Week 1
                else -> -1
            }
            if (rangeIndex != -1) {
                totals[rangeIndex] += r.totalQuestions
                corrects[rangeIndex] += r.score
            }
        }

        val result = MutableList(5) { 75f }
        for (i in 0..4) {
            if (totals[i] > 0) {
                result[i] = (corrects[i].toFloat() / totals[i] * 100f)
            } else {
                result[i] = when (i) {
                    0 -> 70f
                    1 -> 72f
                    2 -> 75f
                    3 -> 78f
                    4 -> 80f
                    else -> 75f
                }
            }
        }
        result.toList()
    }

    val accomplishments = remember(sessionRecords, streakInfo.currentStreak) {
        val list = mutableListOf<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, String>>()
        if (streakInfo.currentStreak > 0) {
            list.add(Triple(Icons.Outlined.LocalFireDepartment, "Streak Master", "Maintained a ${streakInfo.currentStreak}-day learning streak!"))
        }
        if (sessionRecords.isNotEmpty()) {
            val maxScoreRecord = sessionRecords.maxByOrNull { it.score }
            if (maxScoreRecord != null) {
                list.add(Triple(Icons.Outlined.EmojiEvents, "Top Quiz Score", "Scored ${maxScoreRecord.score}/${maxScoreRecord.totalQuestions} on ${maxScoreRecord.deckName.split("::").last()}"))
            }
            val totalQuestions = sessionRecords.sumOf { it.totalQuestions }
            if (totalQuestions >= 100) {
                list.add(Triple(Icons.Outlined.Bolt, "Century Solver", "Answered more than 100 custom deck questions."))
            }
        }
        list.take(2)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(Modifier.height(16.dp))

            // ── Header ────────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                            .clickable { photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (avatarUri != null) {
                            AsyncImage(model = avatarUri, contentDescription = "Avatar", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                        } else {
                            Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFE8F5EE))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("🔥", fontSize = 13.sp)
                        Text("${streakInfo.currentStreak}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Icon(Icons.Outlined.Notifications, contentDescription = "Notifications", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
            }

            // ── Profile Hero ──────────────────────────────────────────────────
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(contentAlignment = Alignment.BottomCenter) {
                    Box(
                        modifier = Modifier
                            .size(90.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary ?: MaterialTheme.colorScheme.primary)))
                            .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            .clickable { photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (avatarUri != null) {
                            AsyncImage(model = avatarUri, contentDescription = "Avatar", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                        } else {
                            Text(profileName.take(1).uppercase(), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .offset(y = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text("LVL $level", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(profileName, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.width(8.dp))
                    var showEditDialog by remember { mutableStateOf(false) }
                    IconButton(onClick = { showEditDialog = true }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Profile", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    }
                    if (showEditDialog) {
                        EditProfileDialog(
                            currentName = profileName,
                            currentGoal = profileGoal,
                            currentRank = profileRank,
                            currentBio = profileBio,
                            onConfirm = { name, goal, rank, bio ->
                                profileName = name
                                profileGoal = goal
                                profileRank = rank
                                profileBio = bio
                                sharedPrefs.edit()
                                    .putString("profile_name", name)
                                    .putString("profile_goal", goal)
                                    .putString("profile_rank", rank)
                                    .putString("profile_bio", bio)
                                    .apply()
                                showEditDialog = false
                            },
                            onDismiss = { showEditDialog = false }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileBadge(text = rankLabel, primary = true)
                    ProfileBadge(text = profileGoal, primary = false)
                }

                Text(
                    text = "\"$profileBio\"",
                    fontSize = 13.sp,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }

            // ── Stats 2×2 Grid ────────────────────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.LibraryBooks,
                        value = String.format("%,d", totalSolved),
                        label = com.example.flashcardapp.data.TranslationManager.getString("cards_studied").uppercase(),
                        iconTint = MaterialTheme.colorScheme.primary
                    )
                    ProfileStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.TrackChanges,
                        value = String.format("%.1f%%", mastery),
                        label = com.example.flashcardapp.data.TranslationManager.getString("accuracy").uppercase(),
                        iconTint = Color(0xFF2196F3)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.LocalFireDepartment,
                        value = "${streakInfo.currentStreak} Days",
                        label = com.example.flashcardapp.data.TranslationManager.getString("streak").uppercase(),
                        iconTint = Color(0xFFFF9800)
                    )
                    ProfileStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.Schedule,
                        value = String.format("%.1fh", totalTimeHours),
                        label = com.example.flashcardapp.data.TranslationManager.getString("time_taken").uppercase(),
                        iconTint = Color(0xFF9C27B0)
                    )
                }
            }

            // ── Exam Speed & Pacing ───────────────────────────────────────────
            val totalDurationSec = remember(sessionRecords) { sessionRecords.sumOf { it.timeTakenSeconds } }
            val avgSecPerQuestion = if (totalSolved > 0) totalDurationSec.toFloat() / totalSolved else 0f
            val validPaces = remember(sessionRecords) {
                sessionRecords.filter { it.totalQuestions > 0 && it.timeTakenSeconds > 0 }
                    .map { it.timeTakenSeconds.toFloat() / it.totalQuestions }
            }
            val fastestPace = validPaces.minOrNull() ?: 0f
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Exam Speed & Pacing",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (validPaces.isNotEmpty()) String.format("Fastest session: %.1fs / question", fastestPace)
                            else "Complete timed sessions to track question pacing",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (totalSolved > 0) String.format("%.1fs/Q", avgSecPerQuestion) else "--",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // ── Retention Mastery line chart ──────────────────────────────────
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("Retention Mastery", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text("Knowledge decay over the last 30 days", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("••", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    RetentionLineChart(data = retentionData, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("Week 1", "Week 2", "Week 3", "Week 4", "Today").forEach { lbl ->
                            Text(lbl, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }



            // ── Recent Accomplishments ────────────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.width(4.dp).height(20.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                    Text("Recent Accomplishments", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                }
                
                accomplishments.forEach { item ->
                    AccomplishmentCard(
                        icon = item.first,
                        title = item.second,
                        desc = item.third,
                        time = "ACTIVE",
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(100.dp))
        }
    }
}

@Composable
private fun ProfileBadge(text: String, primary: Boolean) {
    val bg = if (primary) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant
    val textColor = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (primary) Icon(Icons.Outlined.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = textColor)
    }
}

@Composable
private fun ProfileStatCard(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
    iconTint: Color
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            Text(value, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun AccomplishmentCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String,
    time: String,
    color: Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)
            }
            Text(time, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun RetentionLineChart(data: List<Float>, color: Color) {
    val fillColor = color.copy(alpha = 0.08f)
    Canvas(modifier = Modifier.fillMaxWidth().height(140.dp)) {
        if (data.isEmpty()) return@Canvas
        
        val numYLines = 6
        for (i in 0 until numYLines) {
            val y = size.height - (i.toFloat() / (numYLines - 1)) * size.height
            drawLine(
                color = Color.LightGray.copy(alpha = 0.15f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
        }

        val pts = data.mapIndexed { i, v ->
            val x = i.toFloat() / (data.size - 1) * size.width
            val y = size.height - (v / 100f) * size.height
            Offset(x, y)
        }

        if (pts.size >= 2) {
            val fillPath = Path().apply {
                moveTo(pts.first().x, size.height)
                pts.forEach { lineTo(it.x, it.y) }
                lineTo(pts.last().x, size.height)
                close()
            }
            drawPath(fillPath, color = fillColor)

            val linePath = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    val cx = (pts[i - 1].x + pts[i].x) / 2
                    quadraticBezierTo(cx, pts[i - 1].y, pts[i].x, pts[i].y)
                }
            }
            drawPath(linePath, color = color, style = Stroke(width = 4f, cap = StrokeCap.Round))

            pts.forEach { pt ->
                drawCircle(Color.White, radius = 7f, center = pt)
                drawCircle(color, radius = 5f, center = pt, style = Stroke(width = 3f))
            }
        }
    }
}

@Composable
fun EditProfileDialog(
    currentName: String,
    currentGoal: String,
    currentRank: String,
    currentBio: String,
    onConfirm: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(currentName) }
    var goal by remember { mutableStateOf(currentGoal) }
    var rank by remember { mutableStateOf(currentRank) }
    var bio by remember { mutableStateOf(currentBio) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profile", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        focusedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text("Goal / Exam") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        focusedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
                OutlinedTextField(
                    value = rank,
                    onValueChange = { rank = it },
                    label = { Text("Rank Title") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        focusedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text("Bio") },
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        focusedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), goal.trim(), rank.trim(), bio.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}
