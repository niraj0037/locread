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

        val pinned = localPreferences.pinnedFolders.get()

        // 1. Find the best root folder and target directory
        var targetDir: UniFile? = null
        var targetSourceId: Long = manga.source

        for (uriString in pinned) {
            val root = UniFile.fromUri(context, android.net.Uri.parse(uriString)) ?: continue
            if (!root.exists() || !root.isDirectory) continue

            if (targetCategory.isSystemCategory) {
                // Moving to default -> use current root if possible
                if (generateIdForPath(uriString) == manga.source) {
                    targetDir = root
                    targetSourceId = manga.source
                    break
                }
            } else if (root.name == targetCategory.name) {
                // This pinned root is the category
                targetDir = root
                targetSourceId = generateIdForPath(uriString)
                break
            } else {
                // Check if this root contains the category folder
                val subDir = root.findFile(targetCategory.name)
                if (subDir != null && subDir.isDirectory) {
                    targetDir = subDir
                    targetSourceId = generateIdForPath(uriString)
                    break
                }
            }
        }

        // 2. Fallback: if no match found across all roots, use current root
        if (targetDir == null) {
            val currentRootUri = pinned.find { generateIdForPath(it) == manga.source } ?: return@withIOContext
            val currentRoot = UniFile.fromUri(context, android.net.Uri.parse(currentRootUri)) ?: return@withIOContext

            targetDir = if (targetCategory.isSystemCategory) {
                currentRoot
            } else {
                currentRoot.findFile(targetCategory.name) ?: currentRoot.createDirectory(targetCategory.name)
            }
            targetSourceId = manga.source
        }

        if (targetDir == null || !targetDir.isDirectory) return@withIOContext

        val fileName = sourceFile.name ?: return@withIOContext

        // Check if already there
        if (targetDir.uri == sourceFile.parentFile?.uri) return@withIOContext

        // Ensure filename uniqueness in destination
        var destFile = targetDir.findFile(fileName)
        if (destFile != null && destFile.exists()) {
            if (destFile.uri == sourceFile.uri) return@withIOContext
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

            // Update manga URL and SOURCE in database
            mangaRepository.update(
                MangaUpdate(
                    id = manga.id,
                    url = destFile.uri.toString(),
                    source = targetSourceId
                )
            )
        } catch (e: Exception) {
            destFile.delete()
        }
    }

    private fun generateIdForPath(path: String): Long {
        return (path.hashCode().toLong() and 0xFFFFFFFFL) or 0x7000000000000000L
    }
}
