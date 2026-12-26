package id.brekay.music

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale as scaleDrawing
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

val Accent = Color(0xFFFF8FCE)
val Neon = Brush.linearGradient(listOf(Violet, Pink))
val Black = Color(0xFF09080E)
val Surface = Color(0xFF231F2D)
val Grey = Color(0xFFBCB6C9)
val White = Color.White
val Bold = FontWeight.Bold
val Heavy = FontWeight.ExtraBold
val Typeface = FontFamily(
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_bold, Bold), Font(R.font.jakarta_extra, Heavy)
)
val inset = 20.dp

@Composable
fun Label(
    text: String, size: Int = 14, weight: FontWeight = FontWeight.Medium,
    color: Color = White, modifier: Modifier = Modifier, lines: Int = 1,
    spacing: Double = if (size >= 20) -size * .038 else if (size >= 14) -.22 else 0.0, center: Boolean = false
) {
    Text(text, modifier, color, size.sp, fontFamily = Typeface, fontWeight = weight,
        letterSpacing = spacing.sp, lineHeight = (size * 1.35).sp, maxLines = lines,
        textAlign = if (center) TextAlign.Center else TextAlign.Start, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Glyph(@DrawableRes icon: Int, description: String? = null, size: Int = 24, tint: Color = White) =
    Icon(painterResource(icon), description, Modifier.size(size.dp), tint)

@Composable
fun Action(@DrawableRes icon: Int, label: String, size: Int = 25, color: Color = White, click: () -> Unit) {
    GlowButton(Modifier.size(48.dp), click) { lit -> Glyph(icon, label, size, if (lit) White else color) }
}

@Composable
internal fun ModeAction(@DrawableRes icon: Int, label: String, size: Int, active: Boolean, click: () -> Unit) {
    val accent = LocalPlayerColors.current.accent
    GlowButton(Modifier.size(48.dp).semantics { selected = active }, click, active) { lit ->
        Glyph(icon, label, size, if (lit) White else if (active) accent else Grey)
        if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
            .size(4.dp).background(accent, CircleShape))
    }
}

@Composable
internal fun GlowButton(modifier: Modifier, click: () -> Unit, active: Boolean = false,
    content: @Composable BoxScope.(Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val held by interaction.collectIsPressedAsState()
    var tap by remember { mutableIntStateOf(0) }
    if (tap != 0) LaunchedEffect(tap) {
        kotlinx.coroutines.delay(160)
        tap = 0
    }
    val lit = held || tap != 0
    val accent = LocalPlayerColors.current.accent
    val glow = animateFloatAsState(if (lit) 1f else 0f, tween(if (lit) 55 else 230), label = "Sentuhan")
    Box(modifier.drawWithContent {
        if (glow.value == 0f) drawContent()
        else scaleDrawing(1f - .09f * glow.value) { this@drawWithContent.drawContent() }
    }.drawBehind {
        if (active) drawCircle(accent.copy(alpha = .17f))
        if (glow.value > 0f) {
            drawCircle(Brush.radialGradient(listOf(White.copy(.6f), accent.copy(.85f), accent.copy(.15f)),
                radius = size.minDimension / 2), alpha = glow.value)
        }
    }.tvFocus(round = true).clickable(interactionSource = interaction, indication = null, role = Role.Button) {
        tap++
        click()
    }, contentAlignment = Alignment.Center) { content(lit) }
}

@DrawableRes
fun artwork(name: String) = when (name) {
    "indie" -> R.drawable.indie
    "pulang" -> R.drawable.pulang
    "riuh" -> R.drawable.riuh
    "larut" -> R.drawable.larut
    "fokus" -> R.drawable.fokus
    "pop" -> R.drawable.pop
    "nostalgia" -> R.drawable.nostalgia
    "dance" -> R.drawable.dance
    "sunyi" -> R.drawable.sunyi
    else -> R.drawable.jazz
}

private val seriesCovers = mapOf(
    "daily1" to ("indie" to Color(0xFFFF9D69)),
    "daily2" to ("pop" to Color(0xFFFF75AF)),
    "daily3" to ("larut" to Color(0xFFB28BFF)),
    "daily4" to ("riuh" to Color(0xFFFF654C)),
    "daily5" to ("dance" to Color(0xFF6FE3FF)),
    "daily6" to ("fokus" to Color(0xFF72EBC8)),
    "jawa" to ("pop" to Color(0xFFFF993D)),
    "viral" to ("sunyi" to Color(0xFFFF369A)),
    "mega" to ("jazz" to Color(0xFFAC47FF)),
    "hotID" to ("pulang" to Color(0xFFFF493D))
)

@Composable
fun Cover(key: String, modifier: Modifier) {
    val design = seriesCovers[key]
    if (design != null) {
        val (image, tint) = design
        BoxWithConstraints(modifier.background(Black)) {
            AsyncImage(artwork(image), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.linearGradient(
                0f to Black.copy(.30f), .44f to tint.copy(.05f), 1f to tint.copy(.80f))))
            if (key.startsWith("daily")) {
                val number = (maxWidth.value * .42f).toInt().coerceIn(10, 104)
                Box(Modifier.matchParentSize().ribbon(tint, .65f))
                Label("0${key.last()}", number, Heavy, tint, Modifier.align(Alignment.TopEnd)
                    .padding(end = maxWidth * .065f), spacing = -number * .092)
            } else {
                androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                    for (i in 1..4) drawCircle(tint.copy(.8f), radius = size.width * (.18f + i * .058f),
                        center = androidx.compose.ui.geometry.Offset(size.width * .92f, size.height * .17f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(size.width * .017f))
                }
            }
        }
    } else if (key.startsWith("https://")) {
        AsyncImage(thumbnail(key), null, modifier.background(MixGradient), contentScale = ContentScale.Crop)
    } else {
        AsyncImage(artwork(key), null, modifier.background(MixGradient), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Pill(text: String, active: Boolean, onClick: () -> Unit) {
    val fill by androidx.compose.animation.animateColorAsState(
        if (active) Accent else Surface, label = "Pilihan")
    Box(Modifier.clip(CircleShape).background(fill)
        .border(1.dp, if (active) Color.Transparent else White.copy(.09f), CircleShape)
        .semantics { selected = active }
        .tvFocus(true).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Label(text, 13, if (active) Heavy else Bold, if (active) Black else White)
    }
}

@Composable
fun PrimaryButton(label: String, icon: Int = R.drawable.ic_play_arrow, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(Neon).tvFocus(true).clickable(onClick = onClick)
        .padding(start = 13.dp, end = 21.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, size = 24, tint = Black)
        Spacer(Modifier.width(4.dp))
        Label(label, 14, Heavy, Black)
    }
}

@Composable
fun Heading(title: String, more: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = inset, end = 12.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(title, 22, Heavy, modifier = Modifier.weight(1f))
        if (more != null) Action(R.drawable.ic_chevron_right, "Lihat semua $title", 25, Grey, more)
    }
}

@Composable
fun PageTitle(title: String, back: (() -> Unit)? = null, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = if (back == null) inset else 6.dp, end = 8.dp)
        .heightIn(min = 66.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) Action(R.drawable.ic_arrow_back, "Kembali", click = back)
        Label(title, if (back == null) 28 else 22, Heavy, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
fun EmptyState(icon: Int, title: String, body: String, button: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(Surface), Alignment.Center) {
            Glyph(icon, size = 36, tint = Accent)
        }
        Spacer(Modifier.height(18.dp))
        Label(title, 20, Heavy, lines = 2, center = true)
        Spacer(Modifier.height(8.dp))
        Label(body, 14, color = Grey, lines = 4, center = true)
        Spacer(Modifier.height(20.dp))
        button()
    }
}

@Composable
fun SongTitle(song: Song, modifier: Modifier, highlighted: Boolean = false, large: Boolean = false,
    onArtist: ((Song) -> Unit)? = null) {
    Column(modifier) {
        Label(song.title, if (large) 25 else 15, Bold, if (highlighted) Accent else White)
        if (onArtist != null) ArtistLink(song, if (large) 16 else 13, onArtist)
        else {
            Spacer(Modifier.height(3.dp))
            Label(song.artist.artistName(), if (large) 16 else 13, color = Grey)
        }
    }
}

@Composable
fun LikeAction(song: Song, library: Library, accent: Color = Accent) {
    val liked = library.liked(song)
    val scale by androidx.compose.animation.core.animateFloatAsState(if (liked) 1.12f else 1f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = .4f), label = "Favorit")
    Box(Modifier.scale(scale)) {
        Action(if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
            if (liked) "Hapus dari favorit" else "Sukai ${song.title}", 24, if (liked) accent else Grey) {
            library.toggle(song)
        }
    }
}

