package com.simbio.don.app.pc

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.zip.GZIPInputStream

/*
 * PC로 보내기 — 폴더 길 (0.42). Tailscale·같은 와이파이 없이, PC 하루판이 꺼져 있어도.
 *
 * 하루판 폴더 동기화(생활관리 저장소 docs/35, Syncthing)와 같은 폴더·같은 규칙을 쓴다:
 *   <폴더>/_sync/pc/snapshot.json.gz          PC(하루판 서버)만 씀 — 처리한 기록 id(applied)·거절(rejected)·기기별 번호(seq)·화면 사본(items)
 *   <폴더>/_sync/devices/dont/out/<id>.json   Midas만 씀 — {"v":1,"id","seq","at","device":"dont","method":"POST","path":"money/snapshot","body":스냅샷,"label"}
 * PC 서버는 3초마다 devices/out을 번호 순서로 자기 API에 그대로 보낸다 → POST /money/snapshot (Tailscale로 보낼 때와 같은 곳·같은 내용).
 * PC 알림함에서 고친 칸(changes)은 PC 사본 items["money/changes"]로 온다 (서버가 실어 줄 때 — 없으면 한쪽으로만).
 *
 * 원칙: 한 파일은 한 기기만 쓴다(충돌 사본이 안 생기게). Midas는 자기 out 파일만 만들고, PC가 처리했다고 적은 것만 지운다.
 * 보내는 내용은 Tailscale 길과 똑같다 (알림 글·메모·끝자리 없음). 폴더는 사용자가 고른 곳, 옮기는 건 사용자의 Syncthing (Midas는 인터넷을 안 씀).
 */

/** 폴더 하나 — 실제 폰은 안드로이드 폴더 고르기(SAF), 시험은 일반 파일 */
interface SyncDir {
    data class Entry(val name: String, val isDir: Boolean, val ref: String)

    fun list(): List<Entry>
    fun child(name: String): SyncDir?
    /** 없으면 만든다 */
    fun dir(name: String): SyncDir
    fun read(name: String): ByteArray?
    fun write(name: String, bytes: ByteArray)
    fun delete(name: String): Boolean
}

class FileDir(private val file: File) : SyncDir {
    override fun list() = file.listFiles().orEmpty().map { SyncDir.Entry(it.name, it.isDirectory, it.path) }
    override fun child(name: String): SyncDir? = File(file, name).takeIf { it.isDirectory }?.let(::FileDir)
    override fun dir(name: String): SyncDir = File(file, name).also { if (!it.isDirectory && !it.mkdirs()) throw IOException("폴더를 못 만들었어요: $name") }.let(::FileDir)
    override fun read(name: String): ByteArray? = File(file, name).takeIf { it.isFile }?.readBytes()
    override fun write(name: String, bytes: ByteArray) = File(file, name).writeBytes(bytes)
    override fun delete(name: String): Boolean = File(file, name).let { !it.exists() || it.delete() }
}

/** ACTION_OPEN_DOCUMENT_TREE로 고른 폴더 (영구 권한) */
class SafDir(private val resolver: ContentResolver, private val tree: Uri, private val docId: String) : SyncDir {
    companion object {
        /** 이 형식이면 이름 뒤에 확장자를 붙이지 않는다 */
        private const val MIME = "application/octet-stream"
        fun open(resolver: ContentResolver, tree: Uri) = SafDir(resolver, tree, DocumentsContract.getTreeDocumentId(tree))
    }

    private val self: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    override fun list(): List<SyncDir.Entry> {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        val c = try {
            resolver.query(kids, cols, null, null, null)
        } catch (e: SecurityException) {
            throw IOException("폴더 권한이 없어요 — 설정에서 폴더를 다시 골라 주세요")
        } ?: throw IOException("폴더를 못 열었어요 — 지워졌거나 옮겨졌을 수 있어요")
        val out = mutableListOf<SyncDir.Entry>()
        c.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val name = it.getString(1) ?: continue
                out += SyncDir.Entry(name, it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, id)
            }
        }
        return out
    }

    private fun entry(name: String) = list().firstOrNull { it.name == name }
    private fun uriOf(e: SyncDir.Entry) = DocumentsContract.buildDocumentUriUsingTree(tree, e.ref)

    override fun child(name: String): SyncDir? = entry(name)?.takeIf { it.isDir }?.let { SafDir(resolver, tree, it.ref) }

    override fun dir(name: String): SyncDir {
        child(name)?.let { return it }
        val u = DocumentsContract.createDocument(resolver, self, DocumentsContract.Document.MIME_TYPE_DIR, name) ?: throw IOException("폴더를 못 만들었어요: $name")
        return SafDir(resolver, tree, DocumentsContract.getDocumentId(u))
    }

    override fun read(name: String): ByteArray? {
        val e = entry(name)?.takeIf { !it.isDir } ?: return null
        return resolver.openInputStream(uriOf(e))?.use { it.readBytes() }
    }

    override fun write(name: String, bytes: ByteArray) {
        val e = entry(name)
        val u = if (e != null && !e.isDir) uriOf(e) else DocumentsContract.createDocument(resolver, self, MIME, name) ?: throw IOException("파일을 못 만들었어요: $name")
        (resolver.openOutputStream(u, "wt") ?: throw IOException("파일에 못 썼어요: $name")).use { it.write(bytes) }
    }

    override fun delete(name: String): Boolean {
        val e = entry(name) ?: return true
        return runCatching { DocumentsContract.deleteDocument(resolver, uriOf(e)) }.getOrDefault(false)
    }
}

