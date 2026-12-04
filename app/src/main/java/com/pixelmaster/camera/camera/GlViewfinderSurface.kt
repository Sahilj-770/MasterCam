package com.pixelmaster.camera.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class GlViewfinderRenderer(
    private val onCameraSurfaceReady: (SurfaceTexture) -> Unit,
    private val onCameraSurfaceDestroyed: () -> Unit
) : TextureView.SurfaceTextureListener {

    companion object {
        private const val TAG = "GlViewfinderRenderer"

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
                vScreenUv = aPosition.xy * 0.5 + 0.5;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            uniform samplerExternalOES uTexture;
            uniform vec2 uTexelStep;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uWarmth;
            uniform float uTint;
            uniform float uShadowLift;
            uniform float uHighlightRolloff;
            uniform float uVignette;
            uniform float uMonochrome;
            uniform float uZebras;
            uniform float uPeaking;

            float gradeChannel(float xIn) {
                float x = clamp(xIn, 0.0, 1.0);
                x = clamp(x + uShadowLift * (1.0 - x) * (1.0 - x), 0.0, 1.0);
                if (uHighlightRolloff > 0.0 && x > 0.65) {
                    float t = (x - 0.65) / 0.35;
                    x -= uHighlightRolloff * 0.22 * t * t;
                }
                return clamp((x - 0.5) * uContrast + 0.5, 0.0, 1.0);
            }

            float lumaOf(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }

            void main() {
                vec3 raw = texture2D(uTexture, vTexCoord).rgb;
                float rawLuma = lumaOf(raw);

                vec3 c;
                c.r = gradeChannel(raw.r + uWarmth * 0.65);
                c.g = gradeChannel(raw.g + uTint * 0.45);
                c.b = gradeChannel(raw.b - uWarmth * 0.65);

                if (uMonochrome > 0.5) {
                    float m = dot(c, vec3(0.26, 0.62, 0.12));
                    c = vec3(m);
                } else {
                    float l = lumaOf(c);
                    c = clamp(mix(vec3(l), c, uSaturation), 0.0, 1.0);
                }

                if (uVignette > 0.001) {
                    vec2 d = vScreenUv - vec2(0.5);
                    float dist2 = dot(d, d) * 2.3;
                    float falloff = clamp(1.0 - uVignette * dist2, 0.35, 1.0);
                    c *= falloff;
                }

                if (uZebras > 0.5 && rawLuma >= 0.94) {
                    float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) * 0.075));
                    c = mix(c, vec3(0.98, 0.72, 0.18), stripe * 0.65);
                }

                if (uPeaking > 0.5) {
                    float lL = lumaOf(texture2D(uTexture, vTexCoord - vec2(uTexelStep.x, 0.0)).rgb);
                    float lR = lumaOf(texture2D(uTexture, vTexCoord + vec2(uTexelStep.x, 0.0)).rgb);
                    float lU = lumaOf(texture2D(uTexture, vTexCoord + vec2(0.0, uTexelStep.y)).rgb);
                    float lD = lumaOf(texture2D(uTexture, vTexCoord - vec2(0.0, uTexelStep.y)).rgb);
                    float edge = abs(lR - lL) + abs(lU - lD);
                    if (edge > 0.16) {
                        float strength = clamp((edge - 0.16) * 3.0, 0.0, 1.0);
                        c = mix(c, vec3(0.32, 0.92, 0.98), strength * 0.85);
                    }
                }

                gl_FragColor = vec4(c, 1.0);
            }
        """

        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )

        private val TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
    }

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var oesTexId = 0
    private var cameraInputTexture: SurfaceTexture? = null

    private var viewportWidth = 1080
    private var viewportHeight = 1440
    private var bufferSize = Size(1440, 1080)

    @Volatile
    private var currentGrade = EffectiveGradeParams(
        contrast = 1f, saturation = 1f, warmth = 0f, tint = 0f,
        shadowLift = 0f, highlightRolloff = 0f, vignette = 0f, monochrome = false
    )

    @Volatile
    private var zebrasEnabled = false

    @Volatile
    private var peakingEnabled = false
    @Volatile
    private var displayRotationDeg = 0

    private val texMatrix = FloatArray(16).apply {
        android.opengl.Matrix.setIdentityM(this, 0)
    }
    private val rotatedTexMatrix = FloatArray(16)
    private val tempRotMatrix = FloatArray(16)

    private val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(QUAD_COORDS); position(0) }
    private val texBuf: FloatBuffer = ByteBuffer.allocateDirect(TEX_COORDS.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(TEX_COORDS); position(0) }

    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uTexMatrixLoc = -1
    private var uTextureLoc = -1
    private var uTexelStepLoc = -1
    private var uContrastLoc = -1
    private var uSaturationLoc = -1
    private var uWarmthLoc = -1
    private var uTintLoc = -1
    private var uShadowLiftLoc = -1
    private var uHighlightRolloffLoc = -1
    private var uVignetteLoc = -1
    private var uMonochromeLoc = -1
    private var uZebrasLoc = -1
    private var uPeakingLoc = -1

    fun updateGradeAndOverlays(
        grade: EffectiveGradeParams,
        zebras: Boolean,
        peaking: Boolean
    ) {
        currentGrade = grade
        zebrasEnabled = zebras
        peakingEnabled = peaking
        glHandler?.post { drawCurrentFrame(updateTexImage = false) }
    }

    fun updateCameraBufferSize(size: Size) {
        bufferSize = size
        glHandler?.post {
            cameraInputTexture?.setDefaultBufferSize(size.width, size.height)
        }
    }

    fun updateDisplayRotation(degrees: Int) {
        val norm = ((degrees % 360) + 360) % 360
        if (displayRotationDeg != norm) {
            displayRotationDeg = norm
            glHandler?.post { drawCurrentFrame(updateTexImage = false) }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        val thread = HandlerThread("GlViewfinderThread").apply { start() }
        val handler = Handler(thread.looper)
        glThread = thread
        glHandler = handler

        handler.post {
            initEgl(surface)
            initProgram()
            val tex = createOesTexture()
            oesTexId = tex
            val inputTex = SurfaceTexture(tex).apply {
                setDefaultBufferSize(bufferSize.width, bufferSize.height)
                setOnFrameAvailableListener({
                    drawCurrentFrame(updateTexImage = true)
                }, handler)
            }
            cameraInputTexture = inputTex
            onCameraSurfaceReady(inputTex)
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        glHandler?.post {
            GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
            drawCurrentFrame(updateTexImage = false)
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        onCameraSurfaceDestroyed()
        val handler = glHandler
        val thread = glThread
        glHandler = null
        glThread = null

        if (handler != null && thread != null) {
            val latch = CountDownLatch(1)
            handler.post {
                releaseGl()
                latch.countDown()
            }
            try {
                latch.await(500, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
            }
            thread.quitSafely()
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun initEgl(outputSurface: SurfaceTexture) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        val config = configs[0] ?: throw IllegalStateException("No matching EGLConfig found")

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        val surface = EGL14.eglCreateWindowSurface(display, config, outputSurface, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)

        eglDisplay = display
        eglContext = context
        eglSurface = surface
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    private fun initProgram() {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        GLES20.glDeleteShader(vShader)
        GLES20.glDeleteShader(fShader)

        program = prog
        aPositionLoc = GLES20.glGetAttribLocation(prog, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(prog, "aTexCoord")
        uTexMatrixLoc = GLES20.glGetUniformLocation(prog, "uTexMatrix")
        uTextureLoc = GLES20.glGetUniformLocation(prog, "uTexture")
        uTexelStepLoc = GLES20.glGetUniformLocation(prog, "uTexelStep")
        uContrastLoc = GLES20.glGetUniformLocation(prog, "uContrast")
        uSaturationLoc = GLES20.glGetUniformLocation(prog, "uSaturation")
        uWarmthLoc = GLES20.glGetUniformLocation(prog, "uWarmth")
        uTintLoc = GLES20.glGetUniformLocation(prog, "uTint")
        uShadowLiftLoc = GLES20.glGetUniformLocation(prog, "uShadowLift")
        uHighlightRolloffLoc = GLES20.glGetUniformLocation(prog, "uHighlightRolloff")
        uVignetteLoc = GLES20.glGetUniformLocation(prog, "uVignette")
        uMonochromeLoc = GLES20.glGetUniformLocation(prog, "uMonochrome")
        uZebrasLoc = GLES20.glGetUniformLocation(prog, "uZebras")
        uPeakingLoc = GLES20.glGetUniformLocation(prog, "uPeaking")
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            Log.e(TAG, "Shader compile error: $log")
        }
        return shader
    }

    private fun createOesTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun drawCurrentFrame(updateTexImage: Boolean) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE || program == 0) return
        val inputTex = cameraInputTexture ?: return

        try {
            if (updateTexImage) {
                inputTex.updateTexImage()
                inputTex.getTransformMatrix(texMatrix)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "updateTexImage skipped", e)
            return
        }

        GLES20.glClearColor(0.04f, 0.043f, 0.05f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES20.glUniform1i(uTextureLoc, 0)
        val matrixToUpload = if (displayRotationDeg == 0) {
            texMatrix
        } else {
            android.opengl.Matrix.setIdentityM(tempRotMatrix, 0)
            android.opengl.Matrix.translateM(tempRotMatrix, 0, 0.5f, 0.5f, 0f)
            android.opengl.Matrix.rotateM(tempRotMatrix, 0, -displayRotationDeg.toFloat(), 0f, 0f, 1f)
            android.opengl.Matrix.translateM(tempRotMatrix, 0, -0.5f, -0.5f, 0f)
            android.opengl.Matrix.multiplyMM(rotatedTexMatrix, 0, texMatrix, 0, tempRotMatrix, 0)
            rotatedTexMatrix
        }
        GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, matrixToUpload, 0)
        GLES20.glUniform2f(
            uTexelStepLoc,
            1.5f / bufferSize.width.coerceAtLeast(1),
            1.5f / bufferSize.height.coerceAtLeast(1)
        )

        val g = currentGrade
        GLES20.glUniform1f(uContrastLoc, g.contrast)
        GLES20.glUniform1f(uSaturationLoc, g.saturation)
        GLES20.glUniform1f(uWarmthLoc, g.warmth)
        GLES20.glUniform1f(uTintLoc, g.tint)
        GLES20.glUniform1f(uShadowLiftLoc, g.shadowLift)
        GLES20.glUniform1f(uHighlightRolloffLoc, g.highlightRolloff)
        GLES20.glUniform1f(uVignetteLoc, g.vignette)
        GLES20.glUniform1f(uMonochromeLoc, if (g.monochrome) 1f else 0f)
        GLES20.glUniform1f(uZebrasLoc, if (zebrasEnabled) 1f else 0f)
        GLES20.glUniform1f(uPeakingLoc, if (peakingEnabled) 1f else 0f)

        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuf)

        texBuf.position(0)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texBuf)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)
        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun releaseGl() {
        try {
            cameraInputTexture?.setOnFrameAvailableListener(null)
            cameraInputTexture?.release()
            cameraInputTexture = null
            if (oesTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTexId), 0)
                oesTexId = 0
            }
            if (program != 0) {
                GLES20.glDeleteProgram(program)
                program = 0
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Error releasing GL resources", e)
        } finally {
            eglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }
}
