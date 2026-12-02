package com.overplayer.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF080B14)
private val Panel = Color(0xFF12182A)
private val Muted = Color(0xFF8D97B2)
private val Cyan = Color(0xFF13D9F2)
private val Violet = Color(0xFF9A42FF)
private enum class PlayerLook(val title: String) { CLASSIC("Classic"), GLASS("Glass"), VINYL("Vinyl"), SPECTRUM("Spectrum"), TYPOGRAPHY("Typography") }

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)
    private var tracks by mutableStateOf<List<AudioTrack>>(emptyList())
    private var selectedTab by mutableIntStateOf(0)
    private var permissionGranted by mutableStateOf(false)
    private var outputName by mutableStateOf("Phone speaker")
    private var bluetoothOutput by mutableStateOf(false)
    private lateinit var audioManager: AudioManager
    private val routeCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { refreshOutput() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { refreshOutput() }
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) refreshLibrary()
    }
    private val visualizerPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) PlaybackService.enableVisualizer()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        permissionGranted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) refreshLibrary() else permissionLauncher.launch(permission)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        refreshOutput()
        audioManager.registerAudioDeviceCallback(routeCallback, null)
        val token = SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({ mediaController = controllerFuture?.get() }, ContextCompat.getMainExecutor(this))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel, primary = Cyan, secondary = Violet, onBackground = Color.White, onSurface = Color.White)) {
                OverPlayerApp(tracks, mediaController, selectedTab, { selectedTab = it }, { refreshLibrary() }, permissionGranted,
                    { permissionLauncher.launch(permission) }, outputName, bluetoothOutput,
                    { if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) PlaybackService.enableVisualizer() else visualizerPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) })
            }
        }
    }

    private fun refreshOutput() {
        val manager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        bluetoothOutput = bt != null
        outputName = bt?.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Phone speaker"
    }

    private fun refreshLibrary() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) return
        tracks = AudioLibrary.load(this)
    }

    override fun onResume() { super.onResume(); refreshOutput(); if (permissionGranted) refreshLibrary() }
    override fun onDestroy() { if (::audioManager.isInitialized) audioManager.unregisterAudioDeviceCallback(routeCallback); controllerFuture?.let { MediaController.releaseFuture(it) }; super.onDestroy() }
}

