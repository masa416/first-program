package com.masa.idlehome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// GoogleのAI（Gemini API）に、todoの下書きを作ってもらう
object Gemini {
    // モデルの名前はよく変わるので、使えるものを順番に試す（設定で指定したものが最優先）
    private val FALLBACK = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest")

    class ModelNotFound : Exception()

    // 戻り値：{"kind","future","due","school","minutes","step"}
    fun draft(c: Context, text: String): JSONObject {
        val key = Todos.apiKey(c)
        if (key.isEmpty()) throw IOException("APIキーが設定されていません")
        val prompt = buildPrompt(c, text)
        val models = ArrayList<String>()
        if (Todos.model(c).isNotEmpty()) models.add(Todos.model(c))
        models.addAll(FALLBACK)
        var last: Exception = IOException("使えるモデルが見つかりませんでした")
        for (m in models.distinct()) {
            try {
                return extractJson(call(key, m, prompt))
            } catch (e: ModelNotFound) {
                last = IOException("モデル $m が見つかりません")
            }
        }
        throw last
    }

    private fun buildPrompt(c: Context, text: String): String {
        val today = SimpleDateFormat("yyyy-MM-dd(E)", Locale.JAPAN).format(Date())
        val sb = StringBuilder()
        sb.append("あなたは、TODOの整理を手伝うアシスタントです。次のTODOを読んで、JSONだけを返してください。\n")
        sb.append("今日の日付: ").append(today).append("\n\n")
        sb.append("ルール:\n")
        sb.append("- kind: 学校の課題、または他人が関わることなら \"must\"。自分しか関わらないことなら \"want\"。\n")
        sb.append("- future: 将来の自分に役立つ度合い。\"high\" / \"mid\" / \"low\" のどれか。\n")
        sb.append("- due: 締め切りが書かれていれば yyyy-MM-dd の形で。書かれていなければ空文字。\n")
        sb.append("- school: 大学の授業や課題に関係するなら true、それ以外は false。\n")
        sb.append("- minutes: かかる時間の目安（分、整数）。\n")
        sb.append("- step: 最初の物理的な一歩。5分以内でできる、具体的な体の動きを1文で。例:「パソコンを開いて、課題文のPDFを開く」\n")
        val cor = Todos.corrections(c)
        if (cor.length() > 0) {
            sb.append("\nユーザーが自分で直した例（この基準に合わせてください）:\n")
            for (i in 0 until cor.length()) {
                val o = cor.getJSONObject(i)
                sb.append("- 「").append(o.optString("text")).append("」→ kind=").append(o.optString("kind"))
                    .append(", future=").append(o.optString("future")).append("\n")
            }
        }
        sb.append("\nTODO:「").append(text).append("」\n\n")
        sb.append("出力形式: {\"kind\":\"must\",\"future\":\"mid\",\"due\":\"\",\"school\":false,\"minutes\":30,\"step\":\"\"}")
        return sb.toString()
    }

    private fun call(key: String, model: String, prompt: String): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val con = url.openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 15000
            con.readTimeout = 40000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            con.setRequestProperty("x-goog-api-key", key)

            val part = JSONObject().put("text", prompt)
            val content = JSONObject().put("parts", JSONArray().put(part))
            val body = JSONObject()
                .put("contents", JSONArray().put(content))
                .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = con.responseCode
            val stream = if (code in 200..299) con.inputStream else con.errorStream
            val resp = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code == 404) throw ModelNotFound()
            if (code !in 200..299) throw IOException("HTTP $code " + resp.take(150))

            val parts = JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val pt = parts.getJSONObject(i)
                if (!pt.optBoolean("thought", false)) sb.append(pt.optString("text", ""))
            }
            return sb.toString()
        } finally {
            con.disconnect()
        }
    }

    // 返ってきた文字から { ... } の部分だけ取り出す
    private fun extractJson(s: String): JSONObject {
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) throw IOException("AIの返事が読めませんでした")
        return JSONObject(s.substring(a, b + 1))
    }
}
