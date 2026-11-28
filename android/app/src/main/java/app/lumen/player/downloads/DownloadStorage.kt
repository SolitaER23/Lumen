package app.lumen.player.downloads

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * 下载文件的存储层：默认应用内部目录，或用户通过 SAF 选择的外部目录树。
 *
 * 约束：
 * - 内部目录继续用 File（卸载即清、性能好）；
 * - 外部目录用 DocumentFile + ContentResolver，不申请存储权限、不猜路径；
 * - 两种存储对上层暴露同样的「按曲目目录 + 固定资源名」语义：
 *     <root>/Lumen/<key 摘要>/audio.bin、audio.bin.part、cover.jpg、cover.jpg.part、lyrics.json；
 * - 删除只删 Lumen 下应用创建的曲目目录，**不删用户选择的整个目录**。
 */
object DownloadStorage {
    /** 固定资源名：带扩展名，避免部分 SAF provider 按 MIME 自动补后缀后 findFile 找不到。 */
    const val AUDIO = "audio.bin"
    const val AUDIO_PART = "audio.bin.part"
    const val COVER = "cover.jpg"
    const val COVER_PART = "cover.jpg.part"
    const val LYRICS = "lyrics.json"

    private const val ROOT_DIR = "downloads"
    private const val TREE_FOLDER = "Lumen"

    fun internalDir(ctx: Context, key: String): File =
        File(File(ctx.filesDir, ROOT_DIR), DownloadLogic.dirName(key))

    fun internalRoot(ctx: Context): File = File(ctx.filesDir, ROOT_DIR)

    private fun treeRoot(ctx: Context, storage: String): DocumentFile? = runCatching {
        if (storage.isBlank()) null
        else DocumentFile.fromTreeUri(ctx, Uri.parse(storage))
    }.getOrNull()

    private fun treeDir(ctx: Context, storage: String, key: String, create: Boolean): DocumentFile? =
        runCatching {
            if (storage.isBlank()) return@runCatching null
            val root = treeRoot(ctx, storage) ?: return@runCatching null
            val lumen = root.findFile(TREE_FOLDER)
                ?: if (create) root.createDirectory(TREE_FOLDER) else null
            val name = DownloadLogic.dirName(key)
            lumen?.findFile(name)
                ?: if (create) lumen?.createDirectory(name) else null
        }.getOrNull()

    fun exists(ctx: Context, storage: String, key: String, name: String): Boolean =
        if (storage.isBlank()) {
            internalResolved(ctx, key, name).isFile
        } else {
            treeDir(ctx, storage, key, create = false)?.findFile(name)?.isFile == true
        }

    fun length(ctx: Context, storage: String, key: String, name: String): Long =
        if (storage.isBlank()) {
            internalResolved(ctx, key, name).takeIf { it.isFile }?.length() ?: 0L
        } else {
            treeDir(ctx, storage, key, create = false)?.findFile(name)?.takeIf { it.isFile }?.length() ?: 0L
        }

    /** 打开（或创建）资源文件；append 为 true 时用于断点续传。 */
    fun openOutput(
        ctx: Context,
        storage: String,
        key: String,
        name: String,
        append: Boolean,
    ): OutputStream? {
        if (storage.isBlank()) {
            val dir = internalDir(ctx, key).apply { mkdirs() }
            return FileOutputStream(File(dir, name), append)
        }
        val dir = treeDir(ctx, storage, key, create = true) ?: return null
        val file = dir.findFile(name) ?: dir.createFile(mimeOf(name), name) ?: return null
        return ctx.contentResolver.openOutputStream(file.uri, if (append) "wa" else "w")
    }

