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
        val surround: Int = 75,
        val bass: Int = 70,
        val dialogue: Int = 60,
        val leveler: Int = 55
    )

    class Holder(
        val dp: DynamicsProcessing?,
        val virt: Virtualizer?,
        val bb: BassBoost?,
        val le: LoudnessEnhancer?
    )

    private val sessions = ConcurrentHashMap<Int, Holder>()
    private val freqs = floatArrayOf(45f, 85f, 150f, 280f, 550f, 1100f, 2400f, 4800f, 8500f, 14500f)

    fun applyToSession(sessionId: Int, s: AtmosSettings) {
        if (sessionId <= 0) return

        if (!s.enabled) {
            sessions[sessionId]?.let {
                try { it.dp?.enabled = false } catch (_: Throwable) {}
                try { it.virt?.enabled = false } catch (_: Throwable) {}
                try { it.bb?.enabled = false } catch (_: Throwable) {}
                try { it.le?.enabled = false } catch (_: Throwable) {}
            }
            return
        }

        val h = sessions.getOrPut(sessionId) {
            val dp = try {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2, true, 10, true, 4, false, 0, true
                ).build()
                DynamicsProcessing(100, sessionId, cfg)
            } catch (_: Throwable) { null }

            val virt = try { Virtualizer(100, sessionId) } catch (_: Throwable) { null }
            val bb = try { BassBoost(100, sessionId) } catch (_: Throwable) { null }
            val le = try { LoudnessEnhancer(sessionId) } catch (_: Throwable) { null }
            Holder(dp, virt, bb, le)
        }

        configure(h, s)
    }

    fun releaseSession(sessionId: Int) {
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

        val base = when (s.profile) {
            1 -> floatArrayOf(6.5f, 7.5f, 4.5f, -1.5f, 0.5f, 2.5f, 4.5f, 3.5f, 4.0f, 3.5f) // Movie
            2 -> floatArrayOf(6.0f, 8.5f, 5.5f, -1.8f, 0.0f, 1.5f, 2.5f, 2.5f, 3.5f, 3.0f) // Music
            3 -> floatArrayOf(5.0f, 6.0f, 3.0f, -2.0f, 0.0f, 2.0f, 4.0f, 5.0f, 4.5f, 3.0f) // Game
            else -> floatArrayOf(5.5f, 7.0f, 4.5f, -1.5f, 0.2f, 2.0f, 3.2f, 3.0f, 3.5f, 2.8f) // Dynamic
        }

        val gains = FloatArray(10)
        gains[0] = (base[0] * (0.35f + bScale * 0.95f)).coerceIn(-6f, 14f)
        gains[1] = (base[1] * (0.35f + bScale * 0.95f)).coerceIn(-6f, 15f)
        gains[2] = (base[2] * (0.35f + bScale * 0.85f)).coerceIn(-6f, 13f)
        gains[3] = base[3]
        gains[4] = base[4]
        gains[5] = base[5] * (0.4f + dScale * 0.9f)
        gains[6] = base[6] * (0.4f + dScale * 1.0f)
        gains[7] = base[7] * (0.4f + dScale * 0.9f)
        gains[8] = base[8] * (0.4f + sScale * 0.9f)
        gains[9] = base[9] * (0.4f + sScale * 0.9f)

        h.dp?.let { dp ->
            try {
                val eq = DynamicsProcessing.Eq(true, true, 10)
                for (i in 0 until 10) eq.setBand(i, DynamicsProcessing.EqBand(true, freqs[i], gains[i]))
                dp.setPreEqAllChannelsTo(eq)

                // Atmos Volume Leveler + Multi-Band Compressor
                val mbc = DynamicsProcessing.Mbc(true, true, 4)
                val compRatio = 2.0f + lScale * 2.2f
                mbc.setBand(0, DynamicsProcessing.MbcBand(true, 180f, 5f, 95f, compRatio, -20f, 6f, -65f, 1.5f, 0f, 1.2f + bScale * 3.0f))
                mbc.setBand(1, DynamicsProcessing.MbcBand(true, 750f, 8f, 105f, compRatio * 0.85f, -18f, 5f, -65f, 1.2f, 0f, lScale * 1.5f))
                mbc.setBand(2, DynamicsProcessing.MbcBand(true, 4200f, 6f, 90f, compRatio * 0.9f, -17f, 5f, -65f, 1.2f, 0f, dScale * 2.0f))
                mbc.setBand(3, DynamicsProcessing.MbcBand(true, 20000f, 4f, 80f, 2.2f, -16f, 5f, -65f, 1.2f, 0f, sScale * 2.0f))
                dp.setMbcAllChannelsTo(mbc)

                val limiter = DynamicsProcessing.Limiter(true, true, 0, 1.0f, 55.0f, 12.0f, -1.0f, 0.0f)
                dp.setLimiterAllChannelsTo(limiter)
                dp.setInputGainAllChannelsTo(-1.0f)
                dp.enabled = true
            } catch (_: Throwable) {}
        }

        h.virt?.let { v ->
            try {
                if (v.strengthSupported) {
                    val str = (s.surround * 10).coerceIn(0, 1000).toShort()
                    v.setStrength(str)
                }
                v.enabled = s.surround > 5
            } catch (_: Throwable) {}
        }

        h.bb?.let { bb ->
            try {
                if (bb.strengthSupported) {
                    bb.setStrength((s.bass * 9.5f).roundToInt().coerceIn(0, 1000).toShort())
                }
                bb.enabled = s.bass > 5
            } catch (_: Throwable) {}
        }

        h.le?.let { le ->
            try {
                le.setTargetGain((s.leveler * 7.5f).roundToInt().coerceIn(0, 750))
                le.enabled = s.leveler > 5
            } catch (_: Throwable) {}
        }
    }
}
