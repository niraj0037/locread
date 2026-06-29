package tachiyomi.source.local.image

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.storage.DiskUtil
import tachiyomi.core.common.storage.nameWithoutExtension
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.source.local.io.LocalSourceFileSystem
import java.io.InputStream

private const val DEFAULT_COVER_NAME = "cover.jpg"

actual class LocalCoverManager(
    private val context: Context,
    private val fileSystem: LocalSourceFileSystem,
) {

    actual fun find(mangaUrl: String): UniFile? {
        val directory = fileSystem.getMangaDirectory(mangaUrl)
        if (directory != null) {
            return directory.listFiles().orEmpty()
                // Get all file whose names start with "cover"
                .filter { it.isFile && it.nameWithoutExtension.equals("cover", ignoreCase = true) }
                // Get the first actual image
                .firstOrNull { ImageUtil.isImage(it.name) { it.openInputStream() } }
        } else {
            // Check for a hidden cover file in the same directory as the archive
            return fileSystem.getBaseDirectory()
                ?.findFile(".covers")
                ?.findFile("$mangaUrl.jpg")
        }
    }

    actual fun update(
        manga: SManga,
        inputStream: InputStream,
    ): UniFile? {
        val directory = fileSystem.getMangaDirectory(manga.url)
        val targetFile = if (directory != null) {
            find(manga.url) ?: directory.createFile(DEFAULT_COVER_NAME)!!
        } else {
            val baseDir = fileSystem.getBaseDirectory() ?: return null
            val coversDir = baseDir.findFile(".covers") ?: baseDir.createDirectory(".covers")!!
            DiskUtil.createNoMediaFile(coversDir, context)
            coversDir.findFile("${manga.url}.jpg") ?: coversDir.createFile("${manga.url}.jpg")!!
        }

        inputStream.use { input ->
            targetFile.openOutputStream().use { output ->
                input.copyTo(output)
            }
        }

        if (directory != null) {
            DiskUtil.createNoMediaFile(directory, context)
        }

        manga.thumbnail_url = targetFile.uri.toString()
        return targetFile
    }
}
