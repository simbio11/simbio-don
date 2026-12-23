package com.simbio.don.app.backup

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.simbio.don.app.MainActivity
import com.simbio.don.app.R
import com.simbio.don.app.data.Backup
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.notify.DailyReminder
import com.simbio.don.app.pc.PcFolder
import com.simbio.don.app.pc.PcSync
import com.simbio.don.app.pc.SafDir
import com.simbio.don.app.pc.SyncDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * 자동 백업 (0.52) — 가계부가 이 폰에만 있어서, 폰을 잃거나 잠금 암호를 잊어도 되살릴 수 있게.
 *
 * - 켤 때만. 저장할 곳은 사용자가 고른 폴더(안드로이드 폴더 고르기) 또는 'PC 폴더' —
 *   PC로 보내기에서 고른 Syncthing 폴더 안 `_sync/devices/dont/backup/` (Midas 자리. 하루판 서버는 `out/`만 읽어 건드리지 않음)
 * - 매일 새벽 3시쯤(정확한 시각이 아니어도 되는 알람) + 앱을 열었을 때 하루 넘게 못 했으면 그때
 * - 파일: `Midas_자동백업_YYYY-MM-DD.json` — 손으로 만드는 백업 파일과 같은 내용, 같은 '백업에서 복원'으로 되살린다. 같은 날은 덮어씀
 * - 쓴 뒤 다시 읽어 똑같은지 확인하고 나서야 오래된 것을 지운다. 남기는 것: 최근 7개 + 달마다 마지막 것 6달 치.
 *   이름이 이 모양인 파일만 지운다 (손으로 만든 백업·Syncthing 충돌 사본·다른 파일은 안 건드림)
 * - 기록 수가 지난 백업의 절반 밑으로 줄었으면(새 폰에서 복원 전, 실수로 지움) 예전 백업을 지우지 않는다
 * - Midas는 인터넷을 쓰지 않는다. 폰 밖으로 옮기는 건 사용자의 Syncthing·파일 앱
 * - PC Helios에도 (0.53, [Config.pc]): 백업 암호로 잠근 파일을 'PC로 보내기'와 같은 길로 PC에 — [PcBackup].
 *   밤에 PC가 꺼져 있을 수 있어서, PC로 보내기가 PC에 닿을 때·앱을 열 때 하루([PcBackup.GAP_MS]) 지났으면 그때 보낸다
 */
object AutoBackup {
    const val PREFIX = "Midas_자동백업_"
    const val KEEP_RECENT = 7
    const val KEEP_MONTHS = 6
    /** 기록이 이만큼은 있어야 '크게 줄었는지'를 본다 */
    const val GUARD_MIN = 20
    /** 마지막 백업이 이보다 오래됐으면 앱을 열 때 한 번 (밤 알람이 밀리거나 꺼졌을 때) */
    const val CATCH_UP_MS = 26 * 3_600_000L
    /** 앱을 열 때 따라잡기가 실패했으면 이만큼은 다시 안 해 본다 */
    private const val RETRY_MS = 3 * 3_600_000L
    /** 실패 알림은 성공 뒤 처음 한 번, 그 뒤로는 사흘에 한 번까지 */
    private const val NOTIFY_AGAIN_MS = 3 * 24 * 3_600_000L
    val TIME: LocalTime = LocalTime.of(3, 0)
    private val NAME = Regex("^" + Regex.escape(PREFIX) + "(\\d{4}-\\d{2}-\\d{2})\\.json$")

    enum class Target { NONE, PC, FOLDER }

    /** [pc] = PC Helios에도 잠가서 보낸다 (폴더를 안 골라도 이것만으로 된다) */
    data class Config(val on: Boolean = false, val target: Target = Target.NONE, val folder: String = "", val pc: Boolean = false) {
        val folderReady: Boolean get() = target == Target.PC || (target == Target.FOLDER && folder.isNotBlank())
        val ready: Boolean get() = on && (folderReady || pc)
    }

