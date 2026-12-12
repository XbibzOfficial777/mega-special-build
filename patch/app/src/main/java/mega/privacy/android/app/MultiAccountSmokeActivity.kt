package mega.privacy.android.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import mega.privacy.android.app.presentation.multiaccount.AccountSwitcherRoute
import mega.privacy.android.app.presentation.multiaccount.AccountSwitcherViewModel
import mega.privacy.android.shared.original.core.ui.theme.OriginalTheme

/**
 * DEBUG-ONLY smoke host for the liquid glass multi account overlay.
 *
 * Renders the floating glass bubble and the switcher panel without any logged in
 * account, so CI can drive the whole overlay on an emulator: `am start` this activity,
 * take screenshots, drag the bubble with `input swipe`, verify logcat stays clean.
 *
 * The panel auto-expands a few seconds after launch so the smoke script can capture it
 * without fragile tap coordinates. Not reachable from normal navigation
 * (`exported=false` in the manifest) and harmless in the UI: nothing links to it.
 */
@AndroidEntryPoint
class MultiAccountSmokeActivity : ComponentActivity() {

    private val accountSwitcherViewModel: AccountSwitcherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OriginalTheme(isDark = false) {
                Box {
                    AccountSwitcherRoute(
                        viewModel = accountSwitcherViewModel,
                        isDark = false,
                    )
                    LaunchedEffect(Unit) {
                        // Give the bubble time to render first, then open the panel.
                        delay(6_000)
                        accountSwitcherViewModel.setExpanded(true)
                    }
                }
            }
        }
    }
}