@Composable
fun SongRow(song: Song, highlighted: Boolean, play: () -> Unit, trailing: @Composable () -> Unit) {
    if (LocalTv.current) {
        // Keep play, like and options as neighboring focus targets on a D-pad.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).tvFocus().clickable(onClick = play).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SongCover(song, Modifier.size(49.dp).clip(RoundedCornerShape(8.dp)))
                Spacer(Modifier.width(14.dp))
                SongTitle(song, Modifier.weight(1f), highlighted)
            }
            trailing()
        }
        return
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = play)
        .padding(start = inset, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SongCover(song, Modifier.size(51.dp).clip(RoundedCornerShape(7.dp)))
        Spacer(Modifier.width(13.dp))
        SongTitle(song, Modifier.weight(1f), highlighted)
        trailing()
    }
}

@Composable
fun MixTile(mix: Mix, modifier: Modifier, click: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(11.dp)).tvFocus().clickable(onClick = click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(11.dp))) {
            Cover(mix.art, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(.18f), .36f to Color.Transparent, 1f to Color.Black.copy(.86f))))
            Box(Modifier.padding(11.dp)) { Glyph(R.drawable.mark, size = 20) }
            Label(mix.name, 20, Heavy, modifier = Modifier.align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 11.dp), lines = 2)
        }
        if (mix.category.isNotEmpty()) {
            Label(mix.category, 13, Bold, modifier = Modifier.padding(top = 8.dp), lines = 2)
        }
        Label(mix.artists, 12, color = Grey, lines = 2, modifier = Modifier.padding(top = if (mix.category.isEmpty()) 8.dp else 3.dp))
    }
}

