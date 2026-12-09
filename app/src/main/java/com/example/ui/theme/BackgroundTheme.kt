package com.example.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

enum class PhotoTheme(
    val id: String,
    val displayName: String,
    val description: String,
    @param:DrawableRes val drawableRes: Int?,
    val primaryAccent: Color
) {
    EMERALD_KASPA(
        id = "emerald_kaspa",
        displayName = "Emerald Kaspa",
        description = "Deep teal comic crystal backdrop",
        drawableRes = R.drawable.img_theme_emerald_kaspa,
        primaryAccent = Color(0xFF49EACB)
    ),
    OBSIDIAN_GALAXY(
        id = "obsidian_galaxy",
        displayName = "Obsidian Night",
        description = "Midnight ink starfield horizon",
        drawableRes = R.drawable.img_theme_obsidian_galaxy,
        primaryAccent = Color(0xFF5694FF)
    ),
    AURORA_TEALS(
        id = "aurora_teals",
        displayName = "Aurora Dusk",
        description = "Northern twilight over inked peaks",
        drawableRes = R.drawable.img_theme_aurora_teals,
        primaryAccent = Color(0xFF3CE3B4)
    ),
    KASPA_LATTICE(
        id = "kaspa_lattice",
        displayName = "Kaspa Lattice",
        description = "Geometric cel-shaded weave",
        drawableRes = R.drawable.img_theme_kaspa_lattice,
        primaryAccent = Color(0xFF49EACB)
    ),
    CYBER_SUNSET(
        id = "cyber_sunset",
        displayName = "Warm Horizon",
        description = "Comic amber dusk silhouette",
        drawableRes = R.drawable.img_theme_cyber_sunset,
        primaryAccent = Color(0xFFFFB830)
    ),
    COSMIC_OCEAN(
        id = "cosmic_ocean",
        displayName = "Deep Ocean",
        description = "Electric violet midnight surge",
        drawableRes = R.drawable.img_theme_cosmic_ocean,
        primaryAccent = Color(0xFF8B7CFF)
    ),
    CYBER_MATRIX(
        id = "cyber_matrix",
        displayName = "Graphite Ink",
        description = "Pure matte ink halftone canvas",
        drawableRes = null,
        primaryAccent = Color(0xFF49EACB)
    );

    val cardBgColor: Color
        get() = SurfaceCard.copy(alpha = 0.94f)

    val cardBorderColor: Color
        get() = ComicInkRim

    val topBarBgColor: Color
        get() = SurfaceDark.copy(alpha = 0.95f)

    companion object {
        fun fromId(id: String?): PhotoTheme {
            return entries.find { it.id == id } ?: EMERALD_KASPA
        }

        fun nextTheme(current: PhotoTheme): PhotoTheme {
            val entries = entries
            val nextIndex = (current.ordinal + 1) % entries.size
            return entries[nextIndex]
        }
    }
}

val LocalPhotoTheme = staticCompositionLocalOf { PhotoTheme.EMERALD_KASPA }

class PhotoThemePreferences(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("photo_theme_prefs", Context.MODE_PRIVATE)

    fun getSavedTheme(): PhotoTheme {
        val id = prefs.getString("selected_photo_theme", PhotoTheme.EMERALD_KASPA.id)
        return PhotoTheme.fromId(id)
    }

    fun saveTheme(theme: PhotoTheme) {
        prefs.edit().putString("selected_photo_theme", theme.id).apply()
    }

    fun isAutoRotateEnabled(): Boolean {
        return prefs.getBoolean("auto_rotate_photo_theme", true)
    }

    fun setAutoRotateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_rotate_photo_theme", enabled).apply()
    }
}

@Composable
fun PhotoBackgroundWrapper(
    currentTheme: PhotoTheme,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalPhotoTheme provides currentTheme) {
        Box(modifier = modifier.fillMaxSize()) {
            Crossfade(
                targetState = currentTheme,
                animationSpec = tween(durationMillis = 500),
                label = "photo_background_crossfade"
            ) { theme ->
                Box(modifier = Modifier.fillMaxSize()) {
                    if (theme.drawableRes != null) {
                        Image(
                            painter = painterResource(id = theme.drawableRes),
                            contentDescription = "Theme Background Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            ObsidianBg,
                                            SurfaceDark,
                                            ObsidianBg
                                        )
                                    )
                                )
                        )
                    }

                    // Inked halftone scrim preserving wallpaper depth while giving comic panels crisp pop
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        ObsidianBg.copy(alpha = 0.44f),
                                        ObsidianBg.copy(alpha = 0.72f),
                                        ObsidianBg.copy(alpha = 0.90f)
                                    )
                                )
                            )
                    )

                    // Subtle Ben-Day halftone comic dot field near upper & lower edges
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 20.dp.toPx()
                        val dotColor = theme.primaryAccent.copy(alpha = 0.055f)
                        var y = step * 0.5f
                        var row = 0
                        while (y < size.height) {
                            val inBand = y < size.height * 0.28f || y > size.height * 0.72f
                            if (inBand) {
                                var x = if (row % 2 == 0) step * 0.5f else step
                                while (x < size.width) {
                                    drawCircle(
                                        color = dotColor,
                                        radius = 1.35.dp.toPx(),
                                        center = Offset(x, y)
                                    )
                                    x += step
                                }
                            }
                            y += step
                            row++
                        }
                    }
                }
            }

            content()
        }
    }
}

@Composable
fun PhotoThemeSelectorDialog(
    currentTheme: PhotoTheme,
    isAutoRotate: Boolean,
    onSelectTheme: (PhotoTheme) -> Unit,
    onToggleAutoRotate: (Boolean) -> Unit,
    onDismissRequest: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = currentTheme.primaryAccent,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Comic Wallpaper Themes",
                    fontFamily = FredokaDisplayFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Choose a backdrop theme or enable auto-rotate to switch automatically.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                // Auto Rotate Toggle Box
                Surface(
                    onClick = { onToggleAutoRotate(!isAutoRotate) },
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceDark,
                    border = BorderStroke(1.8.dp, if (isAutoRotate) currentTheme.primaryAccent else ComicInkRim),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AutoMode,
                                contentDescription = null,
                                tint = if (isAutoRotate) currentTheme.primaryAccent else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Auto-Rotate Photo Themes",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Automatically switches background themes",
                                    fontSize = 10.sp,
                                    color = TextMuted
                                )
                            }
                        }
                        Switch(
                            checked = isAutoRotate,
                            onCheckedChange = { onToggleAutoRotate(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ComicInkOutline,
                                checkedTrackColor = currentTheme.primaryAccent
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                PhotoTheme.entries.forEach { theme ->
                    val isSelected = theme == currentTheme
                    Surface(
                        onClick = { onSelectTheme(theme) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) SurfaceElevated else SurfaceCard,
                        border = BorderStroke(
                            if (isSelected) 2.dp else 1.5.dp,
                            if (isSelected) theme.primaryAccent else ComicInkRim
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(theme.primaryAccent)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = theme.displayName,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = theme.description,
                                        fontSize = 10.sp,
                                        color = TextMuted
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = theme.primaryAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismissRequest,
                colors = ButtonDefaults.buttonColors(
                    containerColor = currentTheme.primaryAccent,
                    contentColor = ComicInkOutline
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(18.dp)
    )
}