@Composable
private fun OverPlayerApp(
    tracks: List<AudioTrack>, controller: MediaController?, selectedTab: Int, onTab: (Int) -> Unit,
    onRefresh: () -> Unit, permissionGranted: Boolean, onRequestPermission: () -> Unit,
    outputName: String, bluetoothOutput: Boolean, onRequestVisualizerPermission: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { PlayerDataStore(context) }
    val lyricsRepository = remember { LyricsRepository(context) }
    var favorites by remember { mutableStateOf(store.favorites()) }
    var history by remember { mutableStateOf(store.history()) }
    var playlists by remember { mutableStateOf(store.playlists()) }
    var query by remember { mutableStateOf("") }
    var showPlayer by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var showPlaylistEditor by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var activePlaylist by remember { mutableStateOf<String?>(null) }
    var look by remember { mutableStateOf(runCatching { PlayerLook.valueOf(store.getString("player_look", "CLASSIC")) }.getOrDefault(PlayerLook.CLASSIC)) }
    var carMode by remember { mutableStateOf(store.getBoolean("car_mode", false) || bluetoothOutput) }
    var preset by remember { mutableStateOf(store.getString("eq_preset", "Balanced")) }
    var bass by remember { mutableFloatStateOf(store.getString("bass", "50").toFloatOrNull() ?: 50f) }
    var advancedEq by remember { mutableStateOf(store.getString("advanced_eq_31", List(31) { "0" }.joinToString(",")).split(",").mapNotNull { it.toFloatOrNull() }.let { values -> if (values.size == 31) values else List(31) { 0f } }) }
    var advancedMode by remember { mutableStateOf(store.getBoolean("eq_advanced_mode_$outputName", false)) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    val currentId = controller?.currentMediaItem?.mediaId?.toLongOrNull()
    val currentTrack = tracks.firstOrNull { it.id == currentId }
    val title = controller?.mediaMetadata?.title?.toString() ?: "Choose a track"
    val artist = controller?.mediaMetadata?.artist?.toString() ?: "Your music, your space"

    LaunchedEffect(bluetoothOutput) {
        if (bluetoothOutput) {
            carMode = true
            store.putBoolean("car_mode", true)
        } else if (!store.getBoolean("car_mode", false)) {
            carMode = false
        }
    }
    LaunchedEffect(advancedEq, advancedMode) { if (advancedMode) PlaybackService.applyAdvancedEqualizer(advancedEq) }
    LaunchedEffect(outputName) {
        val devicePreset = store.getString("eq_profile_$outputName", store.getString("eq_preset", "Balanced"))
        val deviceBass = store.getString("eq_bass_$outputName", store.getString("bass", "50")).toFloatOrNull() ?: 50f
        val defaultCurve = List(31) { "0" }.joinToString(",")
        val deviceCurve = store.getString("eq_advanced_$outputName", store.getString("advanced_eq_31", defaultCurve))
            .split(",").mapNotNull { it.toFloatOrNull() }.let { if (it.size == 31) it else List(31) { 0f } }
        preset = devicePreset
        bass = deviceBass
        advancedEq = deviceCurve
        advancedMode = store.getBoolean("eq_advanced_mode_$outputName", false)
        if (!advancedMode) PlaybackService.applySoundPreset(devicePreset, deviceBass.toInt())
    }
    LaunchedEffect(currentId) {
        currentId?.let { store.addHistory(it); history = store.history() }
    }
    LaunchedEffect(controller) {
        while (true) {
            controller?.let {
                position = it.currentPosition.coerceAtLeast(0)
                duration = it.duration.takeIf { d -> d > 0 } ?: 0L
                isPlaying = it.isPlaying
                shuffle = it.shuffleModeEnabled
                repeatMode = it.repeatMode
            }
            delay(500)
        }
    }

    fun playList(items: List<AudioTrack>, start: Int = 0) {
        if (items.isEmpty()) return
        val c = controller ?: return
        val media = items.map { track ->
            MediaItem.Builder().setMediaId(track.id.toString()).setUri(track.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
                    .setAlbumTitle(track.album).setArtworkUri(android.net.Uri.parse("content://media/external/audio/albumart/${track.albumId}" )).build()).build()
        }
        c.setMediaItems(media, start, 0L); c.prepare(); c.play()
        showPlayer = true
    }

    if (showPlayer) {
        NowPlayingScreen(
            title = title, artist = artist, track = currentTrack, playing = isPlaying, look = look,
            favorite = currentId != null && favorites.contains(currentId), position = position, duration = duration,
            shuffle = shuffle, repeatMode = repeatMode, sleepMinutes = sleepMinutes,
            onBack = { showPlayer = false }, onLyrics = { showPlayer = false; onTab(5) }, onPlay = { if (isPlaying) controller?.pause() else controller?.play() },
            onNext = { controller?.seekToNextMediaItem() },
            onPrevious = { controller?.seekToPreviousMediaItem() },
            onSeek = { controller?.seekTo(it) },
            onFavorite = { id -> store.setFavorite(id, !favorites.contains(id)); favorites = store.favorites() },
            onShuffle = { controller?.shuffleModeEnabled = !shuffle },
            onRepeat = { controller?.repeatMode = when (repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } },
            onLook = { look = it; store.putString("player_look", it.name); if (it == PlayerLook.SPECTRUM) onRequestVisualizerPermission() },
            onSleep = { minutes -> sleepMinutes = minutes; if (minutes == 0) PlaybackService.cancelSleepTimer() else PlaybackService.startSleepTimer(minutes) },
            queueItems = (0 until (controller?.mediaItemCount ?: 0)).map { index -> controller?.getMediaItemAt(index)?.mediaMetadata?.let { (it.title?.toString() ?: "Unknown track") to (it.artist?.toString() ?: "Unknown artist") } ?: ("Unknown track" to "Unknown artist") },
            currentQueueIndex = controller?.currentMediaItemIndex ?: 0,
            onQueueSelect = { index -> controller?.seekToDefaultPosition(index); controller?.play() }
        )
        return
    }

    Scaffold(containerColor = Ink, bottomBar = {
        Column {
            if (controller?.currentMediaItem != null) MiniPlayer(title, artist, isPlaying, carMode, { showPlayer = true },
                { if (isPlaying) controller.pause() else controller.play() }, { controller.seekToNextMediaItem() })
            NavigationBar(containerColor = Color(0xFF0E1320), contentColor = Color.White) {
                val labels = listOf("Library", "Favorites", "Playlists", "History", "Sound", "Lyrics")
                val icons = listOf(Icons.Default.LibraryMusic, Icons.Default.Favorite, Icons.Default.QueueMusic, Icons.Default.History, Icons.Default.Equalizer, Icons.Default.MusicNote)
                labels.forEachIndexed { index, label -> NavigationBarItem(selected = selectedTab == index, onClick = { onTab(index) }, icon = { Icon(icons[index], null) }, label = { Text(label, fontSize = 10.sp) }) }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(Cyan, Color(0xFF315BFF), Violet))), contentAlignment = Alignment.Center) { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(29.dp)) }
                Spacer(Modifier.width(10.dp)); Column { Text("OverPlayer", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold); Text("PLAY • FEEL • ENJOY", color = Muted, fontSize = 9.sp, letterSpacing = 2.sp) }
                Spacer(Modifier.weight(1f)); IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh", tint = Cyan) }
            }
            Spacer(Modifier.height(18.dp))
            when (selectedTab) {
                0 -> {
                    Text("YOUR SOUNDTRACK", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("Your music.", fontSize = 29.sp, fontWeight = FontWeight.Bold)
                    Text("${tracks.size} songs on this device", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search songs or artists") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recently added", fontWeight = FontWeight.Bold, fontSize = 17.sp); Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showCreatePlaylist = true }) { Icon(Icons.Default.PlaylistAdd, null); Text("New playlist") }
                    }
                    if (!permissionGranted) EmptyState("Allow audio access", "OverPlayer needs permission to scan music stored on your device.", "Grant access", onRequestPermission)
                    else if (tracks.isEmpty()) EmptyState("No music found", "Add MP3, FLAC, WAV or other audio files, then refresh.", "Refresh", onRefresh)
                    else {
                        val filtered = tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
                        TrackList(filtered, favorites, { playList(filtered, it) }, { id -> store.setFavorite(id, !favorites.contains(id)); favorites = store.favorites() }, true)
                    }
                }
                1 -> { PageHeading("Your favorites", "Songs you marked with a heart") ; TrackList(tracks.filter { favorites.contains(it.id) }, favorites, { playList(tracks.filter { favorites.contains(it.id) }, it) }, { id -> store.setFavorite(id, false); favorites = store.favorites() }, false) }
                2 -> {
                    if (activePlaylist == null) {
                        PageHeading("Your playlists", "Create, edit and organize your collections")
                        Button(onClick = { showCreatePlaylist = true }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Icon(Icons.Default.Add, null); Text("Create playlist") }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                            items(playlists.keys.toList(), key = { it }) { name ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).clickable { activePlaylist = name }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.QueueMusic, null, tint = Cyan); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.Bold); Text("${playlists[name]?.size ?: 0} tracks • Tap to edit", color = Muted, fontSize = 11.sp) }
                                    IconButton(onClick = { val ordered = playlists[name].orEmpty().mapNotNull { id -> tracks.firstOrNull { it.id == id } }; playList(ordered) }) { Icon(Icons.Default.PlayArrow, "Play playlist", tint = Cyan) }
                                    IconButton(onClick = { store.deletePlaylist(name); playlists = store.playlists() }) { Icon(Icons.Default.DeleteOutline, "Delete playlist", tint = Muted) }
                                }
                            }
                        }
                    } else {
                        val name = activePlaylist!!
                        val ids = playlists[name].orEmpty()
                        Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = { activePlaylist = null }) { Icon(Icons.Default.ArrowBack, "Back") }; Column { Text(name, fontSize = 23.sp, fontWeight = FontWeight.Bold); Text("${ids.size} tracks", color = Muted, fontSize = 12.sp) } }
                        Button(onClick = { showPlaylistEditor = true }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Icon(Icons.Default.Add, null); Text("Add or remove tracks") }
                        val orderedTracks = ids.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
                        ReorderablePlaylist(
                            tracks = orderedTracks,
                            onPlay = { index -> playList(orderedTracks, index) },
                            onMove = { from, to -> store.reorderPlaylist(name, from, to); playlists = store.playlists() },
                            onRemove = { id -> store.removeTrackFromPlaylist(name, id); playlists = store.playlists() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                3 -> {
                    PageHeading("Listening stats", "Recently played and most played")
                    val counts = store.playCounts()
                    val topTracks = counts.entries.sortedByDescending { it.value }.mapNotNull { entry -> tracks.firstOrNull { it.id == entry.key } }
                    Text("MOST PLAYED", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    if (topTracks.isEmpty()) Text("Play some music to build your listening chart.", color = Muted, fontSize = 12.sp)
                    else TrackList(topTracks, favorites, { playList(topTracks, it) }, { id -> store.setFavorite(id, !favorites.contains(id)); favorites = store.favorites() }, false, Modifier.heightIn(max = 260.dp))
                    Spacer(Modifier.height(12.dp)); Text("RECENTLY PLAYED", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    val recent = history.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
                    TrackList(recent, favorites, { playList(recent, it) }, { id -> store.setFavorite(id, !favorites.contains(id)); favorites = store.favorites() }, false)
                }
                5 -> OverLyricsScreen(
                    trackId = currentId, title = title, artist = artist, album = currentTrack?.album,
                    duration = duration, position = position, repository = lyricsRepository, store = store
                )
                else -> SettingsScreen(
                    preset = preset, bass = bass, carMode = carMode, bluetoothOutput = bluetoothOutput, outputName = outputName,
                    onPreset = { preset = it; advancedMode = false; store.putBoolean("eq_advanced_mode_$outputName", false); store.putString("eq_preset", it); store.putString("eq_profile_$outputName", it); PlaybackService.applySoundPreset(it, bass.toInt()) },
                    onBass = { bass = it; store.putString("bass", it.toInt().toString()); store.putString("eq_bass_$outputName", it.toInt().toString()); if (advancedMode) PlaybackService.applyBassLevel(it.toInt()) else PlaybackService.applySoundPreset(preset, it.toInt()) },
                    onCarMode = { carMode = it; store.putBoolean("car_mode", it) },
                    onSleep = { sleepMinutes = it; if (it == 0) PlaybackService.cancelSleepTimer() else PlaybackService.startSleepTimer(it) },
                    advancedEq = advancedEq,
                    advancedMode = advancedMode,
                    onAdvancedMode = { enabled -> advancedMode = enabled; store.putBoolean("eq_advanced_mode_$outputName", enabled); if (enabled) PlaybackService.applyAdvancedEqualizer(advancedEq) else PlaybackService.applySoundPreset(preset, bass.toInt()) },
                    onAdvancedEq = { values -> advancedEq = values; advancedMode = true; store.putBoolean("eq_advanced_mode_$outputName", true); store.putString("advanced_eq_31", values.joinToString(",")); store.putString("eq_advanced_$outputName", values.joinToString(",")); PlaybackService.applyAdvancedEqualizer(values) }
                )
            }
        }
    }

    if (showCreatePlaylist) {
        AlertDialog(onDismissRequest = { showCreatePlaylist = false }, title = { Text("Create playlist") },
            text = { OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { val name = newPlaylistName.trim(); if (name.isNotEmpty()) { store.savePlaylist(name, emptyList()); playlists = store.playlists(); activePlaylist = name; newPlaylistName = ""; showCreatePlaylist = false } }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { showCreatePlaylist = false }) { Text("Cancel") } })
    }
    if (showPlaylistEditor && activePlaylist != null) {
        val name = activePlaylist!!
        AlertDialog(onDismissRequest = { showPlaylistEditor = false }, title = { Text("Edit $name") },
            text = { LazyColumn(Modifier.heightIn(max = 420.dp)) { items(tracks, key = { it.id }) { track ->
                val included = playlists[name].orEmpty().contains(track.id)
                Row(Modifier.fillMaxWidth().clickable { if (included) store.removeTrackFromPlaylist(name, track.id) else store.addTrackToPlaylist(name, track.id); playlists = store.playlists() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = included, onCheckedChange = { checked -> if (checked) store.addTrackToPlaylist(name, track.id) else store.removeTrackFromPlaylist(name, track.id); playlists = store.playlists() })
                    Column { Text(track.title, maxLines = 1); Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1) }
                }
            } } }, confirmButton = { TextButton(onClick = { showPlaylistEditor = false }) { Text("Done") } })
    }
}

