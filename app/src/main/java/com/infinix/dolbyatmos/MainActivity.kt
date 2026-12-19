package com.infinix.dolbyatmos

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var statusText: TextView
    private var testRunning = false
    private var testThread: Thread? = null
    private var testTrack: AudioTrack? = null

    @SuppressLint("WorldReadableFiles")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = try {
            @Suppress("DEPRECATION")
            getSharedPreferences("dolby_atmos_prefs", Context.MODE_WORLD_READABLE)
        } catch (_: SecurityException) {
            getSharedPreferences("dolby_atmos_prefs", Context.MODE_PRIVATE)
        }

        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#070B14")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 64)
        }

        root.addView(TextView(this).apply {
            text = "DOLBY ATMOS DSP"
            setTextColor(Color.parseColor("#00B4FF"))
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        })
        root.addView(TextView(this).apply {
            text = "Global Session 0 + Spatial 3D + 10-Band MBC"
            setTextColor(Color.parseColor("#8A96B0"))
            textSize = 12.5f
            setPadding(0, 4, 0, 20)
        })

        statusText = TextView(this).apply {
            text = "Status DSP: Menyiapkan..."
            setTextColor(Color.parseColor("#7CE8FF"))
            textSize = 12f
            setPadding(28, 22, 28, 22)
            background = GradientDrawable().apply {
                cornerRadius = 22f
                setColor(Color.parseColor("#10192B"))
            }
        }
        root.addView(statusText)

        val powerSwitch = Switch(this).apply {
            text = "Aktifkan Dolby Atmos DSP"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(0, 26, 0, 0)
            isChecked = prefs.getBoolean("enabled", true)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean("enabled", c).apply()
                applyLiveAndGlobal()
            }
        }
        root.addView(powerSwitch)

        val globalSwitch = Switch(this).apply {
            text = "Mode Global Session 0 (Semua App & TikTok)"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setPadding(0, 16, 0, 0)
            isChecked = prefs.getBoolean("global0", true)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean("global0", c).apply()
                applyLiveAndGlobal()
            }
        }
        root.addView(globalSwitch)

        root.addView(TextView(this).apply {
            text = "Pilih Profil Audio"
            setTextColor(Color.parseColor("#A5B1C8"))
            textSize = 13.5f
            setPadding(0, 28, 0, 12)
        })

        val profiles = listOf("Dynamic", "Movie", "Music", "Game")
        val profileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val profileBtns = mutableListOf<Button>()

        val refreshProfiles = {
            val cur = prefs.getInt("profile", 0)
            profileBtns.forEachIndexed { idx, b ->
                b.background = GradientDrawable().apply {
                    cornerRadius = 24f
                    setColor(if (idx == cur) Color.parseColor("#008CFF") else Color.parseColor("#131B2E"))
                }
            }
        }

        profiles.forEachIndexed { idx, name ->
            val btn = Button(this).apply {
                text = name; setTextColor(Color.WHITE); textSize = 12f; isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = 10
                }
                setOnClickListener {
                    prefs.edit().putInt("profile", idx).apply()
                    refreshProfiles()
                    applyLiveAndGlobal()
                }
            }
            profileBtns.add(btn)
            profileRow.addView(btn)
        }
        refreshProfiles()
        root.addView(profileRow)

        addSlider(root, "Surround Virtualizer (Efek 3D)", "surround", 80)
        addSlider(root, "Bass Enhancer (Dentuman Bass)", "bass", 85)
        addSlider(root, "Dialogue Enhancer (Jernih Vokal)", "dialogue", 65)
        addSlider(root, "Volume Leveler (Power Keras)", "leveler", 65)

        lateinit var testBtn: Button
        testBtn = Button(this).apply {
            text = "Putar Tes Suara 3D + Bass Langsung"
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = GradientDrawable().apply { cornerRadius = 30f; setColor(Color.parseColor("#00A86B")) }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 34 }
            setOnClickListener {
                if (testRunning) {
                    stopTestAudio()
                    testBtn.text = "Putar Tes Suara 3D + Bass Langsung"
                    (testBtn.background as GradientDrawable).setColor(Color.parseColor("#00A86B"))
                } else {
                    startTestAudio()
                    testBtn.text = "Hentikan Tes Suara"
                    (testBtn.background as GradientDrawable).setColor(Color.parseColor("#E53935"))
                }
            }
        }
        root.addView(testBtn)

        root.addView(TextView(this).apply {
            text = "\nPenting:\n1. Uninstall APK lama dulu sebelum install v2.\n2. Di LSPosed Scope, centang System UI + TikTok + IG + YouTube.\n3. Lihat kotak Status DSP di atas untuk cek apakah EQ/3D diterima HP Anda."
            setTextColor(Color.parseColor("#8A96B0"))
            textSize = 12.5f
            setPadding(0, 22, 0, 0)
        })

        scroll.addView(root)
        setContentView(scroll)
        applyLiveAndGlobal()
    }

    private fun addSlider(parent: LinearLayout, title: String, key: String, defVal: Int) {
        val label = TextView(this).apply {
            text = "$title: ${prefs.getInt(key, defVal)}%"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setPadding(0, 28, 0, 8)
        }
        val seek = SeekBar(this).apply {
            max = 100
            progress = prefs.getInt(key, defVal)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                    label.text = "$title: $v%"
                    prefs.edit().putInt(key, v).apply()
                    applyLiveAndGlobal()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        parent.addView(label)
        parent.addView(seek)
    }

    private fun readSettings() = AtmosDspEngine.AtmosSettings(
        enabled = prefs.getBoolean("enabled", true),
        profile = prefs.getInt("profile", 0),
        surround = prefs.getInt("surround", 80),
        bass = prefs.getInt("bass", 85),
        dialogue = prefs.getInt("dialogue", 65),
        leveler = prefs.getInt("leveler", 65),
        globalSession0 = prefs.getBoolean("global0", true)
    )

    private fun applyLiveAndGlobal() {
        val s = readSettings()
        val gStatus = if (s.globalSession0) AtmosDspEngine.applyToSession(0, s) else "Global0: Off"
        val sid = testTrack?.audioSessionId ?: 0
        val tStatus = if (sid > 0) "\nTest: " + AtmosDspEngine.applyToSession(sid, s) else ""
        statusText.text = "Status DSP: $gStatus$tStatus"
    }

    private fun startTestAudio() {
        testRunning = true
        val sr = 44100
        val minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf.coerceAtLeast(8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        testTrack = track
        applyLiveAndGlobal()
        track.play()

        testThread = Thread {
            val beatSamples = sr / 2
            val pcm = ShortArray(beatSamples * 2)
            var step = 0
            while (testRunning) {
                val panPhase = step * 0.7
                step++
                val panL = (0.5 + 0.42 * sin(panPhase)).coerceIn(0.08, 0.92)
                val panR = 1.0 - panL
                for (i in 0 until beatSamples) {
                    val t = i.toDouble() / sr
                    val kickF = 55.0 + 100.0 * exp(-t * 25.0)
                    val centerBass = sin(2.0 * Math.PI * kickF * t) * exp(-t * 7.5) * 0.65 +
                        sin(2.0 * Math.PI * 82.0 * t) * exp(-t * 2.5) * 0.42
                    val spatialChord = (sin(2.0 * Math.PI * 440.0 * t) + 0.6 * sin(2.0 * Math.PI * 660.0 * t)) *
                        exp(-t * 6.5) * 0.25
                    val sL = (centerBass + spatialChord * panL).coerceIn(-0.98, 0.98)
                    val sR = (centerBass + spatialChord * panR).coerceIn(-0.98, 0.98)
                    pcm[i * 2] = (sL * 32767.0).roundToInt().toShort()
                    pcm[i * 2 + 1] = (sR * 32767.0).roundToInt().toShort()
                }
                if (testRunning) {
                    try { track.write(pcm, 0, pcm.size) } catch (_: Throwable) { break }
                }
            }
        }.apply { start() }
    }

    private fun stopTestAudio() {
        testRunning = false
        try { testThread?.join(300) } catch (_: Throwable) {}
        testThread = null
        testTrack?.let { t ->
            AtmosDspEngine.releaseSession(t.audioSessionId)
            try { t.stop(); t.release() } catch (_: Throwable) {}
        }
        testTrack = null
        applyLiveAndGlobal()
    }

    override fun onDestroy() {
        stopTestAudio()
        super.onDestroy()
    }
}
