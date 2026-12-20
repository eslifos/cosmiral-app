package org.jellyfin.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import org.jellyfin.mobile.utils.StartupSound
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Cosmiral mark, Orbit, alive: a C made of an orbit, the play button inside and a golden moon in the opening.
 * Drawn as vectors on every frame at the real size of the screen (sharp on a 4K TV), only while it is on screen.
 *
 * It starts at the size of the icon of the system splash (no jump), together with the sound of the app: it grows while
 * the air of the sound rises and lands on its low hit; then the moon goes once around the orbit with the chord and
 * comes back to its place, and a soft light runs along the orbit every few seconds.
 *
 * The geometry is the one of the logo (a 128 box): orbit centered at (62,64) with radius 44, open 50° to each side
 * of the right; play button 52..77; moon at (108,64) r8.5.
 */
@Suppress("MagicNumber")
class CosmiralLogoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    /** Set on the first frame drawn, when the sound of the app starts too. */
    private var start = 0L
    private var animating = false

    private val arc = Path().apply {
        arcTo(RectF(CX - R, CY - R, CX + R, CY + R), OPEN, 360f - 2f * OPEN)
    }
    private val play = Path().apply {
        moveTo(52f, 48f)
        lineTo(77f, 64f)
        lineTo(52f, 80f)
        close()
    }

    private val orbit = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 13f
        shader = LinearGradient(
            16f, 16f, 112f, 112f,
            intArrayOf(0xFFA78BFA.toInt(), 0xFF6366F1.toInt(), 0xFF22D3EE.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    /** A narrow band of light that turns around the center of the orbit. */
    private val glintShader = SweepGradient(
        CX, CY,
        intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x8CFFFFFF.toInt(), 0x00FFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 0.44f, 0.5f, 0.56f, 1f),
    )
    private val glintMatrix = Matrix()
    private val glint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 13f
        shader = glintShader
    }

    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEEEBFF.toInt()
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 6f
    }
    private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD08A.toInt() }
    private val moonGlowShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(0x55FFD08A, 0x22FFD08A, 0x00FFD08A),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val moonGlowMatrix = Matrix()
    private val moonGlow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = moonGlowShader }

    /** Background of the screen: the moon passes in front of the orbit with a gap of this color around it. */
    private val gap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF080810.toInt() }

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
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        if (start == 0L) {
            start = SystemClock.uptimeMillis()
            // Next to this frame, not inside it: preparing the sound would hold it back
            post { StartupSound.playIfArmed(context) }
        }
        val t = (SystemClock.uptimeMillis() - start) / 1000f

        // Grows while the air of the sound rises and lands with its low hit
        val enter = easeOut((t / ENTER_SECONDS).coerceIn(0f, 1f))
        val scale = size / 128f * (ENTER_FROM + (1f - ENTER_FROM) * enter)

        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-64f, -64f)

        canvas.drawPath(arc, orbit)
        drawGlint(canvas, t)
        canvas.drawPath(play, playPaint)
        drawMoon(canvas, t)
        canvas.restore()

        if (animating) postInvalidateOnAnimation()
    }

    /** One pass during the entrance, then one every few seconds, always clockwise from the top. */
    private fun drawGlint(canvas: Canvas, t: Float) {
        val cycle = if (t < GLINT_FIRST) {
            if (t < ENTER_SECONDS) return
            (t - ENTER_SECONDS) / (GLINT_FIRST - ENTER_SECONDS)
        } else {
            // A pause first, then the pass
            val k = ((t - GLINT_FIRST) % GLINT_EVERY - (GLINT_EVERY - GLINT_SECONDS)) / GLINT_SECONDS
            if (k < 0f) return
            k
        }
        val angle = OPEN + (360f - 2f * OPEN) * easeInOut(cycle)
        // The band of the gradient is at 180° (0.5): turn it to the angle of the light
        glintMatrix.setRotate(angle - 180f, CX, CY)
        glintShader.setLocalMatrix(glintMatrix)
        glint.alpha = (255 * sin(PI.toFloat() * cycle)).toInt()
        canvas.drawPath(arc, glint)
    }

    /** The moon goes once around the orbit while the mark grows, in front of it, and stays in the opening. */
    private fun drawMoon(canvas: Canvas, t: Float) {
        // The turn starts with the hit and the chord, and ends with the arpeggio
        val turn = easeInOut(((t - ENTER_SECONDS) / MOON_SECONDS).coerceIn(0f, 1f))
        val angle = 2f * PI.toFloat() * turn
        val x = CX + MOON_ORBIT * cos(angle)
        val y = CY + MOON_ORBIT * sin(angle)

        val breathe = 0.85f + 0.15f * sin(t * 2f * PI.toFloat() / 4f)
        moonGlowMatrix.setScale(17f * breathe, 17f * breathe)
        moonGlowMatrix.postTranslate(x, y)
        moonGlowShader.setLocalMatrix(moonGlowMatrix)
        canvas.drawCircle(x, y, 17f * breathe, moonGlow)

        if (turn > 0f && turn < 1f) canvas.drawCircle(x, y, MOON_R + 3.5f, gap)
        canvas.drawCircle(x, y, MOON_R, moonPaint)
    }

    private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

    private fun easeInOut(x: Float) = if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

    private companion object {
        const val CX = 62f
        const val CY = 64f
        const val R = 44f
        const val OPEN = 50f
        const val MOON_ORBIT = 46f
        const val MOON_R = 8.5f

        const val ENTER_FROM = 0.56f
        /** The low hit of the sound (cosmiral_inicio, see scripts/marca/sonido.cjs in the web). */
        const val ENTER_SECONDS = 0.82f
        const val MOON_SECONDS = 1.9f
        const val GLINT_FIRST = 2.72f
        const val GLINT_EVERY = 4.5f
        const val GLINT_SECONDS = 1.4f
    }
}
