package com.masa.idlehome

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ホーム画面：開くと最初にメモ帳が出る
class HomeActivity : Activity() {
    private lateinit var header: TextView
    private lateinit var list: LinearLayout
    private lateinit var input: EditText
    private lateinit var todoCard: LinearLayout
    private val memoViews = ArrayList<View>()   // 普通モード中は隠す
    private lateinit var grid: GridView           // 普通モード中に出すアプリ一覧

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.vbox(this)
        root.setBackgroundColor(Ui.BG)

        header = Ui.text(this, "", 14f, Ui.SUB)
        root.addView(header)

        // 今やること（1つだけ）
        todoCard = Ui.vbox(this, 12)
        todoCard.setBackgroundColor(Ui.CARD)
        root.addView(todoCard, Ui.mw(this, 8))
        memoViews.add(todoCard)

        val memoTitle = Ui.text(this, "メモ", 22f, Ui.TEXT, true)
        root.addView(memoTitle, Ui.mw(this, 12))
        memoViews.add(memoTitle)

        input = EditText(this)
        input.hint = "思いついたことを書く"
        input.setTextColor(Ui.TEXT)
        input.setHintTextColor(Ui.SUB)
        input.minLines = 2
        root.addView(input, Ui.mw(this, 8))
        val saveBtn = Ui.button(this, "残す") { save() }
        root.addView(saveBtn, Ui.mw(this, 4))
        memoViews.add(input)
        memoViews.add(saveBtn)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.addView(list)
        val slp = LinearLayout.LayoutParams(Ui.MP, 0, 1f)
        slp.topMargin = Ui.dp(this, 12)
        root.addView(scroll, slp)
        memoViews.add(scroll)

        // 普通モード中のアプリ一覧（アイコンを並べる）
        grid = GridView(this)
        grid.numColumns = 4
        grid.verticalSpacing = Ui.dp(this, 12)
        grid.visibility = View.GONE
        val glp = LinearLayout.LayoutParams(Ui.MP, 0, 1f)
        glp.topMargin = Ui.dp(this, 12)
        root.addView(grid, glp)

