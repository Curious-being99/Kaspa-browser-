package com.example.ui

import android.content.Context
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.BrowserEngineManager
import com.example.network.WebViewAssetLruCache
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Reports storage categories separately. Cache cleanup intentionally never touches
 * Room databases, history, bookmarks, tabs, cookies, or Web Storage/site data.
 */
@Composable
fun BrowserStorageDiagnosticsCard(context: Context) {
    val scope = rememberCoroutineScope()
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var webViewCacheBytes by remember { mutableLongStateOf(0L) }
    var databaseBytes by remember { mutableLongStateOf(0L) }
    var siteStorageBytes by remember { mutableLongStateOf(0L) }
    var indexedDbBytes by remember { mutableLongStateOf(0L) }
    var siteOriginCount by remember { mutableLongStateOf(0L) }
    var measuring by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun measure() {
        if (measuring) return
        measuring = true
        scope.launch {
            try {
                val sizes = withContext(Dispatchers.IO) {
                    listOf(
                        directorySize(context.cacheDir) + (context.externalCacheDir?.let(::directorySize) ?: 0L),
                        webViewCacheSize(context),
                        directorySize(context.getDatabasePath("placeholder").parentFile),
                        webViewSiteStorageSize(context),
                        webViewIndexedDbSize(context)
                    )
                }
                cacheBytes = sizes[0]
                webViewCacheBytes = sizes[1]
                databaseBytes = sizes[2]
                siteStorageBytes = sizes[3]
                indexedDbBytes = sizes[4]
            } catch (_: Throwable) {
            } finally {
                measuring = false
            }

            // Origin count is metadata only. Do not combine WebStorage quota usage
            // with directory bytes: they are different accounting sources/scopes.
            try {
                WebStorage.getInstance().getOrigins { origins ->
                    siteOriginCount = origins?.size?.toLong() ?: 0L
                }
            } catch (_: Throwable) {
                siteOriginCount = 0L
            }
        }
    }

    LaunchedEffect(context) { measure() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 3.dp, bottom = 3.dp)
            .comicPanelShadow(
                cornerRadius = 16.dp,
                offsetX = 3.dp,
                offsetY = 3.dp,
                shadowColor = ComicInkOutline
            )
            .testTag("browser_storage_diagnostics_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(1.8.dp, ComicInkRim)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header with icon and title
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(ElectricCyan.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = "Storage",
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Storage Diagnostics",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Estimated app & disk cache usage",
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }
                if (measuring) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = ElectricCyan
                    )
                }
            }

            Text(
                text = "Website storage is data saved by sites, such as cookies, local storage, service-worker data and offline files. IndexedDB is a separate structured database websites use for larger data and offline features. Both are measured separately from temporary cache and are preserved when cache is cleared.",
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = TextSecondary
            )

            HorizontalDivider(
                color = SurfaceCardBorder.copy(alpha = 0.6f),
                thickness = 1.dp
            )

            // Storage Metrics List
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StorageLine("App & external cache", cacheBytes)
                StorageLine("WebView disk cache", webViewCacheBytes)
                StorageLine("Database & user records", databaseBytes)
                StorageLine(
                    if (siteOriginCount > 0) "Website storage ($siteOriginCount origins)" else "Website storage (excluding IndexedDB)",
                    siteStorageBytes,
                    statusHint = "Preserved"
                )
                StorageLine("IndexedDB (website databases)", indexedDbBytes, statusHint = "Preserved")
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Action Buttons moved upward closer to metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { measure(); status = null },
                    enabled = !measuring,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, ComicInkRim),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = if (!measuring) ElectricCyan else TextMuted
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Refresh",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (!measuring) TextPrimary else TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = { showConfirm = true },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, ComicInkOutline),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KaspaTea,
                        contentColor = SurfaceDark
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = SurfaceDark
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Clear Cache",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = SurfaceDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            status?.let { infoText ->
                val isSuccess = infoText.contains("freed", ignoreCase = true)
                Surface(
                    color = if (isSuccess) EmeraldMesh.copy(alpha = 0.12f) else SurfaceCard,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (isSuccess) EmeraldMesh.copy(alpha = 0.4f) else SurfaceCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = infoText,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = if (isSuccess) EmeraldMesh else TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    text = "Clear cached files?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = "This removes app cache and known WebView disk-cache folders only. It does not delete history, bookmarks, tabs, wallet records, cookies, or website storage. Some pages may reload or download resources again.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        scope.launch {
                            val result = clearCacheOnly(context)
                            status = "Cache cleanup freed ${formatBytes(result)}. Website storage and user records were preserved."
                            measure()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KaspaTea,
                        contentColor = SurfaceDark
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Clear Cache", fontWeight = FontWeight.Bold, color = SurfaceDark)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}

@Composable
private fun StorageLine(label: String, bytes: Long, statusHint: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = TextSecondary,
            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatBytes(bytes),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = JetBrainsMonoFamily,
                color = TextPrimary
            )
            if (statusHint != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = statusHint,
                    fontSize = 10.5.sp,
                    color = EmeraldMesh
                )
            }
        }
    }
}

