package mega.privacy.android.app.presentation.multiaccount

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.unit.IntOffset
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mega.privacy.android.data.multiaccount.MultiAccount
import mega.privacy.android.data.multiaccount.MultiAccountStore
import mega.privacy.android.app.MegaApplication
import mega.privacy.android.app.presentation.login.LoginActivity
import mega.privacy.android.app.utils.Constants
import mega.privacy.android.data.qualifier.MegaApi
import mega.privacy.android.domain.usecase.login.DisableChatApiUseCase
import mega.privacy.android.domain.usecase.login.LocalLogoutUseCase
import nz.mega.sdk.MegaApiAndroid
import timber.log.Timber
import javax.inject.Inject

/**
 * UI state of the multi-account switcher overlay.
 */
data class MultiAccountUiState(
    val isSwitching: Boolean = false,
    val isDeleteMode: Boolean = false,
    val selectedEmails: Set<String> = emptySet(),
    val backdrop: Bitmap? = null,
    /** True when the full switcher panel is open; false = only the floating bubble. */
    val isExpanded: Boolean = false,
    /**
     * Offset of the host ComposeView inside the window, in pixels. The glass backdrop
     * snapshot covers the whole window, so it must be shifted by this amount to line
     * up with the overlay content.
     */
    val overlayOffset: IntOffset = IntOffset.Zero,
)

/**
 * ViewModel backing the liquid glass multi-account switcher.
 *
 * Switching an account:
 *  1. snapshots the session of the account currently logged in (dumpSession) into
 *     [MultiAccountStore] so it can be resumed later,
 *  2. performs a local logout (server session stays valid),
 *  3. marks the target account as the active one,
 *  4. restarts the app; on next launch the login flow resumes the active session
 *     through the regular fastLogin path.
 */
@HiltViewModel
class AccountSwitcherViewModel @Inject constructor(
    private val multiAccountStore: MultiAccountStore,
    private val localLogoutUseCase: LocalLogoutUseCase,
    @MegaApi private val megaApi: MegaApiAndroid,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(MultiAccountUiState())
    val state: StateFlow<MultiAccountUiState> = _state.asStateFlow()

    val accounts: StateFlow<List<MultiAccount>> = multiAccountStore.accounts
    val activeEmail: StateFlow<String?> = multiAccountStore.activeEmail

    init {
        viewModelScope.launch { multiAccountStore.reload() }
    }

    /**
     * Freezes the current window snapshot used as glass backdrop.
     */
    fun setBackdrop(bitmap: Bitmap?) {
        _state.update { it.copy(backdrop = bitmap) }
    }

    /**
     * Offset of the overlay inside the window (see [MultiAccountUiState.overlayOffset]).
     */
    fun setOverlayOffset(offset: IntOffset) {
        _state.update { it.copy(overlayOffset = offset) }
    }

    /**
     * Opens (true) or collapses (false) the glass panel; collapsed state shows the
     * draggable floating glass bubble.
     */
    fun setExpanded(expanded: Boolean) {
        _state.update { it.copy(isExpanded = expanded) }
    }

    /**
     * Toggles the batch delete mode of the panel.
     */
    fun setDeleteMode(enabled: Boolean) {
        _state.update { it.copy(isDeleteMode = enabled, selectedEmails = emptySet()) }
    }

    /**
     * Toggles the selection of an account inside the batch delete mode.
     */
    fun toggleSelected(email: String) {
        _state.update { current ->
            val selection = current.selectedEmails.toMutableSet()
            if (!selection.add(email)) {
                selection.remove(email)
            }
            current.copy(selectedEmails = selection)
        }
    }

    /**
     * Adds a new account: preserves the current session, locally logs out and opens
     * the login screen in "add account" mode. Unlimited accounts can be added this way.
     */
    fun addAccount() {
        switchInternal(openLoginScreenOnly = true)
    }

    /**
     * Switches to the given managed account.
     */
    fun switchTo(account: MultiAccount) {
        switchInternal(target = account)
    }

    /**
     * Batch deletes the selected accounts. If the active account is among them the
     * app performs a local logout and restarts to the login screen; otherwise the
     * list simply refreshes.
     */
    fun deleteSelected() {
        val selected = _state.value.selectedEmails
        if (selected.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val removedActive = multiAccountStore.removeAccounts(selected)
                _state.update { it.copy(isDeleteMode = false, selectedEmails = emptySet()) }
                if (removedActive != null) {
                    localLogoutCurrent()
                    restartApp(openLoginScreenOnly = false)
                }
            }.onFailure { error ->
                Timber.e(error, "Failed to delete accounts")
                _state.update { it.copy(isDeleteMode = false, selectedEmails = emptySet()) }
            }
        }
    }

    private fun switchInternal(
        target: MultiAccount? = null,
        openLoginScreenOnly: Boolean = false,
    ) {
        if (_state.value.isSwitching) return
        _state.update { it.copy(isSwitching = true) }
        viewModelScope.launch {
            runCatching {
                // 1. Preserve the session of the account currently logged in.
                multiAccountStore.upsertAndSetActive(
                    email = megaApi.myEmail,
                    session = megaApi.dumpSession(),
                )
                // 2. Mark the target account as the one to resume on next start.
                target?.let { multiAccountStore.setActive(it.email) }
                // 3. Local logout: clears the app state without invalidating the session.
                localLogoutCurrent()
                // 4. Restart the process; the login flow resumes the active session.
                restartApp(openLoginScreenOnly = openLoginScreenOnly)
            }.onFailure { error ->
                Timber.e(error, "Failed to switch account")
                _state.update { it.copy(isSwitching = false) }
            }
        }
    }

    private suspend fun localLogoutCurrent() {
        runCatching {
            localLogoutUseCase(
                DisableChatApiUseCase { MegaApplication.getInstance()::disableMegaChatApi }
            )
        }.onFailure { Timber.w(it, "Local logout during account switch failed") }
    }

    private fun restartApp(openLoginScreenOnly: Boolean) {
        val intent = if (openLoginScreenOnly) {
            Intent(context, LoginActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(Constants.EXTRA_ADD_ACCOUNT, true)
            }
        } else {
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            } ?: run {
                _state.update { it.copy(isSwitching = false) }
                return
            }
        }
        runCatching {
            PendingIntent.getActivity(
                context,
                REQUEST_CODE_RESTART,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ).send()
            Runtime.getRuntime().exit(0)
        }.onFailure { error ->
            Timber.e(error, "Failed to restart the app")
            _state.update { it.copy(isSwitching = false) }
        }
    }

    private companion object {
        const val REQUEST_CODE_RESTART = 4223
    }
}
