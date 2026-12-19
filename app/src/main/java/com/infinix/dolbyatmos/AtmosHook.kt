package com.infinix.dolbyatmos

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class AtmosHook : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "[DolbyAtmosDSP]"
        private const val MODULE_PKG = "com.infinix.dolbyatmos"
        private const val PREFS_NAME = "dolby_atmos_prefs"
    }

    private var loggedSession = false

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName ?: return
        if (pkg == MODULE_PKG) return

        val prefs = XSharedPreferences(MODULE_PKG, PREFS_NAME)
        prefs.makeWorldReadable()
        XposedBridge.log("$TAG Aktif di $pkg")

        val load = {
            prefs.reload()
            AtmosDspEngine.AtmosSettings(
                enabled = prefs.getBoolean("enabled", true),
                profile = prefs.getInt("profile", 0),
                surround = prefs.getInt("surround", 80),
                bass = prefs.getInt("bass", 85),
                dialogue = prefs.getInt("dialogue", 65),
                leveler = prefs.getInt("leveler", 65),
                globalSession0 = prefs.getBoolean("global0", true)
            )
        }

        // Jika aktif di SystemUI, pasang juga ke Global Output Mix (Session 0)
        if (pkg == "com.android.systemui") {
            val st = AtmosDspEngine.applyToSession(0, load())
            XposedBridge.log("$TAG Global Session 0 (SystemUI): $st")
        }

        // Hook requestAudioFocus (dipanggil TikTok, IG, Chrome & Game C++ sekalipun!)
        try {
            XposedBridge.hookAllMethods(AudioManager::class.java, "requestAudioFocus", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val s = load()
                    if (s.globalSession0) {
                        val st = AtmosDspEngine.applyToSession(0, s)
                        if (!loggedSession) {
                            loggedSession = true
                            XposedBridge.log("$TAG ($pkg) requestAudioFocus -> $st")
                        }
                    }
                }
            })
        } catch (_: Throwable) {}

        try {
            XposedHelpers.findAndHookMethod(AudioTrack::class.java, "play", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val track = param.thisObject as? AudioTrack ?: return
                    val usage = try { track.audioAttributes?.usage } catch (_: Throwable) { null }
                    if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION ||
                        usage == AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING
                    ) return
                    val sid = try { track.audioSessionId } catch (_: Throwable) { 0 }
                    val s = load()
                    val st = AtmosDspEngine.applyToSession(sid, s)
                    if (s.globalSession0) AtmosDspEngine.applyToSession(0, s)
                    XposedBridge.log("$TAG ($pkg) AudioTrack.play -> $st")
                }
            })

            XposedHelpers.findAndHookMethod(AudioTrack::class.java, "release", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val sid = try { (param.thisObject as AudioTrack).audioSessionId } catch (_: Throwable) { 0 }
                    if (sid > 0) AtmosDspEngine.releaseSession(sid)
                }
            })
        } catch (_: Throwable) {}

        try {
            XposedHelpers.findAndHookMethod(MediaPlayer::class.java, "start", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val sid = try { (param.thisObject as MediaPlayer).audioSessionId } catch (_: Throwable) { 0 }
                    val s = load()
                    val st = AtmosDspEngine.applyToSession(sid, s)
                    if (s.globalSession0) AtmosDspEngine.applyToSession(0, s)
                    XposedBridge.log("$TAG ($pkg) MediaPlayer.start -> $st")
                }
            })

            XposedHelpers.findAndHookMethod(MediaPlayer::class.java, "release", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val sid = try { (param.thisObject as MediaPlayer).audioSessionId } catch (_: Throwable) { 0 }
                    if (sid > 0) AtmosDspEngine.releaseSession(sid)
                }
            })
        } catch (_: Throwable) {}
    }
}
