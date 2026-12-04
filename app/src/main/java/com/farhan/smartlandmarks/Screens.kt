package com.farhan.smartlandmarks

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.farhan.smartlandmarks.data.local.LandmarkEntity
import com.farhan.smartlandmarks.data.remote.RetrofitClient
import com.farhan.smartlandmarks.data.repository.LandmarkRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------- helpers ----------

fun Throwable.friendly(): String = when (this) {
    is HttpException -> when (code()) {
        403 -> "Invalid or expired API key (403)."
        404 -> "Not found (404)."
        else -> "Server error (${code()})."
    }
    is IOException -> "No internet connection."
    else -> message ?: "Something went wrong."
}

object LocationHelper {
    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun current(ctx: Context, callback: (Location?) -> Unit) {
        LocationServices.getFusedLocationProviderClient(ctx)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { callback(it) }
            .addOnFailureListener { callback(null) }
    }
}

class Notifier(private val state: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(msg: String, action: String? = null, onAction: (() -> Unit)? = null) {
        scope.launch {
            val r = state.showSnackbar(msg, actionLabel = action, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

// ---------- root: bottom navigation with 4 tabs ----------

@Composable
fun AppRoot(repo: LandmarkRepository) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val n = remember { Notifier(snackbar, scope) }
    var tab by rememberSaveable { mutableIntStateOf(1) }

    // show a message whenever a visit finishes, on any tab
    val visits by repo.visits.collectAsState(initial = emptyList())
    val seen = remember { mutableMapOf<Long, String>() }
    LaunchedEffect(visits) {
        for (v in visits) {
            val old = seen[v.localId]
            if (old != null && old != v.status) {
                if (v.status == "DONE") n.show("Visited ${v.landmarkTitle}. Distance: %.1f m".format(v.distance ?: 0.0))
                else if (v.status == "FAILED") n.show("Visit to ${v.landmarkTitle} failed: ${v.message ?: "unknown error"}")
            }
            seen[v.localId] = v.status
        }
    }

    val tabs = listOf(
        "Map" to Icons.Default.Place,
        "Landmarks" to Icons.Default.Menu,
        "Activity" to Icons.Default.DateRange,
        "Add/View" to Icons.Default.Add
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> MapScreen(repo)
                1 -> LandmarksScreen(repo, n)
                2 -> ActivityScreen(repo)
                else -> AddScreen(repo, n)
            }
        }
    }
}

// ---------- tab 2: landmarks list ----------

@Composable
fun LandmarksScreen(repo: LandmarkRepository, n: Notifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by repo.landmarks.collectAsState(initial = emptyList())
    var sortDesc by remember { mutableStateOf(true) }
    var minText by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<LandmarkEntity?>(null) }

    fun doVisit(lm: LandmarkEntity) {
        LocationHelper.current(ctx) { loc ->
            if (loc == null) {
                n.show("Couldn't get your location. Turn on GPS and try again.")
            } else {
                scope.launch {
                    repo.queueVisit(lm, loc.latitude, loc.longitude)
                    n.show("Visit to ${lm.title} sent. Result will appear shortly.")
                }
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let { doVisit(it) }
        else n.show("Location permission is needed to visit a landmark.")
    }

    fun visit(lm: LandmarkEntity) {
        if (LocationHelper.hasPermission(ctx)) doVisit(lm)
        else {
            pending = lm
            permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun refresh() {
        scope.launch {
            repo.refresh().onFailure {
                n.show(if (it is IOException) "Offline: showing saved data" else it.friendly())
            }
        }
    }

    fun delete(lm: LandmarkEntity) {
        scope.launch {
            repo.deleteLandmark(lm.id)
                .onSuccess {
                    n.show("${lm.title} deleted", "Undo") {
                        scope.launch { repo.restoreLandmark(lm.id) }
                    }
                }
                .onFailure { n.show(it.friendly()) }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val min = minText.toDoubleOrNull()
    val list = all
        .filter { min == null || it.score >= min }
        .let { if (sortDesc) it.sortedByDescending { l -> l.score } else it.sortedBy { l -> l.score } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = { sortDesc = !sortDesc }) {
                Text(if (sortDesc) "Score: High-Low" else "Score: Low-High")
            }
            OutlinedTextField(
                value = minText,
                onValueChange = { minText = it },
                label = { Text("Min score") },
                singleLine = true,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Button(onClick = { refresh() }) { Text("Refresh") }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(list, key = { it.id }) { lm ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(8.dp)) {
                        AsyncImage(
                            model = RetrofitClient.imageUrl(lm.image),
                            contentDescription = lm.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(90.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(lm.title, fontWeight = FontWeight.Bold)
                            Text("Score: %.1f".format(lm.score))
                            Text("Visits: ${lm.visitCount}")
                            Row {
                                Button(onClick = { visit(lm) }) { Text("Visit") }
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { delete(lm) }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- tab 1: map ----------

private fun dot(color: Int, size: Int): Drawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    setStroke(4, android.graphics.Color.WHITE)
    setSize(size, size)
}

@Composable
fun MapScreen(repo: LandmarkRepository) {
    val ctx = LocalContext.current
    val list by repo.landmarks.collectAsState(initial = emptyList())

    val mapView = remember {
        val app = ctx.applicationContext
        Configuration.getInstance().apply {
            load(app, app.getSharedPreferences("osm", Context.MODE_PRIVATE))
            userAgentValue = app.packageName
            osmdroidBasePath = File(app.cacheDir, "osm")
            osmdroidTileCache = File(app.cacheDir, "osm/tiles")
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(7.0)
            controller.setCenter(GeoPoint(23.685, 90.356)) // centred on Bangladesh
        }
    }

    val lifecycle = (ctx as ComponentActivity).lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        mapView.onResume()
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = Modifier.fillMaxSize(),
        update = { map ->
            map.overlays.clear()
            // rank-based colour: red = low score, green = high score
            val sorted = list.map { it.score }.sorted()
            val size = (28 * ctx.resources.displayMetrics.density).toInt()
            list.forEach { lm ->
                val rank = sorted.indexOfFirst { it == lm.score }
                val t = if (sorted.size > 1) rank.toFloat() / (sorted.size - 1) else 0.5f
                val color = android.graphics.Color.HSVToColor(floatArrayOf(t * 120f, 1f, 0.9f))
                map.overlays.add(Marker(map).apply {
                    position = GeoPoint(lm.lat, lm.lon)
                    title = lm.title
                    snippet = "Score: %.1f\nVisits: %d".format(lm.score, lm.visitCount)
                    icon = dot(color, size)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                })
            }
            map.invalidate()
        }
    )
}

// ---------- tab 3: activity (visit history) ----------

@Composable
fun ActivityScreen(repo: LandmarkRepository) {
    val visits by repo.visits.collectAsState(initial = emptyList())
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()) }

    if (visits.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No visits yet") }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(visits, key = { it.localId }) { v ->
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(v.landmarkTitle, fontWeight = FontWeight.Bold)
                    Text(fmt.format(Date(v.createdAt)))
                    Text(
                        when (v.status) {
                            "DONE" -> "Distance: %.1f m".format(v.distance ?: 0.0)
                            "FAILED" -> "Failed: ${v.message ?: "unknown error"}"
                            "PENDING" -> "Processing on server..."
                            else -> "Queued: will be sent when online"
                        }
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

// ---------- tab 4: add landmark ----------

private suspend fun prepareImage(ctx: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
    // shrink to <= 1280 px and save as JPEG so it stays under the 2 MB limit
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: return@withContext null
    val f = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.jpg")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    f
}

@Composable
fun AddScreen(repo: LandmarkRepository, n: Notifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf("") }
    var lon by remember { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun fillGps() {
        LocationHelper.current(ctx) { loc ->
            if (loc != null) {
                lat = loc.latitude.toString()
                lon = loc.longitude.toString()
            } else {
                n.show("Couldn't get location. Enter it manually.")
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) fillGps() else n.show("Location permission denied. Enter coordinates manually.")
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) imageUri = uri
    }

    fun requestGps() {
        if (LocationHelper.hasPermission(ctx)) fillGps()
        else permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    LaunchedEffect(Unit) { requestGps() } // auto-fetch GPS for the new entry

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(title, { title = it }, label = { Text("Title") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(lat, { lat = it }, label = { Text("Latitude") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(lon, { lon = it }, label = { Text("Longitude") },
            singleLine = true, modifier = Modifier.fillMaxWidth())

        Button(onClick = { requestGps() }, modifier = Modifier.fillMaxWidth()) {
            Text("Use my GPS location")
        }
        Button(
            onClick = {
                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Choose image") }

        if (imageUri != null) {
            AsyncImage(
                model = imageUri,
                contentDescription = "Selected image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp))
            )
        }

        Button(
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val la = lat.toDoubleOrNull()
                val lo = lon.toDoubleOrNull()
                if (title.isBlank() || la == null || lo == null) {
                    n.show("Please enter a title and valid latitude/longitude.")
                } else {
                    busy = true
                    scope.launch {
                        val file = imageUri?.let { prepareImage(ctx, it) }
                        repo.createLandmark(title.trim(), la, lo, file)
                            .onSuccess {
                                n.show("Landmark added")
                                title = ""
                                imageUri = null
                            }
                            .onFailure { n.show(it.friendly()) }
                        busy = false
                    }
                }
            }
        ) { Text("Add landmark") }
    }
}