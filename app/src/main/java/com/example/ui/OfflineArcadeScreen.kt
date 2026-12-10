package com.example.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.ui.theme.AmberCentral
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletBridge
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class ArcadeGameMode(val title: String, val tag: String) {
    DAG_DASH("DAG Dash", "arcade_tab_dag_dash"),
    KASPA_2048("Kaspa 2048+", "arcade_tab_2048"),
    PRISM_BREAKER("Shooting Bricks", "arcade_tab_breaker")
}

private const val ARCADE_PREFS = "kaspa_offline_arcade"
private const val KEY_BEST_RUNNER = "best_dag_dash"
private const val KEY_BEST_2048 = "best_kaspa_2048"
private const val KEY_BEST_BREAKER = "best_prism_breaker"

enum class MoveDirection {
    LEFT, RIGHT, UP, DOWN
}

/**
 * Pure deterministic 2048 puzzle state machine shared between UI and unit tests.
 */
class Kaspa2048Engine(
    private val random: Random = Random.Default
) {
    var grid: IntArray = IntArray(16)
        private set
    var score: Int = 0
        private set
    var hasWon2048: Boolean = false
        private set
    var continueAfterWin: Boolean = false
        private set
    var isGameOver: Boolean = false
        private set

    private var prevGrid: IntArray? = null
    private var prevScore: Int = 0

    val canUndo: Boolean
        get() = prevGrid != null

    val highestTile: Int
        get() = grid.maxOrNull() ?: 0

    init {
        reset()
    }

    fun reset() {
        grid = IntArray(16)
        score = 0
        hasWon2048 = false
        continueAfterWin = false
        isGameOver = false
        prevGrid = null
        prevScore = 0
        spawnTile()
        spawnTile()
    }

    fun loadGridForTest(values: IntArray, initialScore: Int = 0) {
        require(values.size == 16)
        grid = values.copyOf()
        score = initialScore
        prevGrid = null
        prevScore = 0
        hasWon2048 = grid.any { it >= 2048 }
        continueAfterWin = false
        isGameOver = !hasAvailableMoves()
    }

    fun continueEndless() {
        continueAfterWin = true
    }

    fun undo(): Boolean {
        val saved = prevGrid ?: return false
        grid = saved.copyOf()
        score = prevScore
        prevGrid = null
        isGameOver = !hasAvailableMoves()
        return true
    }

    fun move(direction: MoveDirection): Boolean {
        if (isGameOver) return false
        val before = grid.copyOf()
        val beforeScore = score
        var changed = false
        var pointsGained = 0

        for (i in 0 until 4) {
            val line = IntArray(4) { j ->
                when (direction) {
                    MoveDirection.LEFT -> grid[i * 4 + j]
                    MoveDirection.RIGHT -> grid[i * 4 + (3 - j)]
                    MoveDirection.UP -> grid[j * 4 + i]
                    MoveDirection.DOWN -> grid[(3 - j) * 4 + i]
                }
            }
            val (mergedLine, linePoints) = slideAndMergeLine(line)
            pointsGained += linePoints
            for (j in 0 until 4) {
                val idx = when (direction) {
                    MoveDirection.LEFT -> i * 4 + j
                    MoveDirection.RIGHT -> i * 4 + (3 - j)
                    MoveDirection.UP -> j * 4 + i
                    MoveDirection.DOWN -> (3 - j) * 4 + i
                }
                if (grid[idx] != mergedLine[j]) {
                    changed = true
                    grid[idx] = mergedLine[j]
                }
            }
        }

        if (!changed) return false

        prevGrid = before
        prevScore = beforeScore
        score += pointsGained
        spawnTile()

        if (grid.any { it >= 2048 }) {
            hasWon2048 = true
        }
        isGameOver = !hasAvailableMoves()
        return true
    }

    fun hasAvailableMoves(): Boolean {
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                val v = grid[r * 4 + c]
                if (v == 0) return true
                if (r < 3 && grid[(r + 1) * 4 + c] == v) return true
                if (c < 3 && grid[r * 4 + c + 1] == v) return true
            }
        }
        return false
    }

    private fun slideAndMergeLine(line: IntArray): Pair<IntArray, Int> {
        val nonZero = ArrayList<Int>(4)
        for (v in line) {
            if (v != 0) nonZero.add(v)
        }
        val out = IntArray(4)
        var outIdx = 0
        var idx = 0
        var points = 0
        while (idx < nonZero.size) {
            if (idx + 1 < nonZero.size && nonZero[idx] == nonZero[idx + 1]) {
                val merged = nonZero[idx] * 2
                out[outIdx++] = merged
                points += merged
                idx += 2
            } else {
                out[outIdx++] = nonZero[idx]
                idx += 1
            }
        }
        return out to points
    }

    private fun spawnTile(): Boolean {
        val emptyIndices = ArrayList<Int>(16)
        for (i in 0 until 16) {
            if (grid[i] == 0) emptyIndices.add(i)
        }
        if (emptyIndices.isEmpty()) return false
        val target = emptyIndices[random.nextInt(emptyIndices.size)]
        grid[target] = if (random.nextFloat() < 0.90f) 2 else 4
        return true
    }
}

/**
 * Pure step helper for Brick Breaker ball-vs-brick collision physics.
 */
object BrickBreakerPhysics {
    data class Brick(
        val id: Int,
        val row: Int,
        val col: Int,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        var hp: Int,
        val maxHp: Int,
        val points: Int,
        val colorArgb: Long
    )

    data class Ball(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        val radius: Float
    )

    fun resolveCircleRectCollision(
        ball: Ball,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): Boolean {
        val closestX = ball.x.coerceIn(left, right)
        val closestY = ball.y.coerceIn(top, bottom)
        val dx = ball.x - closestX
        val dy = ball.y - closestY
        if (dx * dx + dy * dy > ball.radius * ball.radius) {
            return false
        }
        val overlapLeft = abs(ball.x - left)
        val overlapRight = abs(right - ball.x)
        val overlapTop = abs(ball.y - top)
        val overlapBottom = abs(bottom - ball.y)
        val minHoriz = min(overlapLeft, overlapRight)
        val minVert = min(overlapTop, overlapBottom)

        if (minHoriz < minVert) {
            ball.vx = -ball.vx
            ball.x = if (overlapLeft < overlapRight) left - ball.radius - 0.5f else right + ball.radius + 0.5f
        } else {
            ball.vy = -ball.vy
            ball.y = if (overlapTop < overlapBottom) top - ball.radius - 0.5f else bottom + ball.radius + 0.5f
        }
        return true
    }
}

