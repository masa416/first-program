package com.masa.idlehome

import android.app.Activity
import android.app.DatePickerDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

// todoを書く → AIが下書き → まさが確認して保存
class AddTodoActivity : Activity() {
    private var editing: Todo? = null
    private var aiKind = ""
    private var aiFuture = ""

    private var kind = "must"
    private var future = "mid"
    private var due = ""
    private var group = ""
    private lateinit var groupRow: LinearLayout

    private lateinit var input: EditText
    private lateinit var aiBtn: Button
    private lateinit var form: LinearLayout
    private lateinit var kindRow: LinearLayout
    private lateinit var futureRow: LinearLayout
    private lateinit var dueBtn: Button
    private lateinit var minutesEt: EditText
    private lateinit var stepEt: EditText
    private lateinit var ifEt: EditText
    private lateinit var linkEt: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra("id", 0L)
        if (id != 0L) editing = Todos.get(this, id)

        val root = Ui.vbox(this)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BG)
        scroll.addView(root)

        root.addView(Ui.text(this, if (editing == null) "todoを書く" else "todoを直す", 22f, Ui.TEXT, true))
        input = edit("1行で書く（例：材料力学のレポート 金曜まで）")
        root.addView(input, Ui.mw(this, 8))

        aiBtn = Ui.button(this, "AIに下書きしてもらう") { draft() }
        root.addView(aiBtn, Ui.mw(this, 8))
        val manual = Ui.button(this, "AIなしで自分で入れる") { showForm() }
        root.addView(manual, Ui.mw(this, 4))

        // ---- 確認画面 ----
        form = LinearLayout(this)
        form.orientation = LinearLayout.VERTICAL
        form.addView(label("グループ"))
        val gScroll = HorizontalScrollView(this)
        groupRow = LinearLayout(this)
        gScroll.addView(groupRow)
        form.addView(gScroll)
        val newRow = LinearLayout(this)
        val newEt = edit("新しいグループの名前")
        newRow.addView(newEt, LinearLayout.LayoutParams(0, Ui.WC, 2f))
        newRow.addView(Ui.button(this, "作る") {
            val n = newEt.text.toString().trim()
            if (n.isNotEmpty()) {
                Todos.addGroup(this, n)
                group = n
                newEt.setText("")
                renderRows()
            }
        }, LinearLayout.LayoutParams(0, Ui.WC, 1f))
        form.addView(newRow)
        form.addView(label("種類"))
        kindRow = LinearLayout(this); form.addView(kindRow)
        form.addView(label("将来の自分に役立つか"))
        futureRow = LinearLayout(this); form.addView(futureRow)
        form.addView(label("締め切り"))
        val dueRow = LinearLayout(this)
        dueBtn = Ui.button(this, "") { pickDate() }
        dueRow.addView(dueBtn, LinearLayout.LayoutParams(0, Ui.WC, 2f))
        dueRow.addView(Ui.button(this, "なし") { due = ""; renderRows() }, LinearLayout.LayoutParams(0, Ui.WC, 1f))
        form.addView(dueRow)
        form.addView(label("かかる時間の目安（分）"))
        minutesEt = edit("例：30")
        minutesEt.inputType = InputType.TYPE_CLASS_NUMBER
        form.addView(minutesEt)
        form.addView(label("最初の一歩"))
        stepEt = edit("例：パソコンを開いて、課題文のPDFを開く")
        form.addView(stepEt)
        form.addView(label("もし〜したら（始めるきっかけ）"))
        ifEt = edit("例：家に帰ってカバンを置いたら")
        form.addView(ifEt)
        form.addView(label("最初の一歩で開くリンク"))
        linkEt = edit("https://...")
        form.addView(linkEt)
        form.addView(Ui.button(this, "manabaを入れる") { linkEt.setText(Todos.manaba(this)) }, Ui.mw(this, 4))
        form.addView(Ui.button(this, "保存") { save() }, Ui.mw(this, 16))
        root.addView(form, Ui.mw(this, 12))

        val e = editing
        if (e != null) {
            input.setText(e.text)
            kind = e.kind; future = e.future; due = e.due; group = e.group
            if (e.minutes > 0) minutesEt.setText(e.minutes.toString())
            stepEt.setText(e.step); ifEt.setText(e.ifThen); linkEt.setText(e.link)
            form.visibility = View.VISIBLE
        } else {
            form.visibility = View.GONE
        }
        renderRows()
        setContentView(scroll)
    }

    private fun edit(hint: String): EditText {
        val et = EditText(this)
        et.hint = hint
        et.setTextColor(Ui.TEXT)
        et.setHintTextColor(Ui.SUB)
        return et
    }

    private fun label(s: String) = Ui.text(this, s, 13f, Ui.SUB).also { it.setPadding(0, Ui.dp(this, 12), 0, 0) }

    private fun showForm() { form.visibility = View.VISIBLE }

    // 選択肢のボタン（選んでいるものに●）
    private fun choice(row: LinearLayout, opts: List<Pair<String, String>>, cur: String, onPick: (String) -> Unit) {
        row.removeAllViews()
        for ((v, name) in opts) {
            val b = Ui.button(this, (if (v == cur) "● " else "") + name) { onPick(v) }
            row.addView(b, LinearLayout.LayoutParams(0, Ui.WC, 1f))
        }
    }

    private fun renderRows() {
        choice(kindRow, listOf(Pair("must", "やるべき"), Pair("want", "やりたい")), kind) { kind = it; renderRows() }
        choice(futureRow, listOf(Pair("high", "高"), Pair("mid", "中"), Pair("low", "低")), future) { future = it; renderRows() }
        groupRow.removeAllViews()
        val gs = listOf("") + Todos.groups(this)
        for (g in gs) {
            val name = if (g.isEmpty()) "なし" else g
            groupRow.addView(Ui.button(this, (if (g == group) "● " else "") + name) { group = g; renderRows() })
        }
        dueBtn.text = if (due.isEmpty()) "カレンダーから選ぶ（今：なし）" else "締め切り：$due"
    }

    private fun pickDate() {
        val cal = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            due = String.format(Locale.JAPAN, "%04d-%02d-%02d", y, m + 1, d)
            renderRows()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun draft() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) { toast("まず1行書いてね"); return }
        if (Todos.apiKey(this).isEmpty()) {
            toast("設定でAPIキーを入れると、AIが下書きするよ")
            showForm()
            return
        }
        aiBtn.isEnabled = false
        aiBtn.text = "AIが考え中…"
        Thread {
            try {
                val j = Gemini.draft(this, text)
                runOnUiThread { apply(j) }
            } catch (e: Exception) {
                runOnUiThread {
                    toast("AIの下書きに失敗：" + (e.message ?: ""))
                    showForm()
                }
            } finally {
                runOnUiThread {
                    aiBtn.isEnabled = true
                    aiBtn.text = "AIにもう一度下書きしてもらう"
                }
            }
        }.start()
    }

    private fun apply(j: JSONObject) {
        kind = if (j.optString("kind") == "want") "want" else "must"
        val f = j.optString("future")
        future = if (f == "high" || f == "low") f else "mid"
        val d = j.optString("due", "")
        due = if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(d)) d else ""
        val min = j.optInt("minutes", 0)
        if (min > 0) minutesEt.setText(min.toString())
        stepEt.setText(j.optString("step", ""))
        if (j.optBoolean("school", false) && linkEt.text.isEmpty()) linkEt.setText(Todos.manaba(this))
        aiKind = kind
        aiFuture = future
        renderRows()
        showForm()
    }

    private fun save() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) { toast("todoを1行書いてね"); return }
        val t = editing ?: Todo(id = System.currentTimeMillis(), text = text)
        t.text = text
        t.kind = kind
        t.group = group
        t.future = future
        t.due = due
        t.minutes = minutesEt.text.toString().toIntOrNull() ?: 0
        t.step = stepEt.text.toString().trim()
        t.ifThen = ifEt.text.toString().trim()
        t.link = linkEt.text.toString().trim()
        Todos.upsert(this, t)
        // AIの判断をまさが直したら、次からの参考にする
        if (aiKind.isNotEmpty() && (aiKind != kind || aiFuture != future)) Todos.addCorrection(this, text, kind, future)
        WatchService.refreshNotification(this)
        toast("保存したよ")
        finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