object PcFolder {
    const val DEVICE = "dont"
    const val PATH = "money/snapshot"
    /** 하루판 서버가 받는 기록 파일 한 개 크기 (MAX_OP_BYTES 256KB) 안으로 */
    const val MAX_BYTES = 250_000
    private const val PREFIX = "dont-"

    /** 이번에 폴더에서 한 일 */
    data class Result(
        val message: String,
        val changes: List<PcChange>,
        /** 다음 번호 계산에 쓸 마지막 번호 */
        val seq: Int,
        /** 새로 남긴 스냅샷의 내용 지문 (같으면 다음엔 다시 안 남김) */
        val hash: String,
        val wrote: Boolean,
        /** PC가 거절했으면 그 까닭 */
        val rejected: String? = null,
    )

    /** 하루판 폴더 전체를 골랐으면 그 안의 _sync, 아니면 고른 곳 그대로 */
    fun syncRoot(picked: SyncDir): SyncDir = picked.child("_sync") ?: picked

    /** PC 사본 (pc/snapshot.json.gz). 없거나 반쯤 받았으면 null */
    fun pcSnapshot(sync: SyncDir): JSONObject? = runCatching {
        val raw = sync.child("pc")?.read("snapshot.json.gz") ?: return null
        JSONObject(GZIPInputStream(raw.inputStream()).bufferedReader(Charsets.UTF_8).readText())
    }.getOrNull()

    /** 날짜·잔액이 그대로면 다시 남기지 않게 — 만든 시각은 빼고 지문 */
    fun fingerprint(body: JSONObject): String {
        val copy = JSONObject(body.toString()).apply { remove("created_at") }
        return MessageDigest.getInstance("SHA-256").digest(copy.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
    }

    /** 하루판 서버가 받는 크기로 — 넘으면 오래된 기록부터 뺀다 (최근 것이 더 중요). 다 빼도 크면 null */
    fun fit(op: JSONObject, limit: Int = MAX_BYTES): ByteArray? {
        var bytes = op.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size <= limit) return bytes
        val body = op.getJSONObject("body")
        val entries = body.optJSONArray("entries") ?: return null
        val list = (0 until entries.length()).map { entries.getJSONObject(it) }.sortedByDescending { it.optString("date") + " " + it.optString("time") }
        var keep = list.size
        while (keep > 0 && bytes.size > limit) {
            // 넘친 만큼 비율로 줄이고 다시 잰다
            keep = (keep * limit.toDouble() / bytes.size * 0.97).toInt().coerceAtMost(keep - 1).coerceAtLeast(0)
            body.put("entries", JSONArray(list.take(keep)))
            bytes = op.toString().toByteArray(Charsets.UTF_8)
        }
        return bytes.takeIf { it.size <= limit }
    }

