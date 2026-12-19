package com.infinix.dolbyatmos

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
object AtmosDspEngine {

    data class AtmosSettings(
        val enabled: Boolean = true,
        val profile: Int = 0, // 0=Dynamic, 1=Movie, 2=Music, 3=Game
        val surround: Int = 80,
        val bass: Int = 85,
        val dialogue: Int = 65,
        val leveler: Int = 65,
        val globalSession0: Boolean = true
    )

    class Holder(
        val dp: DynamicsProcessing?,
        val virt: Virtualizer?,
        val bb: BassBoost?,
        val le: LoudnessEnhancer?,
        val statusText: String
    )

    private val sessions = ConcurrentHashMap<Int, Holder>()
    private val freqs = floatArrayOf(50f, 90f, 150f, 320f, 600f, 1200f, 2500f, 5000f, 9000f, 14500f)

    @Volatile
    var lastStatus: String = "Belum dijalankan"
        private set

    fun applyToSession(sessionId: Int, s: AtmosSettings): String {
        if (sessionId < 0) return "Session invalid"

        if (!s.enabled) {
            sessions[sessionId]?.let {
                try { it.dp?.enabled = false } catch (_: Throwable) {}
                try { it.virt?.enabled = false } catch (_: Throwable) {}
                try { it.bb?.enabled = false } catch (_: Throwable) {}
                try { it.le?.enabled = false } catch (_: Throwable) {}
            }
            lastStatus = "Nonaktif (Session $sessionId)"
            return lastStatus
        }

        val h = sessions.getOrPut(sessionId) {
            var dpErr = "OK"
            val dp = try {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2, true, 10, true, 4, false, 0, true
                ).build()
                DynamicsProcessing(1000000, sessionId, cfg)
            } catch (t: Throwable) {
                dpErr = t.javaClass.simpleName
                null
            }

            var vErr = "OK"
            val virt = try { Virtualizer(1000000, sessionId) } catch (t: Throwable) {
                vErr = t.javaClass.simpleName; null
            }

            var bErr = "OK"
            val bb = try { BassBoost(1000000, sessionId) } catch (t: Throwable) {
                bErr = t.javaClass.simpleName; null
            }

            var lErr = "OK"
            val le = try { LoudnessEnhancer(sessionId) } catch (t: Throwable) {
                lErr = t.javaClass.simpleName; null
            }

            val st = "Sid=$sessionId | EQ:$dpErr | 3D:$vErr | Bass:$bErr | Loud:$lErr"
            Holder(dp, virt, bb, le, st)
        }

        configure(h, s)
        lastStatus = h.statusText
        return lastStatus
    }

    fun releaseSession(sessionId: Int) {
        if (sessionId == 0) return
        val h = sessions.remove(sessionId) ?: return
        try { h.dp?.release() } catch (_: Throwable) {}
        try { h.virt?.release() } catch (_: Throwable) {}
        try { h.bb?.release() } catch (_: Throwable) {}
        try { h.le?.release() } catch (_: Throwable) {}
    }

    private fun configure(h: Holder, s: AtmosSettings) {
        val bScale = s.bass / 100f
        val dScale = s.dialogue / 100f
        val sScale = s.surround / 100f
        val lScale = s.leveler / 100f

        // Kurva tegas & berasa di speaker HP maupun headset
        val base = when (s.profile) {
            1 -> floatArrayOf(8.5f, 11.5f, 8.0f, -3.5f, 0.5f, 3.0f, 5.5f, 4.5f, 5.5f, 4.5f) // Movie
            2 -> floatArrayOf(9.0f, 12.5f, 9.5f, -3.8f, 0.0f, 2.0f, 3.5f, 3.5f, 5.5f, 4.5f) // Music
            3 -> floatArrayOf(6.5f, 9.0f, 5.5f, -3.0f, 0.5f, 3.0f, 5.5f, 6.5f, 6.0f, 4.0f)  // Game
            else -> floatArrayOf(8.0f, 11.5f, 8.5f, -3.5f, 0.5f, 2.5f, 4.5f, 4.5f, 5.0f, 4.0f) // Dynamic
        }

        val gains = FloatArray(10)
        gains[0] = (base[0] * (0.25f + bScale * 1.05f)).coerceIn(-6f, 15f)
        gains[1] = (base[1] * (0.25f + bScale * 1.05f)).coerceIn(-6f, 15f)
        gains[2] = (base[2] * (0.25f + bScale * 0.95f)).coerceIn(-6f, 14f)
        gains[3] = base[3]
        gains[4] = base[4]
        gains[5] = base[5] * (0.3f + dScale * 1.0f)
        gains[6] = base[6] * (0.3f + dScale * 1.0f)
        gains[7] = base[7] * (0.3f + dScale * 1.0f)
        gains[8] = base[8] * (0.3f + sScale * 1.0f)
        gains[9] = base[9] * (0.3f + sScale * 1.0f)

        h.dp?.let { dp ->
            try {
                val eq = DynamicsProcessing.Eq(true, true, 10)
                for (i in 0 until 10) eq.setBand(i, DynamicsProcessing.EqBand(true, freqs[i], gains[i]))
                dp.setPreEqAllChannelsTo(eq)

                val mbc = DynamicsProcessing.Mbc(true, true, 4)
                val ratio = 2.4f + lScale * 2.2f
                mbc.setBand(0, DynamicsProcessing.MbcBand(true, 190f, 4f, 90f, ratio, -22f, 6f, -65f, 1.5f, 0f, 2.0f + bScale * 4.5f))
                mbc.setBand(1, DynamicsProcessing.MbcBand(true, 750f, 8f, 105f, ratio * 0.8f, -19f, 5f, -65f, 1.2f, 0f, lScale * 2.5f))
                mbc.setBand(2, DynamicsProcessing.MbcBand(true, 4500f, 6f, 90f, ratio * 0.85f, -18f, 5f, -65f, 1.2f, 0f, dScale * 3.0f))
                mbc.setBand(3, DynamicsProcessing.MbcBand(true, 20000f, 4f, 80f, 2.2f, -17f, 5f, -65f, 1.2f, 0f, sScale * 3.0f))
                dp.setMbcAllChannelsTo(mbc)

                val limiter = DynamicsProcessing.Limiter(true, true, 0, 1.0f, 50.0f, 12.0f, -0.5f, 0.0f)
                dp.setLimiterAllChannelsTo(limiter)
                dp.setInputGainAllChannelsTo(0.0f)
                dp.enabled = true
            } catch (_: Throwable) {}
        }

        h.virt?.let { v ->
            try {
                if (v.strengthSupported) v.setStrength((s.surround * 10).coerceIn(0, 1000).toShort())
                v.enabled = s.surround > 5
            } catch (_: Throwable) {}
        }

        h.bb?.let { bb ->
            try {
                if (bb.strengthSupported) bb.setStrength((s.bass * 10).coerceIn(0, 1000).toShort())
                bb.enabled = s.bass > 5
            } catch (_: Throwable) {}
        }

        h.le?.let { le ->
            try {
                le.setTargetGain((s.leveler * 9.5f).roundToInt().coerceIn(0, 950))
                le.enabled = s.leveler > 5
            } catch (_: Throwable) {}
        }
    }
}
