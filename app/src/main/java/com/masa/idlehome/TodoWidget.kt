package com.masa.idlehome

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews

// ホーム画面のウィジェット：「今やること」を1つ出す。
// 「終わった」「あとで」は通知のボタンからもここに届く
class TodoWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        val v = views(c)
        for (id in ids) mgr.updateAppWidget(id, v)
    }

    override fun onReceive(c: Context, intent: Intent) {
        super.onReceive(c, intent)
        val id = intent.getLongExtra("id", 0L)
        when (intent.action) {
            ACTION_DONE -> if (id != 0L) Todos.complete(c, id)
            ACTION_LATER -> if (id != 0L) Todos.snooze(c, id)
        }
    }

    companion object {
        const val ACTION_DONE = "com.masa.idlehome.TODO_DONE"
        const val ACTION_LATER = "com.masa.idlehome.TODO_LATER"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        // 「最初の一歩」を押したときに開くもの（リンクがあればリンク、なければアプリ）
        fun openIntent(c: Context, t: Todo?): PendingIntent {
            val i = if (t != null && t.link.isNotEmpty()) Intent(Intent.ACTION_VIEW, Uri.parse(t.link))
                    else Intent(c, HomeActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(c, 20, i, FLAGS)
        }

        fun actionIntent(c: Context, action: String, id: Long, req: Int): PendingIntent {
            val i = Intent(c, TodoWidget::class.java).setAction(action).putExtra("id", id)
            return PendingIntent.getBroadcast(c, req, i, FLAGS)
        }

        fun views(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_todo)
            val now = System.currentTimeMillis()
            val t = Todos.next(c, now)
            if (t == null) {
                v.setTextViewText(R.id.label, "今やること")
                v.setTextViewText(R.id.title, "なし")
                v.setTextViewText(R.id.step, "＋ todo から書けるよ")
                v.setViewVisibility(R.id.done, View.GONE)
                v.setViewVisibility(R.id.later, View.GONE)
            } else {
                val kind = if (t.kind == "want") "やりたい" else "やるべき"
                val d = Todos.daysLeft(t.due, now)
                val dueText = when {
                    d == null -> ""
                    d < 0 -> "・締め切りすぎ"
                    d == 0 -> "・今日まで"
                    else -> "・あと${d}日"
                }
                v.setTextViewText(R.id.label, "今やること（$kind$dueText）")
                v.setTextViewText(R.id.title, t.text)
                v.setTextViewText(R.id.step, if (t.step.isNotEmpty()) "▶ " + t.step else "▶ 始める")
                v.setViewVisibility(R.id.done, View.VISIBLE)
                v.setViewVisibility(R.id.later, View.VISIBLE)
                v.setOnClickPendingIntent(R.id.done, actionIntent(c, ACTION_DONE, t.id, 21))
                v.setOnClickPendingIntent(R.id.later, actionIntent(c, ACTION_LATER, t.id, 22))
            }
            v.setOnClickPendingIntent(R.id.step, openIntent(c, t))
            val home = Intent(c, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(R.id.title, PendingIntent.getActivity(c, 23, home, FLAGS))
            val add = Intent(c, AddTodoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(c, 24, add, FLAGS))
            return v
        }

        fun updateAll(c: Context) {
            try {
                val m = AppWidgetManager.getInstance(c)
                val ids = m.getAppWidgetIds(ComponentName(c, TodoWidget::class.java))
                if (ids.isNotEmpty()) m.updateAppWidget(ids, views(c))
            } catch (e: Exception) {
            }
        }
    }
}
