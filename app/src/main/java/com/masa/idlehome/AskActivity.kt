package com.masa.idlehome

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

// スマホを開くたびに出る質問の画面
// todoか一言のどちらかを書くまで、他のアプリには行けない（電話中・緊急・普通モードは例外）
class AskActivity : Activity() {
    private lateinit var todoEt: EditText
    private lateinit var input: EditText
    private lateinit var groupRow: LinearLayout
    private var group = ""
    private var question = ""
    private var voiceTarget: EditText? = null
    private var inVoice = false   // 音声入力中は引き戻さない

    // 開くたびに変わる質問（前回と同じものは出さない）
    private val QUESTIONS = listOf(
        "今なに考えてた？",
        "今日ちょっと良かったことは？",
        "今、目の前に何が見える？",
        "最近ずっと気になっていることは？",
        "今の気分をひとことで言うと？",
        "次の1時間で一番大事なことは？",
        "将来の自分に、今ひとこと言うなら？",
        "最近、誰かに話したくなったことは？",
        "今、頭の中で一番大きいことは？",
        "最近おもしろいと思ったことは？",
        "今スマホを開いたのは、何のため？",
        "今日会った人で、印象に残った人は？",
        "1年後の自分は、今の自分に何て言いそう？",
        "今いる場所で、何か気づいたことは？",
        "今日やってよかったことは？"
    )

    private fun pickQuestion(): String {
        val last = Store.lastQuestion(this)
        val pool = QUESTIONS.indices.filter { it != last }
        val i = pool.random()
        Store.setLastQuestion(this, i)
        return QUESTIONS[i]
    }

    private fun addTodoIfAny(): Boolean {
        val p = todoEt.text.toString().trim()
        if (p.isEmpty()) return false
        Todos.quickAdd(this, p, group)
        todoEt.setText("")
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val idle = Store.lastIdle(this)
        question = pickQuestion()

        val root = Ui.vbox(this, 24)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BG)
        scroll.addView(root)

        // ---- todoを追加（任意）----
        root.addView(Ui.text(this, "todoを追加（書かなくてもいい）", 18f, Ui.TEXT, true))
        todoEt = edit("例：材料力学のレポート 金曜まで")
        root.addView(withMic(todoEt), Ui.mw(this, 4))
        val gScroll = HorizontalScrollView(this)
        groupRow = LinearLayout(this)
        gScroll.addView(groupRow)
        root.addView(gScroll, Ui.mw(this, 4))
        renderGroups()

        // ---- 質問（開くたびに変わる）----
        root.addView(Ui.text(this, question, 26f, Ui.TEXT, true), Ui.mw(this, 24))
        val sub = if (idle > 0) "何もしない時間：" + Ui.fmtMin(idle) else ""
        root.addView(Ui.text(this, sub, 14f, Ui.SUB), Ui.mw(this, 8))
        root.addView(Ui.text(this, "todoか一言、どちらかを書くまで他のアプリは開けないよ", 13f, Ui.SUB), Ui.mw(this, 4))
        input = edit("一言でいいよ")
        input.minLines = 2
        root.addView(withMic(input), Ui.mw(this, 12))

        root.addView(Ui.button(this, "残す") {
            val t = input.text.toString().trim()
            val added = addTodoIfAny()
            if (t.isEmpty() && !added) {
                Toast.makeText(this, "todoか一言、どちらかを書いてね", Toast.LENGTH_SHORT).show()
            } else {
                if (t.isNotEmpty()) Store.addMemo(this, "Q. $question\n$t", idle)
                Store.setPendingAsk(this, false)
                finish()
            }
        }, Ui.mw(this, 12))

        // ---- 普通モード ----
        val now = System.currentTimeMillis()
        val left = Store.remaining(this, now)
        val normalLabel = if (left > 0L) "普通モードで使う（残り " + Store.fmtSec(left) + "）" else "普通モードで使う（貯まっていない）"
        val normalBtn = Ui.button(this, normalLabel) {
            if (Store.remaining(this, System.currentTimeMillis()) > 0L) {
                addTodoIfAny()
                Store.startNormal(this, System.currentTimeMillis())
                Store.setPendingAsk(this, false)
                WatchService.start(this)
                finish()
            }
        }
        normalBtn.isEnabled = left > 0L
        root.addView(normalBtn, Ui.mw(this, 8))
        root.addView(Ui.text(this, "何もしない時間の10分の1だけ、普通に使える時間が貯まる（毎日0に戻る）", 12f, Ui.SUB), Ui.mw(this, 4))

        // ---- 緊急 ----
        root.addView(Ui.button(this, "緊急で使う") {
            Store.setPendingAsk(this, false)
            Store.addEmergency(this)
            finish()
        }, Ui.mw(this, 32))

        setContentView(scroll)
        input.requestFocus()
    }

    private fun edit(hint: String): EditText {
        val et = EditText(this)
        et.hint = hint
        et.setTextColor(Ui.TEXT)
        et.setHintTextColor(Ui.SUB)
        return et
    }

    // 入力欄の横にマイクのボタン（話して入力できる）
    private fun withMic(et: EditText): LinearLayout {
        val row = LinearLayout(this)
        row.addView(et, LinearLayout.LayoutParams(0, Ui.WC, 1f))
        row.addView(Ui.button(this, "🎤") { startVoice(et) }, LinearLayout.LayoutParams(Ui.WC, Ui.WC))
        return row
    }

    private fun startVoice(target: EditText) {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "話してください")
        voiceTarget = target
        inVoice = true
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, VOICE)
        } catch (e: Exception) {
            inVoice = false
            Toast.makeText(this, "音声入力が使えませんでした", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("音声入力の結果を受け取る")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        inVoice = false
        if (requestCode == VOICE && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            val et = voiceTarget ?: return
            val cur = et.text.toString()
            et.setText(if (cur.isEmpty()) text else "$cur $text")
            et.setSelection(et.text.length)
        }
    }

    // グループを選ぶボタン（新しいグループは「＋todo」の画面で作れる）
    private fun renderGroups() {
        groupRow.removeAllViews()
        val gs = listOf("") + Todos.groups(this)
        for (g in gs) {
            val name = if (g.isEmpty()) "グループなし" else g
            groupRow.addView(Ui.button(this, (if (g == group) "● " else "") + name) { group = g; renderGroups() })
        }
    }

    @Deprecated("記録を書くまで戻れない")
    override fun onBackPressed() {
    }

    // 書かずに別のアプリへ移ろうとしたら、この画面に引き戻す
    override fun onStop() {
        super.onStop()
        if (inVoice || !Store.pendingAsk(this)) return
        val app = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            val pm = app.getSystemService(PowerManager::class.java)
            if (!inVoice && Store.pendingAsk(app) && pm.isInteractive && !Store.inCall(app) && Settings.canDrawOverlays(app)) {
                try {
                    app.startActivity(Intent(app, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                }
            }
        }, 800)
    }

    companion object {
        const val VOICE = 10
    }
}
