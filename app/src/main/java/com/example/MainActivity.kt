package com.example

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisAmberDark
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisEmeraldDark
import com.example.ui.theme.JarvisEmeraldSoft
import com.example.ui.theme.JarvisTerracotta
import com.example.ui.theme.JarvisTerracottaDark
import com.example.ui.theme.JarvisTerracottaSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.ui.theme.SculptedClayHighlight
import com.example.ui.theme.SculptedClaySurface
import com.example.ui.theme.WarmCottonCanvas
import com.example.ui.theme.WarmCottonRecessed
import com.example.ui.theme.WarmSlateCharcoal
import com.example.ui.theme.WarmTaupeMuted
import com.example.ui.theme.WarmUmberSecondary
import com.rupam.jarvis.phone.JarvisBridgeService
import com.rupam.jarvis.phone.TelecomCallCoordinator
import com.rupam.jarvis.phone.data.ContactEntity
import com.rupam.jarvis.phone.data.PhoneDataRepository
import com.rupam.jarvis.phone.ui.AvatarClayMedallion
import com.rupam.jarvis.phone.ui.CeramicCircleActionButton
import com.rupam.jarvis.phone.ui.ClayBadgePill
import com.rupam.jarvis.phone.ui.ContactDetailProfileSheet
import com.rupam.jarvis.phone.ui.ContactEditorDialog
import com.rupam.jarvis.phone.ui.ContactsTabScreen
import com.rupam.jarvis.phone.ui.FavoritesTabScreen
import com.rupam.jarvis.phone.ui.RecentsTabScreen
import com.rupam.jarvis.phone.ui.RecordingsVaultScreen
import com.rupam.jarvis.phone.ui.SculptedClayCard
import com.rupam.jarvis.phone.ui.SettingsAndBridgeScreen
import com.rupam.jarvis.phone.ui.T9SmartDialpadOverlay
import com.rupam.jarvis.phone.ui.TactileClayPillButton
import com.rupam.jarvis.phone.ui.formatDurationSeconds
import kotlinx.coroutines.launch