    /**
     * 폴더와 한 번 주고받기: PC가 처리한 내 기록 파일은 지우고, 내용이 바뀌었으면 새 스냅샷 기록을 남기고,
     * PC 사본에 실린 PC에서 고친 칸(changes)을 돌려준다.
     */
    fun exchange(picked: SyncDir, body: JSONObject, lastSeq: Int, lastHash: String, nowMs: Long, appVersion: String = ""): Result {
        val sync = syncRoot(picked)
        val pc = pcSnapshot(sync)
        val applied = pc?.optJSONArray("applied")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
        val rejectedAll = pc?.optJSONObject("rejected")
        val pcSeq = pc?.optJSONObject("seq")?.optInt(DEVICE, 0) ?: 0
        val changes = PcChanges.parse(JSONObject().put("changes", pc?.optJSONObject("items")?.optJSONArray("money/changes") ?: JSONArray()))

        val dev = sync.dir("devices").dir(DEVICE)
        val out = dev.dir("out")
        var doneNow = 0
        var rejected: String? = null
        val pending = mutableListOf<Pair<String, Int>>()
        out.list().filter { !it.isDir && it.name.startsWith(PREFIX) && it.name.endsWith(".json") }.forEach { f ->
            val id = f.name.removeSuffix(".json")
            when {
                id in applied -> { out.delete(f.name); doneNow++ }
                rejectedAll?.has(id) == true -> { rejected = rejectedAll.optString(id); out.delete(f.name) }
                else -> {
                    val seq = runCatching { JSONObject(String(out.read(f.name) ?: ByteArray(0), Charsets.UTF_8)).optInt("seq", 0) }.getOrDefault(0)
                    pending += id to seq
                }
            }
        }

        val hash = fingerprint(body)
        val entries = body.optJSONArray("entries")?.length() ?: 0
        // 바뀐 게 없으면 다시 남기지 않는다 (거절된 것도 같은 내용이면 또 거절될 테니 — 내용이 바뀌면 다시)
        if (hash == lastHash) {
            val msg = when {
                rejected != null -> "폴더 · PC 하루판이 거절함"
                pending.isEmpty() -> "폴더 · PC 하루판이 반영함 · 바뀐 것 없음"
                else -> "폴더에 남겨 둠 · PC 하루판이 켜지면 반영"
            }
            return Result(msg, changes, maxOf(lastSeq, pcSeq), hash, wrote = false, rejected = rejected)
        }
        // 아직 PC가 안 가져간 예전 스냅샷은 새것으로 바꾼다 (번호는 그 자리를 그대로 — PC가 빈 번호를 기다리지 않게)
        pending.forEach { (id, _) -> out.delete("$id.json") }
        val seq = pending.map { it.second }.filter { it > 0 }.minOrNull() ?: (maxOf(lastSeq, pcSeq) + 1)
        val id = PREFIX + nowMs + "-" + hash.take(8)
        val op = JSONObject()
            .put("v", 1).put("id", id).put("seq", seq).put("at", nowMs).put("device", DEVICE)
            .put("method", "POST").put("path", PATH).put("body", body).put("label", "Midas 가계부")
        val bytes = fit(op) ?: return Result("보낼 기록이 너무 많아요", changes, maxOf(lastSeq, pcSeq), lastHash, wrote = false, rejected = rejected)
        val sent = JSONObject(String(bytes, Charsets.UTF_8)).getJSONObject("body").optJSONArray("entries")?.length() ?: 0
        out.write("$id.json", bytes)
        runCatching {
            dev.write(
                "device.json",
                JSONObject().put("name", "Midas").put("app", appVersion.take(20))
                    .put("at", OffsetDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault()).withNano(0).toString())
                    .toString().toByteArray(Charsets.UTF_8),
            )
        }
        val trimmed = if (sent < entries) " (오래된 ${entries - sent}건은 빼고)" else ""
        return Result("폴더에 남김 · 기록 ${sent}건$trimmed — PC 하루판이 켜지면 반영", changes, seq, hash, wrote = true, rejected = rejected)
    }

    // ── 폰: 고른 폴더·번호 기억 ──

    private fun prefs(c: Context) = c.getSharedPreferences("pc_folder", Context.MODE_PRIVATE)

    /** 고른 폴더를 보여 줄 이름 ("Sync/하루판") */
    fun label(uri: String): String = runCatching {
        DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifBlank { "내장 메모리" }
    }.getOrDefault(uri)

    /** 고른 폴더에 남기기 (보내기 길 하나) */
    fun send(c: Context, cfg: PcSync.Config, body: JSONObject, appVersion: String, now: Long = System.currentTimeMillis()): PcSync.Reply {
        val p = prefs(c)
        val st = try {
            val dir = SafDir.open(c.contentResolver, Uri.parse(cfg.folder))
            val r = exchange(dir, body, p.getInt("seq", 0), p.getString("hash", "") ?: "", now, appVersion)
            p.edit().putInt("seq", r.seq).putString("hash", r.hash).apply()
            val bad = r.rejected?.let { " · PC가 지난 기록을 거절했어요: ${it.take(80)}" }.orEmpty()
            return PcSync.Reply(PcSync.Status(now, r.rejected == null, r.message + bad), r.changes).also { PcSync.record(c, it.status) }
        } catch (e: Exception) {
            PcSync.Status(now, false, "폴더에 못 썼어요 — ${e.message ?: "폴더를 다시 골라 주세요"}")
        }
        PcSync.record(c, st)
        return PcSync.Reply(st)
    }

    /** 다른 폴더를 고르면 번호·지문을 처음부터 (PC 사본의 번호를 따라간다) */
    fun reset(c: Context) = prefs(c).edit().clear().apply()
}
