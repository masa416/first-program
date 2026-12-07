package com.masa.idlehome

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings

// 画面が消えた・スマホを開いたを見張って、何もしない時間を数える
class WatchService : Service() {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    val now = System.currentTimeMillis()
                    // 普通モード中なら、画面がついていた分を残り時間から引く
                    Store.consume(ctx, now)
                    handler.removeCallbacks(timeUp)
                    if (Store.screenOffAt(ctx) == 0L) Store.setScreenOffAt(ctx, now)
                }
                Intent.ACTION_USER_PRESENT -> { refreshNotification(ctx); onOpened(ctx) }
                Intent.ACTION_SCREEN_ON -> {
                    // 画面ロックを使っていない場合は、画面がついた時点で「開いた」とみなす
                    val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    if (!km.isKeyguardLocked) onOpened(ctx)
                }
            }
        }
    }

    private fun onOpened(ctx: Context) {
        val off = Store.screenOffAt(ctx)
        if (off == 0L) return
        val now = System.currentTimeMillis()
        val mins = Store.countedMinutes(ctx, off, now)
        Store.addIdle(ctx, Store.dayKey(now), mins)
        Store.setLastIdle(ctx, mins)
        Store.setScreenOffAt(ctx, 0L)
        // 何もしない時間の0.5倍が、普通に使える時間として貯まる
        Store.addCredit(ctx, mins, now)
        // 普通モード中で時間が残っていれば、質問を出さずにそのまま使える
        if (Store.isNormal(ctx) && Store.remaining(ctx, now) > 0L) {
            Store.resumeSegment(ctx, now)
            scheduleTimeUp(ctx)
            return
        }
        askNow(ctx)
    }

    // 質問の画面を出す（「他のアプリの上に表示」が許可されていれば、どのアプリを開いていても出る）
    private fun askNow(ctx: Context) {
        Store.setPendingAsk(ctx, true)
        if (Settings.canDrawOverlays(ctx) && !Store.inCall(ctx)) {
            try {
                ctx.startActivity(Intent(ctx, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                // 出せなかったときは、次にホーム画面を開いたときに質問する
            }
        }
    }

    // ---- 普通モードの時間切れ ----
    private val handler = Handler(Looper.getMainLooper())
    private val timeUp = Runnable {
        val now = System.currentTimeMillis()
        Store.consume(this, now)
        if (!Store.isNormal(this)) askNow(this)
        else scheduleTimeUp(this)
    }
    private fun scheduleTimeUp(ctx: Context) {
        handler.removeCallbacks(timeUp)
        val r = Store.remaining(ctx, System.currentTimeMillis())
        handler.postDelayed(timeUp, r * 1000 + 500)
    }

    override fun onCreate() {
        super.onCreate()
        val n = buildNotification(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        val f = IntentFilter()
        f.addAction(Intent.ACTION_SCREEN_OFF)
        f.addAction(Intent.ACTION_SCREEN_ON)
        f.addAction(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 普通モードが始まったら、時間切れのタイマーをセットする
        if (Store.isNormal(this)) scheduleTimeUp(this)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeUp)
        try { unregisterReceiver(receiver) } catch (e: Exception) { }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CH = "todo"   // 今やることを出すので、見える重要度（音なし）にする

        // 通知：今やることを出す。押すとホーム、「最初の一歩」でリンクを開く
        fun buildNotification(c: Context): Notification {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH, "今やること", NotificationManager.IMPORTANCE_LOW))
            val home = PendingIntent.getActivity(c, 0, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val t = Todos.next(c, System.currentTimeMillis())
            val b = Notification.Builder(c, CH)
                .setSmallIcon(android.R.drawable.ic_menu_recent_history)
                .setContentIntent(home)
                .setOngoing(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
            if (t == null) {
                b.setContentTitle("今やること：なし")
                b.setContentText("ホーム画面の「＋ todo」で書けるよ")
            } else {
                b.setContentTitle("今やること：" + t.text)
                val step = if (t.step.isNotEmpty()) "最初の一歩：" + t.step else "最初の一歩を決めよう"
                b.setContentText(step)
                b.setStyle(Notification.BigTextStyle().bigText(
                    step + (if (t.ifThen.isNotEmpty()) "\nもし " + t.ifThen else "")))
                if (t.link.isNotEmpty()) {
                    try {
                        val open = PendingIntent.getActivity(c, 1,
                            Intent(Intent.ACTION_VIEW, Uri.parse(t.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        b.addAction(Notification.Action.Builder(null, "▶ 最初の一歩", open).build())
                    } catch (e: Exception) {
                    }
                }
            }
            return b.build()
        }

        // todoが変わったら通知を書きかえる
        fun refreshNotification(c: Context) {
            try {
                c.getSystemService(NotificationManager::class.java).notify(1, buildNotification(c))
            } catch (e: Exception) {
            }
        }
        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, WatchService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