@Composable
private fun YouTubeSearchScreen(store: PlayerDataStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf(store.getString("youtube_api_key", "")) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YouTubeVideo>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        PageHeading("YouTube", "Search videos and open them in the official YouTube app")
        OutlinedTextField(value = apiKey, onValueChange = { apiKey = it; store.putString("youtube_api_key", it) }, modifier = Modifier.fillMaxWidth(), label = { Text("YouTube Data API key") }, placeholder = { Text("Paste your API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search music or videos") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
        Button(onClick = {
            loading = true; error = ""; results = emptyList()
            scope.launch {
                try { results = YouTubeSearch.search(apiKey.trim(), query.trim()) }
                catch (e: Exception) { error = e.message ?: "Search failed" }
                finally { loading = false }
            }
        }, enabled = !loading && apiKey.isNotBlank() && query.isNotBlank(), modifier = Modifier.fillMaxWidth()) { if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Search, null); Spacer(Modifier.width(8.dp)); Text("Search YouTube") }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        Text("Selecting a result opens YouTube. API search does not provide an audio stream or background playback.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { video ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).clickable {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${video.id}"))
                    context.startActivity(intent)
                }.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (video.thumbnail.isNotBlank()) AsyncImage(model = video.thumbnail, contentDescription = null, modifier = Modifier.width(112.dp).height(64.dp).clip(RoundedCornerShape(9.dp)))
                    Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(video.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(video.channel, color = Muted, fontSize = 11.sp, maxLines = 1) }
                    Icon(Icons.Default.OpenInNew, null, tint = Cyan)
                }
            }
        }
    }
}

