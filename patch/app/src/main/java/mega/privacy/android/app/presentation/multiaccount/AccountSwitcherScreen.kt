package mega.privacy.android.app.presentation.multiaccount

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.AlertDialog
import androidx.compose.material.Checkbox
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import mega.privacy.android.app.R
import mega.privacy.android.data.multiaccount.MultiAccount
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Liquid glass multi-account switcher, iOS "liquid glass" style.
 *
 * Hosted by ManagerActivity inside a full screen, transparent ComposeView overlay:
 *
 *  - Collapsed: a small floating glass BUBBLE that can be dragged anywhere and snaps
 *    to the closest screen edge with a springy animation (tap = open the panel).
 *  - Expanded: the whole window is frozen into a snapshot that becomes the backdrop,
 *    the content is dimmed and the account panel is rendered with the liquid glass
 *    effect (blur + lens refraction + specular surface).
 *
 * Features:
 *  - unlimited managed accounts, tap to switch;
 *  - "add account" opens the login screen (add-account mode);
 *  - batch delete mode with multi selection;
 *  - back / scrim / close button collapse back to the bubble.
 */
@Composable
fun AccountSwitcherRoute(
    viewModel: AccountSwitcherViewModel,
    isDark: Boolean,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeEmail by viewModel.activeEmail.collectAsStateWithLifecycle(initialValue = null)

    val backdrop = remember(state.backdrop) {
        state.backdrop?.asImageBitmap()
    }
    val windowOffset = state.overlayOffset
    val collapse = { viewModel.setExpanded(false) }

    var confirmDelete by remember { mutableStateOf(false) }

    BackHandler(enabled = state.isExpanded) { collapse() }

    if (state.isExpanded) {
        GlassDimOverlay(
            backdrop = backdrop,
            isDark = isDark,
            modifier = Modifier.clickable(onClick = collapse),
        ) {
            GlassPanel(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .clickable(enabled = false) {},
                backdrop = backdrop,
                windowOffset = windowOffset,
                isDark = isDark,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    SwitcherHeader(
                        isDeleteMode = state.isDeleteMode,
                        onCollapse = collapse,
                        onExitDeleteMode = { viewModel.setDeleteMode(false) },
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    if (accounts.isEmpty()) {
                        EmptyAccountsHint(onAddAccount = { viewModel.addAccount() })
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(accounts, key = { it.email }) { account ->
                                AccountRow(
                                    account = account,
                                    isActive = account.email.equals(activeEmail, ignoreCase = true),
                                    isSelected = account.email in state.selectedEmails,
                                    isDeleteMode = state.isDeleteMode,
                                    onClick = {
                                        when {
                                            state.isDeleteMode -> viewModel.toggleSelected(account.email)
                                            else -> viewModel.switchTo(account)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    SwitcherFooter(
                        isDeleteMode = state.isDeleteMode,
                        isDark = isDark,
                        selectedCount = state.selectedEmails.size,
                        canDelete = accounts.isNotEmpty(),
                        onCancelDelete = { viewModel.setDeleteMode(false) },
                        onStartDelete = { viewModel.setDeleteMode(true) },
                        onRequestDelete = { confirmDelete = true },
                        onAddAccount = { viewModel.addAccount() },
                    )
                }
            }
        }
    } else {
        GlassBubble(
            isDark = isDark,
            onExpand = { viewModel.setExpanded(true) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(text = stringResource(R.string.multiaccount_delete_confirm_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.multiaccount_delete_confirm_message,
                        state.selectedEmails.size,
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteSelected()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.multiaccount_delete_confirm),
                        color = MaterialTheme.colors.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(text = stringResource(R.string.multiaccount_cancel))
                }
            },
        )
    }
}

/**
 * Floating liquid glass bubble (iOS AssistiveTouch style): draggable with the finger,
 * snaps to the nearest horizontal edge with a springy animation, tap opens the panel.
 * The overlay behind it stays fully transparent, so the app content stays live.
 */
@Composable
private fun GlassBubble(
    isDark: Boolean,
    onExpand: () -> Unit,
) {
    val density = LocalDensity.current
    val bubbleSizePx = with(density) { 62.dp.roundToPx() }
    val marginPx = with(density) { 18.dp.roundToPx() }
    val tapThresholdPx = with(density) { 8.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var bubblePos by remember { mutableStateOf<IntOffset?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    val scale by animateFloatAsState(
        targetValue = if (isDragging) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "bubbleScale",
    )

    fun clampPos(pos: IntOffset): IntOffset {
        if (containerSize == IntSize.Zero) return pos
        val minX = marginPx
        val maxX = (containerSize.width - bubbleSizePx - marginPx).coerceAtLeast(marginPx)
        val minY = marginPx
        val maxY = (containerSize.height - bubbleSizePx - marginPx).coerceAtLeast(marginPx)
        return IntOffset(pos.x.coerceIn(minX, maxX), pos.y.coerceIn(minY, maxY))
    }

    fun snapToNearestEdge() {
        val current = bubblePos ?: return
        val targetX =
            if (current.x + bubbleSizePx / 2f > containerSize.width / 2f)
                containerSize.width - bubbleSizePx - marginPx
            else marginPx
        val target = clampPos(IntOffset(targetX, current.y))
        scope.launch {
            val animX = Animatable(current.x.toFloat())
            val animY = Animatable(current.y.toFloat())
            val collector = launch {
                snapshotFlow { IntOffset(animX.value.roundToInt(), animY.value.roundToInt()) }
                    .collect { bubblePos = it }
            }
            val springSpec = spring<Float>(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            )
            launch { animX.animateTo(target.x.toFloat(), springSpec) }
            animY.animateTo(target.y.toFloat(), springSpec)
            collector.cancel()
            bubblePos = target
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                containerSize = size
                if (bubblePos == null && size != IntSize.Zero) {
                    bubblePos = clampPos(
                        IntOffset(
                            x = size.width - bubbleSizePx - marginPx,
                            y = (size.height * 0.28f).roundToInt(),
                        )
                    )
                }
            }
    ) {
        bubblePos?.let { pos ->
            GlassPanel(
                modifier = Modifier
                    .offset { IntOffset(pos.x, pos.y) }
                    .size(with(density) { 62.dp })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { _ ->
                                isDragging = true
                                dragDistance = 0f
                            },
                            onDragEnd = {
                                isDragging = false
                                snapToNearestEdge()
                                if (dragDistance < tapThresholdPx) onExpand()
                            },
                            onDragCancel = {
                                isDragging = false
                                snapToNearestEdge()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragDistance += abs(dragAmount.x) + abs(dragAmount.y)
                                val current = bubblePos ?: IntOffset.Zero
                                bubblePos = clampPos(
                                    IntOffset(
                                        current.x + dragAmount.x.roundToInt(),
                                        current.y + dragAmount.y.roundToInt(),
                                    )
                                )
                            },
                        )
                    },
                backdrop = null,
                cornerRadius = with(density) { 31.dp },
                isDark = isDark,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = stringResource(R.string.multiaccount_title),
                        tint = if (isDark) Color.White.copy(alpha = 0.92f) else Color(0xFF1C1C1E),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitcherHeader(
    isDeleteMode: Boolean,
    onCollapse: () -> Unit,
    onExitDeleteMode: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colors.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = MaterialTheme.colors.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.multiaccount_title),
            style = MaterialTheme.typography.subtitle1,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.weight(1f))
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = stringResource(R.string.multiaccount_close),
            tint = MaterialTheme.colors.onSurface.copy(alpha = 0.65f),
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .clickable { if (isDeleteMode) onExitDeleteMode() else onCollapse() }
                .padding(2.dp),
        )
    }
}

@Composable
private fun AccountRow(
    account: MultiAccount,
    isActive: Boolean,
    isSelected: Boolean,
    isDeleteMode: Boolean,
    onClick: () -> Unit,
) {
    val avatarColor = remember(account.email) { avatarColorFor(account.email) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isSelected) MaterialTheme.colors.primary.copy(alpha = 0.16f)
                else MaterialTheme.colors.onSurface.copy(alpha = 0.05f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(avatarColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = avatarInitial(account),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.email,
                style = MaterialTheme.typography.body2,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            account.fullNameOrNull()?.takeIf { it.isNotBlank() }?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.caption,
                    color = MaterialTheme.colors.onSurface.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isActive && !isDeleteMode) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.multiaccount_active_badge),
                style = MaterialTheme.typography.caption,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colors.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (isDeleteMode) {
            Spacer(modifier = Modifier.width(8.dp))
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
            )
        }
    }
}

@Composable
private fun SwitcherFooter(
    isDeleteMode: Boolean,
    isDark: Boolean,
    selectedCount: Int,
    canDelete: Boolean,
    onCancelDelete: () -> Unit,
    onStartDelete: () -> Unit,
    onRequestDelete: () -> Unit,
    onAddAccount: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isDeleteMode) {
            GlassChip(
                modifier = Modifier.weight(1f),
                isDark = isDark,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onCancelDelete)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.multiaccount_cancel))
                }
            }
            GlassChip(
                modifier = Modifier.weight(1f),
                isDark = isDark,
                enabled = selectedCount > 0,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = selectedCount > 0, onClick = onRequestDelete)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            R.string.multiaccount_delete_with_count, selectedCount
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        } else {
            GlassChip(
                modifier = Modifier.weight(1f),
                isDark = isDark,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddAccount)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.multiaccount_add_account),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            GlassChip(
                modifier = Modifier.weight(1f),
                isDark = isDark,
                enabled = canDelete,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = canDelete, onClick = onStartDelete)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.multiaccount_delete_accounts))
                }
            }
        }
    }
}

@Composable
private fun EmptyAccountsHint(onAddAccount: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.multiaccount_empty_hint),
            style = MaterialTheme.typography.body2,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colors.onSurface.copy(alpha = 0.7f),
        )
        Spacer(modifier = Modifier.height(12.dp))
        GlassChip(isDark = !MaterialTheme.colors.isLight) {
            Row(
                modifier = Modifier
                    .clickable(onClick = onAddAccount)
                    .padding(vertical = 10.dp, horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.multiaccount_add_account))
            }
        }
    }
}

private fun MultiAccount.fullNameOrNull(): String? = listOfNotNull(firstName, lastName)
    .joinToString(" ")
    .trim()
    .takeIf { it.isNotEmpty() }

private fun avatarInitial(account: MultiAccount): String {
    val name = account.firstName?.trim().orEmpty()
    if (name.isNotEmpty()) return name.first().uppercaseChar().toString()
    return account.email.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
}

private fun avatarColorFor(email: String): Color {
    val hue = abs(email.hashCode() % 360).toFloat()
    return Color.hsl(hue = hue, saturation = 0.55f, lightness = 0.52f)
}
