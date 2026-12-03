package com.ryujini.cleanshieldbrowser

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * VPN 터널의 **실제 체감 속도** 재기 (v2.3.3).
 *
 * VPNGate 목록의 `Speed`·`Ping`·`Score` 는 서버가 스스로 신고한 값이라, 붙어 보면 전혀 다를 때가
 * 많습니다. 그래서 연결된 뒤에는 목록 숫자를 믿지 않고 **실제로 작은 파일을 받아 보며** 속도와
 * 지연을 잽니다.
 *
 * - 지연: 작은 응답(204)을 한 번 받기까지 걸린 시간
 * - 속도: 300KB 를 받는 데 걸린 시간으로 계산한 kbps
 *
 * 트래픽을 아끼려고 35초에 한 번, 300KB 만 받습니다(동영상 한 편보다 훨씬 적습니다).
 * 잴 수 없으면(요청 실패) [Result] 대신 null 을 돌려주고, 부르는 쪽은 **판단을 미룹니다**
 * (한 번 실패했다고 느린 서버로 몰지 않습니다).
 */
object VpnSpeedProbe {

    /** 이보다 느리면 "느려졌다"로 봅니다. */
    const val SLOW_KBPS = 700

    /** 이보다 지연이 크면 "느려졌다"로 봅니다. */
    const val SLOW_LATENCY_MS = 400

    /** 한 번에 받아 보는 양 (300KB). */
    const val PROBE_BYTES = 300_000

    /** 다시 재기까지의 간격. */
    const val INTERVAL_MS = 35_000L

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** 잰 값. [kbps]·[latencyMs] 는 0 이면 그 항목을 재지 못한 것입니다. */
    data class Result(val kbps: Int, val latencyMs: Int, val at: Long) {

        /** 화면에 보여 줄 한 줄 (예: `4.2 Mbps · 120ms`). */
        val summary: String
            get() {
                val speed = when {
                    kbps <= 0 -> "-"
                    kbps >= 1000 -> String.format(Locale.KOREA, "%.1f Mbps", kbps / 1000.0)
                    else -> kbps.toString() + " kbps"
                }
                val ping = if (latencyMs > 0) latencyMs.toString() + "ms" else "-"
                return speed + " · " + ping
            }
    }

    /** 받은 양과 걸린 시간으로 kbps 를 셉니다(0 보다 작은 시간은 0.001초로 봅니다). */
    fun kbpsOf(bytes: Long, elapsedMs: Long): Int {
        if (bytes <= 0) return 0
        val ms = if (elapsedMs <= 0) 1L else elapsedMs
        return (bytes * 8 / ms).toInt()
    }

    /** 느려졌는지. 잰 값이 없으면 false(모르는 것을 느리다고 하지 않습니다). */
    fun isSlow(result: Result?): Boolean {
        if (result == null) return false
        if (result.kbps in 1 until SLOW_KBPS) return true
        if (result.latencyMs > SLOW_LATENCY_MS) return true
        return false
    }

    /** 화면에 보여 줄 한 줄. 잰 값이 없으면 빈 문자열. */
    fun label(result: Result?): String = result?.summary ?: ""

    /**
     * 지금 터널로 실제 속도·지연을 잽니다. 결과는 메인 스레드로 돌려줍니다.
     * 두 요청 모두 실패하면 null(=알 수 없음)입니다.
     */
    fun measure(context: Context?, onDone: (Result?) -> Unit) {
        val post: (Result?) -> Unit = { value ->
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(value) }
        }
        if (context == null || !NetGate.allowed(context)) {
            post(null)
            return
        }
        Thread {
            val latency = measureLatency()
            val kbps = measureDownload()
            val now = System.currentTimeMillis()
            val result = when {
                kbps > 0 -> Result(kbps = kbps, latencyMs = latency, at = now)
                latency > 0 -> Result(kbps = 0, latencyMs = latency, at = now)
                else -> null
            }
            post(result)
        }.start()
    }

    /** 작은 204 응답을 받기까지의 시간(ms). 실패하면 0. */
    private fun measureLatency(): Int {
        return try {
            val request = Request.Builder()
                .url("https://www.google.com/generate_204")
                .header("User-Agent", UA)
                .build()
            val started = System.currentTimeMillis()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return 0
                (System.currentTimeMillis() - started).toInt()
            }
        } catch (t: Throwable) {
            0
        }
    }

    /** 300KB 를 받아 kbps 를 셉니다. 실패하면 0. */
    private fun measureDownload(): Int {
        return try {
            val request = Request.Builder()
                .url("https://speed.cloudflare.com/__down?bytes=" + PROBE_BYTES)
                .header("User-Agent", UA)
                .build()
            val started = System.currentTimeMillis()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return 0
                val body = response.body ?: return 0
                var bytes = 0L
                val buffer = ByteArray(16 * 1024)
                body.byteStream().use { stream ->
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        bytes += read
                    }
                }
                kbpsOf(bytes, System.currentTimeMillis() - started)
            }
        } catch (t: Throwable) {
            0
        }
    }

    private const val UA = "JiniBrowser/2.3.3"
}