@Composable
fun OfflineArcadeScreen(
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember(context) {
        context.getSharedPreferences(ARCADE_PREFS, Context.MODE_PRIVATE)
    }

    var activeGame by remember { mutableStateOf(ArcadeGameMode.DAG_DASH) }
    var bestRunner by remember { mutableIntStateOf(prefs.getInt(KEY_BEST_RUNNER, 0)) }
    var best2048 by remember { mutableIntStateOf(prefs.getInt(KEY_BEST_2048, 0)) }
    var bestBreaker by remember { mutableIntStateOf(prefs.getInt(KEY_BEST_BREAKER, 0)) }

    // Persist best scores off the active frame loop so fast scoring never stalls MainThread/QueuedWork
    LaunchedEffect(bestRunner, best2048, bestBreaker) {
        kotlinx.coroutines.delay(1200L)
        prefs.edit()
            .putInt(KEY_BEST_RUNNER, bestRunner)
            .putInt(KEY_BEST_2048, best2048)
            .putInt(KEY_BEST_BREAKER, bestBreaker)
            .apply()
    }
    DisposableEffect(prefs) {
        onDispose {
            prefs.edit()
                .putInt(KEY_BEST_RUNNER, bestRunner)
                .putInt(KEY_BEST_2048, best2048)
                .putInt(KEY_BEST_BREAKER, bestBreaker)
                .apply()
        }
    }

    var showRulesDialog by remember {
        mutableStateOf(!prefs.getBoolean("has_seen_arcade_rules_v1", false))
    }

    if (showRulesDialog) {
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("has_seen_arcade_rules_v1", true).apply()
                showRulesDialog = false
            },
            containerColor = SurfaceCard,
            title = {
                Text(
                    text = "🎮 Kazium Offline Game's · Game Rules",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Welcome to Kazium Offline Game's! Here are the rules for each game:\n\n" +
                            "1. BlockDAG Runner 3D (DAG Dash):\n" +
                            "   • Tap or Swipe Up to Jump & Double-Jump over spikes and drones.\n" +
                            "   • Swipe Left/Right to sprint across the 3 BlockDAG track lanes.\n" +
                            "   • Swipe Down to slide under laser gates and drop fast.\n" +
                            "   • Collect Kaspa blocks and power-ups to boost your combo & score!\n\n" +
                            "2. Kaspa 2048+:\n" +
                            "   • Swipe (or use directional buttons) to slide tiles across the 4x4 grid.\n" +
                            "   • Tiles with the same number merge into one when they collide.\n" +
                            "   • Combine tiles to reach 2048 and beyond!\n\n" +
                            "3. Shooting Bricks:\n" +
                            "   • Drag paddle or tap left/right to keep the energy ball in play.\n" +
                            "   • Smash through glowing crystal blocks to rack up points.\n" +
                            "   • Don't let the ball drop below the paddle!",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("has_seen_arcade_rules_v1", true).apply()
                        showRulesDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KaspaTea, contentColor = ObsidianBg)
                ) {
                    Text("Let's Play!", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(ObsidianBg, Color(0xFF0E1420), ObsidianBg)
                )
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("offline_arcade_root")
    ) {
        // Compact Arcade Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBackHome()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("arcade_back_home")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Return to Browser Home",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.SportsEsports,
                            contentDescription = "Offline Game's",
                            tint = KaspaTea,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Kaspa Offline Game's",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Native 60fps Engine • Zero Internet Required",
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = KaspaTea.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.4f))
            ) {
                val activeBest = when (activeGame) {
                    ArcadeGameMode.DAG_DASH -> bestRunner
                    ArcadeGameMode.KASPA_2048 -> best2048
                    ArcadeGameMode.PRISM_BREAKER -> bestBreaker
                }
                Text(
                    text = "BEST $activeBest",
                    color = KaspaTea,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // Game Switcher Pills (48dp touch height for accessibility)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ArcadeGameMode.entries.forEach { mode ->
                val selected = activeGame == mode
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) KaspaTea.copy(alpha = 0.18f) else SurfaceCard,
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) KaspaTea else SurfaceCardBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeGame = mode
                        }
                        .testTag(mode.tag)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = mode.title,
                            color = if (selected) KaspaTea else TextSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Active Full-Viewport Game Arena
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when (activeGame) {
                ArcadeGameMode.DAG_DASH -> {
                    DagDashGameView(
                        bestScore = bestRunner,
                        onUpdateBest = { newBest ->
                            if (newBest > bestRunner) {
                                bestRunner = newBest
                            }
                        }
                    )
                }

                ArcadeGameMode.KASPA_2048 -> {
                    Kaspa2048GameView(
                        bestScore = best2048,
                        onUpdateBest = { newBest ->
                            if (newBest > best2048) {
                                best2048 = newBest
                            }
                        }
                    )
                }

                ArcadeGameMode.PRISM_BREAKER -> {
                    PrismBreakerGameView(
                        bestScore = bestBreaker,
                        onUpdateBest = { newBest ->
                            if (newBest > bestBreaker) {
                                bestBreaker = newBest
                            }
                        }
                    )
                }
            }
        }
    }
}

private class ArcadeParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val maxLife: Float,
    val radius: Float,
    val color: Color
)

