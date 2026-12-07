package com.masa.idlehome

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView

// todoの一覧（順番どおり）。押すと直せる、長押しで消せる
class TodoListActivity : Activity() {
    private lateinit var root: LinearLayout
    private var filter: String? = null   // null=すべて、""=グループなし、それ以外=そのグループ

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = Ui.vbox(this)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BG)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        root.removeAllViews()
        root.addView(Ui.text(this, "todo一覧", 22f, Ui.TEXT, true))
        root.addView(Ui.button(this, "＋ todoを書く") { startActivity(Intent(this, AddTodoActivity::class.java)) }, Ui.mw(this, 8))
        val now = System.currentTimeMillis()
        val all = Todos.sorted(this, now)

        // グループで絞り込む（長押しでグループを消せる）
        val fScroll = HorizontalScrollView(this)
        val fRow = LinearLayout(this)
        fScroll.addView(fRow)
        val gs = Todos.groups(this)
        val opts = ArrayList<Pair<String?, String>>()
        opts.add(Pair(null, "すべて（${all.size}）"))
        for (g in gs) opts.add(Pair(g, "$g（${all.count { it.group == g }}）"))
        opts.add(Pair("", "グループなし（${all.count { it.group.isEmpty() }}）"))
        for ((g, name) in opts) {
            val b = Ui.button(this, (if (g == filter) "● " else "") + name) { filter = g; build() }
            if (!g.isNullOrEmpty()) {
                b.setOnLongClickListener {
                    AlertDialog.Builder(this)
                        .setMessage("グループ「$g」を消す？（中のtodoは「グループなし」になる）")
                        .setPositiveButton("消す") { _, _ -> Todos.deleteGroup(this, g); filter = null; build() }
                        .setNegativeButton("やめる", null)
                        .show()
                    true
                }
            }
            fRow.addView(b)
        }
        root.addView(fScroll, Ui.mw(this, 8))

        val shown = if (filter == null) all else all.filter { it.group == filter }
        if (shown.isEmpty()) root.addView(Ui.text(this, "todoはありません", 14f, Ui.SUB), Ui.mw(this, 12))

        // 「すべて」のときはグループごとに見出しを付けて並べる（グループの中は優先順）
        val sections = if (filter == null) {
            val keys = gs + listOf("")
            keys.map { k -> Pair(k, shown.filter { it.group == k }) }.filter { it.second.isNotEmpty() }
        } else listOf(Pair(filter ?: "", shown))
        for ((g, list) in sections) {
            if (filter == null) {
                root.addView(Ui.text(this, (if (g.isEmpty()) "グループなし" else g) + "（${list.size}）", 16f, Ui.TEXT, true), Ui.mw(this, 16))
            }
            addCards(list, now)
        }
        WatchService.refreshNotification(this)
        root.addView(Ui.button(this, "終わったtodoを片付ける") { Todos.clearDone(this); build() }, Ui.mw(this, 16))
    }

    private fun addCards(list: List<Todo>, now: Long) {
        for (t in list) {
            val card = Ui.vbox(this, 12)
            card.setBackgroundColor(Ui.CARD)
            val kind = if (t.kind == "want") "やりたい" else "やるべき"
            val fut = when (t.future) { "high" -> "役立つ:高"; "low" -> "役立つ:低"; else -> "役立つ:中" }
            val d = Todos.daysLeft(t.due, now)
            val dueText = when {
                d == null -> "締め切りなし"
                d < 0 -> "締め切りすぎ（${t.due}）"
                d == 0 -> "今日まで"
                else -> "あと${d}日（${t.due}）"
            }
            card.addView(Ui.text(this, "$kind・$fut・$dueText", 12f, Ui.SUB))
            card.addView(Ui.text(this, t.text, 16f))
            if (t.step.isNotEmpty()) card.addView(Ui.text(this, "最初の一歩：" + t.step, 13f, Ui.SUB))
            card.setOnClickListener {
                startActivity(Intent(this, AddTodoActivity::class.java).putExtra("id", t.id))
            }
            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setMessage("このtodoを消す？")
                    .setPositiveButton("消す") { _, _ -> Todos.delete(this, t.id); build() }
                    .setNegativeButton("やめる", null)
                    .show()
                true
            }
            root.addView(card, Ui.mw(this, 8))
        }
    }
}