@Composable private fun PageHeading(title: String, subtitle: String) { Text(title, fontSize = 27.sp, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 13.sp); Spacer(Modifier.height(12.dp)) }

private fun eqFrequencyLabel(index: Int): String {
    val hz = (20.0 * Math.pow(1000.0, index / 30.0)).toInt()
    return if (hz >= 1000) "${hz / 1000}k" else hz.toString()
}

@Composable
private fun ReorderablePlaylist(tracks: List<AudioTrack>, onPlay: (Int) -> Unit, onMove: (Int, Int) -> Unit, onRemove: (Long) -> Unit, modifier: Modifier = Modifier) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var draggedId by remember { mutableStateOf<Long?>(null) }
    val latestTracks by rememberUpdatedState(tracks)
    LazyColumn(state = listState, modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(tracks, key = { it.id }) { track ->
            val index = tracks.indexOfFirst { it.id == track.id }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (draggedId == track.id) Color(0xFF24334A) else Panel)
                    .pointerInput(track.id) {
                        var accumulatedY = 0f
                        detectDragGesturesAfterLongPress(
                            onDragStart = { draggedId = track.id },
                            onDragEnd = { draggedId = null },
                            onDragCancel = { draggedId = null },
                            onDrag = { change, amount ->
                                change.consume()
                                accumulatedY += amount.y
                                val currentList = latestTracks
                                val currentIndex = currentList.indexOfFirst { it.id == draggedId }
                                val visible = listState.layoutInfo.visibleItemsInfo
                                val current = visible.firstOrNull { it.key == draggedId }
                                if (currentIndex >= 0 && current != null) {
                                    val center = current.offset + current.size / 2 + accumulatedY.toInt()
                                    val target = visible.firstOrNull { center >= it.offset && center <= it.offset + it.size && it.key != draggedId }
                                    val targetIndex = target?.let { info -> currentList.indexOfFirst { it.id == info.key } } ?: -1
                                    if (targetIndex >= 0 && targetIndex != currentIndex) { onMove(currentIndex, targetIndex); accumulatedY = 0f }
                                }
                            }
                        )
                    }.clickable { onPlay(index) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.DragHandle, "Hold and drag to reorder", tint = Cyan)
                Spacer(Modifier.width(8.dp))
                AsyncImage(model = "content://media/external/audio/albumart/${track.albumId}", contentDescription = "Album art", modifier = Modifier.size(44.dp).clip(RoundedCornerShape(9.dp)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) { Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1) }
                IconButton(onClick = { onRemove(track.id) }) { Icon(Icons.Default.RemoveCircleOutline, "Remove from playlist", tint = Muted) }
            }
        }
    }
}

