package tachiyomi.domain.local.interactor

import android.content.Context
import com.hippo.unifile.UniFile
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.local.service.LocalPreferences
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository

class ImportLocalFolder(
    private val context: Context,
    private val getCategories: GetCategories,
    private val createCategoryWithName: CreateCategoryWithName,
    private val networkToLocalManga: NetworkToLocalManga,
    private val setMangaCategories: SetMangaCategories,
    private val localPreferences: LocalPreferences,
    private val getLibraryManga: GetLibraryManga,
    private val mangaRepository: MangaRepository,
) {
    private val SUPPORTED_ARCHIVE_TYPES = listOf("zip", "cbz", "rar", "cbr", "7z", "cb7", "tar", "cbt", "epub")

    suspend fun await(uri: String) = withIOContext {
        val root = UniFile.fromUri(context, android.net.Uri.parse(uri)) ?: return@withIOContext

        // Pin the folder
        val pinned = localPreferences.pinnedFolders.get()
        if (uri !in pinned) {
            localPreferences.pinnedFolders.set(pinned + uri)
        }

        val sourceId = (uri.hashCode().toLong() and 0xFFFFFFFFL) or 0x7000000000000000L

        val library = getLibraryManga.await()

        scanRecursive(root, root, sourceId, "", library)
    }

    private suspend fun scanRecursive(
        root: UniFile,
        current: UniFile,
        sourceId: Long,
        relativePath: String,
        library: List<tachiyomi.domain.library.model.LibraryManga>
    ) {
        val children = current.listFiles().orEmpty()

        // Files in this directory
        val files = children.filter { it.isFile && it.name?.substringAfterLast('.')?.lowercase() in SUPPORTED_ARCHIVE_TYPES }
        if (files.isNotEmpty()) {
            // Category name: immediate subfolder of root, or root name if files are in root
            val categoryName = if (relativePath.isEmpty()) {
                root.name ?: "Imported"
            } else {
                relativePath.substringBefore('/')
            }
            importFiles(files, sourceId, categoryName, library)
        }

        // Subdirectories
        children.filter { it.isDirectory }.forEach { subDir ->
            val subName = subDir.name ?: return@forEach
            val newRelativePath = if (relativePath.isEmpty()) subName else "$relativePath/$subName"
            scanRecursive(root, subDir, sourceId, newRelativePath, library)
        }
    }

    private suspend fun importFiles(
        files: List<UniFile>,
        sourceId: Long,
        categoryName: String,
        library: List<tachiyomi.domain.library.model.LibraryManga>
    ) {
        // 1. Create or get category
        val categories = getCategories.await()
        var category = categories.find { it.name == categoryName }
        if (category == null) {
            createCategoryWithName.await(categoryName)
            category = getCategories.await().find { it.name == categoryName }
        }
        val categoryId = category?.id ?: return

        // 2. Import each file
        files.forEach { file ->
            val fileName = file.name ?: return@forEach
            val fileUri = file.uri.toString()

            val existing = library.find { it.manga.url == fileUri }
            if (existing != null) {
                // Already in library, just ensure it's in the correct category
                setMangaCategories.await(existing.manga.id, listOf(categoryId))
                return@forEach
            }

            val manga = Manga.create().copy(
                source = sourceId,
                url = fileUri,
                title = fileName.substringBeforeLast('.'),
                favorite = true,
                dateAdded = System.currentTimeMillis(),
            )

            val localManga = networkToLocalManga.invoke(manga)

            // If it existed in DB but wasn't favorite, set it back to favorite
            if (!localManga.favorite) {
                mangaRepository.update(MangaUpdate(id = localManga.id, favorite = true, dateAdded = System.currentTimeMillis()))
            }

            setMangaCategories.await(localManga.id, listOf(categoryId))
        }
    }
}
