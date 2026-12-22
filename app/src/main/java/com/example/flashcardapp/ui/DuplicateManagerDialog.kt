package com.example.flashcardapp.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.flashcardapp.data.AppDatabase
import com.example.flashcardapp.data.CrossDeckDuplicateManager
import com.example.flashcardapp.data.DuplicateGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DuplicateManagerDialog(
    onDismiss: () -> Unit,
    onCompleted: () -> Unit = {}
) {
    val context = LocalContext.current
    val appDb = remember { AppDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()

    var isLoading by remember { mutableStateOf(true) }
    var isProcessing by remember { mutableStateOf(false) }
    var mergeProgressText by remember { mutableStateOf<String?>(null) }
    var groups by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }

    // Per-group chosen keepCardId and marked-for-delete IDs
    val keepByGroup = remember { mutableStateMapOf<String, Long>() }
    val markedToDelete = remember { mutableStateMapOf<String, Set<Long>>() }

    fun initializeSelections(scanned: List<DuplicateGroup>) {
        keepByGroup.clear()
        markedToDelete.clear()
        scanned.forEach { g ->
            keepByGroup[g.normalizedKey] = g.suggestedKeepCardId
            markedToDelete[g.normalizedKey] = g.cards
                .map { it.card.id }
                .filter { it != g.suggestedKeepCardId }
                .toSet()
        }
    }

    fun rescan() {
        scope.launch {
            isLoading = true
            try {
                val scanned = CrossDeckDuplicateManager.scanDuplicates(appDb)
                groups = scanned
                initializeSelections(scanned)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Scan failed: ${e.message ?: "Unknown error"}", Toast.LENGTH_LONG).show()
                }
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        rescan()
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Duplicate Question Manager",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val extraCopies = groups.sumOf { (it.cards.size - 1).coerceAtLeast(0) }
                        Text(
                            text = if (isLoading) "Scanning all decks..."
                            else "${groups.size} duplicate group(s) • $extraCopies extra copy(ies)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { if (!isProcessing) onDismiss() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (groups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No repeated questions found across your decks.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    // Top action bar: Merge All
                    if (mergeProgressText != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = mergeProgressText ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            enabled = !isProcessing,
                            onClick = {
                                scope.launch {
                                    isProcessing = true
                                    mergeProgressText = "Merging 0 / ${groups.size} groups..."
                                    try {
                                        val updatedGroups = groups.map { g ->
                                            val keepId = keepByGroup[g.normalizedKey] ?: g.suggestedKeepCardId
                                            g.copy(suggestedKeepCardId = keepId)
                                        }
                                        val removed = CrossDeckDuplicateManager.mergeAllDuplicateGroups(
                                            appDb = appDb,
                                            groups = updatedGroups,
                                            onProgress = { done, total ->
                                                withContext(Dispatchers.Main) {
                                                    mergeProgressText = "Merging $done / $total groups..."
                                                }
                                            }
                                        )
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(
                                                context,
                                                "Merged all groups ($removed duplicate(s) removed)",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        onCompleted()
                                        rescan()
                                    } catch (e: Exception) {
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(
                                                context,
                                                "Merge failed: ${e.message ?: "Unknown error"}",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    } finally {
                                        mergeProgressText = null
                                        isProcessing = false
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Merge All (${groups.size})")
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(groups, key = { it.normalizedKey }) { group ->
                            val keepId = keepByGroup[group.normalizedKey] ?: group.suggestedKeepCardId
                            val marked = markedToDelete[group.normalizedKey] ?: emptySet()

                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = group.questionPreview,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    group.cards.forEach { info ->
                                        val isKept = info.card.id == keepId
                                        val isMarked = info.card.id in marked

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    keepByGroup[group.normalizedKey] = info.card.id
                                                    markedToDelete[group.normalizedKey] = group.cards
                                                        .map { it.card.id }
                                                        .filter { it != info.card.id }
                                                        .toSet()
                                                }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = isKept,
                                                onClick = {
                                                    keepByGroup[group.normalizedKey] = info.card.id
                                                    markedToDelete[group.normalizedKey] = group.cards
                                                        .map { it.card.id }
                                                        .filter { it != info.card.id }
                                                        .toSet()
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = info.deckName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isKept) FontWeight.Bold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "Repeated ${info.card.repeatCount}x",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    if (info.hasReviewState) {
                                                        Text(
                                                            text = "Reviewed",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.tertiary
                                                        )
                                                    }
                                                    if (info.isStarred) {
                                                        Icon(
                                                            Icons.Default.Star,
                                                            contentDescription = "Starred",
                                                            tint = MaterialTheme.colorScheme.secondary,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (!isKept) {
                                                Checkbox(
                                                    checked = isMarked,
                                                    onCheckedChange = { checked ->
                                                        val current = markedToDelete[group.normalizedKey] ?: emptySet()
                                                        markedToDelete[group.normalizedKey] =
                                                            if (checked) current + info.card.id else current - info.card.id
                                                    }
                                                )
                                            } else {
                                                Text(
                                                    text = "KEEP",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(end = 10.dp)
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                    ) {
                                        OutlinedButton(
                                            enabled = !isProcessing && marked.isNotEmpty(),
                                            onClick = {
                                                scope.launch {
                                                    isProcessing = true
                                                    try {
                                                        val removed = CrossDeckDuplicateManager.deleteDuplicateCards(appDb, marked.toList())
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(
                                                                context,
                                                                "Deleted $removed marked copy(ies)",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                        onCompleted()
                                                        rescan()
                                                    } catch (e: Exception) {
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(
                                                                context,
                                                                "Delete failed: ${e.message ?: "Unknown error"}",
                                                                Toast.LENGTH_LONG
                                                            ).show()
                                                        }
                                                    } finally {
                                                        isProcessing = false
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Delete Marked")
                                        }

                                        Button(
                                            enabled = !isProcessing && marked.isNotEmpty(),
                                            onClick = {
                                                scope.launch {
                                                    isProcessing = true
                                                    try {
                                                        val removed = CrossDeckDuplicateManager.mergeDuplicateGroup(
                                                            appDb = appDb,
                                                            keepCardId = keepId,
                                                            deleteCardIds = marked.toList(),
                                                            mergeMetadata = true
                                                        )
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(
                                                                context,
                                                                "Merged group ($removed copy(ies) combined)",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                        onCompleted()
                                                        rescan()
                                                    } catch (e: Exception) {
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(
                                                                context,
                                                                "Merge failed: ${e.message ?: "Unknown error"}",
                                                                Toast.LENGTH_LONG
                                                            ).show()
                                                        }
                                                    } finally {
                                                        isProcessing = false
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Default.MergeType, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Merge")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