@Composable private fun TrackList(tracks: List<AudioTrack>, favorites: Set<Long>, onPlay: (Int) -> Unit, onFavorite: (Long) -> Unit, showFavorite: Boolean, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
        items(tracks, key = { it.id }) { track ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Panel).clickable { onPlay(tracks.indexOf(track)) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = "content://media/external/audio/albumart/${track.albumId}", contentDescription = "Album art", modifier = Modifier.size(48.dp).clip(RoundedCornerShape(11.dp)))
                Spacer(Modifier.width(11.dp)); Column(Modifier.weight(1f)) { Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1) }
                if (showFavorite) IconButton(onClick = { onFavorite(track.id) }) { Icon(if (favorites.contains(track.id)) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = if (favorites.contains(track.id)) Color(0xFFFF5C8A) else Muted) }
                Icon(Icons.Default.PlayCircle, null, tint = Cyan, modifier = Modifier.size(27.dp))
            }
        }
    }
}

@Composable private fun MiniPlayer(title: String, artist: String, playing: Boolean, carMode: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = if (carMode) 10.dp else 7.dp).clip(RoundedCornerShape(16.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF20233C), Color(0xFF142C3B)))).clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = if (carMode) 13.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (carMode) Icons.Default.DirectionsCar else Icons.Default.GraphicEq, null, tint = Cyan, modifier = Modifier.size(25.dp)); Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 12.sp); Text(artist, color = Muted, fontSize = 10.sp, maxLines = 1) }
        IconButton(onClick = onPlay, modifier = Modifier.size(if (carMode) 54.dp else 42.dp)) { Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, null, tint = Cyan, modifier = Modifier.size(if (carMode) 44.dp else 30.dp)) }
        IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, null) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun NowPlayingScreen(
    title: String, artist: String, track: AudioTrack?, playing: Boolean, look: PlayerLook, favorite: Boolean,
    position: Long, duration: Long, shuffle: Boolean, repeatMode: Int, sleepMinutes: Int,
    onBack: () -> Unit, onLyrics: () -> Unit, onPlay: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit, onSeek: (Long) -> Unit,
    onFavorite: (Long) -> Unit, onShuffle: () -> Unit, onRepeat: () -> Unit, onLook: (PlayerLook) -> Unit, onSleep: (Int) -> Unit,
    queueItems: List<Pair<String, String>>, currentQueueIndex: Int, onQueueSelect: (Int) -> Unit
) {
    var sleepDialog by remember { mutableStateOf(false) }
    var showDesigns by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    val accent = when (look) { PlayerLook.CLASSIC -> Cyan; PlayerLook.GLASS -> Color(0xFFB6E9FF); PlayerLook.VINYL -> Color(0xFFFFC078); PlayerLook.SPECTRUM -> Color(0xFF8E9BFF); PlayerLook.TYPOGRAPHY -> Color(0xFFE9E5DA) }
    val bg = when (look) {
        PlayerLook.CLASSIC -> listOf(Color(0xFF15102D), Color(0xFF071B2B), Ink)
        PlayerLook.GLASS -> listOf(Color(0xFF183A52), Color(0xFF17213D), Color(0xFF080D19))
        PlayerLook.VINYL -> listOf(Color(0xFF292016), Color(0xFF14110F), Ink)
        PlayerLook.SPECTRUM -> listOf(Color(0xFF101A45), Color(0xFF17102F), Ink)
        PlayerLook.TYPOGRAPHY -> listOf(Color(0xFF292A2D), Color(0xFF17191D), Ink)
    }
    val glass = look == PlayerLook.GLASS
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(bg)).padding(horizontal = 20.dp, vertical = 8.dp)
            .pointerInput(showQueue) { detectVerticalDragGestures(onVerticalDrag = { _, amount -> dragTotal += amount }, onDragEnd = { if (dragTotal < -38f) showQueue = true else if (dragTotal > 38f) showQueue = false; dragTotal = 0f }) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Back", tint = Color.White, modifier = Modifier.size(32.dp)) }
            Spacer(Modifier.weight(1f)); Text("NOW PLAYING", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp); Spacer(Modifier.weight(1f))
            IconButton(onClick = { showDesigns = true }) { Icon(Icons.Default.Palette, "Change player design", tint = accent) }
            IconButton(onClick = onLyrics) { Icon(Icons.Default.MusicNote, "Lyrics", tint = Color.White) }
            IconButton(onClick = { sleepDialog = true }) { Icon(Icons.Default.Timer, "Sleep timer", tint = Color.White) }
        }
        Crossfade(targetState = look, label = "player-design-transition", modifier = Modifier.weight(1f)) { design ->
            Box(Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.Center) {
                when (design) {
                    PlayerLook.CLASSIC -> Box(Modifier.fillMaxWidth(.82f).aspectRatio(1f).clip(RoundedCornerShape(30.dp)).background(Brush.linearGradient(listOf(Color(0xFF32206B), Color(0xFF123D59)))), contentAlignment = Alignment.Center) { AlbumOrIcon(track, accent) }
                    PlayerLook.GLASS -> Box(Modifier.fillMaxWidth(.86f).aspectRatio(1f).clip(RoundedCornerShape(34.dp)).background(Brush.linearGradient(listOf(Color.White.copy(.22f), Color.White.copy(.055f)))).border(1.dp, Color.White.copy(.34f), RoundedCornerShape(34.dp)).padding(13.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(25.dp)).background(Brush.radialGradient(listOf(Color(0xFFB8E8FF).copy(.20f), Color(0xFF263D66).copy(.12f), Color.Transparent))), contentAlignment = Alignment.Center) { AlbumOrIcon(track, accent) }
                    }
                    PlayerLook.VINYL -> VinylArtwork(accent, track)
                    PlayerLook.SPECTRUM -> WaveArtwork(accent)
                    PlayerLook.TYPOGRAPHY -> Column(Modifier.fillMaxWidth(.88f).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(.055f)).border(1.dp, Color.White.copy(.12f), RoundedCornerShape(28.dp)).padding(22.dp), verticalArrangement = Arrangement.Center) {
                        Text("OVER / PLAYER", color = accent, fontSize = 11.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(22.dp)); Text(title.uppercase(), color = Color.White, fontSize = 31.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(9.dp)); Text(artist, color = Color.White.copy(.65f), fontSize = 15.sp)
                        Spacer(Modifier.height(28.dp)); Box(Modifier.fillMaxWidth().height(2.dp).background(accent.copy(.7f)))
                        Spacer(Modifier.height(10.dp)); Text("NOW • PLAYING", color = Color.White.copy(.45f), fontSize = 10.sp, letterSpacing = 3.sp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).then(if (glass) Modifier.background(Color.White.copy(.075f)).border(1.dp, Color.White.copy(.17f), RoundedCornerShape(20.dp)) else Modifier).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(artist, color = Muted, fontSize = 13.sp, maxLines = 1) }
            if (track != null) IconButton(onClick = { onFavorite(track.id) }) { Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite", tint = if (favorite) Color(0xFFFF5C8A) else accent) }
        }
        Slider(value = if (duration > 0) position.toFloat().coerceIn(0f, duration.toFloat()) else 0f, onValueChange = { onSeek(it.toLong()) }, valueRange = 0f..duration.coerceAtLeast(1).toFloat(), colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color.White.copy(.16f)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(formatTime(position), color = Muted, fontSize = 10.sp); Text(formatTime(duration), color = Muted, fontSize = 10.sp) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "Shuffle", tint = if (shuffle) accent else Muted) }
            IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp)) }
            IconButton(onClick = onPlay, modifier = Modifier.size(66.dp).clip(CircleShape).background(Brush.linearGradient(listOf(accent, accent.copy(.72f))))) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play pause", tint = Ink, modifier = Modifier.size(40.dp)) }
            IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp)) }
            IconButton(onClick = onRepeat) { Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", tint = if (repeatMode != Player.REPEAT_MODE_OFF) accent else Muted) }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(if (glass) .10f else .045f)).clickable { showQueue = true }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.QueueMusic, null, tint = accent); Spacer(Modifier.width(9.dp)); Column(Modifier.weight(1f)) { Text("PLAY QUEUE", fontSize = 10.sp, color = accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp); Text("${queueItems.size} tracks · Swipe up to open", color = Color.White.copy(.72f), fontSize = 11.sp) }; Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.White)
        }
        Spacer(Modifier.height(4.dp))
    }
    if (showDesigns) AlertDialog(onDismissRequest = { showDesigns = false }, title = { Text("Choose player design") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { PlayerLook.values().forEach { item ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(if (item == look) accent.copy(.16f) else Color.White.copy(.045f)).clickable { onLook(item); showDesigns = false }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(when (item) { PlayerLook.CLASSIC -> Brush.linearGradient(listOf(Cyan, Violet)); PlayerLook.GLASS -> Brush.linearGradient(listOf(Color(0xFFB8E8FF), Color(0xFF536D9C))); PlayerLook.VINYL -> Brush.linearGradient(listOf(Color(0xFFFFC078), Color.Black)); PlayerLook.SPECTRUM -> Brush.linearGradient(listOf(Color(0xFF8E9BFF), Violet)); PlayerLook.TYPOGRAPHY -> Brush.linearGradient(listOf(Color.LightGray, Color.DarkGray)) }))
                Spacer(Modifier.width(12.dp)); Text(item.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); if (item == look) Icon(Icons.Default.CheckCircle, null, tint = accent)
            }
        } }
    }, confirmButton = { TextButton(onClick = { showDesigns = false }) { Text("Done") } })
    if (showQueue) ModalBottomSheet(onDismissRequest = { showQueue = false }, containerColor = Color(0xFF151B2A), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 18.dp)) {
            Text("Up next", fontSize = 22.sp, fontWeight = FontWeight.Bold); Text("${queueItems.size} tracks in this session", color = Muted, fontSize = 12.sp); Spacer(Modifier.height(12.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(queueItems.size) { index -> val item = queueItems[index]
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if (index == currentQueueIndex) accent.copy(.14f) else Color.White.copy(.045f)).clickable { onQueueSelect(index); showQueue = false }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}", color = if (index == currentQueueIndex) accent else Muted, modifier = Modifier.width(28.dp)); Column(Modifier.weight(1f)) { Text(item.first, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (index == currentQueueIndex) FontWeight.Bold else FontWeight.Normal); Text(item.second, color = Muted, fontSize = 11.sp, maxLines = 1) }; if (index == currentQueueIndex) Icon(Icons.Default.Equalizer, null, tint = accent)
                    }
                }
            }
        }
    }
    if (sleepDialog) AlertDialog(onDismissRequest = { sleepDialog = false }, title = { Text("Sleep timer") }, text = { Column { Text("Pause playback after:"); listOf(0, 15, 30, 45, 60, 90).forEach { m -> TextButton(onClick = { onSleep(m); sleepDialog = false }) { Text(if (m == 0) "Off / Cancel timer" else "$m minutes") } } } }, confirmButton = { TextButton(onClick = { sleepDialog = false }) { Text("Close") } })
}