    /** [note] = 백업은 했지만 알아야 할 것 (예전 백업을 남겨 둠) */
    data class Status(val at: Long, val ok: Boolean, val message: String, val auto: Boolean, val note: String? = null)

    /** 처음 설정 전(빈 가계부) — 빈 백업으로 예전 백업을 밀어내지 않게 건너뜀 */
    class NotSetUp : Exception("처음 설정 전이라 건너뛰었어요")

    // ── 이름·남길 것 (시험은 이것만으로) ──

    fun fileName(date: LocalDate) = "$PREFIX$date.json"

    fun dateOf(name: String): LocalDate? = NAME.matchEntire(name)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** 지울 자동 백업 파일들: 최근 [keepRecent]개와 달마다 마지막 것 [keepMonths]달 치를 뺀 나머지 */
    fun prune(names: Collection<String>, keepRecent: Int = KEEP_RECENT, keepMonths: Int = KEEP_MONTHS): List<String> {
        val dated = names.toSet().mapNotNull { n -> dateOf(n)?.let { n to it } }.sortedByDescending { it.second }
        val keep = dated.take(keepRecent).map { it.first }.toMutableSet()
        dated.groupBy { YearMonth.from(it.second) }.entries.sortedByDescending { it.key }.take(keepMonths)
            .forEach { (_, files) -> keep += files.first().first }
        return dated.map { it.first }.filter { it !in keep }
    }

    data class Written(
        val name: String,
        val entries: Int,
        /** 지운 오래된 백업 수 */
        val pruned: Int,
        /** 기록이 크게 줄어 예전 백업을 남겨 뒀다 */
        val keptOld: Boolean,
        /** 비교한 지난 기록 수 (다음 비교에 씀) */
        val compared: Int,
        /** 이 폴더의 자동 백업 수 (정리 뒤) */
        val files: Int,
    )

    /**
     * 폴더에 오늘 백업을 쓰고, 다시 읽어 똑같은지 확인한 뒤 오래된 것을 정리한다.
     * [previous] = 지난 백업의 기록 수 (0 = 모름 → 폴더의 가장 새 자동 백업에서 셈, null = 비교 안 함 — '지금 백업'으로 사용자가 확인)
     */
    fun writeTo(dir: SyncDir, json: String, date: LocalDate, previous: Int?): Written {
        val data = try {
            Backup.decode(json)
        } catch (e: Backup.BadBackup) {
            // 설정이 없는 빈 가계부는 복원도 못 하는 파일 — 쓰지 않고 건너뜀
            if ((JSONObject(json).optJSONArray("settings")?.length() ?: 0) == 0) throw NotSetUp()
            throw e
        }
        if (data.settings.isEmpty()) throw NotSetUp()
        val entries = data.entries.size
        val name = fileName(date)
        val before = dir.list().filter { !it.isDir }.map { it.name }.filter { dateOf(it) != null }
        val compared = if (previous == null) 0 else if (previous > 0) previous else newestCount(dir, before.filter { it != name })
        val bytes = json.toByteArray(Charsets.UTF_8)
        dir.write(name, bytes)
        val back = dir.read(name) ?: throw IOException("쓴 파일을 다시 읽지 못했어요")
        if (!back.contentEquals(bytes)) throw IOException("파일이 제대로 써지지 않았어요")
        val all = (before + name).toSet()
        if (compared >= GUARD_MIN && entries * 2 < compared) {
            return Written(name, entries, 0, keptOld = true, compared = compared, files = all.size)
        }
        val drop = prune(all)
        val gone = drop.count { dir.delete(it) }
        return Written(name, entries, gone, keptOld = false, compared = entries, files = all.size - gone)
    }

    /** 폴더의 가장 새 자동 백업의 기록 수 (없거나 못 읽으면 0) */
    private fun newestCount(dir: SyncDir, names: List<String>): Int {
        val newest = names.maxByOrNull { dateOf(it) ?: LocalDate.MIN } ?: return 0
        return runCatching { JSONObject(String(dir.read(newest) ?: return 0, Charsets.UTF_8)).optJSONArray("entries")?.length() ?: 0 }.getOrDefault(0)
    }

