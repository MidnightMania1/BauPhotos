package de.bauphoto.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class RootFolder(val driveId: String, val itemId: String, val name: String)

private val Context.store by preferencesDataStore("settings")

class Settings(private val context: Context) {
    private object K {
        val driveId = stringPreferencesKey("root_drive_id")
        val itemId = stringPreferencesKey("root_item_id")
        val rootName = stringPreferencesKey("root_name")
        val userName = stringPreferencesKey("user_name")
        val wifiOnly = booleanPreferencesKey("wifi_only_videos")
        val askNote = booleanPreferencesKey("ask_file_note")
        val siteSort = stringPreferencesKey("site_sort")
        val flash = stringPreferencesKey("flash_mode")
    }

    val rootFolder: Flow<RootFolder?> = context.store.data.map { p ->
        val d = p[K.driveId]; val i = p[K.itemId]
        if (d != null && i != null) RootFolder(d, i, p[K.rootName] ?: "") else null
    }
    val userName: Flow<String> = context.store.data.map { it[K.userName] ?: "" }
    val wifiOnlyVideos: Flow<Boolean> = context.store.data.map { it[K.wifiOnly] ?: false }
    val askFileNote: Flow<Boolean> = context.store.data.map { it[K.askNote] ?: false }
    val siteSort: Flow<String?> = context.store.data.map { it[K.siteSort] }
    val flashMode: Flow<String?> = context.store.data.map { it[K.flash] }

    suspend fun setRootFolder(r: RootFolder) {
        context.store.edit { it[K.driveId] = r.driveId; it[K.itemId] = r.itemId; it[K.rootName] = r.name }
    }
    suspend fun setUserName(n: String) { context.store.edit { it[K.userName] = n } }
    suspend fun setWifiOnlyVideos(b: Boolean) { context.store.edit { it[K.wifiOnly] = b } }
    suspend fun setAskFileNote(b: Boolean) { context.store.edit { it[K.askNote] = b } }
    suspend fun setSiteSort(name: String) { context.store.edit { it[K.siteSort] = name } }
    suspend fun setFlashMode(name: String) { context.store.edit { it[K.flash] = name } }
}
