package com.simbio.don.app

import com.simbio.don.app.pc.FileDir
import com.simbio.don.app.pc.PcChange
import com.simbio.don.app.pc.PcFolder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.flow.first
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.GZIPOutputStream

/**
 * 0.42: PC로 보내기 — 폴더 길 (하루판 폴더 동기화 docs/35와 같은 규칙, Tailscale 없이).
 * Midas는 _sync/devices/dont/out/에 스냅샷 기록 하나를 남기고, PC 사본(pc/snapshot.json.gz)이 처리했다고 하면 지운다.
 */
@RunWith(RobolectricTestRunner::class)
class PcFolderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun body(created: String = "2026-11-30T16:00+09:00", entries: Int = 2, spent: Long = 50_000) = JSONObject()
        .put("format", "dont-pc-snapshot").put("version", 1).put("created_at", created).put("app_version", "0.42.0")
        .put("cycle", JSONObject().put("start", "2026-11-25").put("end", "2026-12-24").put("budget", 2_000_000).put("spent", spent))
        .put("accounts", JSONArray().put(JSONObject().put("id", 1).put("name", "하나은행 생활비").put("kind", "BANK").put("balance", 800_000)))
        .put("categories", JSONArray())
        .put("entries", JSONArray().apply {
            repeat(entries) { i -> put(JSONObject().put("id", i + 1).put("date", "2026-11-%02d".format(1 + i % 28)).put("amount", 1000 + i).put("type", "SPEND").put("category", "FOOD").put("label", "가게$i")) }
        })
        .put("fixed", JSONArray())

    private fun out(root: File) = File(root, "_sync/devices/dont/out")
    private fun ops(root: File) = out(root).listFiles().orEmpty().filter { it.name.endsWith(".json") }.sortedBy { it.name }

    /** PC 하루판이 쓰는 사본 (gzip JSON) */
    private fun pcWrites(root: File, applied: List<String> = emptyList(), rejected: Map<String, String> = emptyMap(), seq: Int = 0, changes: JSONArray? = null) {
        val snap = JSONObject().put("v", 1).put("applied", JSONArray(applied)).put("rejected", JSONObject(rejected))
            .put("seq", JSONObject().put("dont", seq).put("phone1", 7))
            .put("items", JSONObject().apply { changes?.let { put("money/changes", it) } })
        File(root, "_sync/pc").mkdirs()
        GZIPOutputStream(File(root, "_sync/pc/snapshot.json.gz").outputStream()).use { it.write(snap.toString().toByteArray(Charsets.UTF_8)) }
    }

    @Test
    fun `하루판 폴더를 고르면 _sync 안 Midas 자리에 하루판 기록 모양으로 남긴다`() {
        val root = tmp.newFolder("하루판")
        File(root, "_sync/devices/phone1/out").mkdirs()   // 하루판 폰의 자리는 건드리지 않는다
        val r = PcFolder.exchange(FileDir(root), body(), 0, "", 1_764_486_000_000, "0.42.0")
        assertTrue(r.wrote)
        assertEquals(1, r.seq)
        val f = ops(root).single()
        val op = JSONObject(f.readText())
        assertEquals(f.name.removeSuffix(".json"), op.getString("id"))
        assertTrue(Regex("^[A-Za-z0-9_.:-]{8,64}$").matches(op.getString("id")))
        assertEquals(1, op.getInt("v"))
        assertEquals(1, op.getInt("seq"))
        assertEquals("dont", op.getString("device"))
        assertEquals("POST", op.getString("method"))
        assertEquals("money/snapshot", op.getString("path"))
        assertEquals(1_764_486_000_000, op.getLong("at"))
        assertEquals("dont-pc-snapshot", op.getJSONObject("body").getString("format"))
        assertTrue(File(root, "_sync/devices/dont/device.json").isFile)
        assertTrue(File(root, "_sync/devices/phone1/out").listFiles()!!.isEmpty())

        // 같은 내용이면(만든 시각만 다르면) 다시 남기지 않는다
        val again = PcFolder.exchange(FileDir(root), body(created = "2026-11-30T16:05+09:00"), r.seq, r.hash, 1_764_486_300_000)
        assertFalse(again.wrote)
        assertEquals(1, ops(root).size)
    }

    @Test
    fun `_sync 폴더를 바로 골라도 된다 - PC가 처리하면 지우고 다음 번호, 고친 칸은 받아 온다`() {
        val root = tmp.newFolder("x")
        val sync = File(root, "_sync").apply { mkdirs() }
        val r1 = PcFolder.exchange(FileDir(sync), body(), 0, "", 1_000_000_000_000)
        val id1 = ops(root).single().name.removeSuffix(".json")

        // PC 하루판이 처리함 + 알림함에서 고친 칸
        pcWrites(root, applied = listOf(id1), seq = 1, changes = JSONArray().put(JSONObject().put("id", 2).put("account", "현금")).put(JSONObject().put("id", 1).put("want", true)))
        val r2 = PcFolder.exchange(FileDir(sync), body(spent = 60_000), r1.seq, r1.hash, 1_000_000_060_000)
        assertEquals(listOf(PcChange(2, account = "현금"), PcChange(1, want = true)), r2.changes)
        assertTrue(r2.wrote)
        assertEquals(2, r2.seq)
        val left = ops(root)
        assertEquals(1, left.size)
        assertFalse(left.single().name.startsWith(id1))
        assertEquals(2, JSONObject(left.single().readText()).getInt("seq"))
    }

    @Test
    fun `PC가 아직 안 가져간 예전 스냅샷은 새것으로 바꾸고 번호는 그대로 - 거절되면 지우고 알린다`() {
        val root = tmp.newFolder("y")
        File(root, "_sync").mkdirs()
        val r1 = PcFolder.exchange(FileDir(root), body(), 0, "", 1_000_000_000_000)
        val r2 = PcFolder.exchange(FileDir(root), body(spent = 70_000), r1.seq, r1.hash, 1_000_000_100_000)
        assertTrue(r2.wrote)
        assertEquals(1, ops(root).size)
        assertEquals(1, JSONObject(ops(root).single().readText()).getInt("seq"))

        val id = ops(root).single().name.removeSuffix(".json")
        pcWrites(root, rejected = mapOf(id to "스냅샷 버전 9는 이 서버가 모름"), seq = 1)
        val r3 = PcFolder.exchange(FileDir(root), body(spent = 70_000), r2.seq, r2.hash, 1_000_000_200_000)
        assertNotNull(r3.rejected)
        // 거절된 것은 지우고, 같은 내용은 다시 안 남긴다 (또 거절될 테니)
        assertFalse(r3.wrote)
        assertTrue(ops(root).isEmpty())
        // 내용이 바뀌면 다음 번호로 다시
        val r4 = PcFolder.exchange(FileDir(root), body(spent = 80_000), r3.seq, r3.hash, 1_000_000_300_000)
        assertTrue(r4.wrote)
        assertEquals(2, JSONObject(ops(root).single().readText()).getInt("seq"))
    }

    @Test
    fun `하루판 서버가 받는 크기를 넘으면 오래된 기록부터 뺀다`() {
        val op = JSONObject().put("v", 1).put("body", body(entries = 3000))
        val before = op.toString().toByteArray().size
        assertTrue(before > PcFolder.MAX_BYTES)
        val bytes = PcFolder.fit(op)!!
        assertTrue(bytes.size <= PcFolder.MAX_BYTES)
        val kept = JSONObject(String(bytes)).getJSONObject("body").getJSONArray("entries")
        assertTrue(kept.length() in 1 until 3000)
        // 남긴 것은 가장 최근 날짜들
        assertEquals("2026-11-28", kept.getJSONObject(0).getString("date"))
        assertNull(PcFolder.fit(JSONObject().put("body", JSONObject().put("big", "x".repeat(300_000)))))
    }

    /**
     * 진짜 왕복(손으로): DONT_E2E_DIR=<하루판 폴더>로 돌리면 실제 가계부 → 실제 스냅샷 → 폴더 기록을 남긴다.
     * 그다음 하루판 서버가 그 폴더를 처리하면(/sync/folder/run) PC 돈 화면에 들어간다. 없으면 건너뜀.
     */
    @Test
    fun e2e_writes_real_snapshot_for_harupan_server() = kotlinx.coroutines.test.runTest {
        val dir = System.getenv("DONT_E2E_DIR") ?: return@runTest
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(ctx, com.simbio.don.app.data.DonDatabase::class.java).allowMainThreadQueries().build()
        val repo = com.simbio.don.app.data.DonRepository(db.dao(), db)
        val today = java.time.LocalDate.now()
        repo.completeOnboarding(3_000_000, 25, listOf(com.simbio.don.budget.FixedExpense("월세", 600_000, 1)), 400_000, java.time.DayOfWeek.MONDAY, today.minusDays(5))
        val hana = repo.saveAccount(com.simbio.don.app.data.AccountEntity(name = "하나은행 생활비", type = "BANK", opening = 800_000, sortOrder = 0), today = today.minusDays(5))
        repo.addManual(today, 16_000, "김밥나라", com.simbio.don.budget.EntryType.SPEND, com.simbio.don.budget.Category.FOOD, "메모는 안 감", hana, null, 12 * 60, java.time.LocalDateTime.now(), null)
        repo.addManual(today.minusDays(1), 4_500, "카페", com.simbio.don.budget.EntryType.SPEND, com.simbio.don.budget.Category.CAFE, "", null, null, null, java.time.LocalDateTime.now(), null)
        val home = repo.home(kotlinx.coroutines.flow.flowOf(java.time.LocalDateTime.now())).first()!!
        val (entries, accounts, fixed) = repo.pcData(today.minusDays(com.simbio.don.app.pc.PcSnapshot.DAYS))
        val body = com.simbio.don.app.pc.PcSnapshot.build(com.simbio.don.app.pc.PcInput.from(home, entries, accounts, fixed), java.time.OffsetDateTime.now(), "0.42.0")
        val r = PcFolder.exchange(FileDir(File(dir)), body, 0, "", System.currentTimeMillis(), "0.42.0")
        assertTrue(r.wrote)
        File(dir, "dont_e2e_ids.txt").writeText(entries.joinToString(",") { it.id.toString() })
        db.close()
    }
}
