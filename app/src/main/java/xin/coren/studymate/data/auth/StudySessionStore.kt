package xin.coren.studymate.data.auth

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import xin.coren.studymate.data.model.StudyAccountStore
import xin.coren.studymate.data.model.StudyUserSession
import java.io.File

object StudySessionStore {
    private const val FILE_NAME = "studymate_sessions.json"

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _storeFlow = MutableStateFlow(StudyAccountStore())
    val storeFlow: StateFlow<StudyAccountStore> = _storeFlow.asStateFlow()

    fun load(context: Context): StudyAccountStore {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            val empty = StudyAccountStore()
            _storeFlow.value = empty
            return empty
        }
        val decoded = runCatching {
            jsonCodec.decodeFromString<StudyAccountStore>(file.readText())
        }.getOrDefault(StudyAccountStore())
        _storeFlow.value = decoded
        return decoded
    }

    fun getActiveSession(context: Context): StudyUserSession? {
        val store = if (_storeFlow.value.accounts.isEmpty()) load(context) else _storeFlow.value
        if (store.activePhone.isBlank()) return null
        return store.accounts.firstOrNull { it.phoneNumber == store.activePhone }
    }

    fun saveSession(context: Context, session: StudyUserSession, isSetActive: Boolean = true) {
        val current = load(context)
        val filtered = current.accounts.filterNot { it.phoneNumber == session.phoneNumber }
        val updatedAccounts = listOf(session) + filtered
        val nextActive = if (isSetActive) session.phoneNumber else current.activePhone
        persist(context, StudyAccountStore(activePhone = nextActive, accounts = updatedAccounts))
    }

    fun setActivePhone(context: Context, phoneNumber: String) {
        val current = load(context)
        if (current.accounts.none { it.phoneNumber == phoneNumber }) return
        persist(context, current.copy(activePhone = phoneNumber))
    }

    fun removeAccount(context: Context, phoneNumber: String) {
        val current = load(context)
        val remaining = current.accounts.filterNot { it.phoneNumber == phoneNumber }
        val nextActive = if (current.activePhone == phoneNumber) {
            remaining.firstOrNull()?.phoneNumber.orEmpty()
        } else {
            current.activePhone
        }
        persist(context, StudyAccountStore(activePhone = nextActive, accounts = remaining))
    }

    fun clearActive(context: Context) {
        val current = load(context)
        persist(context, current.copy(activePhone = ""))
    }

    private fun persist(context: Context, store: StudyAccountStore) {
        _storeFlow.value = store
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(jsonCodec.encodeToString(store))
        }
    }
}