    /** 다 된 일 한 줄 */
    fun message(w: Written): String = buildString {
        append("${w.name} · 기록 ${"%,d".format(w.entries)}건")
        if (w.pruned > 0) append(" · 오래된 ${w.pruned}개 정리")
        append(" · 폴더에 ${w.files}개")
    }

    fun keptOldNote(w: Written) = keptOldNote(w.compared, w.entries)

    fun keptOldNote(compared: Int, entries: Int, where: String = "") =
        "기록이 ${"%,d".format(compared)}건에서 ${"%,d".format(entries)}건으로 크게 줄어서 ${where}예전 백업은 지우지 않고 남겨 뒀어요. " +
            "일부러 지운 거라면 '지금 백업'을 한 번 눌러 주세요."

    // ── 폰: 설정·상태 ──

    private const val PREFS = "auto_backup"
    private const val CHANNEL = "backup"
    private const val NOTIFICATION_ID = 31
    private const val PC_NOTIFICATION_ID = 32
    /** PC에 이만큼 못 보냈으면 알린다 (PC는 꺼져 있을 때가 많아 하루 이틀은 조용히) */
    const val PC_OVERDUE_MS = 3 * 24 * 3_600_000L
    /** PC에 못 보냈으면 이만큼은 다시 안 해 본다 (PC로 보내기는 2분마다라) */
    private const val PC_RETRY_MS = 30 * 60_000L

    val status = MutableStateFlow<Status?>(null)

    /** PC Helios에 보낸 마지막 결과 */
    val pcStatus = MutableStateFlow<Status?>(null)

    /** 마지막으로 백업한 때 (자동·직접 중 늦은 것, 0 = 없음) — 직접 백업한 뒤에도 화면이 바로 따라오게 */
    val lastAt = MutableStateFlow(0L)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun config(c: Context): Config = prefs(c).let { p ->
        Config(
            p.getBoolean("on", false),
            runCatching { Target.valueOf(p.getString("target", null) ?: "NONE") }.getOrDefault(Target.NONE),
            p.getString("folder", "") ?: "",
            p.getBoolean("pc", false),
        )
    }

    fun save(c: Context, cfg: Config) {
        val old = config(c)
        prefs(c).edit().putBoolean("on", cfg.on).putString("target", cfg.target.name).putString("folder", cfg.folder).putBoolean("pc", cfg.pc).apply {
            // 다른 곳으로 바꾸면 그 폴더의 백업과 다시 비교한다
            if (old.target != cfg.target || old.folder != cfg.folder) remove("count")
            // PC로 보내기 시작한 때 — 그때부터 사흘 못 보내면 알린다
            if (cfg.on && cfg.pc && !(old.on && old.pc)) putLong("pc_since", System.currentTimeMillis())
        }.apply()
        if (cfg.ready) schedule(c) else cancel(c)
    }

    fun lastStatus(c: Context): Status? = status.value ?: prefs(c).let { p ->
        if (!p.contains("last_at")) null
        else Status(p.getLong("last_at", 0), p.getBoolean("last_ok", false), p.getString("last_msg", "") ?: "", p.getBoolean("last_auto", true), p.getString("last_note", null))
    }?.also { status.value = it }

    fun lastOkAt(c: Context): Long = prefs(c).getLong("last_ok_at", 0)

    /** 직접 '백업 파일 만들기'를 한 때 */
    fun manualAt(c: Context): Long = prefs(c).getLong("manual_at", 0)

    fun markManual(c: Context, at: Long = System.currentTimeMillis()) {
        prefs(c).edit().putLong("manual_at", at).apply()
        lastBackupAt(c)
    }

    /** 마지막으로 백업한 때 — 자동(폴더·PC)·직접 중 늦은 것 (0 = 한 번도 없음). [lastAt]도 맞춘다 */
    fun lastBackupAt(c: Context): Long = maxOf(lastOkAt(c), manualAt(c), pcLastOkAt(c)).also { lastAt.value = it }

