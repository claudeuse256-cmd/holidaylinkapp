package org.holidaylink.app.ui

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The 3D Premium star (assets/star.stl, the 5-point puffy star) slowly spinning on the page
 * background with a soft glow and twinkling dots, drawn with OpenGL ES 2.0.
 */
@Composable
fun PremiumStar3D(
    backgroundColor: Color,
    colorA: Color,
    colorB: Color,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var surface by remember { mutableStateOf<PremiumStarSurface?>(null) }
    val bg = backgroundColor.toArgb()
    val a = colorA.toArgb()
    val b = colorB.toArgb()
    AndroidView(
        modifier = modifier,
        factory = { context -> PremiumStarSurface(context, bg, a, b, animate).also { surface = it } },
        update = { view -> view.update(bg, a, b, animate) }
    )
    DisposableEffect(lifecycleOwner, surface) {
        val view = surface
        if (view == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> runCatching { view.onResume() }
                    Lifecycle.Event.ON_PAUSE -> runCatching { view.onPause() }
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                runCatching { view.onPause() }
            }
        }
    }
}

private class PremiumStarSurface(
    context: Context,
    bg: Int,
    colorA: Int,
    colorB: Int,
    animate: Boolean
) : GLSurfaceView(context) {

    private val starRenderer = StarRenderer(context.applicationContext, bg, colorA, colorB, animate)
    private var animating = animate

    init {
        setEGLContextClientVersion(2)
        setRenderer(starRenderer)
        renderMode = if (animate) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
    }

    fun update(bg: Int, colorA: Int, colorB: Int, animate: Boolean) {
        starRenderer.setColors(bg, colorA, colorB)
        if (animating != animate) {
            animating = animate
            renderMode = if (animate) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }
        if (!animate) requestRender()
    }
}

