package com.reelcap.app.ui.templates

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CaptionTemplate
import com.reelcap.app.data.TemplateCategory
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.EmptyState
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCChip
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.projects.SearchField
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.ui.update.liveText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TemplatesViewModel @Inject constructor(val renderer: CaptionRenderer, private val settingsRepo: SettingsRepository) : ViewModel() {
    val settings = settingsRepo.settings

    /** New videos start with this caption style from now on. */
    fun makeDefault(id: String) {
        viewModelScope.launch { settingsRepo.setDefaultTemplate(id) }
        com.reelcap.app.analytics.Analytics.event("default_style", id)
    }
}

private val Side = 18.dp

/** Every caption style, playing. A tap opens one up close; from there it starts a video or becomes the usual style. */
@Composable
fun TemplatesScreen() {
    val vm: TemplatesViewModel = hiltViewModel()
    val pick = LocalPickVideo.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<TemplateCategory?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<CaptionTemplate?>(null) }

    // Templates can arrive over the air: re-read the list when they do.
    val live = com.reelcap.app.update.Live.config.collectAsStateWithLifecycle().value
    val own = remember(settings.defaultTemplateId, live) { Templates.byId(settings.defaultTemplateId) ?: Templates.all.first() }
    val list = Templates.all.filter { category == null || it.category == category }
        .filter { query.isBlank() || it.name.contains(query.trim(), true) || it.description.contains(query.trim(), true) }
    val front = category == null && query.isBlank()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LargeHeader(liveText("templates.title", "Templates")) {
            HeaderIconButton(if (searching) Lucide.X else Lucide.Search, if (searching) "Close search" else "Search", {
                searching = !searching
                if (!searching) query = ""
            })
        }
        AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            SearchField(query, { query = it }, "Search templates")
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = Side, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { RCChip("All", category == null, { category = null }) }
            items(TemplateCategory.entries) { c -> RCChip(c.label, category == c, { category = c }) }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = Side, end = Side, bottom = NavBarClearance),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState(Lucide.LayoutTemplate, "No templates found", "Try another search or category.") }
            if (front) item(key = "own", span = { GridItemSpan(maxLineSpan) }) { OwnStyle(own, vm.renderer, { preview = own }) { pick(own.id) } }
            val rest = if (front) list.filter { it.id != own.id } else list
            itemsIndexed(rest, key = { _, t -> t.id }) { i, t ->
                Column(Modifier.staggeredAppear(i, t.id).pressScale(scaleTo = 0.975f) { preview = t }) {
                    TemplatePreview(t, vm.renderer, height = 236.dp, shape = SmoothCorners(22.dp), person = personFor(t))
                    VSpacer(9.dp)
                    Text(t.name, style = RCType.BodyRow.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                    Text(if (t.id == own.id) "Your style" else t.category.label, style = RCType.Meta, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }

    preview?.let { t ->
        RCBottomSheet(onDismiss = { preview = null }) {
            Column(Modifier.padding(horizontal = 22.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                VSpacer(4.dp)
                TemplatePreview(t, vm.renderer, height = 320.dp, modifier = Modifier.width(206.dp), shape = SmoothCorners(26.dp), person = personFor(t))
                VSpacer(18.dp)
                Text(t.name, style = RCType.OnboardTitle.copy(fontSize = 25.sp, lineHeight = 29.sp), textAlign = TextAlign.Center)
                VSpacer(4.dp)
                Text(t.description, style = RCType.Body.copy(fontSize = 15.sp), textAlign = TextAlign.Center)
                VSpacer(14.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(t.style.font.label, if (t.style.wordsPerLine == 1) "1 word at a time" else "${t.style.wordsPerLine} words at a time", t.style.position.label).forEach { fact ->
                        Text(fact, style = RCType.Meta.copy(fontWeight = FontWeight.Medium), color = RC.TextPrimary, maxLines = 1, modifier = Modifier.clip(RCShapes.Pill).background(RC.SurfaceRaised).padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                }
                VSpacer(20.dp)
                PrimaryButton("Make a video with it", onClick = { preview = null; pick(t.id) }, icon = Lucide.Plus)
                VSpacer(8.dp)
                if (t.id == own.id) Text("New videos already start with this style.", style = RCType.Meta, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
                else PrimaryButton("Use it for all new videos", onClick = { vm.makeDefault(t.id); preview = null }, kind = ButtonKind.Surface)
                VSpacer(6.dp)
            }
        }
    }
}

/** The style new videos start with, up front with a way to start one. */
@Composable
private fun OwnStyle(t: CaptionTemplate, renderer: CaptionRenderer, onOpen: () -> Unit, onUse: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressScale(scaleTo = 0.985f, onClick = onOpen).clip(SmoothCorners(26.dp)).background(RC.Surface).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TemplatePreview(t, renderer, height = 178.dp, modifier = Modifier.width(124.dp), shape = SmoothCorners(18.dp), person = personFor(t))
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text("Your style", style = RCType.Meta)
            Text(t.name, style = RCType.SubTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            VSpacer(3.dp)
            Text(t.description, style = RCType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
            VSpacer(14.dp)
            Row(
                Modifier.pressScale(scaleTo = 0.96f, onClick = onUse).clip(RCShapes.Pill).background(RC.Accent).padding(start = 13.dp, end = 17.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LIcon(Lucide.Plus, null, tint = Color.White, size = 16.dp, strokeWidth = 2.6f)
                Text("New video", style = RCType.Button.copy(fontSize = 14.5.sp), color = Color.White, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** Pick a caption style by how it looks, not by its name. */
@Composable
fun TemplateSheet(title: String, selectedId: String, onSelect: (CaptionTemplate) -> Unit, onDismiss: () -> Unit) {
    val vm: TemplatesViewModel = hiltViewModel()
    val all = Templates.all
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        initialFirstVisibleItemIndex = (all.indexOfFirst { it.id == selectedId } / 3 * 3).coerceAtLeast(0),
    )
    RCBottomSheet(onDismiss = onDismiss) {
        Text(
            title, style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 14.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = state,
            modifier = Modifier.fillMaxWidth().height(500.dp),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(all.size, key = { all[it].id }) { i ->
                val t = all[i]
                val on = t.id == selectedId
                Column(
                    Modifier.semantics { selected = on }.pressScale(scaleTo = 0.96f) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shape = SmoothCorners(16.dp)
                    Box(if (on) Modifier.border(2.5.dp, RC.Accent, SmoothCorners(20.dp)).padding(4.dp) else Modifier) {
                        TemplatePreview(t, vm.renderer, height = if (on) 142.dp else 150.dp, shape = shape)
                    }
                    VSpacer(6.dp)
                    Text(
                        t.name, style = RCType.Meta.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                        color = if (on) RC.TextPrimary else RC.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val previewPeople = listOf(
    com.reelcap.app.R.drawable.man_a, com.reelcap.app.R.drawable.man_b, com.reelcap.app.R.drawable.man_c,
    com.reelcap.app.R.drawable.man_d, com.reelcap.app.R.drawable.man_f, com.reelcap.app.R.drawable.man_e,
)

private fun personFor(t: CaptionTemplate): Int = previewPeople[Templates.all.indexOfFirst { it.id == t.id }.coerceAtLeast(0) % previewPeople.size]

/** Live looping preview drawn with the real caption renderer. [person] picks the photo and shows it from its top, with no edge line. */
@Composable
fun TemplatePreview(template: CaptionTemplate, renderer: CaptionRenderer, height: Dp, modifier: Modifier = Modifier, style: CaptionStyle = template.style, shape: androidx.compose.ui.graphics.Shape = RCShapes.BigCard, person: Int? = null) {
    val timeline = remember(template.id, style.uppercase, style.wordsPerLine) {
        CaptionTimeline.sample(
            template.sample, wordMs = 360, keyIndex = template.sample.split(" ").size / 2,
            uppercase = style.uppercase, wordsPerLine = style.wordsPerLine,
        )
    }
    // Hold the last caption briefly instead of fading to an empty card between loops.
    val lastEnd = timeline.groups.lastOrNull()?.endMs ?: 1L
    // Read only while drawing, so a page of previews redraws without rebuilding its layout every frame.
    val clock = rememberLoopClock(lastEnd + 900)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(RC.VideoBg)
            .then(if (person == null) Modifier.border(1.dp, RC.Border, shape) else Modifier),
    ) {
        val man = person ?: remember(template.id) { personFor(template) }
        coil.compose.AsyncImage(
            man, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            // Captions at the top need the person lower down.
            alignment = androidx.compose.ui.BiasAlignment(0f, if (person != null || style.basePlace.y < 0.4f) -1f else -0.75f),
        )
        Canvas(Modifier.fillMaxSize()) {
            // A light shade under the words keeps every style readable on the photo.
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), startY = size.height * 0.45f))
            val t = clock.value.coerceAtMost(lastEnd - 1)
            drawIntoCanvas { canvas -> renderer.draw(canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), t, timeline, style) }
        }
    }
}
