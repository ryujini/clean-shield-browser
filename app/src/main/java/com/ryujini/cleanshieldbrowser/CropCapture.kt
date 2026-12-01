package com.ryujini.cleanshieldbrowser

import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 화면의 **한 부분(영상 뷰)만 잘라** 부호화기 표면으로 그려 주는 도우미 (v2.1.8, 요구사항 5).
 *
 * MediaProjection 은 늘 **화면 전체**를 표면으로 보냅니다. 그래서 그대로 녹화하면 위·아래의
 * 검은 띠, 상태바, `⏹` 단추까지 영상에 찍힙니다. 이 클래스는
 *
 *   화면 전체 → SurfaceTexture → (자른 부분만 그리는 GL 프로그램) → 부호화기 입력 표면
 *
 * 순서로 그려, 순수 영상 영역([crop])만 MP4 에 담기게 합니다.
 *
 * 자르는 일은 꼭짓점의 텍스처 좌표로 합니다. 잘라 낼 네모는 화면 가운데를 기준으로 대칭이라,
 * SurfaceTexture 가 알려 주는 변환 행렬(회전·뒤집기)이 어느 쪽이든 같은 영역이 잘립니다.
 *
 * GL 을 못 쓰는 기기·상황에서는 [start] 가 false 를 돌려주고, 부르는 쪽([ScreenRecorder])이
 * 화면 전체를 그대로 녹화하는 예전 방식으로 내려갑니다(녹화가 아예 실패하지 않게).
 */
