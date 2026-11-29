package com.github.IAP2Loc

import com.fua.iap2loc.R

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.bluetooth.BluetoothDevice
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF203342)
private val Muted = Color(0xFF718797)
private val Blue = Color(0xFF1677FF)
private val Glass = Color(0xEAF4FAFC)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugLog.add("应用启动 · Android ${Build.VERSION.SDK_INT}")
        window.statusBarColor = android.graphics.Color.rgb(231, 241, 247)
        window.navigationBarColor = android.graphics.Color.rgb(236, 246, 250)
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        setContent { JingweiApp() }
    }
}

@Composable
private fun JingweiApp() {
    val context = LocalContext.current
    val map = remember(context) { MapSurface(context) }
    MaterialTheme(colorScheme = lightColorScheme(primary = Blue, onPrimary = Color.White, surface = Glass, onSurface = Ink, background = Color.Transparent)) {
        LocationScreen(map)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocationScreen(mapView: MapSurface) {
    val context = LocalContext.current
    val controller = remember { BluetoothController(context) }
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("jingwei", 0) }
    var center by remember { mutableStateOf(GeoPoint(31.230416, 121.473701)) }
    var target by remember { mutableStateOf(center) }
    var recenterKey by remember { mutableIntStateOf(0) }
    val favorites = remember { mutableStateListOf<Favorite>().apply { addAll(LocationData.readFavorites(context)) } }
    val savedRoutes = remember { mutableStateListOf<SavedRoute>().apply { addAll(LocationData.readRoutes(context)) } }
    val routePoints = remember { mutableStateListOf<GeoPoint>() }
    var status by remember { mutableStateOf("未连接 iPhone") }
    var isConnecting by remember { mutableStateOf(false) }
    var bluetoothConnected by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var isRouteMode by remember { mutableStateOf(false) }
    var isRouteDrawing by remember { mutableStateOf(false) }
    var isRouteRunning by remember { mutableStateOf(false) }
    var showRouteDialog by remember { mutableStateOf(false) }
    var routeSpeedInput by remember { mutableStateOf("5.0") }
    var routeNameInput by remember { mutableStateOf("") }
    var routePanelTab by remember { mutableIntStateOf(0) }
    var routeError by remember { mutableStateOf("") }
    var routeJob by remember { mutableStateOf<Job?>(null) }
    var paired by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var showDevices by remember { mutableStateOf(false) }
    var showFavorites by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var debugLines by remember { mutableStateOf(emptyList<String>()) }
    var favoriteName by remember { mutableStateOf("") }
    var showFavoriteName by remember { mutableStateOf(false) }
    var showCoordinates by remember { mutableStateOf(false) }
    var latitudeInput by remember { mutableStateOf("") }
    var longitudeInput by remember { mutableStateOf("") }
    var coordinateError by remember { mutableStateOf("") }
    val phoneLocation = remember { PhoneLocation(context) }
    var isLocating by remember { mutableStateOf(false) }
    var locationJob by remember { mutableStateOf<Job?>(null) }
    val identityDir = remember { java.io.File(context.filesDir, "identity") }
    var pk8Name by remember { mutableStateOf(if (java.io.File(identityDir, "identity.pk8").exists()) "identity.pk8" else "") }
    var p7bName by remember { mutableStateOf(if (java.io.File(identityDir, "certificate.p7b").exists()) "certificate.p7b" else "") }
    var toast by remember { mutableStateOf("") }
    var bluetoothGranted by remember { mutableStateOf(Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) }
    DisposableEffect(context) {
        val lifecycle = (context as ComponentActivity).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                locationJob?.cancel()
                routeJob?.cancel()
                controller.pauseSending()
                isRouteRunning = false
                isSending = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            locationJob?.cancel()
            routeJob?.cancel()
            controller.close()
        }
    }
    fun locatePhone() {
        if (isLocating) return
        DebugLog.add("请求手机定位")
        isLocating = true
        locationJob = scope.launch {
            try {
                val location = phoneLocation.current()
                DebugLog.add("手机定位成功 · 精度约 ${location.accuracy.toInt().coerceAtLeast(1)} 米")
                val point = GeoPoint(location.latitude, location.longitude)
                target = point
                center = point
                controller.setTarget(point)
                mapView.showPhoneLocation(location.latitude, location.longitude, location.accuracy)
                toast = "已定位到手机当前位置（精度约 ${location.accuracy.toInt().coerceAtLeast(1)} 米）"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DebugLog.add("手机定位失败：${error.message ?: error.javaClass.simpleName}")
                toast = error.message ?: "手机定位失败，请检查定位权限和系统定位服务"
            } finally {
                isLocating = false
            }
        }
    }
    val locationPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        DebugLog.add("定位权限结果：${result.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" }}")
        if (result.values.any { it }) locatePhone()
        else toast = "未授予手机定位权限，可在系统设置中允许后重试"
    }
    fun requestPhoneLocation() {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) locatePhone()
        else {
            DebugLog.add("请求精确/大致定位权限")
            locationPermissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    LaunchedEffect(Unit) { requestPhoneLocation() }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        bluetoothGranted = result.values.all { it }
        if (bluetoothGranted) {
            paired = runCatching { controller.pairedDevices() }.getOrDefault(emptyList())
            showDevices = true
        } else toast = "需要蓝牙连接权限才能读取已配对设备"
    }
    fun openDevicePicker() {
        if (Build.VERSION.SDK_INT >= 31 && !bluetoothGranted) {
            permissionRequest.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        } else {
            paired = runCatching { controller.pairedDevices() }.getOrDefault(emptyList())
            showDevices = true
        }
    }
    fun setRouteDrawing(enabled: Boolean, clear: Boolean = false) {
        isRouteDrawing = enabled
        if (clear) routePoints.clear()
        mapView.setRouteDrawing(enabled, clear)
    }
    fun openRoutePanel() {
        routeError = ""
        routePanelTab = 0
        if (routeNameInput.isBlank()) routeNameInput = "路线 ${savedRoutes.size + 1}"
        showRouteDialog = true
    }
    fun loadSavedRoute(route: SavedRoute) {
        routePoints.clear()
        routePoints.addAll(route.points)
        routeNameInput = route.name
        routeSpeedInput = route.speedMetersPerSecond.format(1)
        routeError = ""
        routePanelTab = 0
        isRouteMode = true
        setRouteDrawing(false)
        mapView.setRoutePoints(route.points)
        mapView.fitRoute()
        showRouteDialog = false
        toast = "已载入路线：${route.name}，点击发送位置开始模拟"
    }
    fun startRouteSimulation(speedMetersPerSecond: Double) {
        if (!bluetoothConnected) {
            routeError = "请先连接 iPhone"
            return
        }
        val points = routePoints.toList()
        val totalDistance = RouteGeometry.distanceMeters(points)
        if (points.size < 2 || totalDistance <= 0.0) {
            routeError = "请至少选择两个不同的路线点"
            return
        }
        routeJob?.cancel()
        val start = points.first()
        target = start
        controller.setTarget(start)
        mapView.setTarget(start)
        mapView.fitRoute()
        if (!isSending) controller.startSending(start)
        isSending = true
        isRouteRunning = true
        showRouteDialog = false
        routeJob = scope.launch {
            var distanceTravelled = 0.0
            var previousTime = SystemClock.elapsedRealtimeNanos()
            try {
                while (distanceTravelled < totalDistance) {
                    delay(250)
                    val now = SystemClock.elapsedRealtimeNanos()
                    distanceTravelled += speedMetersPerSecond * ((now - previousTime) / 1_000_000_000.0)
                    previousTime = now
                    val point = RouteGeometry.pointAtDistance(points, distanceTravelled)
                    target = point
                    controller.setTarget(point)
                    mapView.setTarget(point)
                }
                val end = points.last()
                target = end
                controller.setTarget(end)
                mapView.setTarget(end)
                controller.pauseSending()
                isSending = false
                isRouteRunning = false
                routeJob = null
                toast = "路线模拟完成"
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }
    }

    val identityPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val name = if (prefs.getString("identity_pick", "pk8") == "pk8") "identity.pk8" else "certificate.p7b"
            LocationData.copyPrivateFile(context, uri, name)
            name
        }.onSuccess { name ->
            if (name.endsWith("pk8")) pk8Name = name else p7bName = name
            toast = if (java.io.File(identityDir, "identity.pk8").exists() && java.io.File(identityDir, "certificate.p7b").exists()) {
                runCatching { MfiIdentity.load(identityDir).verifyKeyMatchesCertificate() }
                    .fold({ "MFi 私钥与证书匹配，已保存在 App 私有目录" }, { "文件已导入，但身份校验失败：${it.message}" })
            } else "$name 已安全保存；请再导入配套文件"
        }.onFailure { toast = "文件导入失败：${it.message}" }
    }

    SideEffect {
        mapView.pointListener = { lat, lon ->
            val point = GeoPoint(lat, lon)
            target = point
            controller.setTarget(point)
        }
        mapView.routePointListener = { lat, lon -> routePoints.add(GeoPoint(lat, lon)) }
        mapView.stateListener = { message ->
            if (message.contains("失败") || message.contains("暂不可用")) toast = message
        }
        mapView.setTarget(target)
        mapView.setRouteDrawing(isRouteDrawing)
    }

    LaunchedEffect(routePoints.toList()) { mapView.setRoutePoints(routePoints.toList()) }

    LaunchedEffect(recenterKey, center) { if (recenterKey > 0) mapView.moveTo(center) }

    NativeMapChrome(
        modifier = Modifier.fillMaxSize(), map = mapView,
        top = {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { openDevicePicker() }, modifier = Modifier.size(44.dp)) {
                    if (isConnecting) CircularProgressIndicator(Modifier.size(20.dp), color = Blue, strokeWidth = 2.dp)
                    else Icon(painterResource(R.drawable.ic_bluetooth), "连接 iPhone", Modifier.size(20.dp), tint = Ink)
                }
                IconButton(onClick = {
                    DebugLog.add("打开调试日志")
                    debugLines = DebugLog.snapshot()
                    showLogs = true
                }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.BugReport, "调试日志", Modifier.size(20.dp), tint = Ink)
                }
                IconButton(onClick = { showSettings = true }, modifier = Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_settings), "设置与身份", Modifier.size(20.dp), tint = Ink)
                }
            }
        },
        tools = {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                IconButton(
                    onClick = {
                        if (isRouteDrawing) {
                            setRouteDrawing(false)
                            if (routePoints.size >= 2) {
                                openRoutePanel()
                                mapView.fitRoute()
                            } else toast = "请至少选择两个路线点"
                        } else if (routePoints.size >= 2) {
                            openRoutePanel()
                        } else if (savedRoutes.isNotEmpty()) {
                            routeError = ""
                            routePanelTab = 1
                            showRouteDialog = true
                        } else {
                            setRouteDrawing(true, clear = true)
                            toast = "点击地图添加路线点，再点路线图标完成"
                        }
                    },
                    modifier = Modifier.size(44.dp),
                    enabled = !isRouteRunning
                ) {
                    Icon(Icons.Default.Route, if (isRouteDrawing) "完成路线" else "绘制路线", Modifier.size(21.dp), tint = if (isRouteDrawing || routePoints.size >= 2) Blue else Ink)
                }
                IconButton(onClick = { showFavorites = true }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.BookmarkBorder, "收藏地点", Modifier.size(21.dp), tint = Ink)
                }
                IconButton(onClick = { requestPhoneLocation() }, modifier = Modifier.size(44.dp), enabled = !isLocating) {
                    if (isLocating) CircularProgressIndicator(Modifier.size(20.dp), color = Blue, strokeWidth = 2.dp)
                    else Icon(Icons.Default.MyLocation, "定位到手机当前位置", Modifier.size(21.dp), tint = Blue)
                }
            }
        },
        bottom = {
            LocationPanel(
                target = target, connected = bluetoothConnected, connectionStatus = status,
                isSending = isSending,
                isRouteMode = isRouteMode,
                isRouteDrawing = isRouteDrawing, isRouteRunning = isRouteRunning, routePointCount = routePoints.size,
                routeSummary = if (routePoints.size >= 2) {
                    "${routeNameInput.ifBlank { "当前路线" }} · ${routePoints.size} 点 · ${RouteGeometry.distanceMeters(routePoints).formatDistance()}"
                } else "选择或绘制路线",
                onFavorite = { showFavoriteName = true },
                onModeChange = { routeMode ->
                    if (!isSending) {
                        isRouteMode = routeMode
                        if (routeMode && routePoints.size < 2) {
                            setRouteDrawing(true, clear = true)
                            toast = "点击地图添加路线点，完成后点击右侧路线图标"
                        } else if (!routeMode && isRouteDrawing) {
                            setRouteDrawing(false)
                        }
                    }
                },
                onRouteManagement = {
                    if (isRouteDrawing) setRouteDrawing(false)
                    routeError = ""
                    routePanelTab = if (routePoints.size >= 2) 0 else 1
                    if (routePanelTab == 0 && routeNameInput.isBlank()) routeNameInput = "路线 ${savedRoutes.size + 1}"
                    showRouteDialog = true
                },
                onSend = {
                    if (isSending) {
                        routeJob?.cancel()
                        routeJob = null
                        isRouteRunning = false
                        controller.pauseSending()
                        isSending = false
                    } else if (!bluetoothConnected) {
                        toast = "请先连接 iPhone"
                    } else if (isRouteDrawing) {
                        toast = "先完成路线绘制"
                    } else if (isRouteMode) {
                        val speed = routeSpeedInput.trim().toDoubleOrNull()
                        if (routePoints.size < 2) {
                            routeError = "请先选择或绘制路线"
                            routePanelTab = 1
                            showRouteDialog = true
                        } else if (speed == null || !speed.isFinite() || speed !in 0.1..100.0) {
                            routeError = "速度范围为 0.1 至 100 m/s"
                            routePanelTab = 0
                            showRouteDialog = true
                        } else {
                            startRouteSimulation(speed)
                        }
                    } else {
                        controller.startSending(target)
                        isSending = true
                    }
                },
                onCoordinates = {
                    latitudeInput = target.lat.format(6)
                    longitudeInput = target.lon.format(6)
                    coordinateError = ""
                    showCoordinates = true
                }
            )
        }
    )

    LaunchedEffect(toast) {
        if (toast.isNotBlank()) {
            android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
            toast = ""
        }
    }

    LaunchedEffect(showLogs) {
        while (showLogs) {
            debugLines = DebugLog.snapshot()
            delay(500)
        }
    }

    if (showLogs) AlertDialog(
        onDismissRequest = { showLogs = false },
        title = { Text("调试日志", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${debugLines.size} 条", Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                    IconButton(onClick = { DebugLog.clear(); debugLines = emptyList() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Delete, "清空日志", Modifier.size(18.dp), tint = Muted)
                    }
                }
                if (debugLines.isEmpty()) Text("暂无日志", color = Muted, fontSize = 12.sp)
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    itemsIndexed(debugLines.asReversed()) { _, line ->
                        Text(
                            line,
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            color = Ink,
                            fontSize = 10.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        )
                        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFE8EDF0)))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("IAP2 Loc logs", DebugLog.snapshot().joinToString("\n")))
                DebugLog.add("日志已复制到剪贴板")
                showLogs = false
                toast = "日志已复制"
            }) { Text("复制全部") }
        },
        dismissButton = { TextButton(onClick = { showLogs = false }) { Text("关闭") } }
    )

    if (showCoordinates) AlertDialog(
        onDismissRequest = { showCoordinates = false },
        title = { Text("输入经纬度", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = latitudeInput, onValueChange = { latitudeInput = it; coordinateError = "" },
                    label = { Text("纬度（-90 ～ 90）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    isError = coordinateError.isNotEmpty(), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = longitudeInput, onValueChange = { longitudeInput = it; coordinateError = "" },
                    label = { Text("经度（-180 ～ 180）") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    isError = coordinateError.isNotEmpty(), modifier = Modifier.fillMaxWidth()
                )
                if (coordinateError.isNotEmpty()) Text(coordinateError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = {
            val lat = latitudeInput.trim().toDoubleOrNull()
            val lon = longitudeInput.trim().toDoubleOrNull()
            if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                coordinateError = "请填写有效数值：纬度 -90～90，经度 -180～180"
            } else {
                target = GeoPoint(lat, lon)
                center = target
                controller.setTarget(target)
                recenterKey++
                showCoordinates = false
            }
        }) { Text("定位到此处") } },
        dismissButton = { TextButton(onClick = { showCoordinates = false }) { Text("取消") } }
    )

    if (showRouteDialog) {
        val totalDistance = RouteGeometry.distanceMeters(routePoints)
        val speed = routeSpeedInput.toDoubleOrNull()
        val estimatedDuration = speed?.takeIf { it > 0.0 }?.let { totalDistance / it }
        AlertDialog(
            onDismissRequest = { showRouteDialog = false },
            title = { Text("路线模拟", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFEAF1F6)).padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        listOf("模拟" to "模拟", "收藏" to "收藏 · ${savedRoutes.size}").forEachIndexed { index, (tab, label) ->
                            Surface(
                                modifier = Modifier.weight(1f).height(38.dp).clickable { routePanelTab = index },
                                shape = RoundedCornerShape(9.dp),
                                color = if (routePanelTab == index) Color.White else Color.Transparent,
                                shadowElevation = if (routePanelTab == index) 1.dp else 0.dp
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(label, color = if (routePanelTab == index) Blue else Muted, fontSize = 12.sp, fontWeight = if (routePanelTab == index) FontWeight.SemiBold else FontWeight.Medium)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (routePanelTab == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${routePoints.size} 个途经点", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(totalDistance.formatDistance(), color = Muted, fontSize = 11.sp)
                                }
                                estimatedDuration?.let {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("预计用时", color = Muted, fontSize = 10.sp)
                                        Text(it.formatDuration(), color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = routeNameInput,
                                onValueChange = { routeNameInput = it; routeError = "" },
                                label = { Text("路线名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = routeSpeedInput,
                                onValueChange = { routeSpeedInput = it; routeError = "" },
                                label = { Text("速度（m/s）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                isError = routeError.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (routeError.isNotEmpty()) Text(routeError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                            if (!bluetoothConnected) Text("连接 iPhone 后才能开始发送模拟位置", color = Muted, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        setRouteDrawing(false, clear = true)
                                        routeNameInput = ""
                                        showRouteDialog = false
                                    },
                                    enabled = routePoints.isNotEmpty()
                                ) {
                                    Icon(Icons.Default.Delete, null, Modifier.size(17.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("清空")
                                }
                                TextButton(
                                    onClick = {
                                        val name = routeNameInput.trim()
                                        val parsedSpeed = routeSpeedInput.trim().toDoubleOrNull()
                                        if (routePoints.size < 2) routeError = "至少需要两个路线点"
                                        else if (name.isBlank()) routeError = "请输入路线名称"
                                        else if (parsedSpeed == null || !parsedSpeed.isFinite() || parsedSpeed !in 0.1..100.0) routeError = "速度范围为 0.1 至 100 m/s"
                                        else {
                                            val route = SavedRoute(name, routePoints.toList(), parsedSpeed)
                                            val existing = savedRoutes.indexOfFirst { it.name.equals(name, ignoreCase = true) }
                                            if (existing >= 0) savedRoutes[existing] = route else savedRoutes.add(route)
                                            LocationData.writeRoutes(context, savedRoutes)
                                            toast = if (existing >= 0) "已更新收藏路线" else "路线已收藏"
                                            isRouteMode = true
                                            routePanelTab = 1
                                            routeError = ""
                                        }
                                    },
                                    enabled = routePoints.size >= 2
                                ) {
                                    Icon(Icons.Default.BookmarkBorder, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (savedRoutes.any { it.name.equals(routeNameInput.trim(), ignoreCase = true) }) "更新路线" else "收藏路线")
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    isRouteMode = true
                                    routePanelTab = 0
                                    routeNameInput = "路线 ${savedRoutes.size + 1}"
                                    routeError = ""
                                    showRouteDialog = false
                                    setRouteDrawing(true, clear = true)
                                    toast = "点击地图添加路线点，完成后点击右侧路线图标"
                                },
                                modifier = Modifier.fillMaxWidth().height(42.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("绘制新路线")
                            }
                            if (savedRoutes.isEmpty()) {
                                Column(
                                    Modifier.fillMaxWidth().height(104.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Default.Route, null, Modifier.size(24.dp), tint = Color(0xFF89A4B5))
                                    Spacer(Modifier.height(6.dp))
                                    Text("还没有收藏路线", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text("收藏的路线会显示在这里", color = Muted, fontSize = 11.sp)
                                }
                            } else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 238.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(savedRoutes) { index, route ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            loadSavedRoute(route)
                                            mapView.moveTo(route.points.first(), 15)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color(0xFFF3F7FA)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFE2EFFA)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.Route, null, Modifier.size(18.dp), tint = Blue)
                                            }
                                            Spacer(Modifier.width(9.dp))
                                            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                                                Text(route.name, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(3.dp))
                                                Text(
                                                    "${RouteGeometry.distanceMeters(route.points).formatDistance()}  ·  ${route.speedMetersPerSecond.format(1)} m/s",
                                                    color = Muted,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(onClick = {
                                                loadSavedRoute(route)
                                                mapView.moveTo(route.points.first(), 15)
                                            }, modifier = Modifier.size(36.dp)) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowForward, "载入路线", Modifier.size(18.dp), tint = Blue)
                                            }
                                            IconButton(onClick = {
                                                savedRoutes.removeAt(index)
                                                LocationData.writeRoutes(context, savedRoutes)
                                            }, modifier = Modifier.size(36.dp)) {
                                                Icon(Icons.Default.Delete, "删除路线", Modifier.size(17.dp), tint = Muted)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRouteDialog = false }) { Text("完成") } },
            dismissButton = { TextButton(onClick = { showRouteDialog = false }) { Text("关闭") } }
        )
    }

    if (showDevices) AlertDialog(
        onDismissRequest = { showDevices = false },
        title = { Text("已配对设备", fontWeight = FontWeight.Bold) },
        text = {
            if (!controller.isAvailable()) Text("此设备没有蓝牙适配器")
            else if (!controller.isEnabled()) Text("请先在系统设置中开启蓝牙")
            else if (paired.isEmpty()) Text("没有已配对设备。请先在系统蓝牙设置中与 iPhone 配对。")
            else LazyColumn { itemsIndexed(paired) { _, device ->
                Column(Modifier.fillMaxWidth().clickable {
                    routeJob?.cancel(); routeJob = null; isRouteRunning = false
                    showDevices = false; isConnecting = true; isSending = false
                    scope.launch {
                        DebugLog.add("连接蓝牙设备：${device.name ?: "未命名设备"}")
                        controller.setTarget(target)
                        runCatching {
                            controller.connect(device) { message ->
                                DebugLog.add("连接状态：$message")
                                context.mainExecutor.execute {
                                    status = message
                                    if (message.contains("连接中断") || message.contains("确认超时") || message.contains("协商超时")) {
                                        routeJob?.cancel()
                                        routeJob = null
                                        isRouteRunning = false
                                        bluetoothConnected = false
                                        isSending = false
                                    }
                                }
                            }
                        }
                        .onSuccess { bluetoothConnected = true }
                        .onFailure {
                            DebugLog.add("连接失败：${it.message ?: it.javaClass.simpleName}")
                            routeJob?.cancel(); routeJob = null; isRouteRunning = false
                            bluetoothConnected = false; isSending = false; status = "连接失败"; toast = it.message ?: "RFCOMM 连接失败"
                        }
                        isConnecting = false
                    }
                }.padding(vertical = 10.dp)) {
                    Text(device.name ?: "未命名设备", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(device.address, color = Muted, fontSize = 11.sp)
                }
            } }
        },
        confirmButton = { TextButton(onClick = { showDevices = false }) { Text("关闭") } },
        dismissButton = { TextButton(onClick = { showDevices = false; context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("蓝牙设置") } }
    )

    if (showFavorites) AlertDialog(
        onDismissRequest = { showFavorites = false },
        title = { Text("收藏地点", fontWeight = FontWeight.Bold) },
        text = {
            if (favorites.isEmpty()) Text("还没有收藏的位置", color = Muted)
            else LazyColumn { itemsIndexed(favorites) { index, favorite ->
                Row(Modifier.fillMaxWidth().clickable { target = favorite.point; center = favorite.point; controller.setTarget(favorite.point); recenterKey++; showFavorites = false }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(favorite.name, color = Ink, fontWeight = FontWeight.SemiBold); Text("${favorite.point.lat.format(5)}, ${favorite.point.lon.format(5)}", color = Muted, fontSize = 10.sp) }
                    IconButton(onClick = { favorites.removeAt(index); LocationData.writeFavorites(context, favorites) }) { Icon(Icons.Default.Close, null, tint = Muted) }
                }
            } }
        }, confirmButton = { TextButton(onClick = { showFavorites = false }) { Text("完成") } }
    )

    if (showFavoriteName) AlertDialog(
        onDismissRequest = { showFavoriteName = false },
        title = { Text("收藏此位置", fontWeight = FontWeight.Bold) },
        text = { OutlinedTextField(value = favoriteName, onValueChange = { favoriteName = it }, singleLine = true, label = { Text("地点名称") }) },
        confirmButton = { TextButton(onClick = {
            val name = favoriteName.ifBlank { "收藏 ${favorites.size + 1}" }
            favorites.add(Favorite(name, target)); LocationData.writeFavorites(context, favorites)
            favoriteName = ""; showFavoriteName = false; toast = "已收藏位置"
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { showFavoriteName = false }) { Text("取消") } }
    )

    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        title = { Text("设置与身份", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { prefs.edit().putString("identity_pick", "pk8").apply(); identityPicker.launch(arrayOf("application/octet-stream", "*/*")) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FileUpload, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(pk8Name.ifEmpty { "identity.pk8" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = { prefs.edit().putString("identity_pick", "p7b").apply(); identityPicker.launch(arrayOf("application/pkcs7-mime", "application/octet-stream", "*/*")) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FileUpload, null, Modifier.size(17.dp)); Spacer(Modifier.width(7.dp)); Text(p7bName.ifEmpty { "certificate.p7b" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }, confirmButton = { TextButton(onClick = { showSettings = false }) { Text("完成") } }
    )

}

@Composable
private fun LocationPanel(
    target: GeoPoint, connected: Boolean, connectionStatus: String,
    isSending: Boolean, isRouteMode: Boolean, isRouteDrawing: Boolean, isRouteRunning: Boolean,
    routePointCount: Int, routeSummary: String,
    onFavorite: () -> Unit, onModeChange: (Boolean) -> Unit, onRouteManagement: () -> Unit,
    onSend: () -> Unit, onCoordinates: () -> Unit
) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFEAF3FF)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp), tint = Blue)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("目标位置", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("${target.lat.format(6)}, ${target.lon.format(6)}", color = Muted, fontSize = 10.sp)
            }
            TextButton(onClick = onCoordinates, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                Text("编辑坐标", color = Blue, fontSize = 11.sp)
            }
            Surface(shape = RoundedCornerShape(9.dp), color = Color(0xFFF3F6F8)) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Color(0xFF58A982) else Color(0xFFDBAA59)))
                    Spacer(Modifier.width(5.dp)); Text(if (connected) "已连接" else "未连接", fontSize = 9.sp, color = Muted)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFEAF1F6)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(false to "点位模拟", true to "路线模拟").forEach { (routeMode, label) ->
                val selected = isRouteMode == routeMode
                Surface(
                    modifier = Modifier.weight(1f).fillMaxSize().clickable(enabled = !isSending) { onModeChange(routeMode) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) Color.White else Color.Transparent,
                    shadowElevation = if (selected) 1.dp else 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, color = if (selected) Blue else Muted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            val stateColor = when {
                listOf("失败", "拒绝", "中断", "超时", "不可用").any(connectionStatus::contains) -> Color(0xFFD55F53)
                listOf("通过", "确认", "已连接", "已接受", "已发送").any(connectionStatus::contains) -> Color(0xFF38A778)
                else -> Color(0xFFD7A43F)
            }
            Box(Modifier.padding(start = 2.dp).size(6.dp).clip(CircleShape).background(if (isRouteMode) Blue else stateColor))
            Text(
                when {
                    isRouteDrawing -> "绘制路线 · $routePointCount 个点"
                    isRouteRunning -> "路线模拟中"
                    isRouteMode -> routeSummary
                    else -> connectionStatus
                },
                Modifier.padding(start = 7.dp).weight(1f).clickable(enabled = isRouteMode && !isSending) { onRouteManagement() },
                color = Muted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isRouteMode && !isSending) {
                IconButton(onClick = onRouteManagement, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Route, "选择路线", Modifier.size(17.dp), tint = Blue)
                }
            }
        }
        Spacer(Modifier.height(5.dp)); Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFE8EDF0))); Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onFavorite, modifier = Modifier.size(42.dp)) { Icon(Icons.Default.FavoriteBorder, "收藏此位置", Modifier.size(18.dp), tint = Blue) }
            Button(onClick = onSend, Modifier.weight(1f).height(42.dp), shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                if (isSending) {
                    Icon(Icons.Default.Pause, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("暂停发送", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text("发送位置", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
      }
}

private fun Double.format(digits: Int) = "%.${digits}f".format(java.util.Locale.US, this)

private fun Double.formatDistance(): String =
    if (this < 1000.0) "${toInt()} 米" else "${"%.2f".format(java.util.Locale.US, this / 1000.0)} 公里"

private fun Double.formatDuration(): String {
    val totalSeconds = toLong().coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "${hours}小时${minutes}分"
        minutes > 0 -> "${minutes}分${seconds}秒"
        else -> "${seconds}秒"
    }
}
