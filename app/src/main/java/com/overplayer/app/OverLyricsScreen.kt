package com.overplayer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LyricsBg = Color(0xFF080B14)
private val LyricsPanel = Color(0xFF12182A)
private val LyricsMuted = Color(0xFF8D97B2)
private val LyricsYellow = Color(0xFFFFD54A)

@Composable
fun OverLyricsScreen(
    trackId: Long?, title: String, artist: String, album: String?, duration: Long, position: Long,
    repository: LyricsRepository, store: PlayerDataStore
) {
    val scope = rememberCoroutineScope()
    var lyrics by remember(trackId) { mutableStateOf<LyricsResult?>(null) }
    var loading by remember(trackId) { mutableStateOf(false) }
    var error by remember(trackId) { mutableStateOf<String?>(null) }
    var karaoke by remember { mutableStateOf(store.getBoolean("lyrics_karaoke", true)) }
    var showTranslation by remember { mutableStateOf(false) }
    var translation by remember(trackId) { mutableStateOf(trackId?.let { store.getString("lyrics_translation_$it", "") } ?: "") }
    var editTranslation by remember { mutableStateOf(false) }
    var translationDraft by remember(translation) { mutableStateOf(translation) }
    val cacheKey = remember(trackId, title, artist) { "${trackId ?: 0}_${title.trim().lowercase()}_${artist.trim().lowercase()}" }
    val listState = rememberLazyListState()

    LaunchedEffect(trackId, title, artist, duration) {
        lyrics = repository.cached(cacheKey)
        if (trackId != null && title != "Choose a track") {
            loading = true
            error = null
            val fetched = repository.find(title, artist, album, duration, cacheKey)
            if (fetched != null) lyrics = fetched
            else if (lyrics == null) error = "متنی برای این آهنگ پیدا نشد. می‌توانی بعداً دوباره جست‌وجو کنی."
            loading = false
        } else {
            lyrics = null
            loading = false
        }
    }

    val lines = lyrics?.lines.orEmpty()
    val activeLine = lines.indexOfLast { it.startMs != null && it.startMs <= position }.coerceAtLeast(0)
    LaunchedEffect(activeLine, karaoke) {
        if (lines.isNotEmpty() && activeLine in lines.indices) {
            runCatching { listState.animateScrollToItem((activeLine - 2).coerceAtLeast(0)) }
        }
    }

    Column(Modifier.fillMaxSize().background(LyricsBg).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("OVERLYRICS", color = Color(0xFF13D9F2), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("$title", fontSize = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(artist, color = LyricsMuted, fontSize = 13.sp, maxLines = 1)
            }
            IconButton(onClick = {
                scope.launch {
                    loading = true; error = null
                    val result = repository.find(title, artist, album, duration, cacheKey, forceRefresh = true)
                    if (result != null) lyrics = result else error = "جست‌وجوی آنلاین نتیجه‌ای نداشت."
                    loading = false
                }
            }) { Icon(Icons.Default.Refresh, "Refresh lyrics", tint = Color(0xFF13D9F2)) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().background(LyricsPanel, RoundedCornerShape(14.dp)).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !karaoke, onClick = { karaoke = false; store.putBoolean("lyrics_karaoke", false) }, label = { Text("متن کامل") })
            Spacer(Modifier.width(6.dp))
            FilterChip(selected = karaoke, onClick = { karaoke = true; store.putBoolean("lyrics_karaoke", true) }, label = { Text("کارائوکه") })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showTranslation = !showTranslation }) { Icon(Icons.Default.Translate, null); Text(if (showTranslation) "ترجمه روشن" else "ترجمه") }
        }
        Spacer(Modifier.height(8.dp))
        when {
            loading && lyrics == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFF13D9F2)); Text("  در حال پیدا کردن متن آهنگ…", color = LyricsMuted) }
            lyrics == null -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.MusicNote, null, tint = Color(0xFF13D9F2), modifier = Modifier.size(48.dp))
                    Text("برای نمایش متن، یک آهنگ پخش کن", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(error ?: "متن آهنگ به‌صورت آنلاین جست‌وجو می‌شود.", color = LyricsMuted, textAlign = TextAlign.Center, fontSize = 12.sp)
                }
            }
            else -> {
                val result = lyrics!!
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (result.hasWordSync) "هماهنگ‌سازی کلمه‌ای دقیق" else if (result.hasTimedLyrics) "هماهنگ‌سازی کلمه‌ای تخمینی" else "متن بدون زمان‌بندی", color = if (result.hasWordSync) LyricsYellow else LyricsMuted, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    if (loading) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color(0xFF13D9F2))
                    Text("ذخیره‌شده برای آفلاین", color = LyricsMuted, fontSize = 10.sp)
                }
                if (showTranslation) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (translation.isBlank()) "ترجمه‌ای ثبت نشده" else "ترجمه شخصی شما ذخیره شده", color = LyricsMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { translationDraft = translation; editTranslation = true }) { Text("افزودن / ویرایش ترجمه") }
                    }
                    if (translation.isNotBlank()) Text(translation, color = Color(0xFFB7C4DF), fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (karaoke && result.hasTimedLyrics) {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 24.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        itemsIndexed(lines) { index, line ->
                            val active = index == activeLine
                            val text = if (active) buildWordHighlightedLine(line, position) else buildAnnotatedString { append(line.text) }
                            Text(text = text, color = if (active) Color.White else LyricsMuted.copy(alpha = .65f), fontSize = if (active) 25.sp else 18.sp,
                                lineHeight = if (active) 36.sp else 27.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
                        }
                    }
                } else {
                    val fullText = result.plainLyrics ?: lines.joinToString("\n") { it.text }
                    Text(fullText, color = Color.White, fontSize = 17.sp, lineHeight = 29.sp, modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp).background(LyricsPanel, RoundedCornerShape(18.dp)).padding(18.dp))
                }
            }
        }
    }

    if (editTranslation) AlertDialog(
        onDismissRequest = { editTranslation = false },
        title = { Text("ترجمه آهنگ") },
        text = { OutlinedTextField(value = translationDraft, onValueChange = { translationDraft = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), placeholder = { Text("ترجمه را اینجا وارد کن…") }) },
        confirmButton = { TextButton(onClick = { translation = translationDraft; trackId?.let { store.putString("lyrics_translation_$it", translationDraft) }; editTranslation = false }) { Text("ذخیره") } },
        dismissButton = { TextButton(onClick = { editTranslation = false }) { Text("لغو") } }
    )
}

