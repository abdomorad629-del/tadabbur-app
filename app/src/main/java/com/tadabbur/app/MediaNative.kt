
package com.tadabbur.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** جسر بين الخدمة والـWebView */
object MediaHub { @Volatile var send: ((String) -> Unit)? = null }

/** بيتسجل في الـWebView باسم AndroidMedia */
class MediaBridge(private val ctx: Context) {
    @JavascriptInterface fun update(title: String, artist: String, playing: Boolean) {
        val svc = PlaybackService.instance
        if (svc != null) svc.apply(title, artist, playing)
        else if (playing) try {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, PlaybackService::class.java)
                    .putExtra("t", title).putExtra("a", artist).putExtra("p", playing)
            )
        } catch (e: Exception) { }
    }
    @JavascriptInterface fun stop() { ctx.stopService(Intent(ctx, PlaybackService::class.java)) }
    @JavascriptInterface fun notifOk(): Boolean =
        androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    @JavascriptInterface fun requestNotif() { (ctx as? MainActivity)?.askNotifPermission() }
    @JavascriptInterface fun notifSettings() {
        try {
            val i = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) { }
    }
    /** السماح للتطبيق يشتغل في الخلفية من غير قيود البطارية (مهم لأوبو وشاومي وفيفو) */
    @JavascriptInterface fun batteryOk(): Boolean = try {
        if (Build.VERSION.SDK_INT < 23) true
        else (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    } catch (e: Exception) { true }
    @JavascriptInterface fun batteryAsk() {
        (ctx as? Activity)?.runOnUiThread {
            try {
                ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + ctx.packageName)))
            } catch (e: Exception) {
                try { ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e2: Exception) { }
            }
        }
    }
    @JavascriptInterface fun testNotif() { Reminder.show(ctx) }
    @JavascriptInterface fun setReminder(on: Boolean, h: Int, m: Int) { Reminder.set(ctx, on, h, m) }
    @JavascriptInterface fun setEncourage(on: Boolean, hours: Int) { Encourage.set(ctx, on, hours) }
    @JavascriptInterface fun setSalawat(on: Boolean, hours: Int) { Salawat.set(ctx, on, hours) }
    /** نبضة من الصفحة كل ما الصوت يشتغل فعلًا: لو وقفت والمفروض بيشتغل، الخدمة تنبّه الصفحة تكمّل */
    @JavascriptInterface fun beat() { PlaybackService.instance?.beat() }
    @JavascriptInterface fun setProgress(today: Int, goal: Int, streak: Int) {
        ctx.getSharedPreferences("rem", Context.MODE_PRIVATE).edit()
            .putString("day", java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date()))
            .putInt("today", today).putInt("goal", goal).putInt("streak", streak).apply()
    }
    /** لغة الواجهة (للإشعارات): true = English */
    @JavascriptInterface fun setLang(en: Boolean) {
        ctx.getSharedPreferences("rem", Context.MODE_PRIVATE).edit().putBoolean("en", en).apply()
    }

    /** مشاركة صورة الآية (PNG بصيغة base64) عبر قايمة المشاركة */
    @JavascriptInterface fun shareImage(b64: String) {
        try {
            val dir = java.io.File(ctx.cacheDir, "shared").apply { mkdirs() }
            val f = java.io.File(dir, "tadabbur-ayah.png")
            f.writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            val send = Intent(Intent.ACTION_SEND).setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(send, "مشاركة الآية").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            (ctx as? Activity)?.runOnUiThread { try { ctx.startActivity(chooser) } catch (e: Exception) { } }
        } catch (e: Exception) { }
    }
}

class PlaybackService : Service() {
    companion object { @Volatile var instance: PlaybackService? = null; const val CH = "media" }

    private lateinit var session: MediaSessionCompat
    private val logo by lazy { BitmapFactory.decodeResource(resources, R.drawable.logo) } // حط logo.png في res/drawable
    private var title = ""; private var artist = ""; private var playing = false
    private var wake: PowerManager.WakeLock? = null
    private val hh = android.os.Handler(android.os.Looper.getMainLooper())
    private val relRun = Runnable { if (!playing) hold(false) }
    @Volatile private var lastBeat = 0L
    private var lastKick = 0L
    fun beat() { lastBeat = System.currentTimeMillis() }
    /** كلب حراسة: لو المفروض الصوت شغّال ومفيش نبضة من 15 ثانية، نبعت أمر "كمّل" للصفحة */
    private val dog = object : Runnable {
        override fun run() {
            if (!playing) return
            val now = System.currentTimeMillis()
            if (now - lastBeat > 15000 && now - lastKick > 15000) {
                lastKick = now
                MediaHub.send?.invoke("kick")
            }
            hh.postDelayed(this, 5000)
        }
    }
    private var wifi: WifiManager.WifiLock? = null

