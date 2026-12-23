package com.simbio.don.app.backup

import com.simbio.don.app.data.Backup
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 잠근 백업 (0.53) — 백업 파일을 사용자가 정한 '백업 암호'로 잠가 PC Helios(와 그 구글 드라이브 사본)에 둔다.
 * PC·드라이브는 속을 못 읽는다 (알림 글·메모까지 든 전체 백업이라).
 *
 * 모양 (Helios 서버 docs/08 9절과 같은 약속):
 *   {"format":"dont-backup-enc","version":1,"created_at","app_version","entries",
 *    "kdf":{"name":"PBKDF2-HMAC-SHA256","iter","salt"},"cipher":{"name":"AES-256-GCM","iv"},"data"}
 * data = AES-256-GCM(gzip(백업 JSON)), 열쇠 = PBKDF2-HMAC-SHA256(암호, salt, iter). base64는 표준(패딩 있음).
 * 겉의 entries(기록 수)·만든 날은 잠그지 않는다 — PC가 오래된 것 정리·크게 줄었는지 볼 때만 쓴다.
 */
object BackupCrypto {
    const val FORMAT = "dont-backup-enc"
    const val VERSION = 1
    /** 폰에서 1~2초 — 밤에 한 번·되살릴 때 한 번이라 넉넉히 */
    const val ITER = 400_000
    const val MIN_PASSWORD = 6
    private const val GCM_TAG_BITS = 128
    /** 겉 모양을 바꿔치기해도 풀리지 않게 함께 묶는 글자 */
    private val AAD = "$FORMAT:$VERSION".toByteArray(Charsets.UTF_8)

    class WrongPassword : Exception("백업 암호가 맞지 않아요")

    /** 잠긴 백업이라 암호가 있어야 한다 */
    class NeedPassword : Exception("백업 암호를 넣어 주세요")

    /** 잠긴 백업 파일인가 (앞부분에 이름이 있으면 열어서 확인) */
    fun isLocked(text: String): Boolean {
        if (!text.take(4000).contains("\"$FORMAT\"")) return false
        return runCatching { JSONObject(text).optString("format") == FORMAT }.getOrDefault(false)
    }

    fun lock(
        json: String,
        password: String,
        entries: Int,
        createdAt: OffsetDateTime,
        appVersion: String,
        iter: Int = ITER,
        random: SecureRandom = SecureRandom(),
    ): String {
        require(password.length >= MIN_PASSWORD) { "백업 암호는 ${MIN_PASSWORD}자 이상" }
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, iter), GCMParameterSpec(GCM_TAG_BITS, iv))
        c.updateAAD(AAD)
        val data = c.doFinal(gzip(json.toByteArray(Charsets.UTF_8)))
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("created_at", createdAt.withNano(0).toString())
            .put("app_version", appVersion.take(20))
            .put("entries", entries)
            .put("kdf", JSONObject().put("name", "PBKDF2-HMAC-SHA256").put("iter", iter).put("salt", b64(salt)))
            .put("cipher", JSONObject().put("name", "AES-256-GCM").put("iv", b64(iv)))
            .put("data", b64(data))
            .toString()
    }

    /** 잠긴 백업을 풀어 보통 백업 JSON으로. 암호가 틀리면 [WrongPassword], 모양이 틀리면 [Backup.BadBackup] */
    fun unlock(text: String, password: String): String {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw Backup.BadBackup("백업 파일이 아니에요")
        }
        if (o.optString("format") != FORMAT) throw Backup.BadBackup("잠긴 Midas 백업 파일이 아니에요")
        if (o.optInt("version") > VERSION) throw Backup.BadBackup("더 새 버전 앱에서 만든 백업이에요. 앱을 업데이트해 주세요")
        val (salt, iter, iv, data) = try {
            val kdf = o.getJSONObject("kdf")
            val cipher = o.getJSONObject("cipher")
            if (kdf.getString("name") != "PBKDF2-HMAC-SHA256" || cipher.getString("name") != "AES-256-GCM") throw IllegalArgumentException()
            Parts(unb64(kdf.getString("salt")), kdf.getInt("iter"), unb64(cipher.getString("iv")), unb64(o.getString("data")))
        } catch (e: Exception) {
            throw Backup.BadBackup("백업 파일이 망가졌어요")
        }
        if (iter !in 1..10_000_000) throw Backup.BadBackup("백업 파일이 망가졌어요")
        val plain = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, salt, iter), GCMParameterSpec(GCM_TAG_BITS, iv))
            c.updateAAD(AAD)
            c.doFinal(data)
        } catch (e: BadPaddingException) {
            throw WrongPassword()
        }
        return try {
            String(gunzip(plain), Charsets.UTF_8)
        } catch (e: Exception) {
            throw Backup.BadBackup("백업 파일이 망가졌어요")
        }
    }

    /** 되살릴 파일 → 보통 백업 JSON. 잠겼는데 암호가 없으면 [NeedPassword] */
    fun open(text: String, password: String?): String = when {
        !isLocked(text) -> text
        password.isNullOrEmpty() -> throw NeedPassword()
        else -> unlock(text, password)
    }

    private data class Parts(val salt: ByteArray, val iter: Int, val iv: ByteArray, val data: ByteArray)

    private fun key(password: String, salt: ByteArray, iter: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iter, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(b.inputStream()).use { it.readBytes() }

    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)

    private fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
}
