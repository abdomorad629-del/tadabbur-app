package com.tadabbur.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Calendar

/** تذكير الورد اليومي: منبّه تقريبي (من غير إذن إضافي) بيتجدّد كل يوم وبعد إعادة تشغيل الجهاز */
object Reminder {
    private const val CH = "wird"
    private const val PREFS = "rem"

    fun set(ctx: Context, on: Boolean, h: Int, m: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("on", on).putInt("h", h).putInt("m", m).apply()
        schedule(ctx)
    }

    fun schedule(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            ctx, 77, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.cancel(pi)
        if (!sp.getBoolean("on", false)) return
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, sp.getInt("h", 20))
            set(Calendar.MINUTE, sp.getInt("m", 0))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis() + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
        try {
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            when {
                Build.VERSION.SDK_INT >= 23 && exact -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, pi)
                Build.VERSION.SDK_INT >= 23 -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, pi)
                else -> am.set(AlarmManager.RTC_WAKEUP, c.timeInMillis, pi)
            }
        } catch (e: Exception) {
            try { am.set(AlarmManager.RTC_WAKEUP, c.timeInMillis, pi) } catch (e2: Exception) { }
        }
    }

    fun show(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val en = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("en", false)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CH, if (en) "Daily wird" else "الورد اليومي", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 78, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (en) "Tadabbur" else "تدبّر")
            .setContentText(if (en) "Time for your daily wird. A small step every day." else "حان موعد وردك اليومي. خطوة صغيرة كل يوم.")
            .setColor(0xFF14532D.toInt())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .build()
        try { nm.notify(5, n) } catch (e: Exception) { }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        Reminder.show(ctx)
        Reminder.schedule(ctx)   // بكرة
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        if (i?.action == Intent.ACTION_BOOT_COMPLETED || i?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Reminder.schedule(ctx)
            Encourage.schedule(ctx)
            Salawat.schedule(ctx)
        }
    }
}


/** إشعارات تشجيعية متكررة: بتتوقف بين ١١ بالليل و٦ الصبح، وتتغيّر الرسالة كل مرة */
object Encourage {
    private const val CH = "enc"
    private const val PREFS = "rem"

    private val AR = listOf(
        "خطوة صغيرة النهارده تفرق. افتح تدبّر واقرا صفحة.",
        "دقايق مع القرآن بتريّح القلب. تعالى كمّل وردك.",
        "﴿أَلَا بِذِكْرِ اللَّهِ تَطْمَئِنُّ الْقُلُوبُ﴾ افتح التطبيق وخد استراحة مع القرآن.",
        "المواظبة على القليل أحسن من الكتير المنقطع. صفحة واحدة تكفي دلوقتي.",
        "لسه فاكر وردك؟ ٥ دقايق بس وتخلّصه بإذن الله.",
        "اجعل لنفسك وقت مع كتاب الله. نستناك في تدبّر.",
        "﴿وَرَتِّلِ الْقُرْآنَ تَرْتِيلًا﴾ ابدأ بصفحة بهدوء.",
        "ما شاء الله على مواظبتك. كمّل عشان ما تقطعش السلسلة.",
        "وقت مراجعة المحفوظ جه. افتح التطبيق وراجع صفحة.",
        "اسمع تلاوة هادية دلوقتي واستفيد من وقتك.",
        "القرآن شفيع لأصحابه يوم القيامة. خلّي لك نصيب منه النهارده.",
        "﴿فَاذْكُرُونِي أَذْكُرْكُمْ﴾ ابدأ بآية وكمّل بإذن الله."
    )
    private val EN = listOf(
        "A small step today makes a difference. Open Tadabbur and read a page.",
        "A few minutes with the Quran soothes the heart. Come continue your wird.",
        "Consistency with a little beats a lot that stops. One page is enough right now.",
        "Still remember your wird? Just 5 minutes, God willing.",
        "Make some time for the Book of Allah. We are waiting for you in Tadabbur.",
        "Time to review what you memorized. Open the app and revise a page.",
        "Listen to a calm recitation now and make good use of your time.",
        "Keep your streak alive. One page today."
    )