        // アプリは1段階奥に置く（すぐには開けない）
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.addView(Ui.button(this, "アプリ") { startActivity(Intent(this, AppsActivity::class.java)) },
            LinearLayout.LayoutParams(0, Ui.WC, 1f))
        bar.addView(Ui.button(this, "設定") { startActivity(Intent(this, SettingsActivity::class.java)) },
            LinearLayout.LayoutParams(0, Ui.WC, 1f))
        root.addView(bar, Ui.mw(this, 8))
        memoViews.add(bar)

        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        WatchService.start(this)
    }

    override fun onResume() {
        super.onResume()
        WatchService.start(this)
        refresh()
        applyMode()
        if (Store.pendingAsk(this)) startActivity(Intent(this, AskActivity::class.java))
    }

    // 普通モード中はアプリ一覧、それ以外はメモとtodo
    private var gridLoaded = false
    private fun applyMode() {
        val normal = !Store.pendingAsk(this) && Store.isNormal(this) &&
            Store.remaining(this, System.currentTimeMillis()) > 0L
        for (v in memoViews) v.visibility = if (normal) View.GONE else View.VISIBLE
        grid.visibility = if (normal) View.VISIBLE else View.GONE
        if (normal && !gridLoaded) { loadGrid(); gridLoaded = true }
    }

    private fun loadGrid() {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(pm).toString() }
        grid.adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(position: Int): Any = apps[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val r = apps[position]
                val box = LinearLayout(this@HomeActivity)
                box.orientation = LinearLayout.VERTICAL
                box.gravity = Gravity.CENTER_HORIZONTAL
                val icon = ImageView(this@HomeActivity)
                icon.setImageDrawable(r.loadIcon(pm))
                val size = Ui.dp(this@HomeActivity, 48)
                box.addView(icon, LinearLayout.LayoutParams(size, size))
                val label = Ui.text(this@HomeActivity, r.loadLabel(pm).toString(), 11f)
                label.gravity = Gravity.CENTER
                label.maxLines = 1
                box.addView(label, LinearLayout.LayoutParams(Ui.MP, Ui.WC))
                return box
            }
        }
        grid.setOnItemClickListener { _, _, pos, _ ->
            val ai = apps[pos].activityInfo
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(ai.packageName, ai.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            try { startActivity(i) } catch (e: Exception) { }
        }
    }

    @Deprecated("ホーム画面なので戻るボタンでは何もしない")
    override fun onBackPressed() {
    }

    private fun save() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        Store.addMemo(this, t, 0)
        input.setText("")
        refresh()
    }

    // 今やるtodoを1つだけ出す
    private fun renderTodo() {
        todoCard.removeAllViews()
        val now = System.currentTimeMillis()
        val t = Todos.next(this, now)
        if (t == null) {
            todoCard.addView(Ui.text(this, "今やること：なし", 14f, Ui.SUB))
        } else {
            val kind = if (t.kind == "want") "やりたい" else "やるべき"
            val d = Todos.daysLeft(t.due, now)
            val dueText = when {
                d == null -> ""
                d < 0 -> "・締め切りすぎ"
                d == 0 -> "・今日まで"
                else -> "・あと${d}日"
            }
            val grp = if (t.group.isNotEmpty()) "・" + t.group else ""
            todoCard.addView(Ui.text(this, "今やること（$kind$grp$dueText）", 12f, Ui.SUB))
            todoCard.addView(Ui.text(this, t.text, 16f))
            if (t.ifThen.isNotEmpty()) todoCard.addView(Ui.text(this, "もし " + t.ifThen, 13f, Ui.SUB), Ui.mw(this, 6))
            val stepLabel = if (t.step.isNotEmpty()) "▶ 最初の一歩：" + t.step else "▶ 始める"
            todoCard.addView(Ui.button(this, stepLabel) {
                if (t.link.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.link)))
                    } catch (e: Exception) {
                        Toast.makeText(this, "リンクを開けなかった", Toast.LENGTH_SHORT).show()
                    }
                }
            }, Ui.mw(this, 6))
            val row = LinearLayout(this)
            row.addView(Ui.button(this, "終わった") { Todos.complete(this, t.id); renderTodo() },
                LinearLayout.LayoutParams(0, Ui.WC, 1f))
            row.addView(Ui.button(this, "あとで") { Todos.snooze(this, t.id); renderTodo() },
                LinearLayout.LayoutParams(0, Ui.WC, 1f))
            todoCard.addView(row)
        }
        val row2 = LinearLayout(this)
        row2.addView(Ui.button(this, "＋ todo") { startActivity(Intent(this, AddTodoActivity::class.java)) },
            LinearLayout.LayoutParams(0, Ui.WC, 1f))
        row2.addView(Ui.button(this, "一覧") { startActivity(Intent(this, TodoListActivity::class.java)) },
            LinearLayout.LayoutParams(0, Ui.WC, 1f))
        todoCard.addView(row2)
        WatchService.refreshNotification(this)
    }

    private fun refresh() {
        renderTodo()
        val now = System.currentTimeMillis()
        val date = SimpleDateFormat("M月d日(E)", Locale.JAPAN).format(Date(now))
        val mode = if (Store.isNormal(this)) "普通モード中・" else ""
        header.text = date + "　今日の何もしない時間 " + Ui.fmtMin(Store.idleOn(this, Store.dayKey(now))) +
            "\n" + mode + "普通に使える時間 残り " + Store.fmtSec(Store.remaining(this, now))

        list.removeAllViews()
        val memos = Store.memos(this)
        if (memos.isEmpty()) list.addView(Ui.text(this, "まだメモはありません", 14f, Ui.SUB))
        val fmt = SimpleDateFormat("M/d HH:mm", Locale.JAPAN)
        for (m in memos) {
            val card = Ui.vbox(this, 12)
            card.setBackgroundColor(Ui.CARD)
            var meta = fmt.format(Date(m.time))
            if (m.idleMin > 0) meta += "　何もしない時間 " + Ui.fmtMin(m.idleMin) + " のあと"
            card.addView(Ui.text(this, meta, 12f, Ui.SUB))
            card.addView(Ui.text(this, m.text, 16f))
            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setMessage("このメモを消す？")
                    .setPositiveButton("消す") { _, _ ->
                        Store.deleteMemo(this, m.time)
                        refresh()
                    }
                    .setNegativeButton("やめる", null)
                    .show()
                true
            }
            list.addView(card, Ui.mw(this, 8))
        }
    }
}
