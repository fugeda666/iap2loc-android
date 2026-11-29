package com.github.IAP2Loc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.fua.iap2loc.R
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.viewinterop.AndroidView
import com.example.liquidglass.GlassMaterial
import com.example.liquidglass.LiquidGlassView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class MapSurface(
    context: Context
) : WebView(context) {
    var pointListener: ((Double, Double) -> Unit)? = null
    var routePointListener: ((Double, Double) -> Unit)? = null
    var stateListener: ((String) -> Unit)? = null
    var backdropRefreshListener: (() -> Unit)? = null
    var backdropPanListener: ((Float, Float) -> Unit)? = null
    private var pageReady = false
    private var lastTarget = GeoPoint(31.230416, 121.473701)
    private var routeDrawing = false
    private var routePoints = emptyList<GeoPoint>()
    private var pendingPhoneLocation: Triple<Double, Double, Float>? = null
    private val latestPanOffset = AtomicLong(Long.MIN_VALUE)
    private val panDispatchScheduled = AtomicBoolean(false)

    init {
        setBackgroundColor(AndroidColor.rgb(237, 244, 246))
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        addJavascriptInterface(Bridge(), "AndroidMap")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                request?.url?.scheme !in setOf("file", "https", "http", "data")

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (uri.host !in TIAN_HOSTS || uri.path?.contains("/vec_c/wmts") != true) return null
                val connection = runCatching { URL(uri.toString()).openConnection() as HttpURLConnection }.getOrNull() ?: return null
                return runCatching {
                    connection.connectTimeout = 7000
                    connection.readTimeout = 10000
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                    connection.setRequestProperty("Referer", "https://map.tianditu.gov.cn/")
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream ?: ByteArrayInputStream(ByteArray(0))
                    WebResourceResponse(connection.contentType?.substringBefore(';') ?: "image/png", null, stream)
                }.getOrElse {
                    connection.disconnect()
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady = true
                evaluateJavascript("map.invalidateSize(true)", null)
                setTarget(lastTarget)
                setRoutePoints(routePoints)
                setRouteDrawing(routeDrawing)
                pendingPhoneLocation?.let { (lat, lon, accuracy) -> applyPhoneLocation(lat, lon, accuracy) }
                backdropRefreshListener?.invoke()
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                if (request?.isForMainFrame == true) stateListener?.invoke("地图页面加载失败")
            }
        }
        loadUrl("file:///android_asset/${context.getString(R.string.map_asset_path)}")
    }

    fun setTarget(point: GeoPoint, move: Boolean = false) { lastTarget = point; evaluate("setTarget(${point.lat},${point.lon},$move)") }
    fun moveTo(point: GeoPoint, zoom: Int? = null) = evaluate("moveTo(${point.lat},${point.lon},${zoom ?: "map.getZoom()"})")
    fun fitRoute() = evaluate("fitRoute()")
    fun setRouteDrawing(enabled: Boolean, clear: Boolean = false) {
        routeDrawing = enabled
        if (clear) {
            routePoints = emptyList()
            setRoutePoints(routePoints)
        }
        evaluate("setRouteDrawing($enabled)")
    }
    fun setRoutePoints(points: List<GeoPoint>) {
        routePoints = points.toList()
        val json = org.json.JSONArray().apply {
            routePoints.forEach { put(org.json.JSONArray().put(it.lat).put(it.lon)) }
        }
        evaluate("setRoutePoints(${org.json.JSONObject.quote(json.toString())})")
    }
    fun showPhoneLocation(lat: Double, lon: Double, accuracy: Float) {
        pendingPhoneLocation = Triple(lat, lon, accuracy)
        applyPhoneLocation(lat, lon, accuracy)
    }

    private fun applyPhoneLocation(lat: Double, lon: Double, accuracy: Float) =
        evaluate("showPhoneLocation($lat,$lon,$accuracy)")
    private fun evaluate(script: String) { if (pageReady) post { evaluateJavascript(script, null) } }

    override fun onDetachedFromWindow() {
        pageReady = false
        super.onDetachedFromWindow()
    }

    private inner class Bridge {
        @JavascriptInterface fun onPointSelected(lat: Double, lon: Double) { post { pointListener?.invoke(lat, lon) } }
        @JavascriptInterface fun onRoutePointSelected(lat: Double, lon: Double) { post { routePointListener?.invoke(lat, lon) } }
        @JavascriptInterface fun onMapState(message: String) { post { stateListener?.invoke(message) } }
        @JavascriptInterface fun onMapSettled() { post { backdropRefreshListener?.invoke() } }
        @JavascriptInterface fun onMapPanOffset(dx: Float, dy: Float) {
            latestPanOffset.set((dx.toRawBits().toLong() shl 32) or (dy.toRawBits().toLong() and 0xffffffffL))
            schedulePanDispatch()
        }
    }

    private fun schedulePanDispatch() {
        if (!panDispatchScheduled.compareAndSet(false, true)) return
        postOnAnimation {
            val offset = latestPanOffset.getAndSet(Long.MIN_VALUE)
            if (offset != Long.MIN_VALUE) {
                backdropPanListener?.invoke(Float.fromBits((offset shr 32).toInt()), Float.fromBits(offset.toInt()))
            }
            panDispatchScheduled.set(false)
            if (latestPanOffset.get() != Long.MIN_VALUE) schedulePanDispatch()
        }
    }

    companion object {
        private val TIAN_HOSTS = (0..7).map { "t$it.tianditu.gov.cn" }.toSet()
    }
}