private class StarRenderer(
    private val appContext: Context,
    bg: Int,
    colorA: Int,
    colorB: Int,
    animate: Boolean
) : GLSurfaceView.Renderer {

    @Volatile private var bgColor = bg
    @Volatile private var starA = colorA
    @Volatile private var starB = colorB
    @Volatile private var animating = animate

    private var bgProgram = 0
    private var starProgram = 0
    private var vertexCount = 0
    private var vertexBuffer: FloatBuffer? = null
    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0) }

    private var bgPos = -1
    private var bgBg = -1
    private var bgGlow = -1
    private var bgStar = -1
    private var bgRes = -1
    private var bgTime = -1

    private var starPos = -1
    private var starNormal = -1
    private var starMvp = -1
    private var starModel = -1
    private var starColorA = -1
    private var starColorB = -1
    private var starCam = -1

    private val mModel = FloatArray(16)
    private val mView = FloatArray(16)
    private val mProj = FloatArray(16)
    private val mTemp = FloatArray(16)
    private val mMvp = FloatArray(16)
    private val cBg = FloatArray(3)
    private val cA = FloatArray(3)
    private val cB = FloatArray(3)
    private val cGlow = FloatArray(3)
    private val cTwinkle = FloatArray(3)

    private var viewWidth = 1
    private var viewHeight = 1
    private var angle = 0.45f
    private var clock = 0f
    private var lastNanos = 0L
    private var ready = false

    fun setColors(bg: Int, colorA: Int, colorB: Int) {
        bgColor = bg
        starA = colorA
        starB = colorB
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        ready = false
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        try {
            bgProgram = createProgram(BG_VERTEX, BG_FRAGMENT)
            bgPos = GLES20.glGetAttribLocation(bgProgram, "aPos")
            bgBg = GLES20.glGetUniformLocation(bgProgram, "uBg")
            bgGlow = GLES20.glGetUniformLocation(bgProgram, "uGlow")
            bgStar = GLES20.glGetUniformLocation(bgProgram, "uStar")
            bgRes = GLES20.glGetUniformLocation(bgProgram, "uRes")
            bgTime = GLES20.glGetUniformLocation(bgProgram, "uTime")

            starProgram = createProgram(STAR_VERTEX, STAR_FRAGMENT)
            starPos = GLES20.glGetAttribLocation(starProgram, "aPos")
            starNormal = GLES20.glGetAttribLocation(starProgram, "aNormal")
            starMvp = GLES20.glGetUniformLocation(starProgram, "uMvp")
            starModel = GLES20.glGetUniformLocation(starProgram, "uModel")
            starColorA = GLES20.glGetUniformLocation(starProgram, "uColorA")
            starColorB = GLES20.glGetUniformLocation(starProgram, "uColorB")
            starCam = GLES20.glGetUniformLocation(starProgram, "uCam")

            val mesh = loadStarMesh(appContext)
            if (mesh != null) {
                val buf = ByteBuffer.allocateDirect(mesh.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                buf.put(mesh).position(0)
                vertexBuffer = buf
                vertexCount = mesh.size / 6
            }
            ready = bgProgram != 0 && starProgram != 0
        } catch (e: Exception) {
            Log.e(TAG, "Premium star GL init failed", e)
            ready = false
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        if (animating) {
            if (lastNanos != 0L) {
                val dt = ((now - lastNanos) / 1_000_000_000.0).coerceAtMost(0.1)
                angle += (dt * 0.58).toFloat()
                clock += dt.toFloat()
            }
            lastNanos = now
            if (angle > (2.0 * PI).toFloat()) angle -= (2.0 * PI).toFloat()
        } else {
            lastNanos = 0L
        }

        rgb(bgColor, cBg)
        rgb(starA, cA)
        rgb(starB, cB)
        cGlow[0] = (cA[0] + cB[0]) * 0.5f
        cGlow[1] = (cA[1] + cB[1]) * 0.5f
        cGlow[2] = (cA[2] + cB[2]) * 0.5f
        val bgLum = 0.299f * cBg[0] + 0.587f * cBg[1] + 0.114f * cBg[2]
        if (bgLum < 0.5f) {
            cTwinkle[0] = 1.0f; cTwinkle[1] = 0.97f; cTwinkle[2] = 0.92f
        } else {
            cTwinkle[0] = cA[0] * 0.85f; cTwinkle[1] = cA[1] * 0.85f; cTwinkle[2] = cA[2] * 0.85f
        }

        GLES20.glViewport(0, 0, viewWidth, viewHeight)
        GLES20.glClearColor(cBg[0], cBg[1], cBg[2], 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (!ready) return

        drawBackground()
        if (vertexCount > 0) drawStar()
    }

    private fun drawBackground() {
        GLES20.glUseProgram(bgProgram)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        quadBuffer.position(0)
        GLES20.glEnableVertexAttribArray(bgPos)
        GLES20.glVertexAttribPointer(bgPos, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
        GLES20.glUniform3f(bgBg, cBg[0], cBg[1], cBg[2])
        GLES20.glUniform3f(bgGlow, cGlow[0], cGlow[1], cGlow[2])
        GLES20.glUniform3f(bgStar, cTwinkle[0], cTwinkle[1], cTwinkle[2])
        GLES20.glUniform2f(bgRes, viewWidth.toFloat(), viewHeight.toFloat())
        GLES20.glUniform1f(bgTime, if (animating) clock else 1.7f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(bgPos)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)
    }

    private fun drawStar() {
        GLES20.glUseProgram(starProgram)

        Matrix.setIdentityM(mModel, 0)
        Matrix.rotateM(mModel, 0, Math.toDegrees(angle.toDouble()).toFloat(), 0f, 1f, 0f)
        val tilt = -5f + 4f * sin(clock * 0.75f)
        Matrix.rotateM(mModel, 0, tilt, 1f, 0f, 0f)
        Matrix.rotateM(mModel, 0, 180f, 0f, 1f, 0f)
        Matrix.rotateM(mModel, 0, -90f, 1f, 0f, 0f)
        Matrix.scaleM(mModel, 0, 0.84f, 0.84f, 0.84f)

        Matrix.setIdentityM(mView, 0)
        Matrix.translateM(mView, 0, 0f, 0f, -5.0f)
        Matrix.perspectiveM(mProj, 0, 32f, viewWidth.toFloat() / viewHeight.toFloat(), 1f, 12f)
        Matrix.multiplyMM(mTemp, 0, mView, 0, mModel, 0)
        Matrix.multiplyMM(mMvp, 0, mProj, 0, mTemp, 0)

        GLES20.glUniformMatrix4fv(starMvp, 1, false, mMvp, 0)
        GLES20.glUniformMatrix4fv(starModel, 1, false, mModel, 0)
        GLES20.glUniform3f(starColorA, cA[0], cA[1], cA[2])
        GLES20.glUniform3f(starColorB, cB[0], cB[1], cB[2])
        GLES20.glUniform3f(starCam, 0f, 0f, 5.0f)

        val buf = vertexBuffer ?: return
        buf.position(0)
        GLES20.glEnableVertexAttribArray(starPos)
        GLES20.glVertexAttribPointer(starPos, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buf)
        buf.position(3)
        GLES20.glEnableVertexAttribArray(starNormal)
        GLES20.glVertexAttribPointer(starNormal, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(starPos)
        GLES20.glDisableVertexAttribArray(starNormal)
        buf.position(0)
    }

    private fun rgb(argb: Int, out: FloatArray) {
        out[0] = ((argb shr 16) and 0xFF) / 255f
        out[1] = ((argb shr 8) and 0xFF) / 255f
        out[2] = (argb and 0xFF) / 255f
    }

    companion object {
        private const val TAG = "PremiumStarGL"
        private const val STRIDE_BYTES = 24

        private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (ok[0] == 0) {
                GLES20.glDeleteProgram(program)
                throw IllegalStateException("GL program link failed: $log")
            }
            return program
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw IllegalStateException("GL shader compile failed: $log")
            }
            return shader
        }

        @Volatile private var meshCache: FloatArray? = null
        private val meshLock = Any()

        /** Parses the binary STL into interleaved (position xyz, normal xyz) triangle vertices, centred and scaled to [-1, 1]. */
        private fun loadStarMesh(context: Context): FloatArray? {
            meshCache?.let { return it }
            synchronized(meshLock) {
                meshCache?.let { return it }
                try {
                    val bytes = context.assets.open("star.stl").use { it.readBytes() }
                    if (bytes.size < 84) return null
                    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    val count = bb.getInt(80)
                    if (count <= 0 || 84L + count.toLong() * 50L > bytes.size) return null

                    var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
                    var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
                    var off = 84
                    for (i in 0 until count) {
                        off += 12
                        for (v in 0 until 3) {
                            val x = bb.getFloat(off)
                            val y = bb.getFloat(off + 4)
                            val z = bb.getFloat(off + 8)
                            off += 12
                            if (x < minX) minX = x
                            if (y < minY) minY = y
                            if (z < minZ) minZ = z
                            if (x > maxX) maxX = x
                            if (y > maxY) maxY = y
                            if (z > maxZ) maxZ = z
                        }
                        off += 2
                    }
                    val cx = (minX + maxX) * 0.5f
                    val cy = (minY + maxY) * 0.5f
                    val cz = (minZ + maxZ) * 0.5f
                    val extent = maxOf(maxX - minX, maxY - minY, maxZ - minZ).coerceAtLeast(1e-4f)
                    val s = 2f / extent

                    val out = FloatArray(count * 18)
                    var o = 0
                    off = 84
                    val p = FloatArray(9)
                    for (i in 0 until count) {
                        var nx = bb.getFloat(off)
                        var ny = bb.getFloat(off + 4)
                        var nz = bb.getFloat(off + 8)
                        off += 12
                        for (v in 0 until 3) {
                            p[v * 3] = bb.getFloat(off)
                            p[v * 3 + 1] = bb.getFloat(off + 4)
                            p[v * 3 + 2] = bb.getFloat(off + 8)
                            off += 12
                        }
                        off += 2
                        var nl = sqrt(nx * nx + ny * ny + nz * nz)
                        if (nl < 1e-6f) {
                            val ux = p[3] - p[0]; val uy = p[4] - p[1]; val uz = p[5] - p[2]
                            val vx = p[6] - p[0]; val vy = p[7] - p[1]; val vz = p[8] - p[2]
                            nx = uy * vz - uz * vy
                            ny = uz * vx - ux * vz
                            nz = ux * vy - uy * vx
                            nl = sqrt(nx * nx + ny * ny + nz * nz)
                        }
                        if (nl < 1e-6f) {
                            nx = 0f; ny = 1f; nz = 0f
                        } else {
                            nx /= nl; ny /= nl; nz /= nl
                        }
                        for (v in 0 until 3) {
                            out[o++] = (p[v * 3] - cx) * s
                            out[o++] = (p[v * 3 + 1] - cy) * s
                            out[o++] = (p[v * 3 + 2] - cz) * s
                            out[o++] = nx
                            out[o++] = ny
                            out[o++] = nz
                        }
                    }
                    meshCache = out
                    return out
                } catch (e: Exception) {
                    Log.e(TAG, "Could not load star.stl", e)
                    return null
                }
            }
        }

        private const val BG_VERTEX = """
attribute vec2 aPos;
void main() {
  gl_Position = vec4(aPos, 0.999, 1.0);
}
"""

        private const val BG_FRAGMENT = """
precision mediump float;
uniform vec3 uBg;
uniform vec3 uGlow;
uniform vec3 uStar;
uniform vec2 uRes;
uniform float uTime;

float hash(vec2 p) {
  return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
  vec2 uv = (gl_FragCoord.xy - 0.5 * uRes) / min(uRes.x, uRes.y);
  float d = length(uv);
  float glow = 1.0 - smoothstep(0.0, 0.66, d);
  vec3 col = mix(uBg, uGlow, glow * glow * 0.42);
  vec2 cell = uv * 16.0;
  vec2 id = floor(cell);
  vec2 f = fract(cell) - 0.5;
  float h = hash(id);
  float twinkle = 0.5 + 0.5 * sin(uTime * (0.7 + h * 2.2) + h * 43.0);
  vec2 shift = vec2(hash(id + vec2(3.1, 5.3)), hash(id + vec2(7.7, 1.3))) - 0.5;
  float dotMask = step(0.86, h) * (1.0 - smoothstep(0.0, 0.14, length(f + shift * 0.5)));
  col += uStar * dotMask * (0.16 + 0.52 * twinkle);
  gl_FragColor = vec4(col, 1.0);
}
"""

        private const val STAR_VERTEX = """
uniform mat4 uMvp;
uniform mat4 uModel;
attribute vec3 aPos;
attribute vec3 aNormal;
varying vec3 vN;
varying vec3 vPos;
void main() {
  vec4 world = uModel * vec4(aPos, 1.0);
  vPos = world.xyz;
  vN = (uModel * vec4(aNormal, 0.0)).xyz;
  gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

        private const val STAR_FRAGMENT = """
precision mediump float;
varying vec3 vN;
varying vec3 vPos;
uniform vec3 uColorA;
uniform vec3 uColorB;
uniform vec3 uCam;
void main() {
  vec3 n = normalize(vN);
  vec3 v = normalize(uCam - vPos);
  vec3 l1 = normalize(vec3(-0.55, 0.8, 0.9));
  vec3 l2 = normalize(vec3(0.65, -0.4, 0.5));
  float d1 = max(dot(n, l1), 0.0);
  float d2 = max(dot(n, l2), 0.0);
  float g = clamp(0.5 + 0.5 * n.y + 0.22 * n.x, 0.0, 1.0);
  vec3 base = mix(uColorA, uColorB, g);
  vec3 col = base * (0.26 + 0.68 * d1 + 0.22 * d2);
  vec3 h = normalize(l1 + v);
  float spec = pow(max(dot(n, h), 0.0), 42.0);
  col += vec3(1.0) * spec * 0.45;
  float rim = pow(1.0 - max(dot(n, v), 0.0), 2.5);
  col += uColorB * rim * 0.38;
  gl_FragColor = vec4(col, 1.0);
}
"""
    }
}