@Composable private fun AlbumOrIcon(track: AudioTrack?, accent: Color) { if (track != null) AsyncImage(model = "content://media/external/audio/albumart/${track.albumId}", contentDescription = "Album art", modifier = Modifier.fillMaxSize().padding(12.dp).clip(RoundedCornerShape(22.dp))) else Icon(Icons.Default.GraphicEq, null, tint = accent, modifier = Modifier.size(90.dp)) }

@Composable private fun VinylArtwork(accent: Color, track: AudioTrack?) {
    val transition = rememberInfiniteTransition(label = "vinyl"); val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart), label = "rotation")
    Box(Modifier.fillMaxWidth(.82f).aspectRatio(1f), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth(.94f).aspectRatio(1f).rotate(rotation).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF424242), Color(0xFF090909), Color(0xFF292929), Color(0xFF050505)))), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth(.40f).aspectRatio(1f).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) { if (track != null) AsyncImage(model = "content://media/external/audio/albumart/${track.albumId}", contentDescription = "Album", modifier = Modifier.fillMaxSize().padding(3.dp).clip(CircleShape)) else Box(Modifier.size(8.dp).clip(CircleShape).background(Color.Black)) } } }
}

@Composable
private fun WaveArtwork(accent: Color) {
    var levels by remember { mutableStateOf(PlaybackService.visualizerLevels().toList()) }
    LaunchedEffect(Unit) {
        while (true) {
            levels = PlaybackService.visualizerLevels().toList()
            delay(70)
        }
    }
    Row(Modifier.fillMaxWidth(.92f).height(210.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        levels.forEach { level ->
            Box(Modifier.padding(horizontal = 2.dp).width(7.dp).height((24f + level * 160f).dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Violet, accent, Color(0xFF245C91)))))
        }
    }
}

