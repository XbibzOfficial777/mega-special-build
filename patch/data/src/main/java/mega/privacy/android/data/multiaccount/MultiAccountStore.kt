package mega.privacy.android.data.multiaccount

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mega.privacy.android.data.gateway.preferences.CredentialsPreferencesGateway
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A managed MEGA account kept by the multi account switcher.
 */
data class MultiAccount(
    val email: String,
    val session: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val handle: String? = null,
    val lastActive: Long = 0L,
)

/**
 * Store of unlimited MEGA accounts on this device.
 *
 * Every entry keeps the session string produced by MegaApiAndroid.dumpSession(). A MEGA
 * session stays valid server side as long as the account is not logged out on the server,
 * so switching between accounts only requires a local logout plus a fast login with the
 * stored session of the target account.
 *
 * Persistence: a small JSON file inside the app private files directory.
 */
@Singleton
class MultiAccountStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val credentialsPreferencesGateway: CredentialsPreferencesGateway,
) {
    private val jsonFile: File = File(context.filesDir, FILE_NAME)
    private val mutex = Mutex()

    private val _accounts = MutableStateFlow<List<MultiAccount>>(emptyList())
    val accounts: StateFlow<List<MultiAccount>> = _accounts.asStateFlow()

    private val _activeEmail = MutableStateFlow<String?>(null)
    val activeEmail: StateFlow<String?> = _activeEmail.asStateFlow()

    private val _managed = MutableStateFlow(false)
    val managed: StateFlow<Boolean> = _managed.asStateFlow()

    private var cache: List<MultiAccount> = emptyList()

    /**
     * Reads the persisted store from disk and refreshes the exposed flows.
     */
    suspend fun reload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            readLocked()
            Unit
        }
    }

    /**
     * Inserts or updates [email] and marks it as the account that must be resumed on
     * the next app start. Called on every successful login / fast login.
     */
    suspend fun upsertAndSetActive(
        email: String?,
        session: String?,
        handle: String? = null,
        firstName: String? = null,
        lastName: String? = null,
    ) {
        if (email.isNullOrBlank() || session.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                readLocked()
                val now = System.currentTimeMillis()
                val list = cache.toMutableList()
                val index = list.indexOfFirst { it.email.equals(email, ignoreCase = true) }
                if (index >= 0) {
                    val old = list[index]
                    list[index] = old.copy(
                        session = session,
                        handle = handle ?: old.handle,
                        firstName = firstName ?: old.firstName,
                        lastName = lastName ?: old.lastName,
                        lastActive = now,
                    )
                } else {
                    list.add(
                        MultiAccount(
                            email = email,
                            session = session,
                            handle = handle,
                            firstName = firstName,
                            lastName = lastName,
                            lastActive = now,
                        )
                    )
                }
                writeLocked(list, email)
            }
        }
    }

    /**
     * Marks [email] as the account to resume on next start, without touching its session.
     */
    suspend fun setActive(email: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                readLocked()
                writeLocked(cache, email)
            }
        }
    }

    /**
     * @return the active account, or null when there is none.
     */
    suspend fun activeAccount(): MultiAccount? = withContext(Dispatchers.IO) {
        mutex.withLock {
            readLocked()
            cache.firstOrNull { it.email.equals(_activeEmail.value, ignoreCase = true) }
        }
    }

    /**
     * True when this installation is managed by the multi account switcher.
     */
    fun isManaged(): Boolean = _managed.value

    /**
     * Batch delete. Removes every account whose email is in [emails]; when the active
     * account is among them its stored credentials are cleared too and its email is
     * returned so the caller can perform a local logout.
     */
    suspend fun removeAccounts(emails: Set<String>): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            readLocked()
            val targets = emails.map { it.lowercase() }.toSet()
            if (targets.isEmpty()) return@withContext null
            val removedActive = cache.firstOrNull {
                it.email.lowercase() in targets && it.email.equals(
                    _activeEmail.value,
                    ignoreCase = true,
                )
            }?.email
            val remaining = cache.filterNot { it.email.lowercase() in targets }
            writeLocked(remaining, if (removedActive != null) null else _activeEmail.value)
            if (removedActive != null) {
                runCatching { credentialsPreferencesGateway.clear() }
                    .onFailure {
                        Timber.w(it, "Failed to clear credentials while deleting active account")
                    }
            }
            removedActive
        }
    }

    /**
     * Removes the entry of an account whose session is no longer valid, e.g. after a
     * server side logout.
     */
    suspend fun removeSession(email: String?) {
        if (email.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                readLocked()
                val target = email.lowercase()
                val wasActive = _activeEmail.value?.lowercase() == target
                val remaining = cache.filterNot { it.email.lowercase() == target }
                writeLocked(remaining, if (wasActive) null else _activeEmail.value)
            }
        }
    }

    private fun readLocked() {
        val parsed = runCatching {
            if (!jsonFile.exists()) return@runCatching null
            val root = JSONObject(jsonFile.readText())
            val array = root.optJSONArray(KEY_ACCOUNTS) ?: JSONArray()
            val list = mutableListOf<MultiAccount>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val email = item.optString(KEY_EMAIL)
                if (email.isBlank()) continue
                list.add(
                    MultiAccount(
                        email = email,
                        session = item.optString(KEY_SESSION).takeIf { it.isNotEmpty() },
                        firstName = item.optString(KEY_FIRST_NAME).takeIf { it.isNotEmpty() },
                        lastName = item.optString(KEY_LAST_NAME).takeIf { it.isNotEmpty() },
                        handle = item.optString(KEY_HANDLE).takeIf { it.isNotEmpty() },
                        lastActive = item.optLong(KEY_LAST_ACTIVE, 0L),
                    )
                )
            }
            list to root
        }.getOrNull() ?: return

        val (list, root) = parsed
        cache = list
        _accounts.value = list.toList()
        _activeEmail.value = root.optString(KEY_ACTIVE).takeIf { it.isNotEmpty() }
        _managed.value = root.optBoolean(KEY_MANAGED, false)
    }

    private fun writeLocked(list: List<MultiAccount>, activeEmail: String?) {
        cache = list
        _accounts.value = list.toList()
        _activeEmail.value = activeEmail
        _managed.value = true
        runCatching {
            val root = JSONObject()
            root.put(KEY_MANAGED, true)
            activeEmail?.let { root.put(KEY_ACTIVE, it) }
            val array = JSONArray()
            list.forEach { account ->
                array.put(
                    JSONObject().apply {
                        put(KEY_EMAIL, account.email)
                        account.session?.let { put(KEY_SESSION, it) }
                        account.firstName?.let { put(KEY_FIRST_NAME, it) }
                        account.lastName?.let { put(KEY_LAST_NAME, it) }
                        account.handle?.let { put(KEY_HANDLE, it) }
                        put(KEY_LAST_ACTIVE, account.lastActive)
                    }
                )
            }
            root.put(KEY_ACCOUNTS, array)
            jsonFile.writeText(root.toString())
        }.onFailure {
            Timber.e(it, "Failed to persist multi accounts file")
        }
    }

    private companion object {
        const val FILE_NAME = "multiaccounts.json"
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_ACTIVE = "active"
        const val KEY_MANAGED = "managed"
        const val KEY_EMAIL = "email"
        const val KEY_SESSION = "session"
        const val KEY_FIRST_NAME = "first_name"
        const val KEY_LAST_NAME = "last_name"
        const val KEY_HANDLE = "handle"
        const val KEY_LAST_ACTIVE = "last_active"
    }
}
