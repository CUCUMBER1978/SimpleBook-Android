package com.simplebook.ui

import android.animation.ValueAnimator

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import com.simplebook.util.Prefs
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 页面只换色一次。连点时沿同一条路径反向播放，保留列表位置和控件状态。 */
internal class ThemeTransition(initialNightMode: Boolean) {
    var nightMode by mutableStateOf(initialNightMode)
        private set
    private val progress = Animatable(if (initialNightMode) 1f else 0f)
    val nightProgress get() = progress.value
    private var previous by mutableStateOf<PreviousTheme?>(null)
    val displayNightMode get() = previous?.destination ?: nightMode
    var switchBounds = Rect.Zero

    fun select(enabled: Boolean, view: View) {
        if (nightMode == enabled) return
        val animationsEnabled = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
        if (previous == null && !switchBounds.isEmpty && animationsEnabled) {
            previous = try {
                PreviousTheme(view, switchBounds, enabled)
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: RuntimeException) {
                // 部分机型上的硬件图像不能绘制到软件画布，仍可直接切换主题。
                null
            }
        }
        nightMode = enabled
        Prefs.nightMode = enabled
    }

    @Composable
    fun Overlay(updateBars: (Boolean) -> Unit) {
        val frame = previous
        LaunchedEffect(nightMode, frame) {
            val target = if (nightMode) 1f else 0f
            var darkBars = progress.value >= .5f
            if (progress.value != target) {
                // 中途反向时按剩余距离缩短时长。
                val duration = (380 * sqrt(abs(target - progress.value))).roundToInt()
                progress.animateTo(target, tween(duration)) {
                    if (darkBars != (value >= .5f)) {
                        darkBars = !darkBars
                        updateBars(darkBars)
                    }
                }
            }
            previous = null
        }
        if (frame != null) {
            Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
                frame.draw(drawContext.canvas.nativeCanvas, nightProgress)
            })
        }
    }
}

/** 仅将切换前的应用视图暂存于内存。滑块区域留空，直接显示实时动画。 */
private class PreviousTheme(view: View, bounds: Rect, val destination: Boolean) {
    private val center = bounds.center
    private val radius = hypot(maxOf(center.x, view.width - center.x), maxOf(center.y, view.height - center.y))
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val maskColors = intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.BLACK)
    private val maskStops = floatArrayOf(0f, .65f, 1f)
    private val image: BitmapShader

    init {
        // 限制临时图层内存，低内存设备按可用堆上限缩小。
        val pixelLimit = minOf(4_600_000f, Runtime.getRuntime().maxMemory() / 64f)
        val scale = minOf(1f, sqrt(pixelLimit / view.width / view.height))
        val bitmap = Bitmap.createBitmap((view.width * scale).roundToInt(),
            (view.height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        view.draw(canvas)
        val corner = bounds.height / 2f
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, corner, corner,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        bitmap.prepareToDraw()
        image = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        image.setLocalMatrix(Matrix().apply { setScale(1f / scale, 1f / scale) })
    }

    fun draw(canvas: Canvas, nightProgress: Float) {
        val fraction = if (destination) nightProgress else 1f - nightProgress
        val mask = RadialGradient(center.x, center.y, maxOf(1f, radius * fraction / maskStops[1]),
            maskColors, maskStops, Shader.TileMode.CLAMP)
        paint.shader = ComposeShader(image, mask, PorterDuff.Mode.DST_IN)
        canvas.drawPaint(paint)
    }
}