    private fun pi(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 79, Intent(ctx, EncourageReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun set(ctx: Context, on: Boolean, hours: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enc", on).putInt("ench", hours.coerceIn(1, 24)).apply()
        schedule(ctx)
    }

    /** وقت الإشعار الجاي: بعد X ساعة، ولو وقع في الليل يتأجّل لـ٧ الصبح */
    fun schedule(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val p = pi(ctx)
        am.cancel(p)
        if (!sp.getBoolean("enc", false)) return
        val h = sp.getInt("ench", 6)
        val c = Calendar.getInstance().apply { add(Calendar.MINUTE, h * 60) }
        val hr = c.get(Calendar.HOUR_OF_DAY)
        if (hr >= 23 || hr < 6) {
            if (hr >= 23) c.add(Calendar.DAY_OF_YEAR, 1)
            c.set(Calendar.HOUR_OF_DAY, 7); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0)
        }
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, p)
            else am.set(AlarmManager.RTC_WAKEUP, c.timeInMillis, p)
        } catch (e: Exception) { }
    }

    fun show(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val en = sp.getBoolean("en", false)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CH, if (en) "Encouragement" else "تشجيع على القراءة", NotificationManager.IMPORTANCE_DEFAULT))
        val today = sp.getInt("today", 0)
        val goal = sp.getInt("goal", 5)
        val streak = sp.getInt("streak", 0)
        val i = sp.getInt("msgi", 0)
        sp.edit().putInt("msgi", i + 1).apply()
        val text = when {
            today in 1 until goal ->
                if (en) "You read $today of $goal pages today. ${goal - today} left, you can do it."
                else "قريت $today من $goal صفحة النهارده. فاضل ${goal - today} وتخلّص وردك."
            today >= goal && i % 2 == 0 ->
                if (en) "Great job, you finished today's wird. Read more or review?"
                else "ما شاء الله، خلّصت وردك النهارده. تحب تزيد أو تراجع؟"
            today == 0 && streak > 0 && i % 3 == 0 ->
                if (en) "Your streak is $streak days. Read today to keep it going."
                else "سلسلتك $streak يوم متتالي. اقرا النهارده عشان تكمّلها."
            else -> (if (en) EN else AR)[i % (if (en) EN.size else AR.size)]
        }
        val open = PendingIntent.getActivity(
            ctx, 80, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (en) "Tadabbur" else "تدبّر")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFF14532D.toInt())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .build()
        try { nm.notify(6, n) } catch (e: Exception) { }
    }
}

class EncourageReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        val sp = ctx.getSharedPreferences("rem", Context.MODE_PRIVATE)
        if (sp.getBoolean("enc", false)) {
            val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hr in 6..22) Encourage.show(ctx)
        }
        Encourage.schedule(ctx)
    }
}


/** تذكير بالصلاة على النبي ﷺ: مستقل عن الورد اليومي، بيتوقف بين ١١ بالليل و٦ الصبح */
object Salawat {
    private const val CH = "salawat"
    private const val PREFS = "rem"

    private val AR = listOf(
        "اللهم صلِّ وسلِّم وبارك على سيدنا محمد ﷺ",
        "قال ﷺ: «من صلّى عليَّ صلاةً صلّى الله عليه بها عشرًا». صلِّ عليه الآن.",
        "﴿إِنَّ اللَّهَ وَمَلَائِكَتَهُ يُصَلُّونَ عَلَى النَّبِيِّ ۚ يَا أَيُّهَا الَّذِينَ آمَنُوا صَلُّوا عَلَيْهِ وَسَلِّمُوا تَسْلِيمًا﴾",
        "صلّى الله عليه وسلّم. ذكّر لسانك بالصلاة على الحبيب ﷺ.",
        "اللهم صلِّ على محمد وعلى آل محمد كما صلّيت على إبراهيم وعلى آل إبراهيم إنك حميد مجيد.",
        "لحظة صلاة على النبي ﷺ، وبعدها افتح تدبّر وكمّل قراءتك."
    )
    private val EN = listOf(
        "O Allah, send blessings and peace upon our Prophet Muhammad ﷺ",
        "The Prophet ﷺ said: whoever sends one blessing upon me, Allah sends ten upon him. Send blessings on him now.",
        "Allah and His angels send blessings upon the Prophet. O you who believe, send blessings upon him and greet him with peace.",
        "Peace and blessings be upon him ﷺ. Remind your tongue to send salawat.",
        "A moment of salawat on the Prophet ﷺ, then open Tadabbur and continue reading."
    )

    private fun pi(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 81, Intent(ctx, SalawatReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun set(ctx: Context, on: Boolean, hours: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("sal", on).putInt("salh", hours.coerceIn(1, 24)).apply()
        schedule(ctx)
    }

    fun schedule(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val p = pi(ctx)
        am.cancel(p)
        if (!sp.getBoolean("sal", false)) return
        val h = sp.getInt("salh", 3)
        val c = Calendar.getInstance().apply { add(Calendar.MINUTE, h * 60) }
        val hr = c.get(Calendar.HOUR_OF_DAY)
        if (hr >= 23 || hr < 6) {
            if (hr >= 23) c.add(Calendar.DAY_OF_YEAR, 1)
            c.set(Calendar.HOUR_OF_DAY, 7); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0)
        }
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, c.timeInMillis, p)
            else am.set(AlarmManager.RTC_WAKEUP, c.timeInMillis, p)
        } catch (e: Exception) { }
    }

    fun show(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val en = sp.getBoolean("en", false)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CH, if (en) "Salawat on the Prophet" else "الصلاة على النبي", NotificationManager.IMPORTANCE_DEFAULT))
        val i = sp.getInt("sali", 0)
        sp.edit().putInt("sali", i + 1).apply()
        val list = if (en) EN else AR
        val text = list[i % list.size]
        val open = PendingIntent.getActivity(
            ctx, 82, ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (en) "Tadabbur" else "تدبّر")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFF14532D.toInt())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .build()
        try { nm.notify(7, n) } catch (e: Exception) { }
    }
}

class SalawatReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        val sp = ctx.getSharedPreferences("rem", Context.MODE_PRIVATE)
        if (sp.getBoolean("sal", false)) {
            val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hr in 6..22) Salawat.show(ctx)
        }
        Salawat.schedule(ctx)
    }
}
