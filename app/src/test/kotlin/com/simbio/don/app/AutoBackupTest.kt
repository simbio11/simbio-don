package com.simbio.don.app

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.simbio.don.app.backup.AutoBackup
import com.simbio.don.app.data.Backup
import com.simbio.don.app.data.DonDatabase
import com.simbio.don.app.data.DonRepository
import com.simbio.don.app.pc.FileDir
import com.simbio.don.app.pc.PcSync
import com.simbio.don.app.ui.AutoBackupSection
import com.simbio.don.app.ui.DonTheme
import com.simbio.don.app.ui.OnboardingScreen
import com.simbio.don.budget.Category
import com.simbio.don.budget.EntryType
import com.simbio.don.budget.FixedExpense
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 0.52 자동 백업: 가계부가 폰에만 있어서, 고른 폴더에 매일 백업 파일을 남기고 마지막 백업 날을 보여 준다.
 * 폴더는 시험에선 일반 파일(FileDir) — 폰에선 안드로이드 폴더 고르기(SafDir)로 같은 일을 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w400dp-h880dp-xhdpi")
class AutoBackupTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.of(2026, 12, 22)

    @Before
    fun setUp() {
        DonDatabase.inMemoryForTests = true
        DonRepository.resetForTests()
        AutoBackup.status.value = null
        AutoBackup.pcStatus.value = null
        AutoBackup.lastAt.value = 0
    }

    @After
    fun tearDown() = DonRepository.resetForTests()

    /** 기록 [n]건이 있는 가계부 (따로 쓰는 메모리 DB) */
    private fun ledger(n: Int): Pair<DonDatabase, DonRepository> = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, DonDatabase::class.java).allowMainThreadQueries().build()
        val repo = DonRepository(db.dao(), db)
        repo.completeOnboarding(3_300_000, 25, listOf(FixedExpense("월세", 1_000_000)), 300_000, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        repeat(n) { i -> repo.addManual(LocalDate.of(2026, 11, 26).plusDays((i % 26).toLong()), 1_000L + i, "가게$i", EntryType.SPEND, Category.FOOD) }
        db to repo
    }

    private fun json(n: Int): String {
        val (db, repo) = ledger(n)
        return runBlocking { repo.exportBackup(today.atTime(3, 0)) }.also { db.close() }
    }

    private fun names(dir: File) = dir.list().orEmpty().sorted()

    @Test
    fun `자동 백업 이름만 골라 최근 7개와 달마다 하나씩 6달 치를 남긴다`() {
        assertEquals("Midas_자동백업_2026-12-22.json", AutoBackup.fileName(today))
        assertEquals(today, AutoBackup.dateOf("Midas_자동백업_2026-12-22.json"))
        assertNull(AutoBackup.dateOf("Midas_백업_2026-12-22.json"))                                  // 직접 만든 백업
        assertNull(AutoBackup.dateOf("Midas_자동백업_2026-12-20.sync-conflict-20261220-120000-ABC.json"))  // Syncthing 충돌 사본
        assertNull(AutoBackup.dateOf("Midas_자동백업_2026-13-01.json"))
        assertNull(AutoBackup.dateOf("Midas_자동백업_2026-12-22.json.tmp"))

        val days = (1..22).map { AutoBackup.fileName(LocalDate.of(2026, 12, it)) }
        val older = listOf("2026-11-30", "2026-11-15", "2026-10-31", "2026-10-01", "2026-09-30", "2026-08-31", "2026-07-31", "2026-06-30", "2026-05-31")
            .map { AutoBackup.fileName(LocalDate.parse(it)) }
        val others = listOf("Midas_백업_2026-12-01.json", "Midas_자동백업_2026-12-20.sync-conflict-20261220-120000-ABC.json", "메모.txt")
        val drop = AutoBackup.prune(days + older + others)
        val kept = (days + older).filter { it !in drop }.map { AutoBackup.dateOf(it).toString() }.sorted()
        // 최근 7개(12/16~22) + 달마다 마지막 것: 11/30·10/31·9/30·8/31·7/31 (12월은 12/22) — 6달 넘은 6/30·5/31은 지움
        assertEquals(
            listOf("2026-07-31", "2026-08-31", "2026-09-30", "2026-10-31", "2026-11-30") + (16..22).map { "2026-12-%02d".format(it) },
            kept,
        )
        assertTrue(drop.none { it in others })
        assertEquals(22 + 9 - 12, drop.size)
        // 7개 이하면 하나도 안 지운다
        assertTrue(AutoBackup.prune(days.take(7)).isEmpty())
    }

    @Test
    fun `폴더에 쓰고 다시 읽어 맞는지 본 뒤 오래된 자동 백업만 정리한다`() {
        val folder = tmp.newFolder("백업")
        val body = json(25)
        (10..17).forEach { File(folder, AutoBackup.fileName(LocalDate.of(2026, 12, it))).writeText(body) }
        File(folder, "Midas_백업_2026-12-01.json").writeText(body)
        File(folder, "Midas_자동백업_2026-12-15.sync-conflict-20261215-1.json").writeText(body)

        val count = Backup.decode(body).entries.size
        assertTrue(count >= 25)
        val w = AutoBackup.writeTo(FileDir(folder), body, today, previous = 0)
        assertEquals("Midas_자동백업_2026-12-22.json", w.name)
        assertEquals(count, w.entries)
        assertEquals(2, w.pruned)   // 12/10·12/11
        assertFalse(w.keptOld)
        assertEquals(7, w.files)
        assertEquals(body, File(folder, w.name).readText())
        assertEquals(count, Backup.decode(File(folder, w.name).readText()).entries.size)
        assertFalse(File(folder, AutoBackup.fileName(LocalDate.of(2026, 12, 10))).exists())
        assertTrue(File(folder, "Midas_백업_2026-12-01.json").exists())
        assertTrue(File(folder, "Midas_자동백업_2026-12-15.sync-conflict-20261215-1.json").exists())
        assertTrue(AutoBackup.message(w).startsWith("Midas_자동백업_2026-12-22.json · 기록 ${count}건 · 오래된 2개 정리"))

        // 같은 날 또 하면 그 파일을 새로 덮어쓴다
        val again = json(26)
        val w2 = AutoBackup.writeTo(FileDir(folder), again, today, previous = w.compared)
        assertEquals(count + 1, w2.entries)
        assertEquals(7, w2.files)
        assertEquals(again, File(folder, w.name).readText())
    }

    @Test
    fun `기록이 크게 줄면 예전 백업을 지우지 않는다 - 새 폰에서 복원 전이나 실수로 지웠을 때`() {
        val folder = tmp.newFolder("백업")
        val full = json(30)
        val fc = Backup.decode(full).entries.size
        var prev = 0
        (14..21).forEach { d -> prev = AutoBackup.writeTo(FileDir(folder), full, LocalDate.of(2026, 12, d), prev).compared }
        assertEquals(fc, prev)
        assertEquals(7, names(folder).size)

        val few = json(3)
        val fewCount = Backup.decode(few).entries.size
        assertTrue(fewCount * 2 < fc)
        val w = AutoBackup.writeTo(FileDir(folder), few, today, previous = prev)
        assertTrue(w.keptOld)
        assertEquals(0, w.pruned)
        assertEquals(8, names(folder).size)
        assertEquals(fc, w.compared)   // 다음 밤에도 처음 기록 수와 비교
        assertTrue(AutoBackup.keptOldNote(w).contains("${fc}건에서 ${fewCount}건"))

        // 지난 수를 모르면(새 폰·앱 데이터 지움) 폴더의 가장 새 자동 백업에서 센다 — 오늘 쓴 3건짜리는 빼고
        val w0 = AutoBackup.writeTo(FileDir(folder), few, today, previous = 0)
        assertTrue(w0.keptOld)
        assertEquals(fc, w0.compared)

        // '지금 백업'(사용자가 보고 누름)은 비교 없이 정리
        val now = AutoBackup.writeTo(FileDir(folder), few, today, previous = null)
        assertFalse(now.keptOld)
        assertEquals(1, now.pruned)
        assertEquals(fewCount, now.compared)
        assertEquals(7, names(folder).size)
    }

    @Test
    fun `처음 설정 전 빈 가계부는 백업하지 않는다`() {
        val folder = tmp.newFolder("백업")
        val empty = Backup.encode(
            Backup.Data(
                settings = emptyList(), fixed = emptyList(), cycles = emptyList(), entries = emptyList(), rules = emptyList(),
                settled = emptyList(), categoryRules = emptyList(), mocks = emptyList(), houses = emptyList(), categoryBudgets = emptyList(),
                goals = emptyList(), accounts = emptyList(),
            ),
            today.atTime(3, 0),
        )
        val r = runCatching { AutoBackup.writeTo(FileDir(folder), empty, today, previous = 0) }
        assertTrue(r.exceptionOrNull() is AutoBackup.NotSetUp)
        assertTrue(names(folder).isEmpty())
    }

    @Test
    fun `자동 백업 파일로 다른 폰에서 그대로 되살린다`() = runBlocking {
        val folder = tmp.newFolder("백업")
        val (db, repo) = ledger(12)
        val before = db.dao().allEntriesNow()
        val w = AutoBackup.writeTo(FileDir(folder), repo.exportBackup(today.atTime(3, 0)), today, previous = 0)
        db.close()

        // 새 폰: 처음 화면에서 '백업 파일로 되살리기' — 설정 전 빈 가계부에 바로 복원
        val db2 = Room.inMemoryDatabaseBuilder(app, DonDatabase::class.java).allowMainThreadQueries().build()
        val repo2 = DonRepository(db2.dao(), db2)
        assertNull(db2.dao().settingsNow())
        repo2.restoreBackup(File(folder, w.name).readText())
        assertEquals(before, db2.dao().allEntriesNow())
        assertEquals(25, db2.dao().settingsNow()!!.payDay)
        db2.close()
    }

    @Test
    fun `켜고 끄면 새벽 알람을 걸고 풀고 마지막 백업을 기억한다`() {
        val am = app.getSystemService(AlarmManager::class.java)
        assertFalse(AutoBackup.config(app).ready)
        AutoBackup.save(app, AutoBackup.Config(on = true, target = AutoBackup.Target.NONE))
        assertFalse(AutoBackup.config(app).ready)   // 폴더를 고르기 전엔 안 돈다
        assertTrue(shadowOf(am).scheduledAlarms.isEmpty())

        AutoBackup.save(app, AutoBackup.Config(on = true, target = AutoBackup.Target.FOLDER, folder = "content://com.android.externalstorage.documents/tree/primary%3AMidas"))
        assertTrue(AutoBackup.config(app).ready)
        assertEquals(AutoBackup.Target.FOLDER, AutoBackup.config(app).target)
        assertEquals(1, shadowOf(am).scheduledAlarms.size)
        assertEquals("Midas", AutoBackup.label(app))

        AutoBackup.save(app, AutoBackup.config(app).copy(on = false))
        assertTrue(shadowOf(am).scheduledAlarms.isEmpty())
        assertEquals(AutoBackup.Target.FOLDER, AutoBackup.config(app).target)   // 다시 켜면 같은 폴더

        assertEquals(0L, AutoBackup.lastBackupAt(app))
        AutoBackup.markManual(app, 1_766_000_000_000)
        assertEquals(1_766_000_000_000, AutoBackup.lastBackupAt(app))
        assertEquals(1_766_000_000_000, AutoBackup.lastAt.value)
        assertEquals("오늘", AutoBackup.ago(System.currentTimeMillis()))
        assertEquals("3일 전", AutoBackup.ago(today.minusDays(3).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), today))
    }

    @Test
    fun `밤 백업이 폴더에 못 쓰면 알리고 처음 설정 전이면 조용히 건너뛴다`() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(NotificationManager::class.java)
        AutoBackup.save(app, AutoBackup.Config(on = true, target = AutoBackup.Target.FOLDER, folder = "content://com.android.externalstorage.documents/tree/primary%3AMidas"))

        // 처음 설정 전: 빈 백업으로 예전 것을 밀어내지 않게 건너뜀 (알림 없음)
        val skip = AutoBackup.run(app, auto = true, now = LocalDateTime.of(2026, 12, 22, 3, 0))
        assertFalse(skip.ok)
        assertTrue(skip.message.contains("처음 설정 전"))
        assertTrue(shadowOf(nm).allNotifications.isEmpty())

        // 설정한 뒤 폴더가 지워졌거나 권한이 풀림 → 실패 알림, 마지막 성공은 그대로
        DonRepository.get(app).completeOnboarding(3_300_000, 25, emptyList(), 0, DayOfWeek.MONDAY, LocalDate.of(2026, 11, 25))
        val bad = AutoBackup.run(app, auto = true, now = LocalDateTime.of(2026, 12, 22, 3, 0))
        assertFalse(bad.ok)
        assertTrue(bad.message.startsWith("백업하지 못했어요") || bad.message.startsWith("폴더 권한"))
        assertEquals(0L, AutoBackup.lastOkAt(app))
        val n = shadowOf(nm).allNotifications.single()
        assertEquals("자동 백업을 못 했어요", shadowOf(n).contentTitle.toString())
        assertEquals(bad, AutoBackup.lastStatus(app))
    }

    @Test
    fun `설정의 백업 칸 - 마지막 백업 날과 저장할 곳 고르기`() {
        PcSync.save(app, PcSync.Config(enabled = true, folder = "content://com.android.externalstorage.documents/tree/primary%3ASync%2FHelios"))
        compose.setContent { DonTheme { Column(Modifier.verticalScroll(rememberScrollState())) { AutoBackupSection() } } }
        compose.onNodeWithText("아직 백업한 적이 없어요").assertExists()
        compose.onNodeWithText("지금 백업").assertDoesNotExist()

        compose.onNodeWithContentDescription("자동 백업").performClick()
        compose.onNodeWithText("어디에 둘지 골라 주세요").assertExists()
        compose.onNodeWithText("폴더 고르기").assertExists()
        // PC로 보내기 폴더(Syncthing)가 있으면 그 안 Midas 자리에 둘 수 있다
        compose.onNodeWithText("PC 폴더에 두기").performScrollTo().performClick()
        // 고르자마자 한 번 백업해 본다 — 이 가계부는 아직 처음 설정 전이라 건너뜀
        compose.waitUntil(5_000) { AutoBackup.status.value != null }
        compose.waitForIdle()
        assertTrue(AutoBackup.status.value!!.message.contains("처음 설정 전"))
        assertEquals(AutoBackup.Target.PC, AutoBackup.config(app).target)
        assertTrue(AutoBackup.config(app).ready)
        compose.onNodeWithText("저장할 곳: PC 폴더 (Sync/Helios) 안 devices/dont/backup").assertExists()
        compose.onNodeWithText("PC 폴더에 두기").assertDoesNotExist()

        // 직접 만든 백업도 '마지막 백업'에 바로 나온다
        AutoBackup.markManual(app)
        compose.waitForIdle()
        compose.onNodeWithText("아직 백업한 적이 없어요").assertDoesNotExist()
        compose.onNodeWithText("마지막 백업:", substring = true).assertExists()
        compose.onNodeWithText("(오늘)", substring = true).assertExists()
    }

    @Test
    fun `처음 화면에서 백업 파일로 되살리기`() {
        var asked = 0
        compose.setContent { DonTheme { OnboardingScreen(today, onRestore = { asked++ }) {} } }
        compose.onNodeWithText("백업 파일로 되살리기").performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `되살리기를 못 하는 곳에선 버튼이 없다`() {
        compose.setContent { DonTheme { OnboardingScreen(today) {} } }
        compose.onNodeWithText("백업 파일로 되살리기").assertDoesNotExist()
    }
}