    private fun record(c: Context, s: Status) {
        status.value = s
        prefs(c).edit().putLong("last_at", s.at).putBoolean("last_ok", s.ok).putString("last_msg", s.message).putBoolean("last_auto", s.auto)
            .putString("last_note", s.note).apply {
                if (s.ok) putLong("last_ok_at", s.at)
            }.apply()
        lastBackupAt(c)
    }

    fun pcLastStatus(c: Context): Status? = pcStatus.value ?: prefs(c).let { p ->
        if (!p.contains("pc_at")) null
        else Status(p.getLong("pc_at", 0), p.getBoolean("pc_ok", false), p.getString("pc_msg", "") ?: "", p.getBoolean("pc_auto", true), p.getString("pc_note", null))
    }?.also { pcStatus.value = it }

    /** PC Helios에 마지막으로 보낸 때 (0 = 없음) */
    fun pcLastOkAt(c: Context): Long = prefs(c).getLong("pc_ok_at", 0)

    private fun recordPc(c: Context, s: Status) {
        pcStatus.value = s
        prefs(c).edit().putLong("pc_at", s.at).putBoolean("pc_ok", s.ok).putString("pc_msg", s.message).putBoolean("pc_auto", s.auto)
            .putString("pc_note", s.note).apply {
                if (s.ok) putLong("pc_ok_at", s.at)
            }.apply()
        lastBackupAt(c)
    }

    /** 자동으로 PC에 보낼 때가 됐나 — 하루 안에 보냈거나 방금 못 보냈으면 아직 */
    fun pcDue(c: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val p = prefs(c)
        return nowMs - pcLastOkAt(c) >= PcBackup.GAP_MS && nowMs - p.getLong("pc_at", 0) >= PC_RETRY_MS
    }

    /** 고른 폴더를 보여 줄 이름 */
    fun label(c: Context, cfg: Config = config(c)): String = when (cfg.target) {
        Target.PC -> PcSync.config(c).folder.takeIf { it.isNotBlank() }?.let { "PC 폴더 (${PcFolder.label(it)}) 안 devices/dont/backup" } ?: "PC 폴더 (빠졌어요)"
        Target.FOLDER -> PcFolder.label(cfg.folder)
        Target.NONE -> ""
    }

    /** 저장할 폴더 (없으면 만든다) */
    fun dir(c: Context, cfg: Config): SyncDir = when (cfg.target) {
        Target.PC -> {
            val pc = PcSync.config(c).folder
            if (pc.isBlank()) throw IOException("PC 폴더가 빠졌어요 — PC로 보내기에서 폴더를 다시 고르거나 다른 폴더를 골라 주세요")
            PcFolder.syncRoot(SafDir.open(c.contentResolver, Uri.parse(pc))).dir("devices").dir(PcFolder.DEVICE).dir("backup")
        }
        Target.FOLDER -> SafDir.open(c.contentResolver, Uri.parse(cfg.folder))
        Target.NONE -> throw IOException("저장할 폴더를 골라 주세요")
    }

    /**
     * 한 번 백업. [auto] = 밤 알람·앱 열 때 따라잡기(기록이 크게 줄었는지 보고, 실패하면 알림),
     * false = '지금 백업'(사용자가 보고 누른 것 — 비교 없이 정리)
     */
    suspend fun run(c: Context, auto: Boolean, now: LocalDateTime = LocalDateTime.now()): Status = lock.withLock {
        val cfg = config(c)
        val export = Export(c, now)
        // PC에만 두는 설정이면 폴더 칸은 건너뜀
        val folder = if (cfg.on && cfg.pc && !cfg.folderReady) null else folderPart(c, cfg, auto, now, export)
        // 자동이면 하루에 한 번쯤만 (PC로 보내기가 닿을 때 이미 보냈을 수 있다)
        val pc = if (cfg.on && cfg.pc && (!auto || pcDue(c))) pcPart(c, auto, now, export) else null
        folder ?: pc ?: pcLastStatus(c) ?: Status(System.currentTimeMillis(), false, "PC에 보낼 때를 기다려요", auto)
    }

