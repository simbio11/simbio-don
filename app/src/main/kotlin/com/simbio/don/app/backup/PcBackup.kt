package com.simbio.don.app.backup

import android.content.Context
import com.simbio.don.app.ai.KeyVault
import com.simbio.don.app.pc.PcSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * PC Helios에 잠근 백업 보내기 (0.53) — 폰을 잃어도 PC(와 Helios '구글 드라이브에 저장' 사본)에 가계부 전체가 남게.
 *
 * - 길은 'PC로 보내기'와 같다: 연결 링크의 Tailscale 주소 → 안 되면 집 와이파이 주소, 같은 토큰. Midas는 인터넷을 쓰지 않는다
 * - 보내는 건 [BackupCrypto]로 잠근 파일뿐. PC·드라이브는 속(알림 글·메모·카드 끝자리)을 못 읽는다
 * - PC가 최근 7개 + 달마다 6달 치를 남기고, 기록이 크게 줄면 예전 것을 지우지 않는다 (Helios docs/08 9절)
 */
object PcBackup {
    /** 이만큼 지나야 다시 보낸다 (PC로 보내기가 붙을 때마다가 아니라 하루 한 번쯤) */
    const val GAP_MS = 20 * 3_600_000L

    data class Sent(val ok: Boolean, val message: String, val keptOld: Boolean = false, val compared: Int = 0, val entries: Int = 0)

    /**
     * POST {url}/money/backup?confirm= — [confirm] = 사용자가 '지금 백업'으로 누름(기록이 줄어도 그대로 정리).
     * [locked]는 이미 잠근 백업 글
     */
    suspend fun send(cfg: PcSync.Config, locked: String, confirm: Boolean): Sent = withContext(Dispatchers.IO) {
        val urls = cfg.urls
        if (!cfg.direct || urls.isEmpty()) return@withContext Sent(false, "PC로 보내기에 PC 연결 링크를 먼저 넣어 주세요")
        val bytes = locked.toByteArray(Charsets.UTF_8)
        var last: Sent? = null
        for ((idx, base) in urls.withIndex()) {
            if (!PcSync.allowedHost(base)) {
                last = Sent(false, "이 주소로는 보낼 수 없어요 (Tailscale 100.x · 집 와이파이 192.168.x · *.ts.net만)")
                continue
            }
            val via = if (cfg.lan.isNotBlank() && base == cfg.lan.trim().trimEnd('/')) " (와이파이)" else ""
            last = try {
                val conn = URL("$base/money/backup?confirm=$confirm").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 60_000
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.setRequestProperty("Authorization", "Bearer ${cfg.token}")
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(bytes) }
                    when (val code = conn.responseCode) {
                        in 200..299 -> {
                            val r = runCatching { JSONObject(conn.inputStream.bufferedReader().readText()) }.getOrNull()
                            reply(r, via)
                        }
                        401 -> Sent(false, "토큰이 맞지 않아요 — PC로 보내기에 연결 링크를 다시 넣어 주세요")
                        404, 405 -> Sent(false, "PC의 Helios가 아직 백업을 못 받아요 — Helios를 업데이트해 주세요")
                        413 -> Sent(false, "백업이 너무 커요 (16MB)")
                        422 -> Sent(false, "PC Helios가 백업 형식을 거절했어요 — Helios를 업데이트해 주세요")
                        else -> Sent(false, "PC 서버 오류 $code")
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                if (idx < urls.lastIndex) continue
                Sent(false, if (urls.size > 1) "PC에 닿지 않아요 (Tailscale도, 집 와이파이도) — PC가 켜져 있을 때 다시 해요" else "PC에 닿지 않아요 — PC가 켜져 있을 때 다시 해요")
            } catch (e: SecurityException) {
                Sent(false, "이 주소로는 보낼 수 없어요")
            }
            break
        }
        last ?: Sent(false, "보낼 주소가 없어요 — PC로 보내기에 연결 링크를 넣어 주세요")
    }

    /** 서버 답 → 한 줄 */
    fun reply(r: JSONObject?, via: String = ""): Sent {
        if (r == null || !r.optBoolean("stored", false)) return Sent(false, "PC가 백업을 받지 못했어요")
        val entries = r.optInt("entries")
        val keptOld = r.optBoolean("kept_old")
        val msg = buildString {
            append("PC에 보냄$via · 기록 ${"%,d".format(entries)}건")
            val pruned = r.optInt("pruned")
            if (pruned > 0) append(" · 오래된 ${pruned}개 정리")
            if (r.has("files")) append(" · PC에 ${r.optInt("files")}개")
        }
        return Sent(true, msg, keptOld, r.optInt("compared"), entries)
    }
}

/**
 * 백업 암호 — 폰의 키 저장소(AndroidKeyStore)로 잠가 이 폰에만. 앱 백업 파일에도, PC에도 안 간다.
 * 잊으면 PC에 있는 잠긴 백업은 아무도 못 푼다 (Midas도, Helios도)
 */
object BackupPassword {
    private const val PREFS = "auto_backup"
    private const val KEY = "pc_pw"
    private const val ALIAS = "dont_backup_pw"

    fun get(c: Context): String? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        ?.let { KeyVault.open(it, ALIAS) }?.takeIf { it.length >= BackupCrypto.MIN_PASSWORD }

    fun isSet(c: Context): Boolean = get(c) != null

    fun set(c: Context, password: String) {
        require(password.length >= BackupCrypto.MIN_PASSWORD)
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, KeyVault.seal(password, ALIAS)).apply()
    }

    fun clear(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    /** 쓸 만한 암호인가 — 6자 이상, 두 번 같게. 문제가 있으면 한 줄 */
    fun problem(first: String, second: String): String? = when {
        first.length < BackupCrypto.MIN_PASSWORD -> "${BackupCrypto.MIN_PASSWORD}자 이상으로 정해 주세요"
        first != second -> "두 번 넣은 암호가 달라요"
        first.isBlank() -> "빈칸만으로는 안 돼요"
        else -> null
    }
}