private class MapBackdrop(context: Context) : View(context) {
    private var snapshot: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = Rect()

    fun capture(map: MapSurface) {
        if (map.width <= 0 || map.height <= 0 || !map.isAttachedToWindow) return
        val width = (map.width / 3).coerceAtLeast(1)
        val height = (map.height / 3).coerceAtLeast(1)
        val bitmap = snapshot?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { snapshot = it }
        bitmap.eraseColor(AndroidColor.rgb(237, 244, 246))
        Canvas(bitmap).apply { scale(width.toFloat() / map.width, height.toFloat() / map.height); map.draw(this) }
        translationX = 0f
        translationY = 0f
        invalidate()
    }

    fun panBy(dx: Float, dy: Float) { translationX = dx; translationY = dy }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(AndroidColor.rgb(237, 244, 246))
        destination.set(0, 0, width, height)
        snapshot?.let { canvas.drawBitmap(it, null, destination, paint) }
    }
}

@Composable
fun NativeMapChrome(
    modifier: Modifier,
    map: MapSurface,
    top: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    bottom: @Composable () -> Unit
) {
    val topContent = rememberUpdatedState(top)
    val toolsContent = rememberUpdatedState(tools)
    val bottomContent = rememberUpdatedState(bottom)
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val root = FrameLayout(context)
            val density = context.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()
            val backdrop = MapBackdrop(context).apply { visibility = View.INVISIBLE }
            root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            root.addView(map, FrameLayout.LayoutParams(-1, -1))
            val glassPanels = mutableListOf<LiquidGlassView>()

            fun panel(content: State<@Composable () -> Unit>, radiusDp: Float): LiquidGlassView {
                val glass = LiquidGlassView(context).apply {
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    cornerRadius = radiusDp * density
                    enableBackdropBlur = true
                    enableChromaticAberration = false
                    enableChromaticDispersion = true
                    dispersionStrength = 0.025f
                    blurAmount = 0.08f
                    saturation = 130f
                    refractionHeight = 9f * density
                    bevelWidth = 14f * density
                    material = GlassMaterial.REGULAR
                    setGlassTint(AndroidColor.rgb(232, 246, 255), 0.12f)
                    backdropSource = backdrop
                    enableDynamicBackground = false
                    pressScale = 1f
                    elasticity = 0f
                    elevation = dp(4).toFloat()
                }
                glassPanels += glass
                val compose = ComposeView(context).apply {
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
                    setContent { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) { content.value.invoke() } }
                }
                glass.addView(compose, FrameLayout.LayoutParams(-1, -1))
                return glass
            }

            root.addView(panel(topContent, 24f), FrameLayout.LayoutParams(dp(146), dp(48), Gravity.TOP or Gravity.END).apply {
                rightMargin = dp(12); topMargin = dp(34)
            })
            root.addView(panel(toolsContent, 15f), FrameLayout.LayoutParams(dp(52), dp(188), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                rightMargin = dp(12); bottomMargin = dp(44)
            })
            root.addView(panel(bottomContent, 20f), FrameLayout.LayoutParams(-1, dp(204), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                leftMargin = dp(11); rightMargin = dp(11); bottomMargin = dp(28)
            })
            val refresh = Runnable {
                if (root.isAttachedToWindow) {
                    backdrop.capture(map)
                    glassPanels.forEach(LiquidGlassView::invalidate)
                }
            }
            map.backdropRefreshListener = {
                root.removeCallbacks(refresh)
                root.postOnAnimation(refresh)
            }
            map.backdropPanListener = { dx, dy ->
                backdrop.panBy(dx, dy)
                glassPanels.forEach(LiquidGlassView::invalidate)
            }
            root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> map.backdropRefreshListener?.invoke() }
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { map.backdropRefreshListener?.invoke() }
                override fun onViewDetachedFromWindow(v: View) {
                    root.removeCallbacks(refresh)
                    map.backdropRefreshListener = null
                    map.backdropPanListener = null
                }
            })
            root
        },
        update = { }
    )
}