    /** 把 .part 落成正式资源；内部目录 rename，SAF 目录按流复制（更跨 provider）。 */
    fun finalizeResource(
        ctx: Context,
        storage: String,
        key: String,
        partName: String,
        finalName: String,
        mimeType: String = mimeOf(finalName),
    ): Boolean {
        if (storage.isBlank()) {
            val dir = internalDir(ctx, key)
            val part = File(dir, partName)
            if (!part.isFile) return false
            val target = File(dir, finalName)
            if (target.exists()) target.delete()
            legacyNameOf(finalName)?.let { File(dir, it).delete() }
            return part.renameTo(target) || runCatching {
                part.copyTo(target, overwrite = true)
                part.delete()
                true
            }.getOrDefault(false)
        }
        val dir = treeDir(ctx, storage, key, create = true) ?: return false
        val part = dir.findFile(partName) ?: return false
        dir.findFile(finalName)?.delete()
        val target = dir.createFile(mimeType, finalName) ?: return false
        val copied = runCatching {
            val input = ctx.contentResolver.openInputStream(part.uri) ?: return@runCatching false
            input.use { i ->
                val output = ctx.contentResolver.openOutputStream(target.uri) ?: return@runCatching false
                output.use { o -> i.copyTo(o) }
            }
            true
        }.getOrDefault(false)
        if (copied) part.delete() else target.delete()
        return copied
    }

    fun writeText(
        ctx: Context,
        storage: String,
        key: String,
        name: String,
        text: String,
    ): Boolean {
        if (storage.isBlank()) {
            val dir = internalDir(ctx, key).apply { mkdirs() }
            return runCatching { File(dir, name).writeText(text); true }.getOrDefault(false)
        }
        val dir = treeDir(ctx, storage, key, create = true) ?: return false
        dir.findFile(name)?.delete()
        val file = dir.createFile("application/json", name) ?: return false
        return runCatching {
            ctx.contentResolver.openOutputStream(file.uri, "w")?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    /** 本地播放/封面读取用的 URI（内部返回 File URI，外部返回文档 URI）。 */
    fun resourceUri(ctx: Context, storage: String, key: String, name: String): Uri? =
        if (storage.isBlank()) {
            internalResolved(ctx, key, name)
                .takeIf { it.isFile && it.length() > 0L }
                ?.let { Uri.fromFile(it) }
        } else {
            treeDir(ctx, storage, key, create = false)
                ?.findFile(name)
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.uri
        }

    /** 封面模型：内部给 File（Coil 直接读），外部给 content URI。 */
    fun coverSource(ctx: Context, storage: String, key: String): Any? =
        if (storage.isBlank()) {
            internalResolved(ctx, key, COVER).takeIf { it.isFile && it.length() > 0L }
        } else {
            treeDir(ctx, storage, key, create = false)
                ?.findFile(COVER)
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.uri
        }

    fun deleteResource(ctx: Context, storage: String, key: String, name: String) {
        if (storage.isBlank()) {
            val dir = internalDir(ctx, key)
            File(dir, name).delete()
            legacyNameOf(name)?.let { File(dir, it).delete() }
            if (name == AUDIO_PART) File(dir, "audio.part").delete()
            if (name == COVER_PART) File(dir, "cover.part").delete()
        } else {
            runCatching { treeDir(ctx, storage, key, create = false)?.findFile(name)?.delete() }
        }
    }

    /** 删除一首歌在对应根下的目录（外部目录只删 Lumen/<hash>，保留用户目录本身）。 */
    fun deleteEntryDir(ctx: Context, storage: String, key: String) {
        if (storage.isBlank()) {
            runCatching { internalDir(ctx, key).deleteRecursively() }
        } else {
            runCatching { treeDir(ctx, storage, key, create = false)?.delete() }
        }
    }

    /** 外部目录是否仍可写（拥有持久化写权限）。 */
    fun hasWritePermission(ctx: Context, storage: String): Boolean {
        if (storage.isBlank()) return true
        return runCatching {
            ctx.contentResolver.persistedUriPermissions.any {
                it.uri.toString() == storage && it.isWritePermission
            }
        }.getOrDefault(false)
    }

    /** 兼容 0.96 早期内部目录使用的无扩展名文件。 */
    private fun internalResolved(ctx: Context, key: String, name: String): File {
        val dir = internalDir(ctx, key)
        val canonical = File(dir, name)
        if (canonical.isFile) return canonical
        val legacy = legacyNameOf(name) ?: return canonical
        return File(dir, legacy).takeIf { it.isFile } ?: canonical
    }

    private fun legacyNameOf(name: String): String? = when (name) {
        AUDIO -> "audio"
        COVER -> "cover"
        else -> null
    }

    private fun mimeOf(name: String): String = when {
        name.startsWith("cover") -> "image/jpeg"
        name.endsWith(".json") -> "application/json"
        else -> "application/octet-stream"
    }
}