// Cache the branded ribbon at the actual tile size. No animation or work during scroll.
internal fun Modifier.ribbon(tint: Color, opacity: Float) = drawWithCache {
    val w = size.width
    val h = size.height
    val curves = List(12) { i ->
        val t = i / 11f
        Path().apply {
            moveTo(-.05f * w, h * (.58f + .20f * t))
            cubicTo(w * .22f, h * (.38f + .55f * t), w * .65f, h * (1.24f - .46f * t),
                w * 1.05f, h * (.34f + .28f * t))
        }
    }
    val line = Stroke(width = .7f * density)
    val ink = Brush.horizontalGradient(listOf(tint, White.copy(.26f), tint))
    onDrawBehind { curves.forEach { drawPath(it, ink, opacity, line) } }
}

@Composable
internal fun BoxScope.HeroArt(key: String) {
    val shade = Color(0xFF201336)
    Box(Modifier.matchParentSize().background(shade)) {
        Cover(key, Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.83f))
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to shade, .17f to shade, .47f to Color(0xC02D1343), .86f to Color.Transparent)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            .27f to Color.Transparent, 1f to Color(0x910E051A))))
        Box(Modifier.matchParentSize().ribbon(Pink, .25f))
    }
}

@Composable
internal fun HeroBadge() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_equalizer, size = 17, tint = Accent)
        Spacer(Modifier.width(6.dp))
        Label("PILIHAN BREKAY", 10, Heavy, Accent, spacing = 1.65)
    }
}

@Composable
fun Hero(mix: Mix, detail: () -> Unit, play: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = inset).clip(shape)
        .border(1.dp, White.copy(.14f), shape).tvFocus().clickable(onClick = detail)) {
        HeroArt(mix.art)
        Column(Modifier.padding(horizontal = 21.dp, vertical = 21.dp)) {
            HeroBadge()
            Spacer(Modifier.height(13.dp))
            Label(mix.name, if (mix.name.length > 11) 32 else 36, Heavy, lines = 2, spacing = -1.45)
            Label(mix.artists, 13, Bold, White.copy(.87f), lines = 2,
                modifier = Modifier.fillMaxWidth(.78f).padding(top = 4.dp))
            Spacer(Modifier.height(25.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Putar", onClick = play)
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(CircleShape).background(Color.Black.copy(.58f))
                    .padding(start = 12.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Label("${mix.songs.size} lagu", 12, Bold)
                    Glyph(R.drawable.ic_chevron_right, size = 17)
                }
            }
        }
    }
}
