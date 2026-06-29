package tachiyomi.domain.local.interactor

import android.content.Context
import com.hippo.unifile.UniFile
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.local.service.LocalPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository

class RelocateLocalManga(
    private val context: Context,
    private val localPreferences: LocalPreferences,
    private val mangaRepository: MangaRepository,
    private val getCategories: GetCategories,
) {

    suspend fun await(manga: Manga, targetCategoryId: Long) = withIOContext {
        val targetCategory = getCategories.await().find { it.id == targetCategoryId } ?: return@withIOContext

        val sourceFile = UniFile.fromUri(context, android.net.Uri.parse(manga.url)) ?: return@withIOContext
        if (!sourceFile.exists()) return@withIOContext

        // Find root folder for this manga
        val pinned = localPreferences.pinnedFolders.get()
        val rootUriString = pinned.find { uri ->
            generateIdForPath(uri) == manga.source
        } ?: return@withIOContext

        val root = UniFile.fromUri(context, android.net.Uri.parse(rootUriString)) ?: return@withIOContext

        // Target directory is root if uncategorized, or a subfolder named after the category
        val targetDir = if (targetCategory.isSystemCategory) {
            root
        } else {
            root.findFile(targetCategory.name) ?: root.createDirectory(targetCategory.name)
        }

        if (targetDir == null || !targetDir.isDirectory) return@withIOContext

        val fileName = sourceFile.name ?: return@withIOContext

        // Check if already there
        if (targetDir.uri == sourceFile.parentFile?.uri) return@withIOContext

        // Ensure filename uniqueness in destination
        var destFile = targetDir.findFile(fileName)
        if (destFile != null && destFile.exists()) {
            // Already exists in destination, maybe it's the same file?
            if (destFile.uri == sourceFile.uri) return@withIOContext
            // Otherwise, we'd need to rename, but let's just skip for now to avoid mess
            return@withIOContext
        }

        destFile = targetDir.createFile(fileName) ?: return@withIOContext

        try {
            sourceFile.openInputStream().use { input ->
                destFile.openOutputStream().use { output ->
                    input.copyTo(output)
                }
            }
            sourceFile.delete()

            // Update manga URL in database
            mangaRepository.update(MangaUpdate(id = manga.id, url = destFile.uri.toString()))
        } catch (e: Exception) {
            destFile.delete()
        }
    }

    private fun generateIdForPath(path: String): Long {
        return (path.hashCode().toLong() and 0xFFFFFFFFL) or 0x7000000000000000L
    }
}
