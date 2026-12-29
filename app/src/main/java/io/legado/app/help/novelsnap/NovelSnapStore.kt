package io.legado.app.help.novelsnap

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.model.ImageProvider
import io.legado.app.utils.BitmapUtils
import io.legado.app.utils.MD5Utils
import splitties.init.appCtx
import java.io.File
import java.util.UUID

data class IllustrationVersion(
    val id: String,
    val relativePath: String,
    val faceLora: String,
    val faceWeight: Float,
    val template: String,
    val plan: String,
    val seed: Long,
    val elapsed: String,
    val matchedCharacter: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val src: String get() = "${NovelSnapStore.SCHEME}$relativePath"
}

data class IllustrationRecord(
    val id: String,
    val bookUrl: String,
    val chapterIndex: Int,
    val paragraphAnchor: String,
    val selectedExcerpt: String,
    var activeIndex: Int = 0,
    val versions: MutableList<IllustrationVersion> = mutableListOf(),
) {
    fun activeVersion(): IllustrationVersion? {
        if (versions.isEmpty()) return null
        val safeIdx = activeIndex.coerceIn(0, versions.lastIndex)
        return versions[safeIdx]
    }
}

object NovelSnapStore {

    const val SCHEME = "novelsnap://"

    private val rootDir: File by lazy {
        File(appCtx.filesDir, "novelsnap_images").apply { mkdirs() }
    }

    private val indexFile: File by lazy {
        File(rootDir, "index.json")
    }

    private val gson: Gson = GsonBuilder().create()

    // In-memory index guarded by synchronized(this)
    private var loaded = false
    private val records = mutableListOf<IllustrationRecord>()

    fun isNovelSnapSrc(src: String?): Boolean {
        return !src.isNullOrBlank() && src.startsWith(SCHEME)
    }