class CropCapture(
    private val projection: MediaProjection,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val densityDpi: Int,
    private val crop: Rect,
    private val target: Surface,
    /**
     * v2.2.2 (요구사항 1): 부호화기(입력 표면)의 가로·세로. 잘라 낸 영역을 이 크기에 그립니다.
     * 기본값은 잘라 낸 영역 크기입니다.
     */
    private val outWidth: Int = crop.width(),
    private val outHeight: Int = crop.height()
) {

    private companion object {
        const val START_TIMEOUT_SEC = 3L
        const val POSITION_SIZE = 2
        const val TEX_SIZE = 2
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var textureId = 0
    private var positionLoc = 0
    private var texCoordLoc = 0
    private var stMatrixLoc = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var sourceSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    private var running = false

    private val stMatrix = FloatArray(16)
    private val vertexBuffer: FloatBuffer = floatBuffer(
        floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    )

    /** 잘라 낼 네모를 화면 기준 0~1 좌표로(왼, 위, 오른, 아래, 위가 0). */
    private val leftRatio = (crop.left.toFloat() / screenWidth).coerceIn(0f, 1f)
    private val topRatio = (crop.top.toFloat() / screenHeight).coerceIn(0f, 1f)
    private val rightRatio = (crop.right.toFloat() / screenWidth).coerceIn(0f, 1f)
    private val bottomRatio = (crop.bottom.toFloat() / screenHeight).coerceIn(0f, 1f)

    /** GL 은 아래가 0 이라, 위/아래를 뒤집어 텍스처 좌표를 만듭니다. */
    private val texBuffer: FloatBuffer = floatBuffer(
        floatArrayOf(
            leftRatio, 1f - bottomRatio,
            rightRatio, 1f - bottomRatio,
            leftRatio, 1f - topRatio,
            rightRatio, 1f - topRatio
        )
    )

    /** 준비를 마치고 첫 화면을 기다리는 중인지. */
    val isRunning: Boolean
        get() = running

    /**
     * 자른 영역을 그리기 시작합니다. 준비에 실패하면 false 를 돌려주고 스스로 정리합니다.
     */
    fun start(): Boolean {
        val worker = HandlerThread("jini-record-crop").apply { start() }
        thread = worker
        handler = Handler(worker.looper)
        val latch = CountDownLatch(1)
        var ok = false
        handler?.post {
            ok = try {
                setup()
                true
            } catch (t: Throwable) {
                false
            }
            latch.countDown()
        }
        try {
            latch.await(START_TIMEOUT_SEC, TimeUnit.SECONDS)
        } catch (t: Throwable) {
        }
        if (!ok) {
            stop()
            return false
        }
        running = true
        return true
    }

    /** 그리기를 멈추고 모든 자원을 놓습니다. */
    fun stop() {
        running = false
        val worker = handler
        val done = CountDownLatch(1)
        if (worker != null) {
            worker.post {
                try {
                    release()
                } catch (t: Throwable) {
                }
                done.countDown()
            }
            try {
                done.await(2, TimeUnit.SECONDS)
            } catch (t: Throwable) {
            }
        } else {
            try {
                release()
            } catch (t: Throwable) {
            }
        }
        try {
            thread?.quitSafely()
        } catch (t: Throwable) {
        }
        thread = null
        handler = null
    }

    // ---------------------------------------------------------------- 준비

    private fun setup() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("no display")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw IllegalStateException("eglInitialize failed")
        }
        val config = chooseConfig() ?: throw IllegalStateException("no config")
        eglContext = EGL14.eglCreateContext(
            eglDisplay,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0
        )
        if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("no context")
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            config,
            target,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("no surface")
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw IllegalStateException("eglMakeCurrent failed")
        }
        buildProgram()
        buildTexture()
    }

    private fun chooseConfig(): EGLConfig? {
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val ok = EGL14.eglChooseConfig(eglDisplay, attributes, 0, configs, 0, 1, count, 0)
        return if (ok && count[0] > 0) configs[0] else null
    }

    private fun buildProgram() {
        val vertex = compile(
            GLES20.GL_VERTEX_SHADER,
            """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uSTMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uSTMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
            """.trimIndent()
        )
        val fragment = compile(
            GLES20.GL_FRAGMENT_SHADER,
            """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
            """.trimIndent()
        )
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) throw IllegalStateException("link failed")
        positionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
        stMatrixLoc = GLES20.glGetUniformLocation(program, "uSTMatrix")
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("shader: " + log)
        }
        return shader
    }

    private fun buildTexture() {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE
        )
        val texture = SurfaceTexture(textureId)
        texture.setDefaultBufferSize(screenWidth, screenHeight)
        texture.setOnFrameAvailableListener({ drawFrame() }, handler)
        surfaceTexture = texture
        val surface = Surface(texture)
        sourceSurface = surface
        // 화면 전체를 이 표면으로 받아 옵니다(자르기는 위의 텍스처 좌표가 합니다).
        virtualDisplay = projection.createVirtualDisplay(
            "지니브라우저 녹화",
            screenWidth,
            screenHeight,
            if (densityDpi > 0) densityDpi else 320,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface,
            null,
            handler
        )
        if (virtualDisplay == null) throw IllegalStateException("no virtual display")
    }

    // ---------------------------------------------------------------- 그리기

    private fun drawFrame() {
        if (!running) return
        val texture = surfaceTexture ?: return
        try {
            texture.updateTexImage()
        } catch (t: Throwable) {
            return
        }
        texture.getTransformMatrix(stMatrix)
        try {
            // v2.2.2 (요구사항 1): 부호화기 크기와 같은 판에 그립니다. 예전에는 잘라 낸 영역
            // 크기로 그려서, 화면 크기의 부호화기에서는 나머지가 검은 여백으로 남았습니다.
            GLES20.glViewport(0, 0, outWidth, outHeight)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(stMatrixLoc, 1, false, stMatrix, 0)
            GLES20.glEnableVertexAttribArray(positionLoc)
            GLES20.glVertexAttribPointer(positionLoc, POSITION_SIZE, GLES20.GL_FLOAT, false, 0, vertexBuffer)
            GLES20.glEnableVertexAttribArray(texCoordLoc)
            GLES20.glVertexAttribPointer(texCoordLoc, TEX_SIZE, GLES20.GL_FLOAT, false, 0, texBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(positionLoc)
            GLES20.glDisableVertexAttribArray(texCoordLoc)
            android.opengl.EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, texture.timestamp)
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        } catch (t: Throwable) {
            // 한 장면을 못 그려도 녹화는 이어 갑니다.
        }
    }

    // ---------------------------------------------------------------- 정리

    private fun release() {
        running = false
        try {
            virtualDisplay?.release()
        } catch (t: Throwable) {
        }
        virtualDisplay = null
        try {
            surfaceTexture?.setOnFrameAvailableListener(null)
        } catch (t: Throwable) {
        }
        try {
            surfaceTexture?.release()
        } catch (t: Throwable) {
        }
        surfaceTexture = null
        try {
            sourceSurface?.release()
        } catch (t: Throwable) {
        }
        sourceSurface = null
        try {
            EGL14.eglMakeCurrent(
                eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
            )
        } catch (t: Throwable) {
        }
        try {
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
        } catch (t: Throwable) {
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        try {
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
        } catch (t: Throwable) {
        }
        eglContext = EGL14.EGL_NO_CONTEXT
        try {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(eglDisplay)
        } catch (t: Throwable) {
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        try {
            if (program != 0) GLES20.glDeleteProgram(program)
        } catch (t: Throwable) {
        }
        program = 0
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(values)
        buffer.position(0)
        return buffer
    }
}