    /** 백업 글은 한 번만 만든다 (폴더·PC 둘 다일 때) */
    private class Export(val c: Context, val now: LocalDateTime) {
        private var json: String? = null
        suspend fun get(): String = json ?: DonRepository.get(c).exportBackup(now).also { json = it }
    }

    private suspend fun folderPart(c: Context, cfg: Config, auto: Boolean, now: LocalDateTime, export: Export): Status {
        val at = System.currentTimeMillis()
        val p = prefs(c)
        var skipped = false
        val st = try {
            if (!cfg.on) throw IOException("자동 백업이 꺼져 있어요")
            if (!cfg.folderReady) throw IOException("저장할 폴더를 골라 주세요")
            val repo = DonRepository.get(c)
            // 폴더를 건드리기 전에 — 새 폰에서 설정 전이면 그냥 건너뜀
            if (!repo.isSetUp()) throw NotSetUp()
            val json = export.get()
            val target = dir(c, cfg)
            val w = writeTo(target, json, now.toLocalDate(), if (auto) p.getInt("count", 0) else null)
            p.edit().putInt("count", w.compared).apply()
            Status(at, true, message(w), auto, if (w.keptOld) keptOldNote(w) else null)
        } catch (e: NotSetUp) {
            skipped = true
            Status(at, false, e.message ?: "처음 설정 전이라 건너뛰었어요", auto)
        } catch (e: SecurityException) {
            Status(at, false, "폴더 권한이 없어요 — 폴더를 다시 골라 주세요", auto)
        } catch (e: Exception) {
            Status(at, false, "백업하지 못했어요 — ${e.message ?: "폴더를 다시 골라 주세요"}", auto)
        }
        record(c, st)
        if (auto && !st.ok && !skipped) notifyFailure(c, st.message, lastOkAt(c), "notified_at", NOTIFICATION_ID)
        if (st.ok) NotificationManagerCompat.from(c).cancel(NOTIFICATION_ID)
        return st
    }

    /** PC Helios에 잠근 백업 보내기 (백업 암호·PC 연결 링크가 있어야) */
    private suspend fun pcPart(c: Context, auto: Boolean, now: LocalDateTime, export: Export): Status {
        val at = System.currentTimeMillis()
        var skipped = false
        val st = try {
            val link = PcSync.config(c)
            if (!link.direct) throw IOException("PC로 보내기에 PC 연결 링크를 먼저 넣어 주세요")
            val password = BackupPassword.get(c) ?: throw IOException("백업 암호를 정해 주세요")
            if (!DonRepository.get(c).isSetUp()) throw NotSetUp()
            val json = export.get()
            val entries = JSONObject(json).optJSONArray("entries")?.length() ?: 0
            val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: ""
            val locked = BackupCrypto.lock(json, password, entries, OffsetDateTime.now(), version)
            val sent = PcBackup.send(link, locked, confirm = !auto)
            Status(at, sent.ok, sent.message, auto, if (sent.ok && sent.keptOld) keptOldNote(sent.compared, sent.entries, "PC의 ") else null)
        } catch (e: NotSetUp) {
            skipped = true
            Status(at, false, e.message ?: "처음 설정 전이라 건너뛰었어요", auto)
        } catch (e: Exception) {
            Status(at, false, e.message ?: "PC에 백업하지 못했어요", auto)
        }
        recordPc(c, st)
        if (st.ok) {
            NotificationManagerCompat.from(c).cancel(PC_NOTIFICATION_ID)
        } else if (auto && !skipped) {
            val since = maxOf(pcLastOkAt(c), prefs(c).getLong("pc_since", 0))
            if (since > 0 && at - since >= PC_OVERDUE_MS) {
                notifyFailure(c, "PC에 ${(at - since) / (24 * 3_600_000L)}일째 백업을 못 보냈어요 — ${st.message}", pcLastOkAt(c), "pc_notified_at", PC_NOTIFICATION_ID)
            }
        }
        return st
    }

