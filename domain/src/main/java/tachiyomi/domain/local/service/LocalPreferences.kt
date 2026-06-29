package tachiyomi.domain.local.service

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class LocalPreferences(
    private val preferenceStore: PreferenceStore,
) {
    val pinnedFolders: Preference<Set<String>> = preferenceStore.getStringSet("pinned_folders", emptySet())
}
