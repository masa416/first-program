package com.masa.idlehome

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// kind: "must"（やるべき：学校の課題・他人を巻き込むこと） / "want"（やりたい：自分しか関わらないこと）
// future: 将来の自分に役立つ度合い "high" / "mid" / "low"
// due: 締め切り "yyyy-MM-dd"（なければ ""）
data class Todo(
    var id: Long,
    var text: String,
    var kind: String = "must",
    var future: String = "mid",
    var due: String = "",
    var minutes: Int = 0,
    var step: String = "",
    var ifThen: String = "",
    var link: String = "",
    var done: Boolean = false,
    var snoozeUntil: Long = 0L,
    var group: String = ""          // グループ（なければ ""）
)

object Todos {
    const val DEFAULT_MANABA = "https://cit.manaba.jp/ct/home"
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("todos", Context.MODE_PRIVATE)

    // ---- 保存と読み込み ----
    private fun toJson(t: Todo): JSONObject {
        val o = JSONObject()
        o.put("id", t.id); o.put("text", t.text); o.put("kind", t.kind); o.put("future", t.future)
        o.put("due", t.due); o.put("minutes", t.minutes); o.put("step", t.step); o.put("ifThen", t.ifThen)
        o.put("link", t.link); o.put("done", t.done); o.put("snoozeUntil", t.snoozeUntil); o.put("group", t.group)
        return o
    }

    private fun fromJson(o: JSONObject): Todo = Todo(
        o.getLong("id"), o.optString("text", ""), o.optString("kind", "must"), o.optString("future", "mid"),
        o.optString("due", ""), o.optInt("minutes", 0), o.optString("step", ""), o.optString("ifThen", ""),
        o.optString("link", ""), o.optBoolean("done", false), o.optLong("snoozeUntil", 0L),
        o.optString("group", "")
    )

    fun all(c: Context): MutableList<Todo> {
        val arr = JSONArray(p(c).getString("list", "[]"))
        val out = ArrayList<Todo>()
        for (i in 0 until arr.length()) out.add(fromJson(arr.getJSONObject(i)))
        return out
    }

    private fun saveAll(c: Context, list: List<Todo>) {
        val arr = JSONArray()
        for (t in list) arr.put(toJson(t))
        p(c).edit().putString("list", arr.toString()).apply()
    }

    fun get(c: Context, id: Long): Todo? = all(c).firstOrNull { it.id == id }

