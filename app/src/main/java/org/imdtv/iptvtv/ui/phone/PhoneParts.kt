package org.imdtv.iptvtv.ui.phone

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.player.PlayerManager
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.vod.VodItem

/** The page behind every phone screen: the theme's own colours, or its darker page where they are too light for white text. */
@Composable
internal fun Modifier.phoneBackground(): Modifier {
    val c = LocalTheme.current.colors
    val dark = c.bg.all { it.luminance() < .2f }
    return background(if (dark && c.bg.size > 1) Brush.verticalGradient(c.bg.reversed()) else SolidColor(c.vodBg))
}

internal val CARD = RoundedCornerShape(16.dp)
internal val EDGE = 16.dp

/** What rows and cards are drawn on: a light veil, so every theme's page shows through. */
internal val VEIL = Color(0x14FFFFFF)

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tap(onLong: (() -> Unit)? = null, label: String? = null, onClick: () -> Unit): Modifier =
    if (onLong == null) clickable(onClickLabel = label, onClick = onClick) else combinedClickable(onClickLabel = label, onLongClick = onLong, onClick = onClick)

@Composable
internal fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = Color.White) =
    Image(painterResource(icon), null, colorFilter = ColorFilter.tint(tint), modifier = modifier.size(size))

/** A round button big enough for a thumb (48 dp), [name] read out by TalkBack. */
@Composable
internal fun IconTap(@DrawableRes icon: Int, name: String, modifier: Modifier = Modifier, size: Dp = 24.dp, target: Dp = 48.dp, tint: Color = Color.White, fill: Color = Color.Transparent, onClick: () -> Unit) =
    Box(modifier.size(target).clip(CircleShape).background(fill).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = bare(name) }, contentAlignment = Alignment.Center) { Glyph(icon, size = size, tint = tint) }

/** The TV's words carry their sign in the text ("▶  Play"); next to an icon it would show twice. */
internal fun bare(text: String) = text.trimStart { !it.isLetterOrDigit() }.ifEmpty { text }

@Composable
internal fun Chip(text: String, selected: Boolean = false, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (selected) c.accent else Color(0x1FFFFFFF)).clickable(role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected }.padding(horizontal = 15.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val fg = if (selected && c.accent.luminance() > .3f) Color.Black else Color.White
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (icon != null) Modifier.weight(1f, fill = false) else Modifier) // only those with an arrow ever have to give way
        if (icon != null) Glyph(icon, size = 18.dp, tint = fg)
    }
}

@Composable
internal fun BigButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    val fg = when { !enabled -> Color(0x80FFFFFF); primary && c.accent.luminance() > .3f -> Color.Black; else -> Color.White }
    Row(modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(if (primary && enabled) c.accent else Color(0x24FFFFFF)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, size = 20.dp, tint = fg)
        Text(if (icon != null) bare(text) else text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = fg, textAlign = TextAlign.Center)
    }
}

/** A page's top line: Back (when it has somewhere to go back to), its title, and buttons on the right. */
@Composable
internal fun PageBar(title: String, onBack: (() -> Unit)? = null, big: Boolean = onBack == null, actions: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) EDGE else 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconTap(R.drawable.ic_ph_back, stringResource(R.string.phone_back), onClick = onBack)
        Text(title, fontSize = if (big) 28.sp else 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = if (big) 0.dp else 6.dp))
        actions()
    }

@Composable
internal fun Head(text: String, modifier: Modifier = Modifier) =
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = modifier.padding(start = EDGE, end = EDGE, top = 18.dp, bottom = 10.dp))

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = LocalTheme.current.colors.muted, modifier = modifier.padding(horizontal = EDGE, vertical = 10.dp))

/** A text box with its label over it; [secret] gets Show / Hide. */
@Composable
internal fun Entry(label: String, value: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false, last: Boolean = false, hint: String = "", /** The keyboard's ✓; null = it only goes away. */ onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val c = LocalTheme.current.colors
    Column(modifier) {
        if (label.isNotEmpty()) Text(label, fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(bottom = 5.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFFFFF)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                BasicTextField(value, onChange, singleLine = true, cursorBrush = SolidColor(c.accent), textStyle = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 16.sp)),
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false, imeAction = if (last) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onDone?.invoke() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = label.ifEmpty { hint } }.padding(horizontal = 14.dp, vertical = 14.dp))
                if (value.isEmpty() && hint.isNotEmpty()) Text(hint, fontSize = 16.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp))
            }
            if (secret) Text(stringResource(if (shown) R.string.set_b_hide else R.string.set_b_show), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.accent, modifier = Modifier.clickable { shown = !shown }.padding(14.dp))
        }
    }
}