    /** وقت التشغيل: امسك المعالج والواي فاي صاحيين عشان الصوت ما يقطعش والشاشة مقفولة */
    @Suppress("DEPRECATION")
    private fun hold(on: Boolean) {
        try {
            if (on) {
                if (wake == null) wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tadabbur:play").apply { setReferenceCounted(false) }
                if (wake?.isHeld != true) wake?.acquire(6 * 60 * 60 * 1000L)
                if (wifi == null) wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                    .createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tadabbur:wifi")
                        .apply { setReferenceCounted(false) }
                if (wifi?.isHeld != true) wifi?.acquire()
            } else {
                if (wake?.isHeld == true) wake?.release()
                if (wifi?.isHeld == true) wifi?.release()
            }
        } catch (e: Exception) { }
    }

    override fun onCreate() {
        super.onCreate(); instance = this
        if (Build.VERSION.SDK_INT >= 26)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(CH, if (getSharedPreferences("rem", Context.MODE_PRIVATE).getBoolean("en", false)) "Quran playback" else "تشغيل القرآن", NotificationManager.IMPORTANCE_LOW))
        session = MediaSessionCompat(this, "tadabbur").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { MediaHub.send?.invoke("play") }
                override fun onPause() { MediaHub.send?.invoke("pause") }
                override fun onStop() { MediaHub.send?.invoke("pause") }
            })
            isActive = true
        }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "toggle") { MediaHub.send?.invoke("toggle"); return START_NOT_STICKY }
        if (i != null) apply(i.getStringExtra("t") ?: "", i.getStringExtra("a") ?: "", i.getBooleanExtra("p", false))
        return START_NOT_STICKY
    }

    fun apply(t: String, a: String, p: Boolean) {
        title = t; artist = a; playing = p
        // ما نسيبش المعالج/الواي فاي في الفجوات القصيرة بين الآيات: نفك القفل بعد 20 ثانية لو لسه واقف
        hh.removeCallbacks(relRun)
        hh.removeCallbacks(dog)
        if (p) { hold(true); lastBeat = System.currentTimeMillis(); hh.postDelayed(dog, 5000) } else hh.postDelayed(relRun, 20000)
        session.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, a)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, logo).build())
        session.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP)
            .setState(if (p) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        try {
            startForeground(1, notif())          // لازم دايمًا، وإلا أندرويد يقفل التطبيق
            if (!p) stopForeground(false)        // وقت الإيقاف: الإشعار يفضل ويتشال بالسحب
        } catch (e: Exception) { }
    }

    private fun notif(): Notification {
        val en = getSharedPreferences("rem", Context.MODE_PRIVATE).getBoolean("en", false)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val toggle = PendingIntent.getService(this, 1,
            Intent(this, PlaybackService::class.java).setAction("toggle"), flags)
        val open = PendingIntent.getActivity(this, 2,
            packageManager.getLaunchIntentForPackage(packageName) ?: Intent(), flags)
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setLargeIcon(logo)
            .setContentTitle(title).setContentText(artist)
            .setColor(0xFF14532D.toInt()).setColorized(true)   // لون اللوجو (الأخضر)
            .setOngoing(playing).setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (en) (if (playing) "Pause" else "Play") else (if (playing) "إيقاف" else "تشغيل"), toggle)
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
            .build()
    }

    // لما التطبيق يتقفل من قايمة التطبيقات الأخيرة: شيل الإشعار وقفل الخدمة
    override fun onTaskRemoved(rootIntent: Intent?) {
        hold(false)
        try { stopForeground(true) } catch (e: Exception) { }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try { stopForeground(true) } catch (e: Exception) { }
        hh.removeCallbacks(relRun)
        hh.removeCallbacks(dog)
        hold(false)
        session.release(); instance = null; super.onDestroy()
    }
    override fun onBind(i: Intent?): IBinder? = null
}