enum class JarvisBottomTab(val title: String, val icon: ImageVector, val testTag: String) {
    FAVORITES("Favorites", Icons.Rounded.Star, "nav_tab_favorites"),
    RECENTS("Recents", Icons.Rounded.History, "nav_tab_recents"),
    CONTACTS("Contacts", Icons.Rounded.Contacts, "nav_tab_contacts"),
    RECORDINGS("Vault", Icons.Rounded.GraphicEq, "nav_tab_recordings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Broadcast discovery beacon so the external Rupam-Khan JARVIS AI Assistant app can auto-bind
        JarvisBridgeService.broadcastDiscoveryPing(applicationContext)

        val initialDialNumber = intent?.data?.schemeSpecificPart

        setContent {
            MyApplicationTheme {
                JarvisPhoneMainApp(initialDialNumber = initialDialNumber)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisPhoneMainApp(initialDialNumber: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { PhoneDataRepository.getInstance(context) }

    val favorites by repo.favoritesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val contacts by repo.contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val callLogs by repo.callLogsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val recordings by repo.recordingsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val blockedNumbers by repo.blockedNumbersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by repo.settings.collectAsStateWithLifecycle()

    val activeCall by TelecomCallCoordinator.currentCall.collectAsStateWithLifecycle()
    val bridgeConnected by JarvisBridgeService.isBridgeConnected.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(JarvisBottomTab.RECENTS) }
    var globalSearchQuery by remember { mutableStateOf("") }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showSetupRoleSheet by remember { mutableStateOf(false) }
    var showClearHistoryConfirmDialog by remember { mutableStateOf(false) }
    var showT9Dialpad by remember { mutableStateOf(!initialDialNumber.isNullOrBlank()) }
    var dialpadQuery by remember { mutableStateOf(initialDialNumber.orEmpty()) }
    var selectedRecordingIdForVault by remember { mutableStateOf<Long?>(null) }

    var selectedProfileContact by remember { mutableStateOf<ContactEntity?>(null) }
    var editingContact by remember { mutableStateOf<ContactEntity?>(null) }
    var showContactEditor by remember { mutableStateOf(false) }

    var isDefaultDialer by remember { mutableStateOf(checkIsDefaultDialer(context)) }
    var isCallScreeningHeld by remember { mutableStateOf(checkIsCallScreeningHeld(context)) }
    var isBatteryUnrestricted by remember { mutableStateOf(checkIsBatteryUnrestricted(context)) }

    val blockedSet = remember(blockedNumbers) {
        blockedNumbers.map { it.normalizedNumber }.toSet()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultDialer = checkIsDefaultDialer(context)
        isCallScreeningHeld = checkIsCallScreeningHeld(context)
        isBatteryUnrestricted = checkIsBatteryUnrestricted(context)
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        scope.launch { repo.syncSystemContactsAndCallLog() }
    }

    fun requestDefaultDialerRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                    return
                }
            }
            val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
            }
            roleLauncher.launch(intent)
        } catch (_: Exception) {}
    }

    fun requestCallScreeningRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                }
            }
        } catch (_: Exception) {}
    }

    fun requestRuntimePermissions() {
        val perms = buildList {
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.WRITE_CONTACTS)
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.WRITE_CALL_LOG)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionsLauncher.launch(perms)
    }

    fun requestMotorolaUnrestrictedBattery() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            roleLauncher.launch(intent)
        } catch (_: Exception) {}
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = WarmCottonCanvas,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (!showSettingsScreen && !showT9Dialpad) {
                SculptedClayBottomDock(
                    currentTab = currentTab,
                    onSelectTab = { tab ->
                        currentTab = tab
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (showSettingsScreen) {
                SettingsAndBridgeScreen(
                    settings = settings,
                    isDefaultDialer = isDefaultDialer,
                    isCallScreeningRoleHeld = isCallScreeningHeld,
                    isBatteryUnrestricted = isBatteryUnrestricted,
                    blockedNumbers = blockedNumbers,
                    onRequestDefaultDialerRole = { requestDefaultDialerRole() },
                    onRequestCallScreeningRole = { requestCallScreeningRole() },
                    onRequestAllPermissions = { requestRuntimePermissions() },
                    onRequestUnrestrictedBattery = { requestMotorolaUnrestrictedBattery() },
                    onUpdateSettings = { transform -> repo.updateSettings(transform) },
                    onAddBlockedNumber = { num, label ->
                        scope.launch { repo.blockNumber(num, label) }
                    },
                    onUnblockNumber = { num ->
                        scope.launch { repo.unblockNumber(num) }
                    },
                    onBack = { showSettingsScreen = false }
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Unified Flagship Google Dialer Sculpted Search Bar with 3-Dot Overflow Menu
                    UnifiedDialerSearchBar(
                        query = globalSearchQuery,
                        onQueryChange = { globalSearchQuery = it },
                        isBridgeConnected = bridgeConnected,
                        needsRoleSetup = !isDefaultDialer,
                        onOpenRoleSetup = { showSetupRoleSheet = true },
                        onOpenCallHistory = { currentTab = JarvisBottomTab.RECENTS },
                        onRequestClearCallHistory = { showClearHistoryConfirmDialog = true },
                        onOpenSettings = { showSettingsScreen = true }
                    )

                    // Ongoing Call Return Banner (when NativeInCallActivity is minimized)
                    val ongoing = activeCall
                    if (ongoing != null) {
                        SculptedClayCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("ongoing_call_return_banner"),
                            cornerRadius = 20.dp,
                            containerColor = JarvisEmeraldSoft,
                            borderColor = JarvisEmerald.copy(alpha = 0.45f),
                            onClick = { TelecomCallCoordinator.launchNativeInCallActivity(context) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = "Active Call",
                                        tint = JarvisEmeraldDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${ongoing.callerName} • ${formatDurationSeconds(ongoing.elapsedSec)}",
                                        fontFamily = PlusJakartaSansFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = JarvisEmeraldDark
                                    )
                                }
                                ClayBadgePill(
                                    text = "Return",
                                    backgroundColor = JarvisEmerald,
                                    textColor = SculptedClayHighlight
                                )
                            }
                        }
                    }

                    // Global Live Search Results OR Active Tab Content
                    Box(modifier = Modifier.weight(1f)) {
                        if (globalSearchQuery.isNotBlank() && currentTab != JarvisBottomTab.RECORDINGS) {
                            GlobalSearchResultsList(
                                query = globalSearchQuery,
                                contacts = contacts,
                                onPlaceCall = { number, sim ->
                                    TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
                                },
                                onOpenContactDetail = { contact ->
                                    selectedProfileContact = contact
                                }
                            )
                        } else {
                            when (currentTab) {
                                JarvisBottomTab.FAVORITES -> {
                                    FavoritesTabScreen(
                                        favorites = favorites,
                                        callLogs = callLogs,
                                        contacts = contacts,
                                        settings = settings,
                                        onPlaceCall = { number, sim ->
                                            TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
                                        },
                                        onOpenContactDetail = { contact ->
                                            selectedProfileContact = contact
                                        },
                                        onToggleFavorite = { contact ->
                                            scope.launch { repo.toggleFavorite(contact) }
                                        },
                                        onAddFavoriteClick = {
                                            currentTab = JarvisBottomTab.CONTACTS
                                        }
                                    )
                                }

                                JarvisBottomTab.RECENTS -> {
                                    RecentsTabScreen(
                                        callLogs = callLogs,
                                        contacts = contacts,
                                        blockedNumbers = blockedNumbers,
                                        settings = settings,
                                        onPlaceCall = { number, sim ->
                                            TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
                                        },
                                        onPlayRecordingId = { recId ->
                                            selectedRecordingIdForVault = recId
                                            currentTab = JarvisBottomTab.RECORDINGS
                                        },
                                        onOpenContactDetail = { contact ->
                                            selectedProfileContact = contact
                                        },
                                        onBlockOrUnblock = { number, shouldBlock ->
                                            scope.launch {
                                                if (shouldBlock) repo.blockNumber(number) else repo.unblockNumber(number)
                                            }
                                        },
                                        onEditNumberBeforeCall = { numberToEdit ->
                                            dialpadQuery = numberToEdit
                                            showT9Dialpad = true
                                        },
                                        onDeleteCallLog = { logId ->
                                            scope.launch { repo.deleteCallLogEntry(logId) }
                                        }
                                    )
                                }

                                JarvisBottomTab.CONTACTS -> {
                                    ContactsTabScreen(
                                        contacts = contacts,
                                        settings = settings,
                                        onPlaceCall = { number, sim ->
                                            TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
                                        },
                                        onOpenContactDetail = { contact ->
                                            selectedProfileContact = contact
                                        },
                                        onCreateContact = {
                                            editingContact = null
                                            showContactEditor = true
                                        }
                                    )
                                }

                                JarvisBottomTab.RECORDINGS -> {
                                    RecordingsVaultScreen(
                                        recordings = recordings,
                                        globalSearchQuery = globalSearchQuery,
                                        initialSelectedRecordingId = selectedRecordingIdForVault,
                                        onDeleteRecording = { rec ->
                                            scope.launch { repo.deleteRecording(rec) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Ergonomic Circular Sculpted 3D Clay Dialpad FAB
                if (!showT9Dialpad && currentTab != JarvisBottomTab.RECORDINGS) {
                    CeramicCircleActionButton(
                        icon = Icons.Rounded.Dialpad,
                        contentDescription = "Open T9 Smart Dialpad",
                        size = 62.dp,
                        containerColor = JarvisTerracotta,
                        contentColor = SculptedClayHighlight,
                        borderColor = JarvisTerracottaDark,
                        onClick = { showT9Dialpad = true },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 18.dp),
                        testTag = "floating_dialpad_fab"
                    )
                }

                // Slide-Up T9 Smart Dialpad
                AnimatedVisibility(
                    visible = showT9Dialpad,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    T9SmartDialpadOverlay(
                        query = dialpadQuery,
                        onQueryChange = { dialpadQuery = it },
                        contacts = contacts,
                        defaultSimPref = settings.defaultSimPreference,
                        onPlaceCall = { number, sim ->
                            showT9Dialpad = false
                            TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
                        },
                        onClose = { showT9Dialpad = false }
                    )
                }
            }
        }
    }

    // Clear Call History Confirmation Dialog (from Google Phone 3-dot menu)
    if (showClearHistoryConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirmDialog = false },
            containerColor = SculptedClaySurface,
            title = {
                Text(
                    text = "Clear call history?",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = WarmSlateCharcoal
                )
            },
            text = {
                Text(
                    text = "This will delete all call history entries from your Recents tab. Saved audio recordings in your Vault are preserved.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 13.5.sp,
                    color = WarmUmberSecondary
                )
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Clear History",
                    icon = Icons.Rounded.DeleteOutline,
                    containerColor = JarvisTerracotta,
                    contentColor = SculptedClayHighlight,
                    onClick = {
                        showClearHistoryConfirmDialog = false
                        scope.launch { repo.clearAllCallHistory() }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirmDialog = false }) {
                    Text("Cancel", color = WarmUmberSecondary)
                }
            }
        )
    }

    // Contact Detail Profile Bottom Sheet
    val activeProfile = selectedProfileContact
    if (activeProfile != null) {
        val latestContact = contacts.find { it.id == activeProfile.id && activeProfile.id > 0L } ?: activeProfile
        val norm = PhoneDataRepository.normalizePhoneDigits(latestContact.phoneNumber)
        ContactDetailProfileSheet(
            contact = latestContact,
            callHistory = callLogs,
            isBlocked = blockedSet.contains(norm),
            onDismiss = { selectedProfileContact = null },
            onPlaceCall = { number, sim ->
                TelecomCallCoordinator.placeOutgoingCall(context, number, sim)
            },
            onToggleFavorite = { contact ->
                scope.launch { repo.toggleFavorite(contact) }
            },
            onEditContact = { contact ->
                selectedProfileContact = null
                editingContact = contact
                showContactEditor = true
            },
            onDeleteContact = { id ->
                scope.launch { repo.deleteContact(id) }
            },
            onToggleBlock = { number, shouldBlock ->
                scope.launch {
                    if (shouldBlock) repo.blockNumber(number) else repo.unblockNumber(number)
                }
            },
            onPlayRecordingId = { recId ->
                selectedRecordingIdForVault = recId
                currentTab = JarvisBottomTab.RECORDINGS
            }
        )
    }

    // Create / Edit Contact Dialog
    if (showContactEditor) {
        ContactEditorDialog(
            initialContact = editingContact,
            onDismiss = { showContactEditor = false },
            onConfirm = { id, name, phone, fav, sim ->
                scope.launch {
                    repo.saveContact(
                        existingId = id,
                        name = name,
                        phoneNumber = phone,
                        isFavorite = fav,
                        simPreference = sim
                    )
                }
                showContactEditor = false
            }
        )
    }

    // First-Launch Default Phone Setup Modal Sheet
    if (showSetupRoleSheet) {
        val setupSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSetupRoleSheet = false },
            sheetState = setupSheetState,
            containerColor = WarmCottonCanvas
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Set Up JARVIS Phone",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = WarmSlateCharcoal
                )
                Text(
                    text = "Enable system roles so JARVIS Phone handles all incoming calls, Caller ID screening, and background call recording reliably.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 13.sp,
                    color = WarmUmberSecondary
                )
                TactileClayPillButton(
                    text = if (isDefaultDialer) "Default Phone App (Active)" else "Set as Default Phone App",
                    containerColor = if (isDefaultDialer) JarvisEmeraldSoft else JarvisTerracotta,
                    contentColor = if (isDefaultDialer) JarvisEmeraldDark else SculptedClayHighlight,
                    onClick = { requestDefaultDialerRole() },
                    modifier = Modifier.fillMaxWidth()
                )
                TactileClayPillButton(
                    text = if (isCallScreeningHeld) "Caller ID & Spam (Active)" else "Enable Call Screening Role",
                    containerColor = if (isCallScreeningHeld) JarvisEmeraldSoft else SculptedClaySurface,
                    contentColor = if (isCallScreeningHeld) JarvisEmeraldDark else WarmSlateCharcoal,
                    onClick = { requestCallScreeningRole() },
                    modifier = Modifier.fillMaxWidth()
                )
                TactileClayPillButton(
                    text = "Grant Contacts, Call Log & Audio Permissions",
                    containerColor = SculptedClaySurface,
                    onClick = { requestRuntimePermissions() },
                    modifier = Modifier.fillMaxWidth()
                )
                TactileClayPillButton(
                    text = if (isBatteryUnrestricted) "Battery Optimization (Unrestricted)" else "Allow Unrestricted Battery (Motorola)",
                    containerColor = if (isBatteryUnrestricted) JarvisEmeraldSoft else WarmCottonRecessed,
                    contentColor = if (isBatteryUnrestricted) JarvisEmeraldDark else WarmSlateCharcoal,
                    onClick = { requestMotorolaUnrestrictedBattery() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * Unified Google Dialer Sculpted Search Bar:
 * Single calm ceramic search bar with Bridge status indicator dot, optional setup shield,
 * direct Settings gear, and Google Phone's 3-Dot Overflow Menu.
 */
@Composable
private fun UnifiedDialerSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isBridgeConnected: Boolean,
    needsRoleSetup: Boolean,
    onOpenRoleSetup: () -> Unit,
    onOpenCallHistory: () -> Unit,
    onRequestClearCallHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showOverflowMenu by remember { mutableStateOf(false) }

    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("unified_dialer_search_bar"),
        cornerRadius = 28.dp,
        containerColor = SculptedClaySurface,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search",
                tint = WarmUmberSecondary,
                modifier = Modifier.size(20.dp)
            )

            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.5.sp,
                    color = WarmSlateCharcoal
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("global_search_input"),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(
                            text = "Search contacts & places",
                            fontFamily = PlusJakartaSansFamily,
                            fontSize = 14.5.sp,
                            color = WarmTaupeMuted
                        )
                    }
                    inner()
                }
            )

            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear Search",
                        tint = WarmUmberSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                // Subtle Bridge Connection Status Dot
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (isBridgeConnected) JarvisEmerald else WarmTaupeMuted)
                        .clickable { onOpenSettings() }
                )

                if (needsRoleSetup) {
                    IconButton(
                        onClick = onOpenRoleSetup,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("open_role_setup_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Set Default Phone App",
                            tint = JarvisAmberDark,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("open_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Open Settings",
                        tint = WarmSlateCharcoal,
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Google Phone 3-Dot Overflow Menu
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("search_bar_overflow_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = WarmSlateCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = SculptedClaySurface
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Call history",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = WarmSlateCharcoal
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = "Call history",
                                    tint = WarmUmberSecondary
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenCallHistory()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Clear call history",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = JarvisTerracottaDark
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Clear call history",
                                    tint = JarvisTerracottaDark
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onRequestClearCallHistory()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "JARVIS AI Bridge",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JarvisEmeraldDark
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "JARVIS AI Bridge",
                                    tint = JarvisEmerald
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSettings()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Settings",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = WarmSlateCharcoal
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    tint = WarmUmberSecondary
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSettings()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Help & diagnostics",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = WarmSlateCharcoal
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Hub,
                                    contentDescription = "Help & diagnostics",
                                    tint = WarmUmberSecondary
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onOpenSettings()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchResultsList(
    query: String,
    contacts: List<ContactEntity>,
    onPlaceCall: (String, Int) -> Unit,
    onOpenContactDetail: (ContactEntity) -> Unit
) {
    val results = remember(query, contacts) {
        contacts.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.phoneNumber.contains(query, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 110.dp)
    ) {
        item {
            Text(
                text = "MATCHES (${results.size})",
                fontFamily = PlusJakartaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = WarmTaupeMuted,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
            )
        }
        items(results, key = { it.id }) { contact ->
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                onClick = { onOpenContactDetail(contact) },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        AvatarClayMedallion(name = contact.name, size = 42.dp)
                        Column {
                            Text(
                                text = contact.name,
                                fontFamily = PlusJakartaSansFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = WarmSlateCharcoal
                            )
                            Text(
                                text = contact.phoneNumber,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = WarmUmberSecondary
                            )
                        }
                    }
                    CeramicCircleActionButton(
                        icon = Icons.Rounded.Call,
                        contentDescription = "Call ${contact.name}",
                        size = 42.dp,
                        containerColor = JarvisEmeraldSoft,
                        contentColor = JarvisEmeraldDark,
                        onClick = { onPlaceCall(contact.phoneNumber, 1) }
                    )
                }
            }
        }
    }
}

/**
 * Spacious 4-Tab Sculpted Ceramic Bottom Navigation Dock:
 * Stacked Material Rounded icon inside an active Terracotta capsule above crisp 11sp label.
 */
@Composable
private fun SculptedClayBottomDock(
    currentTab: JarvisBottomTab,
    onSelectTab: (JarvisBottomTab) -> Unit
) {
    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        cornerRadius = 28.dp,
        containerColor = SculptedClaySurface,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            JarvisBottomTab.entries.forEach { tab ->
                val selected = currentTab == tab
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(tab.testTag)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) JarvisTerracottaSoft else WarmCottonCanvas.copy(alpha = 0f))
                            .padding(horizontal = 18.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            tint = if (selected) JarvisTerracotta else WarmUmberSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = tab.title,
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp,
                        color = if (selected) JarvisTerracottaDark else WarmUmberSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun checkIsDefaultDialer(context: Context): Boolean {
    return try {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        tm?.defaultDialerPackage == context.packageName
    } catch (_: Exception) {
        false
    }
}

private fun checkIsCallScreeningHeld(context: Context): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            rm?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        } else {
            false
        }
    } catch (_: Exception) {
        false
    }
}

private fun checkIsBatteryUnrestricted(context: Context): Boolean {
    return try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    } catch (_: Exception) {
        false
    }
}
