package org.jellyfin.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Cosmiral mark, alive: drawn as vectors on every frame at the real size of the screen (sharp on a 4K TV,
 * nothing is scaled up), with the planet floating, a glint running along the ring, the star twinkling and a few
 * sparks orbiting. It animates only while it is on screen.
 *
 * The geometry is the one of the logo (a 128 box): planet at (64,62) r33, ring 54x16 at (64,68) turned -18°,
 * star at (105,22).
 */
@Suppress("MagicNumber", "TooManyFunctions")
class CosmiralLogoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val start = SystemClock.uptimeMillis()
    private var animating = false

    private val planet = Path().apply { addCircle(64f, 62f, 33f, Path.Direction.CW) }
    private val ringOval = RectF(10f, 52f, 118f, 84f)
    private val front = Path().apply { arcTo(ringOval, 180f, -180f) }
    private val back = Path().apply { arcTo(ringOval, 180f, 180f) }
    private val play = Path().apply {
        moveTo(57f, 46f)
        lineTo(80f, 59.5f)
        lineTo(57f, 73f)
        close()
    }
    private val star = Path().apply {
        moveTo(0f, -11f)
        quadTo(1.76f, -1.76f, 11f, 0f)
        quadTo(1.76f, 1.76f, 0f, 11f)
        quadTo(-1.76f, 1.76f, -11f, 0f)
        quadTo(-1.76f, -1.76f, 0f, -11f)
        close()
    }

    private val ringColors = intArrayOf(0xFF67E8F9.toInt(), Color.WHITE, 0xFFC4B5FD.toInt())
    private val ringShader = LinearGradient(8f, 0f, 120f, 0f, ringColors, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    private val glintShader = LinearGradient(
        -14f, 0f, 14f, 0f,
        intArrayOf(0x00FFFFFF, 0xE6FFFFFF.toInt(), 0x00FFFFFF),
        null,
        Shader.TileMode.CLAMP,
    )
    private val glintMatrix = Matrix()

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6.5f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val planetFill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = LinearGradient(
            31f, 29f, 97f, 95f,
            intArrayOf(0xFFA78BFA.toInt(), 0xFF6366F1.toInt(), 0xFF22D3EE.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
    }
    private val planetShade = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = RadialGradient(
            53.4f, 47.5f, 52.8f,
            intArrayOf(0x8CFFFFFF.toInt(), 0x00FFFFFF, 0x000B0F1E, 0x800B0F1E.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = RadialGradient(
            64f, 62f, 58f,
            intArrayOf(0x556366F1, 0x2222D3EE, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val starGlow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 16f,
            intArrayOf(0x99FFE082.toInt(), 0x33FFCA28, 0x00FFCA28),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val starFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFCA28.toInt() }
    private val starCore = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        shader = RadialGradient(0f, 0f, 3.4f, intArrayOf(0xFFFFFDF5.toInt(), 0x00FFF8E1), null, Shader.TileMode.CLAMP)
    }
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** Background of the screen, for the gap where the ring passes in front of the planet. */
    var gapColor: Int = 0xFF080810.toInt()

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        animating = isVisible
        if (isVisible) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        animating = false
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        val size = min(width, height).toFloat()
        if (size <= 0f) return

        // Grows from the size of the icon of the system splash (no jump), then floats
        val enter = easeOut((t / 1.1f).coerceIn(0f, 1f))
        val float = sin(t * 2f * PI.toFloat() / 3.6f) * 1.8f
        val scale = size / 128f * (ENTER_FROM + (1f - ENTER_FROM) * enter)

        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-64f, -64f + float)
        val alpha = 255
        val extras = (255 * enter).toInt()

        drawHalo(canvas, t, extras)
        drawSparks(canvas, t, extras, behind = true)
        drawRing(canvas, back, alpha / 2)
        drawPlanet(canvas, alpha)
        drawRing(canvas, front, alpha)
        drawGlint(canvas, t, alpha)
        drawSparks(canvas, t, extras, behind = false)
        drawStar(canvas, t, alpha)
        canvas.restore()

        if (animating) postInvalidateOnAnimation()
    }

    private fun drawHalo(canvas: Canvas, t: Float, alpha: Int) {
        halo.alpha = (alpha * (0.75f + 0.25f * sin(t * 2f * PI.toFloat() / 3.6f))).toInt()
        canvas.drawCircle(64f, 62f, 58f, halo)
    }

    private fun drawPlanet(canvas: Canvas, alpha: Int) {
        planetFill.alpha = alpha
        planetShade.alpha = alpha
        canvas.drawPath(planet, planetFill)
        canvas.drawPath(planet, planetShade)

        // The gap of the ring in front of the planet
        canvas.save()
        canvas.clipPath(planet)
        canvas.rotate(-18f, 64f, 68f)
        stroke.shader = null
        stroke.color = gapColor
        stroke.alpha = alpha
        stroke.strokeWidth = 12f
        canvas.drawPath(front, stroke)
        canvas.restore()

        fill.shader = null
        fill.color = Color.WHITE
        fill.alpha = alpha
        fill.style = Paint.Style.FILL_AND_STROKE
        fill.strokeJoin = Paint.Join.ROUND
        fill.strokeWidth = 5f
        canvas.drawPath(play, fill)
        fill.style = Paint.Style.FILL
    }

    private fun drawRing(canvas: Canvas, path: Path, alpha: Int) {
        canvas.save()
        canvas.rotate(-18f, 64f, 68f)
        stroke.shader = ringShader
        stroke.alpha = alpha
        stroke.strokeWidth = 6.5f
        canvas.drawPath(path, stroke)
        canvas.restore()
    }

    /** A light that runs along the front of the ring, from left to right, every few seconds. */
    private fun drawGlint(canvas: Canvas, t: Float, alpha: Int) {
        val cycle = (t % 3.2f) / 1.6f
        if (cycle > 1f) return
        val x = -16f + 160f * easeInOut(cycle)
        glintMatrix.setTranslate(x, 0f)
        glintShader.setLocalMatrix(glintMatrix)
        canvas.save()
        canvas.rotate(-18f, 64f, 68f)
        stroke.shader = glintShader
        stroke.alpha = alpha
        stroke.strokeWidth = 4f
        canvas.drawPath(front, stroke)
        canvas.restore()
    }

    /** Sparks orbiting on the ring: the ones behind the planet first, the ones in front last. */
    private fun drawSparks(canvas: Canvas, t: Float, alpha: Int, behind: Boolean) {
        val tilt = -18f * PI.toFloat() / 180f
        for (i in 0 until SPARKS) {
            val angle = t * 0.55f + i * 2f * PI.toFloat() / SPARKS
            val inFront = sin(angle) > 0f
            if (inFront == behind) continue
            val ex = 54f * cos(angle)
            val ey = 16f * sin(angle)
            val x = 64f + ex * cos(tilt) - ey * sin(tilt)
            val y = 68f + ex * sin(tilt) + ey * cos(tilt)
            val twinkle = 0.5f + 0.5f * sin(t * 4.3f + i * 1.7f)
            val depth = if (inFront) 1f else 0.45f
            spark.alpha = (alpha * twinkle * depth).toInt()
            canvas.drawCircle(x, y, 0.9f + 0.6f * twinkle, spark)
            spark.alpha = (alpha * twinkle * depth * 0.35f).toInt()
            canvas.drawCircle(x, y, 2.6f + 1.2f * twinkle, spark)
        }
    }

    private fun drawStar(canvas: Canvas, t: Float, alpha: Int) {
        val twinkle = 0.5f + 0.5f * sin(t * 2f * PI.toFloat() / 1.8f)
        canvas.save()
        canvas.translate(105f, 22f)
        canvas.rotate(8f * sin(t * 2f * PI.toFloat() / 5f))
        starGlow.alpha = (alpha * (0.55f + 0.45f * twinkle)).toInt()
        canvas.drawCircle(0f, 0f, 16f, starGlow)
        val s = 0.88f + 0.18f * twinkle
        canvas.scale(s, s)
        starFill.alpha = alpha
        canvas.drawPath(star, starFill)
        starCore.alpha = (alpha * (0.4f + 0.6f * twinkle)).toInt()
        canvas.drawCircle(0f, 0f, 3.4f, starCore)
        canvas.restore()
    }

    private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

    private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

    private companion object {
        const val SPARKS = 5
        const val ENTER_FROM = 0.55f
    }
}
