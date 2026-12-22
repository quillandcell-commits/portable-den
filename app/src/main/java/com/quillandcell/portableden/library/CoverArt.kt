package com.quillandcell.portableden.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.disc.Region
import com.quillandcell.portableden.ui.Den
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The shape of the icons stored in games (144 x 80), so they fill their card. */
const val COVER_ASPECT = 9f / 5f

/** Short region badge ("" for homebrew). */
fun regionBadge(code: String): String = Region.entries.firstOrNull { it.name == code }?.badge.orEmpty()

/**
 * A game's cover: the picture the player set, the icon inside the game, one of their own pictures matched by
 * file name (CoverMatcher), downloaded box art (CoverStore), or a tile drawn here in Den colours that
 * stays the same for each game. No box art ships with the app.
 */
@Composable
fun GameCover(game: Game, modifier: Modifier = Modifier, titleSize: Int = 16, boxArt: Boolean = false) {
    val context = LocalContext.current
    // The picture the player set wins. If one can't be opened any more, the next one is tried.
    val candidates = (if (boxArt) listOf(game.customArtUri, game.boxArtUri, game.autoArtUri) else listOf(game.customArtUri, game.autoArtUri, game.boxArtUri)).filterNotNull()
    val art by produceState<Bitmap?>(null, candidates) {
        value = withContext(Dispatchers.IO) { candidates.firstNotNullOfOrNull { loadScaled(context, Uri.parse(it), 600) } }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp))) {
        val bmp = art
        if (bmp != null) {
            val (a, b) = tileColors(game.saveKey.hashCode().toLong() and 0xFFFFFFFFL)
            BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b)))) {
                // Close to the card's shape: fill it. Otherwise (tall box art on a wide card, a wide icon on
                // a tall one) show the whole picture, over a dimmed enlargement of itself.
                val picture = bmp.asImageBitmap()
                val card = maxWidth / maxHeight
                val shape = bmp.width.toFloat() / bmp.height
                val fills = maxOf(card / shape, shape / card) < 1.25f
                // (Not for the small icons inside games: their lettering would show up huge behind them.)
                if (!fills && bmp.width > 320) Image(picture, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.35f)
                Image(picture, contentDescription = game.displayTitle, modifier = Modifier.fillMaxSize(),
                    contentScale = if (fills) ContentScale.Crop else ContentScale.Fit)
            }
        } else {
            val (a, b) = tileColors(game.saveKey.hashCode().toLong() and 0xFFFFFFFFL)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b))).drawBehind {
                // A disc peeking in from the corner.
                val c = Offset(size.width * 0.92f, size.height * 0.96f)
                val r = size.minDimension * 0.62f
                drawCircle(Color.White.copy(alpha = 0.10f), r, c)
                drawCircle(Color.White.copy(alpha = 0.14f), r * 0.72f, c, style = Stroke(r * 0.03f))
                drawCircle(b, r * 0.22f, c)
            }) {
                Text(
                    game.displayTitle,
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = titleSize.sp,
                    lineHeight = (titleSize + 3).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(12.dp),
                )
            }
        }
        // Not on box art or on small covers, where it would hide the picture.
        val badge = if (boxArt || titleSize < 12) "" else regionBadge(game.regionCode)
        if (badge.isNotEmpty()) {
            Text(
                badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/** Den colours for a game's tile, the same pair every time. */
private fun tileColors(seed: Long): Pair<Color, Color> {
    val tops = listOf(Den.PATCH, Den.CORAL, Den.PURPLE, Color(0xFF4C6FD8), Color(0xFFC08A2C), Color(0xFF8C5BC7), Color(0xFF3B8FC2))
    return lerp(tops[(seed % tops.size).toInt()], Den.SURFACE_2, 0.25f) to Den.SURFACE
}

/** Decodes a picture at roughly [maxPx] on its long side (covers can be huge camera photos). */
private fun loadScaled(context: Context, uri: Uri, maxPx: Int): Bitmap? = runCatching {
    val r = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
}.getOrNull()
