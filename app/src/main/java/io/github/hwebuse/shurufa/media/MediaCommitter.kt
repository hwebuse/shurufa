package io.github.hwebuse.shurufa.media

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import io.github.hwebuse.shurufa.network.ShurufaHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * 适配微信 / QQ 的表情包三级上屏兜底策略（SPEC.md 5.2）：
 * 1. 目标 App 支持对应 MIME 时：FileProvider + InputConnectionCompat.commitContent() 直接发送
 * 2. 不支持或被拒时：写入系统剪贴板并提示「已复制图片，点击输入框粘贴」
 * 3. 长按菜单：系统分享发送 / 保存到相册 / 收藏到本地
 */
object MediaCommitter {

    data class DownloadedMedia(val file: File, val mimeType: String, val extension: String)

    enum class CommitOutcome { COMMITTED_DIRECT, COPIED_TO_CLIPBOARD, FAILED }

    const val MAX_SINGLE_IMAGE_BYTES = 10L * 1024L * 1024L // 单张表情上限 10 MB，防超大 GIF OOM
    const val MAX_STICKER_CACHE_BYTES = 30L * 1024L * 1024L // stickers/ 目录 LRU 缓存上限 30 MB

    suspend fun downloadToCache(context: Context, imageUrl: String): DownloadedMedia? =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "stickers").apply { mkdirs() }
            val key = sha256Hex(imageUrl)
            // 优先复用已有缓存文件并刷新 LRU 时间戳
            dir.listFiles()?.firstOrNull { it.name.startsWith("$key.") && it.length() > 0L }?.let { cached ->
                cached.setLastModified(System.currentTimeMillis())
                val header = ByteArray(16)
                cached.inputStream().use { it.read(header) }
                val detected = detectImageMime(header)
                val mime = detected?.first ?: guessMimeFromExtension(cached.extension)
                val ext = detected?.second ?: cached.extension
                return@withContext DownloadedMedia(cached, mime, ext)
            }

            val req = Request.Builder().url(imageUrl).get().build()
            runCatching {
                ShurufaHttpClient.client(context).newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body ?: return@withContext null
                    if (body.contentLength() > MAX_SINGLE_IMAGE_BYTES) return@withContext null
                    val bytes = readBytesLimited(body.byteStream(), MAX_SINGLE_IMAGE_BYTES)
                        ?: return@withContext null
                    if (bytes.size < 12) return@withContext null
                    val detected = detectImageMime(bytes)
                        ?: guessFromHeader(resp.header("Content-Type"))
                        ?: ("image/jpeg" to "jpg")
                    val target = File(dir, "$key.${detected.second}")
                    target.writeBytes(bytes)
                    evictCacheIfNeeded(dir, MAX_STICKER_CACHE_BYTES)
                    DownloadedMedia(target, detected.first, detected.second)
                }
            }.getOrNull()
        }

    /** 流式读取字节，超过上限立即中止返回 null，避免 OOM。 */
    fun readBytesLimited(input: java.io.InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** LRU 淘汰：按 lastModified 从旧到新删除，直到目录总大小 <= maxBytes。 */
    fun evictCacheIfNeeded(dir: File, maxBytes: Long): Int {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return 0
        var total = files.sumOf { it.length() }
        var removed = 0
        for (file in files) {
            if (total <= maxBytes) break
            val len = file.length()
            if (file.delete()) {
                total -= len
                removed++
            }
        }
        return removed
    }

    fun commitToInput(
        context: Context,
        ic: InputConnection?,
        editorInfo: EditorInfo?,
        media: DownloadedMedia,
        label: String
    ): CommitOutcome {
        val uri = fileToContentUri(context, media.file)
        if (ic != null && editorInfo != null) {
            val acceptedMimes = EditorInfoCompat.getContentMimeTypes(editorInfo)
            val supportsMime = acceptedMimes.any { accepted ->
                accepted.equals(media.mimeType, ignoreCase = true) ||
                    accepted.equals("image/*", ignoreCase = true) ||
                    accepted.equals("*/*", ignoreCase = true)
            }
            if (supportsMime) {
                val description = ClipDescription(label, arrayOf(media.mimeType))
                val contentInfo = InputContentInfoCompat(uri, description, null)
                val flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
                val ok = runCatching {
                    InputConnectionCompat.commitContent(ic, editorInfo, contentInfo, flags, null)
                }.getOrDefault(false)
                if (ok) return CommitOutcome.COMMITTED_DIRECT
            }
        }

        // 二级兜底：写入系统剪贴板
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newUri(context.contentResolver, label, uri))
            CommitOutcome.COPIED_TO_CLIPBOARD
        }.getOrDefault(CommitOutcome.FAILED)
    }

    fun shareImage(context: Context, media: DownloadedMedia, title: String) {
        val uri = fileToContentUri(context, media.file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = media.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    suspend fun saveToGallery(context: Context, media: DownloadedMedia): Boolean =
        withContext(Dispatchers.IO) {
            val fileName = "Shurufa_${System.currentTimeMillis()}.${media.extension}"
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, media.mimeType)
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Shurufa")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext false
                    resolver.openOutputStream(uri)?.use { out ->
                        media.file.inputStream().use { it.copyTo(out) }
                    } ?: return@withContext false
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                } else {
                    val targetDir = File(
                        context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                        "Shurufa"
                    ).apply { mkdirs() }
                    media.file.copyTo(File(targetDir, fileName), overwrite = true)
                    true
                }
            }.getOrDefault(false)
        }

    fun fileToContentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** 通过魔数精准识别图片 MIME（纯 Kotlin，便于单元测试）。 */
    fun detectImageMime(bytes: ByteArray): Pair<String, String>? {
        if (bytes.size >= 6) {
            // GIF87a / GIF89a
            if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
            ) {
                return "image/gif" to "gif"
            }
        }
        if (bytes.size >= 8) {
            // PNG
            if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            ) {
                return "image/png" to "png"
            }
        }
        if (bytes.size >= 3) {
            // JPEG
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
                return "image/jpeg" to "jpg"
            }
        }
        if (bytes.size >= 12) {
            // WEBP (RIFF....WEBP)
            if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            ) {
                return "image/webp" to "webp"
            }
        }
        return null
    }

    private fun guessFromHeader(contentType: String?): Pair<String, String>? {
        val ct = contentType?.lowercase() ?: return null
        return when {
            "gif" in ct -> "image/gif" to "gif"
            "webp" in ct -> "image/webp" to "webp"
            "png" in ct -> "image/png" to "png"
            "jpeg" in ct || "jpg" in ct -> "image/jpeg" to "jpg"
            else -> null
        }
    }

    private fun guessMimeFromExtension(ext: String): String = when (ext.lowercase()) {
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "png" -> "image/png"
        else -> "image/jpeg"
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