    fun resolveImageFile(src: String): File {
        val rel = src.removePrefix(SCHEME).trimStart('/').replace("..", "")
        return File(rootDir, rel)
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!indexFile.exists()) return
        runCatching {
            val json = indexFile.readText(Charsets.UTF_8)
            if (json.isNotBlank()) {
                val type = object : TypeToken<MutableList<IllustrationRecord>>() {}.type
                val parsed = gson.fromJson<MutableList<IllustrationRecord>>(json, type)
                if (parsed != null) {
                    records.clear()
                    records.addAll(parsed)
                }
            }
        }.onFailure {
            AppLog.put("NovelSnapStore: 读取索引失败\n${it.localizedMessage}", it)
        }
    }

    @Synchronized
    private fun persistLocked() {
        runCatching {
            rootDir.mkdirs()
            val tmp = File(rootDir, "index.json.tmp")
            tmp.writeText(gson.toJson(records), Charsets.UTF_8)
            if (indexFile.exists()) {
                indexFile.delete()
            }
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            AppLog.put("NovelSnapStore: 保存索引失败\n${it.localizedMessage}", it)
        }
    }

    fun normalizeAnchor(text: String): String {
        val lines = text.lineSequence()
            .map { line ->
                line.trim { it.code <= 0x20 || it == '　' }
                    .replace(Regex("<img[^>]*>"), "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .toList()
        val lastLine = lines.lastOrNull() ?: return ""
        return stripSpaces(lastLine).take(64)
    }

    private fun stripSpaces(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            if (c.code > 0x20 && c != '　' && c != '\uFEFF') {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    @Synchronized
    fun getChapterRecords(bookUrl: String, chapterIndex: Int): List<IllustrationRecord> {
        ensureLoaded()
        return records.filter { it.bookUrl == bookUrl && it.chapterIndex == chapterIndex }
            .map { copyRecord(it) }
    }

    @Synchronized
    fun getRecordCountForBook(bookUrl: String): Int {
        ensureLoaded()
        return records.count { it.bookUrl == bookUrl }
    }

    @Synchronized
    fun getTotalRecordCount(): Int {
        ensureLoaded()
        return records.size
    }

    @Synchronized
    fun findRecordById(recordId: String): IllustrationRecord? {
        ensureLoaded()
        return records.firstOrNull { it.id == recordId }?.let { copyRecord(it) }
    }

    @Synchronized
    fun findRecordBySrc(src: String): IllustrationRecord? {
        ensureLoaded()
        return records.firstOrNull { rec -> rec.versions.any { it.src == src } }
            ?.let { copyRecord(it) }
    }

    private fun copyRecord(rec: IllustrationRecord): IllustrationRecord {
        return rec.copy(versions = rec.versions.toMutableList())
    }

    @Synchronized
    fun saveGeneratedVersion(
        bookUrl: String,
        chapterIndex: Int,
        paragraphAnchor: String,
        selectedExcerpt: String,
        jpegBytes: ByteArray,
        faceLora: String,
        faceWeight: Float,
        template: String,
        plan: String,
        seed: Long,
        elapsed: String,
        matchedCharacter: String = "",
        width: Int = 0,
        height: Int = 0,
        existingRecordId: String? = null,
    ): IllustrationRecord {
        ensureLoaded()
        val bookHash = MD5Utils.md5Encode16(bookUrl)
        val bookDir = File(rootDir, bookHash).apply { mkdirs() }

        val normAnchor = if (paragraphAnchor.isNotBlank()) {
            stripSpaces(paragraphAnchor).take(64)
        } else {
            normalizeAnchor(selectedExcerpt)
        }

        val targetRecord = when {
            !existingRecordId.isNullOrBlank() -> records.firstOrNull { it.id == existingRecordId }
            normAnchor.isNotEmpty() -> records.firstOrNull {
                it.bookUrl == bookUrl &&
                    it.chapterIndex == chapterIndex &&
                    it.paragraphAnchor == normAnchor
            }
            else -> null
        }

        val recordId = targetRecord?.id ?: UUID.randomUUID().toString().replace("-", "").take(12)
        val versionId = "${System.currentTimeMillis()}_${(100..999).random()}"
        val fileName = "${recordId}_${versionId}.jpg"
        val relativePath = "$bookHash/$fileName"
        val outFile = File(bookDir, fileName)
        outFile.writeBytes(jpegBytes)

        val version = IllustrationVersion(
            id = versionId,
            relativePath = relativePath,
            faceLora = faceLora,
            faceWeight = faceWeight,
            template = template,
            plan = plan,
            seed = seed,
            elapsed = elapsed,
            matchedCharacter = matchedCharacter,
            width = width,
            height = height,
            createdAt = System.currentTimeMillis(),
        )

        val savedRecord = if (targetRecord != null) {
            targetRecord.versions.add(version)
            targetRecord.activeIndex = targetRecord.versions.lastIndex
            targetRecord
        } else {
            IllustrationRecord(
                id = recordId,
                bookUrl = bookUrl,
                chapterIndex = chapterIndex,
                paragraphAnchor = normAnchor,
                selectedExcerpt = selectedExcerpt,
                activeIndex = 0,
                versions = mutableListOf(version),
            ).also { records.add(it) }
        }

        evictImageCache(version.src)
        persistLocked()
        return copyRecord(savedRecord)
    }

    @Synchronized
    fun switchVersion(recordId: String, newIndex: Int): IllustrationRecord? {
        ensureLoaded()
        val rec = records.firstOrNull { it.id == recordId } ?: return null
        if (rec.versions.isEmpty()) return null
        rec.activeIndex = newIndex.coerceIn(0, rec.versions.lastIndex)
        persistLocked()
        return copyRecord(rec)
    }

    @Synchronized
    fun deleteVersion(recordId: String, versionIndex: Int): IllustrationRecord? {
        ensureLoaded()
        val rec = records.firstOrNull { it.id == recordId } ?: return null
        if (versionIndex !in rec.versions.indices) return copyRecord(rec)
        val removed = rec.versions.removeAt(versionIndex)
        runCatching { resolveImageFile(removed.src).delete() }
        evictImageCache(removed.src)
        if (rec.versions.isEmpty()) {
            records.remove(rec)
            persistLocked()
            return null
        }
        rec.activeIndex = rec.activeIndex.coerceIn(0, rec.versions.lastIndex)
        persistLocked()
        return copyRecord(rec)
    }

    @Synchronized
    fun deleteRecord(recordId: String): Boolean {
        ensureLoaded()
        val rec = records.firstOrNull { it.id == recordId } ?: return false
        rec.versions.forEach { v ->
            runCatching { resolveImageFile(v.src).delete() }
            evictImageCache(v.src)
        }
        records.remove(rec)
        persistLocked()
        return true
    }

    private fun evictImageCache(src: String) {
        runCatching {
            val path = resolveImageFile(src).absolutePath
            ImageProvider.remove(path)
            BitmapUtils.removeImageSizeCache(path)
        }
    }

    /**
     * Inject persistent inline <img> tags directly beneath matched paragraphs without mutating
     * the original chapter text file.
     */
    fun injectInlineImages(
        book: Book,
        chapter: BookChapter,
        paragraphs: List<String>,
    ): List<String> {
        if (!NovelSnapConfig.enableInlineImages) return paragraphs
        val chapterRecords = getChapterRecords(book.bookUrl, chapter.index)
            .filter { rec ->
                val active = rec.activeVersion()
                active != null && resolveImageFile(active.src).exists()
            }
        if (chapterRecords.isEmpty()) return paragraphs

        val remaining = chapterRecords.toMutableList()
        val result = ArrayList<String>(paragraphs.size + remaining.size)

        for (para in paragraphs) {
            result.add(para)
            val normPara = stripSpaces(para)
            if (normPara.isEmpty() || remaining.isEmpty()) continue

            val matched = mutableListOf<IllustrationRecord>()
            val iter = remaining.iterator()
            while (iter.hasNext()) {
                val rec = iter.next()
                if (matchesParagraph(normPara, rec)) {
                    matched.add(rec)
                    iter.remove()
                }
            }
            for (rec in matched) {
                val src = rec.activeVersion()?.src ?: continue
                result.add("<img src=\"$src\">")
            }
        }

        // Fallback: never lose illustrations if paragraph wording changed via replace rules
        for (rec in remaining) {
            val src = rec.activeVersion()?.src ?: continue
            result.add("<img src=\"$src\">")
        }
        return result
    }

    private fun matchesParagraph(normPara: String, rec: IllustrationRecord): Boolean {
        val anchor = rec.paragraphAnchor
        if (anchor.isNotEmpty()) {
            if (normPara.contains(anchor) || anchor.contains(normPara)) return true
            val shortAnchor = anchor.take(18)
            if (shortAnchor.length >= 6 && normPara.contains(shortAnchor)) return true
            val tailAnchor = anchor.takeLast(18)
            if (tailAnchor.length >= 6 && normPara.contains(tailAnchor)) return true
        }
        val excerptLine = normalizeAnchor(rec.selectedExcerpt)
        if (excerptLine.length >= 6 && normPara.contains(excerptLine.take(18))) {
            return true
        }
        return false
    }
}