private class DagDashJsBridge(
    private val onHudState: (
        score: Int,
        level: Int,
        comboMultiplier: Int,
        hasShield: Boolean,
        overdriveSec: Float,
        isGameOver: Boolean
    ) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onHudUpdate(
        score: Int,
        level: Int,
        comboMultiplier: Int,
        hasShield: Boolean,
        overdriveSec: Float,
        isGameOver: Boolean
    ) {
        mainHandler.post {
            onHudState(score, level, comboMultiplier, hasShield, overdriveSec, isGameOver)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DagDashGameView(
    bestScore: Int,
    onUpdateBest: (Int) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var isPaused by remember { mutableStateOf(false) }
    var isGameOver by remember { mutableStateOf(false) }
    var score by remember { mutableIntStateOf(0) }
    var level by remember { mutableIntStateOf(1) }
    var comboMultiplier by remember { mutableIntStateOf(1) }
    var hasShield by remember { mutableStateOf(false) }
    var overdriveSec by remember { mutableFloatStateOf(0f) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val assetLoader = remember(context) {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    val bridge = remember {
        DagDashJsBridge { newScore, newLevel, newCombo, shieldActive, newOverdriveSec, gameOver ->
            score = newScore
            level = newLevel
            comboMultiplier = newCombo
            hasShield = shieldActive
            overdriveSec = newOverdriveSec
            if (!isGameOver && gameOver) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            isGameOver = gameOver
            onUpdateBest(newScore)
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    if (!isGameOver) isPaused = true
                    webViewRef?.onPause()
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    webViewRef?.onResume()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isPaused, webViewRef) {
        webViewRef?.evaluateJavascript(
            "window.kaspaDashControl && window.kaspaDashControl.setPaused(${if (isPaused) "true" else "false"})",
            null
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                try {
                    wv.evaluateJavascript(
                        "window.kaspaDashControl && window.kaspaDashControl.destroy && window.kaspaDashControl.destroy()",
                        null
                    )
                } catch (_: Exception) {}
                try {
                    wv.stopLoading()
                    wv.onPause()
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.removeJavascriptInterface("KaspaArcadeBridge")
                    wv.loadUrl("about:blank")
                    wv.destroy()
                } catch (_: Exception) {}
            }
            webViewRef = null
        }
    }

    fun resetGame() {
        isGameOver = false
        isPaused = false
        score = 0
        level = 1
        comboMultiplier = 1
        hasShield = false
        overdriveSec = 0f
        webViewRef?.evaluateJavascript(
            "window.kaspaDashControl && window.kaspaDashControl.reset()",
            null
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // HUD Row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, SurfaceCardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HudMetric(label = "SCORE", value = "$score", accent = TextPrimary)
                    HudMetric(label = "LVL", value = "$level", accent = KaspaTea)
                    HudMetric(label = "COMBO", value = "x$comboMultiplier", accent = AmberCentral)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasShield) {
                        Surface(
                            shape = CircleShape,
                            color = ElectricCyan.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, ElectricCyan)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "Shield Active",
                                tint = ElectricCyan,
                                modifier = Modifier
                                    .padding(5.dp)
                                    .size(15.dp)
                            )
                        }
                    }
                    if (overdriveSec > 0f) {
                        Surface(
                            shape = CircleShape,
                            color = AmberCentral.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, AmberCentral)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = "Overdrive Active",
                                tint = AmberCentral,
                                modifier = Modifier
                                    .padding(5.dp)
                                    .size(15.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (!isGameOver) {
                                isPaused = !isPaused
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("arcade_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Resume Game" else "Pause Game",
                            tint = TextPrimary
                        )
                    }
                }
            }
        }

        // Main Playable 3D Three.js Arena (rectangular clipToBounds avoids HWUI rounded-clip WebGL blackouts)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.5.dp, SurfaceCardBorder)
                .clipToBounds()
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("dag_dash_3d_view"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setLayerType(View.LAYER_TYPE_NONE, null)
                        setBackgroundColor(android.graphics.Color.parseColor("#0B1628"))
                        isFocusable = true
                        isFocusableInTouchMode = true
                        overScrollMode = View.OVER_SCROLL_NEVER
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                        }
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            webViewRenderProcessClient = object : android.webkit.WebViewRenderProcessClient() {
                                override fun onRenderProcessUnresponsive(view: WebView, renderer: android.webkit.WebViewRenderProcess?) {}
                                override fun onRenderProcessResponsive(view: WebView, renderer: android.webkit.WebViewRenderProcess?) {}
                            }
                        }
                        @SuppressLint("ClickableViewAccessibility")
                        setOnTouchListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN,
                                MotionEvent.ACTION_MOVE -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                }
                            }
                            false
                        }
                        onResume()
                        resumeTimers()
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.loadsImagesAutomatically = true
                        settings.setSupportZoom(false)
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.mediaPlaybackRequiresUserGesture = true
                        addJavascriptInterface(bridge, "KaspaArcadeBridge")
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url ?: return null
                                val host = url.host
                                val path = url.path
                                if (url.scheme == "https" &&
                                    host == "appassets.androidplatform.net" &&
                                    path != null &&
                                    path.startsWith("/assets/")
                                ) {
                                    val resp = assetLoader.shouldInterceptRequest(url) ?: return null
                                    val forcedMime = when {
                                        path.endsWith(".html", ignoreCase = true) -> "text/html"
                                        path.endsWith(".js", ignoreCase = true) -> "application/javascript"
                                        else -> resp.mimeType ?: "application/octet-stream"
                                    }
                                    resp.mimeType = forcedMime
                                    if (resp.encoding.isNullOrBlank()) {
                                        resp.encoding = "utf-8"
                                    }
                                    return resp
                                }
                                return WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    403,
                                    "Forbidden",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0))
                                )
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = true

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                view?.evaluateJavascript(
                                    "window.kaspaDashControl && window.kaspaDashControl.setPaused(${if (isPaused) "true" else "false"})",
                                    null
                                )
                            }
                        }
                        loadUrl("https://appassets.androidplatform.net/assets/dag_dash_3d.html")
                        webViewRef = this
                    }
                }
            )

            // Bottom subtle live control hints
            if (!isGameOver && !isPaused) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianBg.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                ) {
                    Text(
                        text = "Tap to Jump / Double-Jump • Swipe L/R Lanes • Swipe Down to Slide",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Pause or Game Over Overlay
            if (isPaused || isGameOver) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBg.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SurfaceDark,
                        border = BorderStroke(1.5.dp, if (isGameOver) RedTamper else KaspaTea),
                        modifier = Modifier
                            .widthIn(max = 320.dp)
                            .padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isGameOver) "Run Complete" else "Game Paused",
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Score: $score  •  Best: $bestScore",
                                color = KaspaTea,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    if (isGameOver) resetGame() else isPaused = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = KaspaTea,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("arcade_runner_primary_action")
                            ) {
                                Text(
                                    text = if (isGameOver) "Play Again" else "Resume",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (isPaused && !isGameOver) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { resetGame() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text("Restart Run", color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Kaspa2048GameView(
    bestScore: Int,
    onUpdateBest: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val engine = remember { Kaspa2048Engine() }
    var boardVersion by remember { mutableIntStateOf(0) }
    var boardSnapshot by remember { mutableStateOf(engine.grid.copyOf()) }
    var prevSnapshot by remember { mutableStateOf(IntArray(16)) }
    var currentScore by remember { mutableIntStateOf(engine.score) }
    var lastScoreDelta by remember { mutableIntStateOf(0) }
    var highestTile by remember { mutableIntStateOf(engine.highestTile) }
    var canUndo by remember { mutableStateOf(engine.canUndo) }
    var showWinBanner by remember { mutableStateOf(false) }
    var isGameOver by remember { mutableStateOf(false) }

    fun syncState(previousGrid: IntArray, previousScore: Int) {
        boardVersion += 1
        prevSnapshot = previousGrid
        boardSnapshot = engine.grid.copyOf()
        lastScoreDelta = (engine.score - previousScore).coerceAtLeast(0)
        currentScore = engine.score
        highestTile = engine.highestTile
        canUndo = engine.canUndo
        onUpdateBest(currentScore)
        showWinBanner = engine.hasWon2048 && !engine.continueAfterWin
        isGameOver = engine.isGameOver
    }

    fun performMove(dir: MoveDirection) {
        val beforeGrid = boardSnapshot.copyOf()
        val beforeScore = currentScore
        if (engine.move(dir)) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            syncState(beforeGrid, beforeScore)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 520.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Metallic HUD Row
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF101624),
            border = BorderStroke(1.25.dp, KaspaTea.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        HudMetric(label = "SCORE", value = "$currentScore", accent = TextPrimary)
                        if (lastScoreDelta > 0) {
                            Text(
                                text = "+$lastScoreDelta",
                                color = EmeraldMesh,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                    }
                    HudMetric(label = "MAX TILE", value = "$highestTile", accent = KaspaTea)
                    HudMetric(label = "BEST", value = "$bestScore", accent = AmberCentral)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = {
                            val beforeGrid = boardSnapshot.copyOf()
                            val beforeScore = currentScore
                            if (engine.undo()) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                syncState(beforeGrid, beforeScore)
                            }
                        },
                        enabled = canUndo,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("arcade_2048_undo")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo Move",
                            tint = if (canUndo) TextPrimary else TextMuted
                        )
                    }
                    IconButton(
                        onClick = {
                            val beforeGrid = boardSnapshot.copyOf()
                            engine.reset()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            syncState(beforeGrid, 0)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("arcade_2048_new")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "New 2048 Game",
                            tint = KaspaTea
                        )
                    }
                }
            }
        }

        // Responsive 4x4 3D Beveled Metallic Tray with Responsive Gesture Input
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            val boardEdge = minOf(maxWidth, maxHeight).coerceAtMost(420.dp)
            var dragX by remember { mutableFloatStateOf(0f) }
            var dragY by remember { mutableFloatStateOf(0f) }
            var swipeConsumed by remember { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .size(boardEdge)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF151C2B), Color(0xFF0C111C))
                        )
                    )
                    .border(
                        width = 1.75.dp,
                        brush = Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.16f), Color(0xFF23304A))
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .padding(10.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                dragX = 0f
                                dragY = 0f
                                swipeConsumed = false
                            },
                            onDrag = { _, dragAmount ->
                                if (swipeConsumed) return@detectDragGestures
                                dragX += dragAmount.x
                                dragY += dragAmount.y
                                val threshold = 30f
                                if (abs(dragX) > threshold || abs(dragY) > threshold) {
                                    swipeConsumed = true
                                    if (abs(dragX) > abs(dragY)) {
                                        performMove(if (dragX > 0) MoveDirection.RIGHT else MoveDirection.LEFT)
                                    } else {
                                        performMove(if (dragY > 0) MoveDirection.DOWN else MoveDirection.UP)
                                    }
                                }
                            }
                        )
                    }
                    .testTag("arcade_2048_board")
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (r in 0 until 4) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (c in 0 until 4) {
                                val cellIndex = r * 4 + c
                                val value = boardSnapshot[cellIndex]
                                val prevValue = prevSnapshot[cellIndex]
                                val popAnim = remember(cellIndex) { Animatable(1f) }
                                LaunchedEffect(boardVersion, value) {
                                    if (boardVersion > 0 && value > 0 && value != prevValue) {
                                        popAnim.snapTo(if (value > prevValue && prevValue > 0) 1.12f else 0.82f)
                                        popAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    } else {
                                        popAnim.snapTo(1f)
                                    }
                                }
                                val (bg, fg) = tileColorsFor2048(value)
                                val topSheen = lerp(bg, Color.White, 0.22f)
                                val bottomLip = lerp(bg, Color.Black, 0.36f)
                                val hasGlowRim = value >= 128

                                // Recessed Tray Well
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(Color(0xFF0A0E17))
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.05f),
                                            shape = RoundedCornerShape(13.dp)
                                        )
                                        .padding(1.5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (value > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val s = popAnim.value
                                                    scaleX = s
                                                    scaleY = s
                                                }
                                                .clip(RoundedCornerShape(11.dp))
                                                .background(bottomLip)
                                                .padding(bottom = 4.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(topSheen, bg, lerp(bg, Color.Black, 0.14f))
                                                    )
                                                )
                                                .border(
                                                    width = if (hasGlowRim) 1.5.dp else 1.dp,
                                                    color = if (hasGlowRim) {
                                                        Color.White.copy(alpha = 0.45f)
                                                    } else {
                                                        Color.White.copy(alpha = 0.18f)
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Text(
                                                    text = value.toString(),
                                                    color = fg,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = when {
                                                        value >= 1024 -> 18.sp
                                                        value >= 128 -> 22.sp
                                                        else -> 26.sp
                                                    },
                                                    style = TextStyle(
                                                        shadow = Shadow(
                                                            color = Color.Black.copy(alpha = 0.32f),
                                                            offset = Offset(0f, 2f),
                                                            blurRadius = 3f
                                                        )
                                                    ),
                                                    maxLines = 1
                                                )
                                                if (value >= 512) {
                                                    Text(
                                                        text = if (value >= 2048) "DAG" else "FORGE",
                                                        color = fg.copy(alpha = 0.72f),
                                                        fontSize = 8.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        letterSpacing = 0.8.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showWinBanner || isGameOver) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianBg.copy(alpha = 0.84f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (showWinBanner) "2048 Block Forged!" else "No Moves Remaining",
                                color = if (showWinBanner) KaspaTea else TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Score $currentScore  •  Peak Tile $highestTile",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (showWinBanner && !isGameOver) {
                                    FilledTonalButton(
                                        onClick = {
                                            engine.continueEndless()
                                            syncState(boardSnapshot, currentScore)
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("Continue Endless")
                                    }
                                }
                                Button(
                                    onClick = {
                                        val beforeGrid = boardSnapshot.copyOf()
                                        engine.reset()
                                        syncState(beforeGrid, 0)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = KaspaTea,
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Play Again", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tactile D-Pad Controls (accessible fallback alongside swipe gestures)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DpadIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                description = "Move Left",
                onClick = { performMove(MoveDirection.LEFT) }
            )
            DpadIconButton(
                icon = Icons.Default.KeyboardArrowUp,
                description = "Move Up",
                onClick = { performMove(MoveDirection.UP) }
            )
            DpadIconButton(
                icon = Icons.Default.KeyboardArrowDown,
                description = "Move Down",
                onClick = { performMove(MoveDirection.DOWN) }
            )
            DpadIconButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                description = "Move Right",
                onClick = { performMove(MoveDirection.RIGHT) }
            )
        }
    }
}

private class BreakerPowerUp(
    var x: Float,
    var y: Float,
    val vy: Float,
    val isMultiBall: Boolean
)

private class BreakerShockwave(
    val x: Float,
    val y: Float,
    var radius: Float,
    var life: Float,
    val maxLife: Float,
    val color: Color
)

private class PrismBreakerSimState {
    var wideTimer: Float = 0f
    var paddleHitFlash: Float = 0f
    var shakeTimer: Float = 0f
    var arenaWidth: Float = 0f
    var arenaHeight: Float = 0f
    var paddleCenterX: Float = 0f
    var initializedLevel: Int = 0

    val bricks = ArrayList<BrickBreakerPhysics.Brick>(49)
    val balls = ArrayList<BrickBreakerPhysics.Ball>(4)
    val ballTrails = ArrayList<ArrayList<Offset>>(4)
    val powerUps = ArrayList<BreakerPowerUp>(8)
    val particles = ArrayList<ArcadeParticle>(72)
    val shockwaves = ArrayList<BreakerShockwave>(16)
    val crackPath = Path()
}

@Composable
private fun PrismBreakerGameView(
    bestScore: Int,
    onUpdateBest: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val sim = remember { PrismBreakerSimState() }

    var isPaused by remember { mutableStateOf(false) }
    var isGameOver by remember { mutableStateOf(false) }
    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(5) }
    var level by remember { mutableIntStateOf(1) }
    var comboStreak by remember { mutableIntStateOf(0) }
    var wideSecondsLeft by remember { mutableIntStateOf(0) }
    var restartSignal by remember { mutableIntStateOf(0) }
    var renderTick by remember { mutableLongStateOf(0L) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE && !isGameOver) {
                isPaused = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun spawnBricksForLevel(lvl: Int, w: Float, h: Float) {
        sim.bricks.clear()
        val cols = 7
        val rows = (4 + (lvl - 1)).coerceAtMost(7)
        val sidePad = w * 0.045f
        val gap = w * 0.015f
        val brickW = (w - sidePad * 2f - gap * (cols - 1)) / cols
        val brickH = (h * 0.046f).coerceIn(26f, 42f)
        val topOffset = h * 0.06f

        val rowColors = listOf(
            0xFF63C3B5L, // Kaspa teal
            0xFF7C83E8L, // Violet
            0xFFE5A43BL, // Amber
            0xFF5BB9AAL, // Emerald
            0xFF38BDF8L, // Sky
            0xFFF472B6L, // Rose
            0xFFA78BFAL  // Lavender
        )
        var nextId = 1
        for (r in 0 until rows) {
            val hp = if (r < (lvl / 2).coerceAtLeast(1) && r % 2 == 0 && lvl > 1) 2 else 1
            for (c in 0 until cols) {
                if (lvl % 2 == 0 && r == 1 && (c == 1 || c == cols - 2)) continue
                val left = sidePad + c * (brickW + gap)
                val top = topOffset + r * (brickH + gap)
                sim.bricks.add(
                    BrickBreakerPhysics.Brick(
                        id = nextId++,
                        row = r,
                        col = c,
                        left = left,
                        top = top,
                        right = left + brickW,
                        bottom = top + brickH,
                        hp = hp,
                        maxHp = hp,
                        points = (rows - r) * 15 * hp,
                        colorArgb = rowColors[r % rowColors.size]
                    )
                )
            }
        }
    }

    fun spawnServeBall(w: Float, h: Float) {
        sim.balls.clear()
        sim.ballTrails.clear()
        val baseSpeed = min(w, h) * (0.64f + (level - 1) * 0.045f).coerceAtMost(0.98f)
        val radius = (min(w, h) * 0.022f).coerceIn(11f, 18f)
        val startX = sim.paddleCenterX.coerceIn(w * 0.15f, w * 0.85f)
        val startY = h * 0.80f - radius * 1.5f
        sim.balls.add(
            BrickBreakerPhysics.Ball(
                x = startX,
                y = startY,
                vx = baseSpeed * 0.48f,
                vy = -baseSpeed * 0.88f,
                radius = radius
            )
        )
        sim.ballTrails.add(ArrayList<Offset>(8).apply { add(Offset(startX, startY)) })
    }

    fun resetGame() {
        score = 0
        lives = 5
        level = 1
        comboStreak = 0
        wideSecondsLeft = 0
        sim.wideTimer = 0f
        sim.paddleHitFlash = 0f
        sim.shakeTimer = 0f
        isPaused = false
        isGameOver = false
        sim.powerUps.clear()
        sim.particles.clear()
        sim.shockwaves.clear()
        if (sim.arenaWidth > 0f && sim.arenaHeight > 0f) {
            sim.paddleCenterX = sim.arenaWidth / 2f
            spawnBricksForLevel(1, sim.arenaWidth, sim.arenaHeight)
            spawnServeBall(sim.arenaWidth, sim.arenaHeight)
            sim.initializedLevel = 1
        } else {
            sim.initializedLevel = 0
        }
        restartSignal += 1
    }

    LaunchedEffect(restartSignal, isPaused, isGameOver) {
        if (isPaused || isGameOver) return@LaunchedEffect
        var lastNanos = 0L
        while (!isPaused && !isGameOver) {
            withFrameNanos { now ->
                if (lastNanos == 0L) {
                    lastNanos = now
                    renderTick = now
                    return@withFrameNanos
                }
                val rawDt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.04f)
                lastNanos = now

                val w = sim.arenaWidth
                val h = sim.arenaHeight
                if (w <= 10f || h <= 10f) return@withFrameNanos
                if (sim.initializedLevel == 0) {
                    sim.paddleCenterX = w / 2f
                    spawnBricksForLevel(level, w, h)
                    spawnServeBall(w, h)
                    sim.initializedLevel = level
                }

                if (sim.wideTimer > 0f) {
                    sim.wideTimer = max(0f, sim.wideTimer - rawDt)
                }
                val secLeft = if (sim.wideTimer > 0f) ceil(sim.wideTimer).toInt() else 0
                if (secLeft != wideSecondsLeft) {
                    wideSecondsLeft = secLeft
                }
                if (sim.paddleHitFlash > 0f) sim.paddleHitFlash = max(0f, sim.paddleHitFlash - rawDt * 5.5f)
                if (sim.shakeTimer > 0f) sim.shakeTimer = max(0f, sim.shakeTimer - rawDt)

                val paddleWidth = w * (if (sim.wideTimer > 0f) 0.34f else 0.24f)
                val paddleHeight = (h * 0.030f).coerceIn(20f, 30f)
                val paddleY = h * 0.86f
                sim.paddleCenterX = sim.paddleCenterX.coerceIn(paddleWidth / 2f + 8f, w - paddleWidth / 2f - 8f)

                val pLeft = sim.paddleCenterX - paddleWidth / 2f
                val pRight = sim.paddleCenterX + paddleWidth / 2f
                val pTop = paddleY
                val pBottom = paddleY + paddleHeight

                // Update powerups
                val puIter = sim.powerUps.iterator()
                while (puIter.hasNext()) {
                    val pu = puIter.next()
                    pu.y += pu.vy * rawDt
                    val hitsPaddle = pu.x in pLeft..pRight && pu.y + 15f >= pTop && pu.y - 15f <= pBottom
                    if (hitsPaddle) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sim.paddleHitFlash = 1.0f
                        if (pu.isMultiBall && sim.balls.size < 3 && sim.balls.isNotEmpty()) {
                            val src = sim.balls.first()
                            sim.balls.add(
                                BrickBreakerPhysics.Ball(
                                    x = src.x,
                                    y = src.y,
                                    vx = -src.vx * 1.04f,
                                    vy = src.vy,
                                    radius = src.radius
                                )
                            )
                            sim.ballTrails.add(ArrayList<Offset>(8).apply { add(Offset(src.x, src.y)) })
                        } else {
                            sim.wideTimer = 10f
                            wideSecondsLeft = 10
                        }
                        puIter.remove()
                    } else if (pu.y > h + 30f) {
                        puIter.remove()
                    }
                }

                // Sub-stepped 60fps+ ball & brick physics to guarantee zero tunneling
                val subSteps = if (rawDt > 0.019f) 2 else 1
                val stepDt = rawDt / subSteps
                for (step in 0 until subSteps) {
                    var ballIdx = 0
                    while (ballIdx < sim.balls.size) {
                        val ball = sim.balls[ballIdx]
                        ball.x += ball.vx * stepDt
                        ball.y += ball.vy * stepDt

                        if (step == subSteps - 1) {
                            while (sim.ballTrails.size <= ballIdx) {
                                sim.ballTrails.add(ArrayList(8))
                            }
                            val trail = sim.ballTrails[ballIdx]
                            trail.add(0, Offset(ball.x, ball.y))
                            if (trail.size > 7) trail.removeAt(trail.lastIndex)
                        }

                        // Wall bounces
                        if (ball.x - ball.radius <= 4f) {
                            ball.x = ball.radius + 4f
                            ball.vx = abs(ball.vx)
                        } else if (ball.x + ball.radius >= w - 4f) {
                            ball.x = w - 4f - ball.radius
                            ball.vx = -abs(ball.vx)
                        }
                        if (ball.y - ball.radius <= 4f) {
                            ball.y = ball.radius + 4f
                            ball.vy = abs(ball.vy)
                        }

                        // Paddle bounce with spin factor & thruster flash
                        if (ball.vy > 0f &&
                            ball.x + ball.radius >= pLeft &&
                            ball.x - ball.radius <= pRight &&
                            ball.y + ball.radius >= pTop &&
                            ball.y - ball.radius <= pBottom
                        ) {
                            val hitRatio = ((ball.x - sim.paddleCenterX) / (paddleWidth * 0.5f)).coerceIn(-1f, 1f)
                            val speed = kotlin.math.sqrt(ball.vx * ball.vx + ball.vy * ball.vy)
                            val angle = hitRatio * 1.12f
                            ball.vx = sin(angle) * speed
                            ball.vy = -cos(angle) * speed
                            ball.y = pTop - ball.radius - 1f
                            if (comboStreak != 0) comboStreak = 0
                            sim.paddleHitFlash = 1.0f
                            if (sim.particles.size < 72) {
                                repeat(6) { sIdx ->
                                    if (sim.particles.size < 72) {
                                        val ang = -0.3f - (sIdx / 5f) * 2.5f
                                        sim.particles.add(
                                            ArcadeParticle(
                                                x = ball.x,
                                                y = pTop,
                                                vx = cos(ang) * 140f,
                                                vy = sin(ang) * 140f,
                                                life = 0.25f,
                                                maxLife = 0.25f,
                                                radius = 3.5f,
                                                color = ElectricCyan
                                            )
                                        )
                                    }
                                }
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }

                        // Brick collision
                        for (idx in sim.bricks.indices) {
                            val br = sim.bricks[idx]
                            if (BrickBreakerPhysics.resolveCircleRectCollision(ball, br.left, br.top, br.right, br.bottom)) {
                                br.hp -= 1
                                val cx = (br.left + br.right) / 2f
                                val cy = (br.top + br.bottom) / 2f
                                val bc = Color(br.colorArgb)
                                if (br.hp <= 0) {
                                    comboStreak += 1
                                    val streakBonus = (comboStreak - 1).coerceAtMost(4) * 5
                                    score += br.points + streakBonus
                                    onUpdateBest(score)
                                    sim.shakeTimer = if (br.maxHp > 1) 0.14f else 0.06f
                                    if (sim.shockwaves.size < 16) {
                                        sim.shockwaves.add(
                                            BreakerShockwave(
                                                x = cx,
                                                y = cy,
                                                radius = (br.right - br.left) * 0.3f,
                                                life = 0.28f,
                                                maxLife = 0.28f,
                                                color = bc
                                            )
                                        )
                                    }
                                    if (sim.particles.size < 72) {
                                        repeat(10) { pIdx ->
                                            if (sim.particles.size < 72) {
                                                val ang = (pIdx / 10f) * 6.283f + Random.nextFloat() * 0.35f
                                                val spd = 150f + Random.nextFloat() * 140f
                                                sim.particles.add(
                                                    ArcadeParticle(
                                                        x = cx,
                                                        y = cy,
                                                        vx = cos(ang) * spd,
                                                        vy = sin(ang) * spd - 40f,
                                                        life = 0.42f,
                                                        maxLife = 0.42f,
                                                        radius = 4.6f,
                                                        color = if (pIdx % 3 == 0) Color.White else bc
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    if (Random.nextFloat() < 0.19f && sim.powerUps.size < 6) {
                                        sim.powerUps.add(
                                            BreakerPowerUp(
                                                x = cx,
                                                y = br.bottom,
                                                vy = h * 0.28f,
                                                isMultiBall = Random.nextBoolean()
                                            )
                                        )
                                    }
                                    sim.bricks.removeAt(idx)
                                } else {
                                    if (sim.particles.size < 72) {
                                        repeat(5) { pIdx ->
                                            if (sim.particles.size < 72) {
                                                val ang = (pIdx / 5f) * 6.283f
                                                sim.particles.add(
                                                    ArcadeParticle(
                                                        x = ball.x,
                                                        y = ball.y,
                                                        vx = cos(ang) * 110f,
                                                        vy = sin(ang) * 110f,
                                                        life = 0.22f,
                                                        maxLife = 0.22f,
                                                        radius = 3.2f,
                                                        color = Color.White
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                break
                            }
                        }

                        if (ball.y - ball.radius > h) {
                            sim.balls.removeAt(ballIdx)
                            if (ballIdx < sim.ballTrails.size) sim.ballTrails.removeAt(ballIdx)
                        } else {
                            ballIdx++
                        }
                    }
                }

                // Update particles with gravity
                val pIter = sim.particles.iterator()
                while (pIter.hasNext()) {
                    val pt = pIter.next()
                    pt.x += pt.vx * rawDt
                    pt.y += pt.vy * rawDt
                    pt.vy += 420f * rawDt
                    pt.life -= rawDt
                    if (pt.life <= 0f) pIter.remove()
                }

                // Update shockwave rings
                val swIter = sim.shockwaves.iterator()
                while (swIter.hasNext()) {
                    val sw = swIter.next()
                    sw.radius += 260f * rawDt
                    sw.life -= rawDt
                    if (sw.life <= 0f) swIter.remove()
                }

                if (sim.bricks.isEmpty()) {
                    level += 1
                    score += 100 * level
                    onUpdateBest(score)
                    spawnBricksForLevel(level, w, h)
                    spawnServeBall(w, h)
                    sim.initializedLevel = level
                } else if (sim.balls.isEmpty()) {
                    lives -= 1
                    comboStreak = 0
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (lives <= 0) {
                        onUpdateBest(score)
                        isGameOver = true
                    } else {
                        spawnServeBall(w, h)
                    }
                }

                renderTick = now
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF101624),
            border = BorderStroke(1.25.dp, KaspaTea.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    HudMetric(label = "SCORE", value = "$score", accent = TextPrimary)
                    HudMetric(label = "LEVEL", value = "$level", accent = KaspaTea)
                    HudMetric(label = "LIVES", value = "$lives", accent = if (lives <= 1) RedTamper else EmeraldMesh)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (comboStreak >= 2) {
                        Text(
                            text = "x$comboStreak",
                            color = AmberCentral,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    if (wideSecondsLeft > 0) {
                        Text(
                            text = "WIDE ${wideSecondsLeft}s",
                            color = ElectricCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    IconButton(
                        onClick = { if (!isGameOver) isPaused = !isPaused },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Resume Breaker" else "Pause Breaker",
                            tint = TextPrimary
                        )
                    }
                }
            }
        }

        val bgBrush = remember {
            Brush.verticalGradient(listOf(Color(0xFF060A12), Color(0xFF0D1628), Color(0xFF070C15)))
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.5.dp, SurfaceCardBorder, RoundedCornerShape(18.dp))
                .clipToBounds()
                .onSizeChanged { intSize ->
                    val w = intSize.width.toFloat()
                    val h = intSize.height.toFloat()
                    if (w > 0f && h > 0f) {
                        sim.arenaWidth = w
                        sim.arenaHeight = h
                    }
                }
                // Zero-slop instant pointer tracking: snaps on press & glides on drag
                .pointerInput(isGameOver, isPaused) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!isGameOver && !isPaused) {
                            sim.paddleCenterX = down.position.x
                        }
                        do {
                            val event = awaitPointerEvent()
                            if (!isGameOver && !isPaused) {
                                event.changes.firstOrNull { it.id == down.id }?.let { change ->
                                    if (event.type == PointerEventType.Move || change.pressed) {
                                        sim.paddleCenterX = change.position.x
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val _tick = renderTick
                val shakeOffset = if (sim.shakeTimer > 0f) {
                    Offset((Random.nextFloat() - 0.5f) * 6f, (Random.nextFloat() - 0.5f) * 6f)
                } else Offset.Zero

                // Deep cyber arena backdrop + subtle blueprint grid + metallic rail frame (zero per-frame shaders)
                drawRect(brush = bgBrush)
                val gridStep = size.width / 8f
                var gx = gridStep
                while (gx < size.width) {
                    drawLine(
                        color = Color(0xFF70C7BA).copy(alpha = 0.05f),
                        start = Offset(gx, 0f),
                        end = Offset(gx, size.height),
                        strokeWidth = 1f
                    )
                    gx += gridStep
                }
                var gy = gridStep
                while (gy < size.height) {
                    drawLine(
                        color = Color(0xFF70C7BA).copy(alpha = 0.04f),
                        start = Offset(0f, gy),
                        end = Offset(size.width, gy),
                        strokeWidth = 1f
                    )
                    gy += gridStep
                }
                // Brushed alloy side/top arena bumper rails
                drawRect(color = Color(0xFF28354B), topLeft = Offset.Zero, size = Size(4f, size.height))
                drawRect(color = Color(0xFF28354B), topLeft = Offset(size.width - 4f, 0f), size = Size(4f, size.height))
                drawRect(color = Color(0xFF33435E), topLeft = Offset.Zero, size = Size(size.width, 4f))

                // 3D Faceted Crystal/Metallic Bricks (shader-free zero-allocation layers)
                for (i in 0 until sim.bricks.size) {
                    val br = sim.bricks[i]
                    val base = Color(br.colorArgb)
                    val bw = br.right - br.left
                    val bh = br.bottom - br.top
                    val tl = Offset(br.left + shakeOffset.x, br.top + shakeOffset.y)
                    val topLit = lerp(base, Color.White, 0.30f)
                    val botDark = lerp(base, Color.Black, 0.42f)

                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.45f),
                        topLeft = tl + Offset(0f, 3f),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(7f, 7f)
                    )
                    drawRoundRect(
                        color = base,
                        topLeft = tl,
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(7f, 7f)
                    )
                    drawRoundRect(
                        color = topLit,
                        topLeft = tl + Offset(1f, 1f),
                        size = Size((bw - 2f).coerceAtLeast(1f), bh * 0.34f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = botDark,
                        topLeft = tl + Offset(1f, bh * 0.72f),
                        size = Size((bw - 2f).coerceAtLeast(1f), bh * 0.28f),
                        cornerRadius = CornerRadius(5f, 5f)
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.58f),
                        start = Offset(tl.x + 6f, tl.y + 2f),
                        end = Offset(tl.x + bw - 6f, tl.y + 2f),
                        strokeWidth = 2f,
                        cap = StrokeCap.Round
                    )
                    if (br.maxHp > 1) {
                        drawRoundRect(
                            color = if (br.hp > 1) Color.White.copy(alpha = 0.72f) else AmberCentral.copy(alpha = 0.85f),
                            topLeft = tl + Offset(1.5f, 1.5f),
                            size = Size(bw - 3f, bh - 3f),
                            cornerRadius = CornerRadius(6f, 6f),
                            style = Stroke(width = 2.2f)
                        )
                    }
                    if (br.hp < br.maxHp) {
                        sim.crackPath.reset()
                        sim.crackPath.apply {
                            moveTo(tl.x + bw * 0.25f, tl.y + 2f)
                            lineTo(tl.x + bw * 0.44f, tl.y + bh * 0.48f)
                            lineTo(tl.x + bw * 0.36f, tl.y + bh * 0.72f)
                            lineTo(tl.x + bw * 0.64f, tl.y + bh - 2f)
                            moveTo(tl.x + bw * 0.44f, tl.y + bh * 0.48f)
                            lineTo(tl.x + bw * 0.72f, tl.y + bh * 0.32f)
                        }
                        drawPath(
                            path = sim.crackPath,
                            color = Color(0xFF060A12).copy(alpha = 0.88f),
                            style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        drawPath(
                            path = sim.crackPath,
                            color = Color.White.copy(alpha = 0.50f),
                            style = Stroke(width = 1.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                // Shockwave rings
                for (i in 0 until sim.shockwaves.size) {
                    val sw = sim.shockwaves[i]
                    val alpha = (sw.life / sw.maxLife).coerceIn(0f, 1f)
                    drawCircle(
                        color = sw.color.copy(alpha = alpha * 0.65f),
                        radius = sw.radius,
                        center = Offset(sw.x, sw.y),
                        style = Stroke(width = 3f * alpha + 1f)
                    )
                }

                // Metallic Powerup Capsules
                for (i in 0 until sim.powerUps.size) {
                    val pu = sim.powerUps[i]
                    val puColor = if (pu.isMultiBall) AmberCentral else ElectricCyan
                    val puLeft = pu.x - 18f
                    val puTop = pu.y - 10f
                    drawRoundRect(
                        color = puColor.copy(alpha = 0.28f),
                        topLeft = Offset(puLeft - 3f, puTop - 3f),
                        size = Size(42f, 26f),
                        cornerRadius = CornerRadius(13f, 13f)
                    )
                    drawRoundRect(
                        color = puColor,
                        topLeft = Offset(puLeft, puTop),
                        size = Size(36f, 20f),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.30f),
                        topLeft = Offset(puLeft + 2f, puTop + 2f),
                        size = Size(32f, 7f),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.7f),
                        topLeft = Offset(puLeft, puTop),
                        size = Size(36f, 20f),
                        cornerRadius = CornerRadius(10f, 10f),
                        style = Stroke(width = 1.5f)
                    )
                    if (pu.isMultiBall) {
                        drawCircle(Color(0xFF0A1018), radius = 3.5f, center = Offset(pu.x - 5.5f, pu.y))
                        drawCircle(Color(0xFF0A1018), radius = 3.5f, center = Offset(pu.x + 5.5f, pu.y))
                    } else {
                        drawLine(Color(0xFF0A1018), Offset(pu.x - 9f, pu.y), Offset(pu.x + 9f, pu.y), strokeWidth = 2.6f, cap = StrokeCap.Round)
                    }
                }

                // Realistic Metallic Thruster Paddle with recoil & hit-flash
                val paddleWidth = size.width * (if (sim.wideTimer > 0f) 0.34f else 0.24f)
                val paddleHeight = (size.height * 0.030f).coerceIn(20f, 30f)
                val recoilY = sim.paddleHitFlash * 3.5f
                val paddleY = size.height * 0.86f + recoilY
                val safePaddleCenter = if (sim.paddleCenterX <= 0f) size.width / 2f else sim.paddleCenterX
                val pTopLeft = Offset(safePaddleCenter - paddleWidth / 2f, paddleY)

                drawRoundRect(
                    color = ElectricCyan.copy(alpha = 0.22f + sim.paddleHitFlash * 0.38f),
                    topLeft = pTopLeft + Offset(-4f, paddleHeight * 0.45f),
                    size = Size(paddleWidth + 8f, paddleHeight * 0.85f),
                    cornerRadius = CornerRadius(16f, 16f)
                )
                drawRoundRect(
                    color = Color(0xFF1E293B),
                    topLeft = pTopLeft,
                    size = Size(paddleWidth, paddleHeight),
                    cornerRadius = CornerRadius(14f, 14f)
                )
                drawRoundRect(
                    color = Color(0xFF64748B),
                    topLeft = pTopLeft + Offset(2f, 1.5f),
                    size = Size(paddleWidth - 4f, paddleHeight * 0.38f),
                    cornerRadius = CornerRadius(10f, 10f)
                )
                drawRoundRect(
                    color = lerp(KaspaTea, Color.White, sim.paddleHitFlash * 0.65f),
                    topLeft = pTopLeft + Offset(12f, 2.5f),
                    size = Size(paddleWidth - 24f, paddleHeight * 0.34f),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = ElectricCyan,
                    topLeft = pTopLeft + Offset(2f, 3f),
                    size = Size(8f, paddleHeight - 6f),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawRoundRect(
                    color = ElectricCyan,
                    topLeft = Offset(pTopLeft.x + paddleWidth - 10f, pTopLeft.y + 3f),
                    size = Size(8f, paddleHeight - 6f),
                    cornerRadius = CornerRadius(4f, 4f)
                )

                // Energy Balls with Tapered Motion Trails & Specular Core
                for (idx in 0 until sim.balls.size) {
                    val b = sim.balls[idx]
                    val trail = if (idx < sim.ballTrails.size) sim.ballTrails[idx] else null
                    if (trail != null) {
                        for (tIdx in trail.size - 1 downTo 0) {
                            val pt = trail[tIdx]
                            val frac = 1f - (tIdx.toFloat() / trail.size.coerceAtLeast(1))
                            drawCircle(
                                color = ElectricCyan.copy(alpha = 0.24f * frac),
                                radius = b.radius * (0.45f + 0.55f * frac),
                                center = pt
                            )
                        }
                    }
                    drawCircle(
                        color = ElectricCyan.copy(alpha = 0.34f),
                        radius = b.radius * 1.55f,
                        center = Offset(b.x, b.y)
                    )
                    drawCircle(
                        color = KaspaTea,
                        radius = b.radius,
                        center = Offset(b.x, b.y)
                    )
                    drawCircle(
                        color = Color(0xFFBFFCF0),
                        radius = b.radius * 0.72f,
                        center = Offset(b.x - b.radius * 0.14f, b.y - b.radius * 0.14f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = b.radius * 0.34f,
                        center = Offset(b.x - b.radius * 0.30f, b.y - b.radius * 0.30f)
                    )
                }

                // Sparks & debris particles
                for (i in 0 until sim.particles.size) {
                    val pt = sim.particles[i]
                    val alpha = (pt.life / pt.maxLife).coerceIn(0f, 1f)
                    drawCircle(
                        color = pt.color.copy(alpha = alpha),
                        radius = pt.radius * (0.35f + 0.65f * alpha),
                        center = Offset(pt.x, pt.y)
                    )
                }
            }

            if (!isGameOver && !isPaused) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianBg.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                ) {
                    Text(
                        text = "Drag Paddle to Deflect & Break Bricks",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (isPaused || isGameOver) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBg.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SurfaceDark,
                        border = BorderStroke(1.5.dp, if (isGameOver) RedTamper else KaspaTea),
                        modifier = Modifier
                            .widthIn(max = 320.dp)
                            .padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isGameOver) "Game Over" else "Paused",
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Score: $score  •  Best: $bestScore",
                                color = KaspaTea,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { if (isGameOver) resetGame() else isPaused = false },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = KaspaTea,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text(
                                    text = if (isGameOver) "Play Again" else "Resume",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (isPaused && !isGameOver) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { resetGame() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text("Restart Level 1", color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudMetric(
    label: String,
    value: String,
    accent: Color
) {
    Column {
        Text(
            text = label,
            color = TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        Text(
            text = value,
            color = accent,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun DpadIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceElevated,
        border = BorderStroke(1.dp, SurfaceCardBorder),
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = TextPrimary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

private fun tileColorsFor2048(value: Int): Pair<Color, Color> {
    return when (value) {
        0 -> Color(0xFF1B2030) to TextMuted
        2 -> Color(0xFF232B3D) to TextPrimary
        4 -> Color(0xFF2A364F) to TextPrimary
        8 -> Color(0xFF2B6F68) to Color.White
        16 -> Color(0xFF3E9488) to Color.White
        32 -> Color(0xFF4FB3A5) to Color(0xFF061311)
        64 -> Color(0xFF63C3B5) to Color(0xFF061311)
        128 -> Color(0xFF5D66D4) to Color.White
        256 -> Color(0xFF7C83E8) to Color.White
        512 -> Color(0xFFD9822B) to Color(0xFF140B02)
        1024 -> Color(0xFFE5A43B) to Color(0xFF140B02)
        else -> Color(0xFFF59E0B) to Color(0xFF140B02)
    }
}