private fun buildWordHighlightedLine(line: LyricLine, positionMs: Long) = buildAnnotatedString {
    val rawWords = Regex("\\S+\\s*").findAll(line.text).map { it.value }.toList()
    if (rawWords.isEmpty()) { append(line.text); return@buildAnnotatedString }
    val exactWords = line.words
    if (exactWords.isNotEmpty()) {
        var cursor = 0
        exactWords.forEach { word ->
            val end = (cursor + word.text.length).coerceAtMost(line.text.length)
            val shown = if (cursor < line.text.length) line.text.substring(cursor, end) else word.text
            val startIndex = length
            append(shown)
            if (positionMs >= word.startMs && positionMs < word.endMs) addStyle(SpanStyle(color = LyricsYellow), startIndex, length)
            cursor = end
        }
        if (cursor < line.text.length) append(line.text.substring(cursor))
    } else {
        val start = line.startMs ?: 0L
        val end = line.endMs?.takeIf { it > start } ?: (start + 3500L)
        val totalWeight = rawWords.sumOf { it.trim().length.coerceAtLeast(1) }.coerceAtLeast(1)
        var elapsedWeight = 0
        rawWords.forEach { word ->
            val weight = word.trim().length.coerceAtLeast(1)
            val wordStart = start + ((end - start) * elapsedWeight / totalWeight)
            elapsedWeight += weight
            val wordEnd = start + ((end - start) * elapsedWeight / totalWeight)
            val startIndex = length
            append(word)
            if (positionMs in wordStart until wordEnd) addStyle(SpanStyle(color = LyricsYellow), startIndex, length)
        }
    }
}