/** The search box of a list. */
@Composable
internal fun SearchBox(value: String, hint: String, modifier: Modifier = Modifier, field: Modifier = Modifier, onSpeak: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val c = LocalTheme.current.colors
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0x1FFFFFFF)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_tab_search, size = 20.dp, tint = c.muted)
        Box(Modifier.weight(1f)) {
            BasicTextField(value, onChange, singleLine = true, cursorBrush = SolidColor(c.accent), textStyle = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 16.sp)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = field.fillMaxWidth().semantics { contentDescription = hint }.padding(horizontal = 12.dp, vertical = 13.dp))
            if (value.isEmpty()) Text(hint, fontSize = 16.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 13.dp))
        }
        if (value.isNotEmpty()) IconTap(R.drawable.ic_ph_close, stringResource(R.string.phone_clear), size = 20.dp) { onChange("") }
        if (onSpeak != null) IconTap(R.drawable.ic_mic, stringResource(R.string.voice_search), size = 22.dp) { focus.clearFocus(); onSpeak() }
    }
}

/** A panel that comes up from the bottom; a tap above it (or Back) closes it. */
@Composable
internal fun Sheet(title: String, onDismiss: () -> Unit, /** Near the top instead, for one with a text box: the keyboard covers the bottom. */ high: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val c = LocalTheme.current.colors
    BoxWithConstraints(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss), contentAlignment = if (high) Alignment.TopCenter else Alignment.BottomCenter) {
        val shape = if (high) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        Column((if (high) Modifier.padding(start = 12.dp, end = 12.dp, top = maxHeight * .12f) else Modifier).widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxHeight * .82f).clip(shape).background(Color(0xFF101A1D)).border(1.dp, c.accent.copy(alpha = .5f), shape)
            .clickable(remember { MutableInteractionSource() }, null) { }.then(if (high) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)).padding(top = 10.dp, bottom = 12.dp)) {
            if (!high) Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
            content()
        }
    }
}

/** A list to pick one from; a long one can be searched. */
@Composable
internal fun PickSheet(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) = Sheet(title, onDismiss) {
    var find by remember { mutableStateOf("") }
    val shown = remember(options, find) { options.withIndex().filter { find.isBlank() || it.value.contains(find.trim(), ignoreCase = true) } }
    if (options.size > 14) SearchBox(find, stringResource(R.string.live_tab_search), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) { find = it }
    val list = androidx.compose.foundation.lazy.rememberLazyListState((selected - 2).coerceAtLeast(0))
    LazyColumn(Modifier.weight(1f, fill = false), list) {
        itemsIndexed(shown) { _, o -> SheetRow(o.value, selected = o.index == selected) { onPick(o.index) } }
    }
}

@Composable
internal fun SheetRow(text: String, selected: Boolean = false, note: String? = null, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { this.selected = selected }.heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) Glyph(icon, size = 22.dp, tint = c.accent)
        Column(Modifier.weight(1f)) {
            Text(if (icon != null) bare(text) else text, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) c.accent else Color.White)
            if (note != null) Text(note, fontSize = 13.sp, color = c.muted)
        }
        if (selected) Text("✓", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.accent)
    }
}

@Composable
internal fun Progress(value: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x40FFFFFF))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).background(LocalTheme.current.colors.accent))
}

/** A film's or series' poster, [width] wide (null: as wide as its place), with its name under it. */
@Composable
internal fun PosterCard(item: VodItem, width: Dp?, progress: Float? = null, onClick: () -> Unit) = Column((if (width == null) Modifier.fillMaxWidth() else Modifier.width(width)).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
    val c = LocalTheme.current.colors
    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3).clip(RoundedCornerShape(12.dp)).background(c.vodCard)) {
        Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(8.dp), textAlign = TextAlign.Center)
        if (item.poster != null) AsyncImage(item.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (progress != null) Progress(progress, Modifier.align(Alignment.BottomCenter).padding(6.dp))
    }
    Text(item.name, fontSize = 13.sp, lineHeight = 16.sp, color = Color.White, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
}

/** The stream playing now, without any controls. The one player moves to whichever of these is on screen. */
@Composable
internal fun Video(player: PlayerManager, modifier: Modifier, mode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT) = AndroidView(
    factory = { ctx -> PlayerView(ctx).also { it.useController = false; it.setShutterBackgroundColor(android.graphics.Color.TRANSPARENT); player.attach(it) } },
    update = { it.resizeMode = mode },
    onRelease = { player.detach(it) }, modifier = modifier)

/** A page made for a TV, whole, on a phone held sideways: drawn on its own 960 × 540 canvas, clear of the camera hole. */
@Composable
internal fun TvCanvas(content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().phoneBackground().windowInsetsPadding(WindowInsets.safeDrawing)) {
    val d = LocalDensity.current
    val fit = minOf(maxWidth.value / 960f, maxHeight.value / 540f) * d.density
    CompositionLocalProvider(LocalDensity provides Density(fit, 1f)) { Box(Modifier.fillMaxSize()) { content() } }
}

@Composable
internal fun Scrolling(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = content)