@Composable private fun SettingsScreen(preset: String, bass: Float, carMode: Boolean, bluetoothOutput: Boolean, outputName: String, onPreset: (String) -> Unit, onBass: (Float) -> Unit, onCarMode: (Boolean) -> Unit, onSleep: (Int) -> Unit, advancedEq: List<Float>, advancedMode: Boolean, onAdvancedMode: (Boolean) -> Unit, onAdvancedEq: (List<Float>) -> Unit) {
    var timer by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState())) {
        PageHeading("Sound & settings", "Audio tuning, Bluetooth and driving mode")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.BluetoothAudio, null, tint = Cyan); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(if (bluetoothOutput) outputName else "Phone speaker", fontWeight = FontWeight.Bold); Text(if (bluetoothOutput) "Bluetooth audio route detected" else "No Bluetooth audio route", color = Muted, fontSize = 11.sp) }; Icon(if (bluetoothOutput) Icons.Default.CheckCircle else Icons.Default.Info, null, tint = if (bluetoothOutput) Cyan else Muted) }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).clickable { onCarMode(!carMode) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.DirectionsCar, null, tint = Cyan); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text("Car mode", fontWeight = FontWeight.Bold); Text("Larger controls and driving profile", color = Muted, fontSize = 11.sp) }; Switch(checked = carMode, onCheckedChange = onCarMode) }
        Spacer(Modifier.height(18.dp)); Text("EQUALIZER PRESET", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        listOf("Balanced", "Bass Boost", "Vocal", "Classical", "Electronic").forEach { name -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(Panel).clickable { onPreset(name) }.padding(13.dp), verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f)); if (preset == name) Icon(Icons.Default.CheckCircle, null, tint = Cyan) } }
        Spacer(Modifier.height(14.dp)); Text("Bass boost", fontWeight = FontWeight.SemiBold); Slider(value = bass, onValueChange = onBass, valueRange = 0f..100f, colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan)); Text("${bass.toInt()}%", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("31-BAND EQUALIZER", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp); Text(if (advancedMode) "Advanced frequency control" else "Quick sound tuning", color = Muted, fontSize = 11.sp) }
            FilterChip(selected = !advancedMode, onClick = { onAdvancedMode(false) }, label = { Text("Simple") })
            Spacer(Modifier.width(6.dp))
            FilterChip(selected = advancedMode, onClick = { onAdvancedMode(true) }, label = { Text("31 bands") })
        }
        if (advancedMode) {
            Text("31 frequency controls • saved on this device", color = Muted, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("+12 dB", color = Muted, fontSize = 9.sp); Text("0 dB", color = Muted, fontSize = 9.sp); Text("−12 dB", color = Muted, fontSize = 9.sp) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(218.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                advancedEq.forEachIndexed { index, value ->
                    Column(Modifier.width(31.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(184.dp), contentAlignment = Alignment.Center) {
                            Slider(value = value, onValueChange = { v -> onAdvancedEq(advancedEq.toMutableList().also { it[index] = v }) }, valueRange = -12f..12f,
                                modifier = Modifier.requiredWidth(168.dp).requiredHeight(30.dp).rotate(-90f),
                                colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan, inactiveTrackColor = Color(0xFF344056)))
                        }
                        Text(eqFrequencyLabel(index), fontSize = 7.sp, color = Muted, maxLines = 1)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAdvancedEq(List(31) { 0f }) }) { Text("Reset") }
                OutlinedButton(onClick = { onAdvancedEq(List(31) { i -> when { i < 6 -> 3f; i in 12..18 -> -1f; i > 24 -> 2f; else -> 0f } }) }) { Text("Warm preset") }
            }
            Text("Note: the 31-point curve is mapped to the equalizer bands exposed by Android on this phone. The number of effective hardware bands varies by device.", color = Muted, fontSize = 10.sp)
        } else {
            Text("Choose a preset and adjust bass. Open 31 bands for detailed tuning.", color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(16.dp)); Text("SLEEP TIMER", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(0, 15, 30, 45, 60).forEach { m -> FilterChip(selected = timer == m, onClick = { timer = m; onSleep(m) }, label = { Text(if (m == 0) "Off" else "${m}m") }) } }
        Spacer(Modifier.height(18.dp)); Text("Bluetooth profiles", fontWeight = FontWeight.Bold); Text("Current output: $outputName. Audio preset selection is saved locally; automatic per-device profile switching and vehicle detection depend on Android routing information and may vary by phone manufacturer.", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp)); Text("Supported local formats depend on Android's media codecs. The app scans device audio and plays it with Media3.", color = Muted, fontSize = 11.sp)
    }
}

@Composable private fun EmptyState(title: String, description: String, action: String, onAction: () -> Unit) { Column(Modifier.fillMaxWidth().padding(top = 28.dp).clip(RoundedCornerShape(22.dp)).background(Panel).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.LibraryMusic, null, tint = Violet, modifier = Modifier.size(40.dp)); Spacer(Modifier.height(10.dp)); Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold); Text(description, color = Muted, fontSize = 12.sp); Spacer(Modifier.height(12.dp)); Button(onClick = onAction) { Text(action) } } }
private fun formatTime(ms: Long): String { val seconds = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(seconds / 60, seconds % 60) }