private fun getWebViewDataDirs(context: Context): List<File> {
    val dirs = mutableListOf<File>()
    try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            context.dataDir?.let { dirs.add(File(it, "app_webview")) }
        }
    } catch (_: Throwable) {}
    try {
        context.applicationInfo?.dataDir?.let { dirs.add(File(it, "app_webview")) }
    } catch (_: Throwable) {}
    try {
        context.filesDir?.parentFile?.let { dirs.add(File(it, "app_webview")) }
    } catch (_: Throwable) {}
    return dirs.distinctBy { it.absolutePath }
}

private fun webViewCacheSize(context: Context): Long {
    val roots = getWebViewDataDirs(context)
    val subPaths = listOf(
        "Default/Cache",
        "Default/Code Cache",
        "Default/GPUCache",
        "Cache",
        "Code Cache",
        "GPUCache"
    )
    var totalSize = 0L
    for (root in roots) {
        if (!root.exists()) continue
        for (sub in subPaths) {
            val f = File(root, sub)
            if (f.exists()) {
                totalSize += directorySize(f)
            }
        }
    }
    return totalSize
}

private fun webViewSiteStorageSize(context: Context): Long =
    webViewStorageDirectorySize(
        context,
        listOf(
            "Default/Local Storage",
            "Default/Service Worker",
            "Default/databases",
            "Default/File System",
            "Default/Cookies",
            "Default/blob_storage",
            "Default/WebStorage",
            "Default/Storage",
            "Local Storage",
            "Service Worker",
            "databases",
            "File System",
            "Cookies",
            "blob_storage",
            "WebStorage",
            "Storage"
        )
    )

private fun webViewIndexedDbSize(context: Context): Long =
    webViewStorageDirectorySize(context, listOf("Default/IndexedDB", "IndexedDB"))

/**
 * Sums unique canonical directories so alternate WebView roots or overlapping
 * paths cannot cause the same on-disk bytes to be counted more than once.
 */
private fun webViewStorageDirectorySize(context: Context, relativePaths: List<String>): Long {
    val candidates = getWebViewDataDirs(context)
        .flatMap { root -> relativePaths.map { File(root, it) } }
        .filter { it.exists() }
        .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
        .distinctBy { it.path }
        .sortedBy { it.path.length }

    val nonOverlapping = mutableListOf<File>()
    for (candidate in candidates) {
        if (nonOverlapping.none { parent ->
                candidate.path == parent.path || candidate.toPath().startsWith(parent.toPath())
            }
        ) {
            nonOverlapping += candidate
        }
    }
    return nonOverlapping.sumOf(::directorySize)
}

private suspend fun clearCacheOnly(context: Context): Long {
    val before = withContext(Dispatchers.IO) {
        val total = directorySize(context.cacheDir) +
            (context.externalCacheDir?.let(::directorySize) ?: 0L) +
            webViewCacheSize(context)
        // Clear non-Chromium app cache entries without unlinking live Chromium WebView directories
        clearDirectoryContents(context.cacheDir, excludedNames = setOf("WebView", "webview_asset_lru_cache"))
        clearDirectoryContents(context.externalCacheDir, excludedNames = setOf("WebView"))
        runCatching { WebViewAssetLruCache.clearCache() }
        runCatching { com.example.network.OriginAssetManifestStore.clear() }
        total
    }
    // Delegate HTTP/Code cache clearing to Chromium's own cache backend on the Main thread
    withContext(Dispatchers.Main) {
        runCatching {
            val wv = WebView(context)
            wv.clearCache(true)
            wv.destroy()
        }
    }
    val after = withContext(Dispatchers.IO) {
        BrowserEngineManager.ensureWebViewDirectories(context)
        directorySize(context.cacheDir) +
            (context.externalCacheDir?.let(::directorySize) ?: 0L) +
            webViewCacheSize(context)
    }
    return (before - after).coerceAtLeast(0L)
}

private fun clearDirectoryContents(directory: File?, excludedNames: Set<String> = emptySet()) {
    if (directory == null || !directory.exists() || !directory.isDirectory) return
    directory.listFiles()?.forEach { child ->
        if (child.name in excludedNames) return@forEach
        try {
            if (child.isDirectory) child.deleteRecursively() else child.delete()
        } catch (_: SecurityException) {
            // Best effort: retain inaccessible cache entries and continue.
        }
    }
}

private fun directorySize(file: File?): Long {
    if (file == null || !file.exists()) return 0L
    if (file.isFile) return file.length()
    return try {
        file.listFiles()?.sumOf(::directorySize) ?: 0L
    } catch (_: SecurityException) {
        0L
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit++
    } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format(Locale.getDefault(), "%.1f %s", value, units[unit])
}