    fun upsert(c: Context, t: Todo) {
        val list = all(c)
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) list[i] = t else list.add(t)
        saveAll(c, list)
    }

    fun delete(c: Context, id: Long) = saveAll(c, all(c).filter { it.id != id })

    fun clearDone(c: Context) = saveAll(c, all(c).filter { !it.done })

    // 終わった：やりたいことを出すタイミングの計算にも使う
    fun complete(c: Context, id: Long) {
        val list = all(c)
        val t = list.firstOrNull { it.id == id } ?: return
        t.done = true
        saveAll(c, list)
        val since = if (t.kind == "want") 0 else p(c).getInt("sinceWant", 0) + 1
        p(c).edit().putInt("sinceWant", since).apply()
    }

    // あとで：1時間は出さない
    fun snooze(c: Context, id: Long) {
        val list = all(c)
        val t = list.firstOrNull { it.id == id } ?: return
        t.snoozeUntil = System.currentTimeMillis() + 60 * 60 * 1000L
        saveAll(c, list)
    }

    // ---- 順番の決め方 ----
    // 将来役立つ度合い（高3・中2・低1）＋ 締め切りの近さ（今日まで4・明日3・3日以内2・1週間以内1）
    fun daysLeft(due: String, now: Long): Int? {
        if (due.isEmpty()) return null
        return try {
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.JAPAN)
            val d = f.parse(due) ?: return null
            val today = f.parse(f.format(Date(now))) ?: return null
            ((d.time - today.time) / 86_400_000L).toInt()
        } catch (e: Exception) {
            null
        }
    }

    fun score(t: Todo, now: Long): Int {
        val f = when (t.future) { "high" -> 3; "low" -> 1; else -> 2 }
        val d = daysLeft(t.due, now)
        val u = when {
            d == null -> 0
            d <= 0 -> 4
            d == 1 -> 3
            d <= 3 -> 2
            d <= 7 -> 1
            else -> 0
        }
        return f + u
    }

    fun sorted(c: Context, now: Long): List<Todo> =
        all(c).filter { !it.done }
            .sortedWith(compareByDescending<Todo> { score(it, now) }.thenBy { if (it.due.isEmpty()) "9999" else it.due }.thenBy { it.id })

    // 今やる1つ：基本はやるべきの1番。ただし「wantEvery回に1回」はやりたいことを出す
    fun next(c: Context, now: Long): Todo? {
        val open = sorted(c, now).filter { it.snoozeUntil < now }
        val musts = open.filter { it.kind != "want" }
        val wants = open.filter { it.kind == "want" }
        val since = p(c).getInt("sinceWant", 0)
        if (wants.isNotEmpty() && (musts.isEmpty() || since >= wantEvery(c) - 1)) return wants[0]
        return musts.firstOrNull() ?: wants.firstOrNull()
    }

    // ---- まさが直した例（AIの判断を合わせるため、最新10件）----
    fun corrections(c: Context): JSONArray = JSONArray(p(c).getString("corrections", "[]"))

    fun addCorrection(c: Context, text: String, kind: String, future: String) {
        val old = corrections(c)
        val out = JSONArray()
        val start = if (old.length() >= 10) old.length() - 9 else 0
        for (i in start until old.length()) out.put(old.getJSONObject(i))
        val o = JSONObject()
        o.put("text", text); o.put("kind", kind); o.put("future", future)
        out.put(o)
        p(c).edit().putString("corrections", out.toString()).apply()
    }

    // ---- すばやく追加：まず1行で保存し、APIキーがあればAIの下書きを裏で埋める ----
    fun quickAdd(c: Context, text: String, group: String = "") {
        val app = c.applicationContext
        val t = Todo(id = System.currentTimeMillis(), text = text, group = group)
        upsert(app, t)
        WatchService.refreshNotification(app)
        if (apiKey(app).isEmpty()) return
        Thread {
            try {
                val j = Gemini.draft(app, text)
                val cur = get(app, t.id) ?: return@Thread
                applyDraft(app, cur, j)
                upsert(app, cur)
                WatchService.refreshNotification(app)
            } catch (e: Exception) {
                // 失敗しても1行のtodoは残る。一覧から直せる
            }
        }.start()
    }

    fun applyDraft(c: Context, t: Todo, j: JSONObject) {
        t.kind = if (j.optString("kind") == "want") "want" else "must"
        val f = j.optString("future")
        t.future = if (f == "high" || f == "low") f else "mid"
        val d = j.optString("due", "")
        t.due = if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(d)) d else ""
        val m = j.optInt("minutes", 0)
        if (m > 0) t.minutes = m
        t.step = j.optString("step", "")
        if (j.optBoolean("school", false) && t.link.isEmpty()) t.link = manaba(c)
    }

    // ---- グループ（登録したもの＋todoで使われているもの）----
    fun groups(c: Context): List<String> {
        val arr = JSONArray(p(c).getString("groups", "[]"))
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) out.add(arr.getString(i))
        for (t in all(c)) if (t.group.isNotEmpty()) out.add(t.group)
        return out.toList()
    }

    fun addGroup(c: Context, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val arr = JSONArray(p(c).getString("groups", "[]"))
        for (i in 0 until arr.length()) if (arr.getString(i) == n) return
        arr.put(n)
        p(c).edit().putString("groups", arr.toString()).apply()
    }

    // グループを消す（中のtodoは「グループなし」になる）
    fun deleteGroup(c: Context, name: String) {
        val arr = JSONArray(p(c).getString("groups", "[]"))
        val out = JSONArray()
        for (i in 0 until arr.length()) if (arr.getString(i) != name) out.put(arr.getString(i))
        p(c).edit().putString("groups", out.toString()).apply()
        val list = all(c)
        for (t in list) if (t.group == name) t.group = ""
        saveAll(c, list)
    }

    // ---- 設定 ----
    fun apiKey(c: Context): String = p(c).getString("apiKey", "") ?: ""
    fun setApiKey(c: Context, v: String) { p(c).edit().putString("apiKey", v.trim()).apply() }
    fun model(c: Context): String = p(c).getString("model", "") ?: ""
    fun setModel(c: Context, v: String) { p(c).edit().putString("model", v.trim()).apply() }
    fun wantEvery(c: Context): Int = p(c).getInt("wantEvery", 3)
    fun setWantEvery(c: Context, v: Int) { p(c).edit().putInt("wantEvery", v).apply() }
    fun manaba(c: Context): String = p(c).getString("manaba", DEFAULT_MANABA) ?: DEFAULT_MANABA
    fun setManaba(c: Context, v: String) { p(c).edit().putString("manaba", v.trim()).apply() }
}