    /** PC로 보내기가 PC에 닿았을 때·앱을 열 때 — 하루 지났으면 PC에도 백업 (화면 밖에서) */
    fun pcCatchUp(c: Context, nowMs: Long = System.currentTimeMillis()) {
        val app = c.applicationContext
        val cfg = config(app)
        if (!cfg.on || !cfg.pc || !pcDue(app, nowMs)) return
        scope.launch {
            delay(3_000)
            runCatching {
                lock.withLock {
                    val now = LocalDateTime.now()
                    if (pcDue(app)) {
                        pcPart(app, auto = true, now = now, export = Export(app, now))
                    }
                    Unit
                }
            }
        }
    }

    /** '지금 백업' 버튼 — 화면 밖에서 돌리고 결과는 [status]로 */
    fun runNow(c: Context, done: (Status) -> Unit = {}) {
        val app = c.applicationContext
        scope.launch {
            val s = run(app, auto = false)
            kotlinx.coroutines.withContext(Dispatchers.Main) { done(s) }
        }
    }

    /** 앱을 열 때: 알람을 다시 걸고(업데이트·강제 종료로 사라졌을 수 있다), 하루 넘게 못 했으면 지금 */
    fun onOpen(c: Context, nowMs: Long = System.currentTimeMillis()) {
        val cfg = config(c)
        if (!cfg.ready) return
        val app = c.applicationContext
        schedule(app)
        val p = prefs(app)
        val folderDue = cfg.folderReady && nowMs - lastOkAt(app) >= CATCH_UP_MS && nowMs - p.getLong("last_at", 0) >= RETRY_MS
        if (folderDue) {
            scope.launch {
                delay(5_000)  // 화면이 먼저 뜨게
                runCatching { run(app, auto = true) }  // PC도 때가 됐으면 같이
            }
        } else if (cfg.pc) {
            pcCatchUp(app, nowMs)
        }
    }

    /** 다음 새벽 3시부터 하루마다 (정확한 시각이 아니어도 되므로 배터리에 순한 방식) */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(TIME)
        if (!next.isAfter(now)) next = next.plusDays(1)
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, pending(c))
    }

    private fun cancel(c: Context) {
        c.getSystemService(AlarmManager::class.java)?.cancel(pending(c))
    }

    private fun pending(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 0, Intent(c, Receiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 밤 백업이 안 되면 알린다 — 폴더가 지워졌거나 권한이 풀렸을 때. 성공 뒤 처음 한 번, 그 뒤로는 사흘에 한 번까지 */
    private fun notifyFailure(c: Context, why: String, okAt: Long, key: String, id: Int) {
        val p = prefs(c)
        val last = p.getLong(key, 0)
        val now = System.currentTimeMillis()
        if (last > okAt && now - last < NOTIFY_AGAIN_MS) return
        if (!DailyReminder.canNotify(c)) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.backup_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 4,
            Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_BACKUP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val since = lastBackupAt(c).takeIf { it > 0 }?.let { " 마지막 백업은 ${shortDate(it)}이에요." }.orEmpty()
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_savings_fill)
            .setContentTitle("자동 백업을 못 했어요")
            .setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText(why + since))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(id, n) }
        p.edit().putLong(key, now).apply()
    }

    /** "12월 22일 03:02" */
    fun shortDate(ms: Long): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        return "${t.monthValue}월 ${t.dayOfMonth}일 ${"%02d:%02d".format(t.hour, t.minute)}"
    }

    /** "오늘" · "어제" · "3일 전" */
    fun ago(ms: Long, today: LocalDate = LocalDate.now()): String {
        val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        return when (val n = today.toEpochDay() - d.toEpochDay()) {
            0L -> "오늘"
            1L -> "어제"
            else -> if (n < 0) "오늘" else "${n}일 전"
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!config(context).ready) return
            val pending = goAsync()
            scope.launch {
                try {
                    run(context.applicationContext, auto = true)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
