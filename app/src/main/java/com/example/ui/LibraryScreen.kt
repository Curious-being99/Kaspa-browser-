package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BookmarkEntity
import com.example.data.HistoryEntity
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicPanelCard
import com.example.ui.theme.*
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(viewModel: DecentralViewModel) {
    androidx.activity.compose.BackHandler {
        viewModel.setTab(AppTab.BROWSER_GATEWAY)
    }

    var selectedTab by remember { mutableStateOf(0) } // 0: History, 1: Bookmarks
    val history by viewModel.history.collectAsState()
    val bookmarks by viewModel.bookmarks.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.35f))
    ) {
        // Screen Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ComicIconBadgeButton(
                onClick = { viewModel.setTab(AppTab.BROWSER_GATEWAY) },
                containerColor = SurfaceCard,
                borderColor = ComicInkRim,
                sizeDp = 38.dp
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to Browser",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Library",
                fontFamily = FredokaDisplayFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }

        // Tab Header
        SecondaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = SurfaceDark,
            contentColor = ElectricCyan
        ) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }) {
                Text(
                    "History",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(14.dp),
                    color = if (selectedTab == 0) ElectricCyan else TextMuted
                )
            }
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }) {
                Text(
                    "Bookmarks",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(14.dp),
                    color = if (selectedTab == 1) ElectricCyan else TextMuted
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> HistoryList(history, viewModel)
                1 -> BookmarkList(bookmarks, viewModel)
            }
        }
    }
}

@Composable
fun HistoryList(history: List<HistoryEntity>, viewModel: DecentralViewModel) {
    if (history.isEmpty()) {
        EmptyState("No history yet", Icons.Default.History)
    } else {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Activity", color = TextMuted, fontSize = 12.sp)
                TextButton(onClick = { viewModel.clearHistory() }) {
                    Text("Clear All", color = Color.Red.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(history) { item ->
                    LibraryItem(
                        title = item.title,
                        subtitle = item.url,
                        timestamp = item.timestamp,
                        onClick = { viewModel.openUrlInBrowser(item.url, isExternal = false) },
                        onDelete = { viewModel.deleteHistoryItem(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
fun BookmarkList(bookmarks: List<BookmarkEntity>, viewModel: DecentralViewModel) {
    if (bookmarks.isEmpty()) {
        EmptyState("No bookmarks saved", Icons.Default.Bookmark)
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
            items(bookmarks) { item ->
                LibraryItem(
                    title = item.title,
                    subtitle = item.url,
                    timestamp = item.timestamp,
                    onClick = { viewModel.openUrlInBrowser(item.url, isExternal = false) },
                    onDelete = { viewModel.toggleBookmark(item.url, item.title) }
                )
            }
        }
    }
}

@Composable
fun LibraryItem(title: String, subtitle: String, timestamp: Long, onClick: () -> Unit, onDelete: () -> Unit) {
    val date = remember(timestamp) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(timestamp))
    }
    
    ComicPanelCard(
        onClick = onClick,
        containerColor = SurfaceCard,
        borderColor = ComicInkRim,
        cornerRadius = 14.dp,
        borderWidth = 1.6.dp,
        shadowOffset = 2.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(ElectricCyan.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Public,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title.ifBlank { "Untitled" },
                    fontFamily = SpaceGroteskFamily,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    subtitle,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    date,
                    fontFamily = JetBrainsMonoFamily,
                    color = TextMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = RedTamper.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun EmptyState(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = TextMuted.copy(alpha = 0.3f), modifier = Modifier.size(64.dp))
        Spacer(modifier = Modifier.height(16.dp))
        Text(text, color = TextMuted, fontSize = 14.sp)
    }
}
