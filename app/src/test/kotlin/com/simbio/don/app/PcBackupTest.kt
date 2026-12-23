package com.simbio.don.app

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.backup.AutoBackup
import com.simbio.don.app.backup.BackupCrypto
import com.simbio.don.app.backup.BackupPassword
import com.simbio.don.app.backup.PcBackup
import com.simbio.don.app.data.Backup
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.pc.PcSync
import com.simbio.don.app.ui.AutoBackupSection
import com.simbio.don.app.ui.BackupPasswordForm
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 잠근 백업을 PC Helios에 (0.53) — 백업 암호로만 풀리고, PC로 보내기와 같은 길·같은 토큰으로 가고,
 * 하루 안엔 다시 안 보내고, 못 보내면 까닭을 알려 주고, 잠긴 파일로 새 폰에서 되살린다
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class PcBackupTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val password = "가계부암호123"
    private val token = "t0k3n-0123456789abcdef"

    /** 가짜 PC Helios — 받은 요청 (주소+물음, 토큰 머리, 몸) */
    private data class Got(val target: String, val auth: String?, val body: String)
    private val got = CopyOnWriteArrayList<Got>()
    @Volatile private var code = 200
    private var pc: ServerSocket? = null

    @Before
    fun setUp() {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
        AutoBackup.status.value = null
        AutoBackup.pcStatus.value = null
        AutoBackup.lastAt.value = 0
        PcSync.status.value = null
    }

    @After
    fun tearDown() {
        pc?.close()
        DonRepository.resetForTests()
    }

    private fun startPc(): String {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        pc = ss
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching { s.use { answer(it) } }
            }
        }
        return "http://127.0.0.1:${ss.localPort}"
    }

    private fun answer(s: Socket) {
        val input = BufferedInputStream(s.getInputStream())
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val b = input.read()
            if (b < 0) return
            head.append(b.toChar())
        }
        val lines = head.toString().split("\r\n")
        val target = lines[0].split(" ")[1]
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(body, off, len - off)
            if (n < 0) break
            off += n
        }
        val text = String(body, 0, off, Charsets.UTF_8)
        got += Got(target, headers["authorization"], text)
        val entries = runCatching { JSONObject(text).optInt("entries") }.getOrDefault(0)
        val reply = (if (code == 200) """{"ok":true,"stored":true,"name":"Midas_백업_2026-12-22.enc.json","entries":$entries,"pruned":0,"files":1,"kept_old":false,"compared":$entries}""" else "{}")
            .toByteArray(Charsets.UTF_8)
        val out = s.getOutputStream()
        out.write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${reply.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.write(reply)
        out.flush()
    }

    /** 기록 [n]건이 있는 가계부 (따로 쓰는 메모리 DB) */
    private fun ledger(n: Int): Pair<DonDatabase, DonRepository> = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, DonDatabase::class.java).allowMainThreadQueries().build()
        val repo = DonRepository(db.dao(), db)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000)), 300_000, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repeat(n) { i -> repo.addManual(LocalDate.of(2026, 11, 26).plusDays(i.toLong()), 1_000L + i, "가게$i", EntryType.SPEND, Category.FOOD) }
        db to repo
    }

    private val at = OffsetDateTime.of(2026, 12, 22, 3, 1, 0, 0, ZoneOffset.ofHours(9))

    @Test
    fun `잠근 백업은 백업 암호로만 풀리고 겉에는 날짜와 기록 수만 보인다`() = runBlocking {
        val (db, repo) = ledger(6)
        val json = repo.exportBackup(LocalDate.of(2026, 12, 22).atTime(3, 0))
        val n = Backup.decode(json).entries.size
        db.close()

        val locked = BackupCrypto.lock(json, password, n, at, "0.53.0")
        val o = JSONObject(locked)
        assertEquals("dont-backup-enc", o.getString("format"))
        assertEquals(1, o.getInt("version"))
        assertEquals(n, o.getInt("entries"))
        assertEquals("2026-12-22T03:01+09:00", o.getString("created_at"))
        assertEquals("PBKDF2-HMAC-SHA256", o.getJSONObject("kdf").getString("name"))
        assertEquals(BackupCrypto.ITER, o.getJSONObject("kdf").getInt("iter"))
        assertEquals(16, Base64.getDecoder().decode(o.getJSONObject("kdf").getString("salt")).size)
        assertEquals("AES-256-GCM", o.getJSONObject("cipher").getString("name"))
        assertEquals(12, Base64.getDecoder().decode(o.getJSONObject("cipher").getString("iv")).size)
        assertFalse(locked.contains("가게"))
        assertFalse(locked.contains("dont-backup\""))   // 속 백업의 형식 이름도 안 보인다

        assertTrue(BackupCrypto.isLocked(locked))
        assertFalse(BackupCrypto.isLocked(json))
        assertEquals(json, BackupCrypto.unlock(locked, password))
        assertEquals(json, BackupCrypto.open(json, null))   // 잠기지 않은 백업은 그대로
        assertTrue(runCatching { BackupCrypto.unlock(locked, "틀린암호456") }.exceptionOrNull() is BackupCrypto.WrongPassword)
        assertTrue(runCatching { BackupCrypto.open(locked, null) }.exceptionOrNull() is BackupCrypto.NeedPassword)
        assertTrue(runCatching { BackupCrypto.unlock("""{"format":"dont-backup-enc","version":1}""", password) }.exceptionOrNull() is Backup.BadBackup)
        assertTrue(runCatching { BackupCrypto.unlock(o.put("version", 2).toString(), password) }.exceptionOrNull() is Backup.BadBackup)
        // 같은 백업도 잠글 때마다 다르게 (소금·IV를 새로)
        assertNotEquals(o.getString("data"), JSONObject(BackupCrypto.lock(json, password, n, at, "0.53.0")).getString("data"))

        // 새 폰: 잠긴 파일 + 백업 암호로 그대로 되살린다
        val db2 = Room.inMemoryDatabaseBuilder(app, DonDatabase::class.java).allowMainThreadQueries().build()
        val repo2 = DonRepository(db2.dao(), db2)
        repo2.restoreBackup(BackupCrypto.open(locked, password))
        assertEquals(n, db2.dao().allEntriesNow().size)
        assertEquals(25, db2.dao().settingsNow()!!.payDay)
        db2.close()
    }

    @Test
    fun `PC Helios에 잠가서 보내고 하루 안엔 다시 안 보낸다`() = runBlocking {
        val url = startPc()
        val repo = DonRepository.get(app)
        repo.completeOnboarding(3_300_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repeat(3) { i -> repo.addManual(LocalDate.of(2026, 12, 1).plusDays(i.toLong()), 5_000L, "편의점", EntryType.SPEND, Category.FOOD) }
        val n = Backup.decode(repo.exportBackup(LocalDate.of(2026, 12, 22).atTime(3, 0))).entries.size
        PcSync.save(app, PcSync.Config(enabled = true, url = url, token = token))
        BackupPassword.set(app, password)
        // 폴더는 안 골라도 PC만으로 된다
        AutoBackup.save(app, AutoBackup.Config(on = true, pc = true))
        assertTrue(AutoBackup.config(app).ready)

        val st = AutoBackup.run(app, auto = false)
        assertTrue(st.message, st.ok)
        assertTrue(st.message, st.message.startsWith("PC에 보냄 · 기록 ${n}건"))
        val g = got.single()
        assertEquals("/money/backup?confirm=true", g.target)   // '지금 백업' = 사용자가 확인
        assertEquals("Bearer $token", g.auth)
        assertTrue(BackupCrypto.isLocked(g.body))
        assertFalse(g.body.contains("편의점"))
        assertEquals(n, Backup.decode(BackupCrypto.unlock(g.body, password)).entries.size)
        assertTrue(AutoBackup.pcLastOkAt(app) > 0)
        assertEquals(AutoBackup.pcLastOkAt(app), AutoBackup.lastBackupAt(app))   // '마지막 백업'에도 PC가 든다
        assertEquals(st, AutoBackup.pcLastStatus(app))

        // 밤 알람·PC로 보내기가 닿을 때: 하루 안에 보냈으니 건너뜀
        AutoBackup.run(app, auto = true)
        assertEquals(1, got.size)
        assertFalse(AutoBackup.pcDue(app))
        assertTrue(AutoBackup.pcDue(app, System.currentTimeMillis() + PcBackup.GAP_MS + 1))
    }

    @Test
    fun `PC에 못 보내면 까닭을 알려 준다`() = runBlocking {
        AutoBackup.save(app, AutoBackup.Config(on = true, pc = true))
        // PC 연결 링크가 없음
        assertTrue(AutoBackup.run(app, auto = false).message.contains("PC 연결 링크"))
        // 백업 암호가 없음
        val url = startPc()
        PcSync.save(app, PcSync.Config(enabled = true, url = url, token = token))
        assertEquals("백업 암호를 정해 주세요", AutoBackup.run(app, auto = false).message)
        assertTrue(got.isEmpty())
        // 처음 설정 전 — 보내지 않고 건너뜀
        BackupPassword.set(app, password)
        assertTrue(AutoBackup.run(app, auto = false).message.contains("처음 설정 전"))
        assertTrue(got.isEmpty())
        // 백업을 아직 못 받는 예전 Helios
        DonRepository.get(app).completeOnboarding(3_300_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        code = 404
        val old = AutoBackup.run(app, auto = false)
        assertFalse(old.ok)
        assertTrue(old.message, old.message.contains("Helios를 업데이트"))
        assertEquals(0L, AutoBackup.pcLastOkAt(app))
        // PC가 꺼져 있음
        val closed = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).let { val p = it.localPort; it.close(); p }
        PcSync.save(app, PcSync.Config(enabled = true, url = "http://127.0.0.1:$closed", token = token))
        val off = AutoBackup.run(app, auto = false)
        assertTrue(off.message, off.message.startsWith("PC에 닿지 않아요"))
        assertEquals(0L, AutoBackup.pcLastOkAt(app))
    }

    @Test
    fun `설정에서 PC Helios에도 두기를 켠다`() {
        PcSync.save(app, PcSync.Config(enabled = true, url = "http://127.0.0.1:9", token = token))
        BackupPassword.set(app, password)
        AutoBackup.save(app, AutoBackup.Config(on = true))
        compose.setContent { DonTheme { Column(Modifier.verticalScroll(rememberScrollState())) { AutoBackupSection() } } }
        compose.onNodeWithText("PC Helios에도 두기").assertExists()
        compose.onNodeWithText("백업 암호: 정해 둠 — 잊으면 PC 백업을 못 풀어요").assertDoesNotExist()

        compose.onNodeWithContentDescription("PC에도 백업").performScrollTo().performClick()
        // 켜자마자 한 번 — 이 가계부는 아직 처음 설정 전이라 건너뜀
        compose.waitUntil(10_000) { AutoBackup.pcStatus.value != null }
        compose.waitForIdle()
        assertTrue(AutoBackup.config(app).pc)
        assertTrue(AutoBackup.pcStatus.value!!.message.contains("처음 설정 전"))
        compose.onNodeWithText("백업 암호: 정해 둠 — 잊으면 PC 백업을 못 풀어요").assertExists()
        compose.onNodeWithText("아직 PC에 보낸 적이 없어요").assertExists()
        compose.onNodeWithText("폰 안 폴더에도 두려면 골라 주세요 (안 골라도 PC에는 보내요)").assertExists()
    }

    @Test
    fun `백업 암호는 6자 이상 두 번 같게`() {
        var done: String? = null
        compose.setContent { DonTheme { BackupPasswordForm(set = true, onCancel = {}) { done = it } } }
        compose.onNodeWithContentDescription("백업 암호").performTextInput("abc")
        compose.onNodeWithText("이 암호로 정하기").performClick()
        compose.onNodeWithText("6자 이상으로 정해 주세요").assertExists()
        compose.onNodeWithContentDescription("백업 암호").performTextInput("defgh")
        compose.onNodeWithContentDescription("백업 암호 한 번 더").performTextInput("abcdefgX")
        compose.onNodeWithText("이 암호로 정하기").performClick()
        compose.onNodeWithText("두 번 넣은 암호가 달라요").assertExists()
        assertNull(done)
        // 한 번 더 칸을 지우고 같게
        compose.onNodeWithContentDescription("백업 암호 한 번 더").performTextClearance()
        compose.onNodeWithContentDescription("백업 암호 한 번 더").performTextInput("abcdefgh")
        compose.onNodeWithText("이 암호로 정하기").performClick()
        assertEquals("abcdefgh", done)
    }
}
