package tachiyomi.source.local.io

import com.hippo.unifile.UniFile
import tachiyomi.domain.storage.service.StorageManager

actual class LocalSourceFileSystem(
    private val storageManager: StorageManager,
    private val customBaseDirectory: UniFile? = null,
) {

    actual fun getBaseDirectory(): UniFile? {
        return customBaseDirectory ?: storageManager.getLocalSourceDirectory()
    }

    actual fun getFilesInBaseDirectory(): List<UniFile> {
        return getBaseDirectory()?.listFiles().orEmpty().toList()
    }

    actual fun getMangaDirectory(name: String): UniFile? {
        return findFile(name)?.takeIf { it.isDirectory }
    }

    actual fun getFilesInMangaDirectory(name: String): List<UniFile> {
        return getMangaDirectory(name)?.listFiles().orEmpty().toList()
    }

    fun findFile(path: String): UniFile? {
        val base = getBaseDirectory() ?: return null
        if (path.isEmpty()) return base
        var current: UniFile? = base
        path.split('/').forEach { part ->
            if (part.isNotEmpty()) {
                current = current?.findFile(part)
                if (current == null) return null
            }
        }
        return current
    }
}
