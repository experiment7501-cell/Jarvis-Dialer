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
import android.widget.Toast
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.PlusJakartaSansFamily
import com.rupam.jarvis.phone.CallPlacementResult
import com.rupam.jarvis.phone.DeviceTelephonyController
import com.rupam.jarvis.phone.JarvisBridgeClient
import com.rupam.jarvis.phone.JarvisBridgeService
import com.rupam.jarvis.phone.JarvisInCallService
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

        DeviceTelephonyController.refresh(applicationContext)
        JarvisBridgeService.setAppContext(applicationContext)
        JarvisBridgeClient.initializeAndScheduleReconnect(applicationContext)
        JarvisBridgeService.broadcastDiscoveryPing(applicationContext)

        val initialDialNumber = intent?.data?.schemeSpecificPart

        setContent {
            val repo = remember { PhoneDataRepository.getInstance(applicationContext) }
            val settings by repo.settings.collectAsStateWithLifecycle()

            MyApplicationTheme(themeMode = settings.themeMode) {
                JarvisPhoneMainApp(initialDialNumber = initialDialNumber)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JarvisPhoneMainApp(initialDialNumber: String? = null) {
    val palette = JarvisTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val repo = remember { PhoneDataRepository.getInstance(context) }

    val favorites by repo.favoritesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val contacts by repo.contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val callLogs by repo.callLogsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val recordings by repo.recordingsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val blockedNumbers by repo.blockedNumbersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by repo.settings.collectAsStateWithLifecycle()
    val telephonyProfile by DeviceTelephonyController.profile.collectAsStateWithLifecycle()

    val activeCall by TelecomCallCoordinator.currentCall.collectAsStateWithLifecycle()
    val bridgeConnected by JarvisBridgeService.isBridgeConnected.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(JarvisBottomTab.RECENTS) }
    var globalSearchQuery by remember { mutableStateOf("") }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showSetupRoleSheet by remember { mutableStateOf(false) }
    var roleSheetNotice by remember { mutableStateOf<String?>(null) }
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
    var hasContactsPermission by remember { mutableStateOf(repo.hasContactsPermission()) }
    var hasCallLogPermission by remember { mutableStateOf(repo.hasCallLogPermission()) }

    fun refreshDeviceSystemState() {
        isDefaultDialer = checkIsDefaultDialer(context)
        isCallScreeningHeld = checkIsCallScreeningHeld(context)
        isBatteryUnrestricted = checkIsBatteryUnrestricted(context)
        hasContactsPermission = repo.hasContactsPermission()
        hasCallLogPermission = repo.hasCallLogPermission()
        DeviceTelephonyController.refresh(context)
        repo.registerSystemObserversIfPermitted()
        JarvisInCallService.clearNotificationIfIdle(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshDeviceSystemState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val blockedSet = remember(blockedNumbers) {
        blockedNumbers.map { it.normalizedNumber }.toSet()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshDeviceSystemState()
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshDeviceSystemState()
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionsLauncher.launch(perms)
    }

    fun requestUnrestrictedBattery() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            roleLauncher.launch(intent)
        } catch (_: Exception) {}
    }

    fun handleSyncDeviceData() {
        if (!repo.hasContactsPermission() || !repo.hasCallLogPermission()) {
            requestRuntimePermissions()
        } else {
            scope.launch {
                repo.syncSystemContactsAndCallLog()
                Toast.makeText(context, "Device contacts and call log synced", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun handlePlaceCall(phoneNumber: String, simSlot: Int) {
        when (val result = TelecomCallCoordinator.placeOutgoingCall(context, phoneNumber, simSlot)) {
            is CallPlacementResult.Placed,
            is CallPlacementResult.EmergencyRoutedToSystemDialer -> {
                showT9Dialpad = false
            }
            is CallPlacementResult.RequiresDefaultDialer -> {
                roleSheetNotice = "Set JARVIS Phone as your Default Phone App to place calls."
                showSetupRoleSheet = true
            }
            is CallPlacementResult.RequiresCallPermission -> {
                Toast.makeText(context, "Phone permission is required to place calls.", Toast.LENGTH_SHORT).show()
                requestRuntimePermissions()
            }
            is CallPlacementResult.Failed -> {
                Toast.makeText(context, result.reason, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = palette.canvas,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (!showSettingsScreen && !showT9Dialpad) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    FlatMaterialBottomNavDock(
                        currentTab = currentTab,
                        onSelectTab = { tab -> currentTab = tab },
                        modifier = Modifier.widthIn(max = 640.dp)
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
            ) {
                if (showSettingsScreen) {
                    SettingsAndBridgeScreen(
                        settings = settings,
                        telephonyProfile = telephonyProfile,
                        isDefaultDialer = isDefaultDialer,
                        isCallScreeningRoleHeld = isCallScreeningHeld,
                        isBatteryUnrestricted = isBatteryUnrestricted,
                        blockedNumbers = blockedNumbers,
                        onRequestDefaultDialerRole = { requestDefaultDialerRole() },
                        onRequestCallScreeningRole = { requestCallScreeningRole() },
                        onRequestAllPermissions = { requestRuntimePermissions() },
                        onRequestUnrestrictedBattery = { requestUnrestrictedBattery() },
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
                        UnifiedDialerSearchBar(
                            query = globalSearchQuery,
                            onQueryChange = { globalSearchQuery = it },
                            isBridgeConnected = bridgeConnected,
                            needsRoleSetup = !isDefaultDialer,
                            onOpenRoleSetup = {
                                roleSheetNotice = null
                                showSetupRoleSheet = true
                            },
                            onOpenCallHistory = { currentTab = JarvisBottomTab.RECENTS },
                            onRequestClearCallHistory = { showClearHistoryConfirmDialog = true },
                            onOpenSettings = { showSettingsScreen = true }
                        )

                        // Ongoing Call Return Banner
                        val ongoing = activeCall
                        if (ongoing != null) {
                            SculptedClayCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .testTag("ongoing_call_return_banner"),
                                cornerRadius = 20.dp,
                                containerColor = palette.emeraldSoft,
                                borderColor = palette.emerald.copy(alpha = 0.45f),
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
                                            tint = palette.emeraldDark,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "${ongoing.callerName} • ${formatDurationSeconds(ongoing.elapsedSec)}",
                                            fontFamily = PlusJakartaSansFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp,
                                            color = palette.emeraldDark
                                        )
                                    }
                                    ClayBadgePill(
                                        text = "Return",
                                        backgroundColor = palette.emerald,
                                        textColor = palette.onAccent
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            if (globalSearchQuery.isNotBlank() && currentTab != JarvisBottomTab.RECORDINGS) {
                                GlobalSearchResultsList(
                                    query = globalSearchQuery,
                                    contacts = contacts,
                                    onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
                                    onOpenContactDetail = { contact -> selectedProfileContact = contact }
                                )
                            } else {
                                when (currentTab) {
                                    JarvisBottomTab.FAVORITES -> {
                                        FavoritesTabScreen(
                                            favorites = favorites,
                                            callLogs = callLogs,
                                            contacts = contacts,
                                            settings = settings,
                                            telephonyProfile = telephonyProfile,
                                            hasContactsPermission = hasContactsPermission,
                                            onSyncDeviceData = { handleSyncDeviceData() },
                                            onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
                                            onOpenContactDetail = { contact -> selectedProfileContact = contact },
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
                                            telephonyProfile = telephonyProfile,
                                            hasCallLogPermission = hasCallLogPermission,
                                            onSyncDeviceData = { handleSyncDeviceData() },
                                            onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
                                            onPlayRecordingId = { recId ->
                                                selectedRecordingIdForVault = recId
                                                currentTab = JarvisBottomTab.RECORDINGS
                                            },
                                            onOpenContactDetail = { contact -> selectedProfileContact = contact },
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
                                            hasContactsPermission = hasContactsPermission,
                                            onSyncDeviceData = { handleSyncDeviceData() },
                                            onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
                                            onOpenContactDetail = { contact -> selectedProfileContact = contact },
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

                    // 3D Warm Cotton Dialpad FAB
                    if (!showT9Dialpad && currentTab != JarvisBottomTab.RECORDINGS) {
                        CeramicCircleActionButton(
                            icon = Icons.Rounded.Dialpad,
                            contentDescription = "Open T9 Smart Dialpad",
                            size = 62.dp,
                            containerColor = palette.terracotta,
                            contentColor = palette.onAccent,
                            borderColor = palette.terracottaDark,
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
                            telephonyProfile = telephonyProfile,
                            defaultSimPref = settings.defaultSimPreference,
                            onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
                            onClose = { showT9Dialpad = false }
                        )
                    }
                }
            }
        }
    }

    // Clear Call History Confirmation Dialog
    if (showClearHistoryConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirmDialog = false },
            containerColor = palette.surface,
            title = {
                Text(
                    text = "Clear call history?",
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            },
            text = {
                Text(
                    text = "This deletes all call history entries from your Recents tab. Saved audio recordings in your Vault are kept.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 13.5.sp,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TactileClayPillButton(
                    text = "Clear History",
                    icon = Icons.Rounded.DeleteOutline,
                    containerColor = palette.terracotta,
                    contentColor = palette.onAccent,
                    onClick = {
                        showClearHistoryConfirmDialog = false
                        scope.launch { repo.clearAllCallHistory() }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirmDialog = false }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }

    // Contact Detail Profile Bottom Sheet
    val activeProfile = selectedProfileContact
    if (activeProfile != null) {
        val latestContact = contacts.find { it.id == activeProfile.id && activeProfile.id > 0L } ?: activeProfile
        val isContactBlocked = blockedNumbers.any { blocked ->
            com.rupam.jarvis.phone.data.PhoneNumberMatcher.areSameNumber(latestContact.phoneNumber, blocked.rawNumber) ||
                com.rupam.jarvis.phone.data.PhoneNumberMatcher.areSameNumber(latestContact.normalizedNumber, blocked.normalizedNumber)
        }
        ContactDetailProfileSheet(
            contact = latestContact,
            callHistory = callLogs,
            isBlocked = isContactBlocked,
            telephonyProfile = telephonyProfile,
            onDismiss = { selectedProfileContact = null },
            onPlaceCall = { number, sim -> handlePlaceCall(number, sim) },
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
            telephonyProfile = telephonyProfile,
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

    // System Roles & Permissions Setup Sheet
    if (showSetupRoleSheet) {
        val setupSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                showSetupRoleSheet = false
                roleSheetNotice = null
            },
            sheetState = setupSheetState,
            containerColor = palette.canvas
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
                    color = palette.textPrimary
                )
                Text(
                    text = roleSheetNotice
                        ?: "Enable system roles so JARVIS Phone handles incoming and outgoing calls, Caller ID screening, and call recording reliably.",
                    fontFamily = PlusJakartaSansFamily,
                    fontSize = 13.sp,
                    color = if (roleSheetNotice != null) palette.terracottaDark else palette.textSecondary
                )
                TactileClayPillButton(
                    text = if (isDefaultDialer) "Default Phone App (Active)" else "Set as Default Phone App",
                    containerColor = if (isDefaultDialer) palette.emeraldSoft else palette.terracotta,
                    contentColor = if (isDefaultDialer) palette.emeraldDark else palette.onAccent,
                    onClick = { requestDefaultDialerRole() },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "sheet_set_default_dialer_button"
                )
                TactileClayPillButton(
                    text = if (isCallScreeningHeld) "Caller ID & Spam (Active)" else "Enable Call Screening Role",
                    containerColor = if (isCallScreeningHeld) palette.emeraldSoft else palette.surface,
                    contentColor = if (isCallScreeningHeld) palette.emeraldDark else palette.textPrimary,
                    onClick = { requestCallScreeningRole() },
                    modifier = Modifier.fillMaxWidth()
                )
                TactileClayPillButton(
                    text = "Grant Contacts, Call Log & Audio Permissions",
                    containerColor = palette.surface,
                    contentColor = palette.textPrimary,
                    onClick = { requestRuntimePermissions() },
                    modifier = Modifier.fillMaxWidth()
                )
                TactileClayPillButton(
                    text = if (isBatteryUnrestricted) {
                        "Battery Optimization (Unrestricted)"
                    } else {
                        "Allow Unrestricted Battery (${telephonyProfile.manufacturerLabel})"
                    },
                    containerColor = if (isBatteryUnrestricted) palette.emeraldSoft else palette.recessed,
                    contentColor = if (isBatteryUnrestricted) palette.emeraldDark else palette.textPrimary,
                    onClick = { requestUnrestrictedBattery() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * Clean Material 3 Google Phone Search Bar with subtle bridge status dot,
 * Default Dialer prompt icon when needed, Settings shortcut, and 3-dot overflow menu.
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
    val palette = JarvisTheme.colors
    var showOverflowMenu by remember { mutableStateOf(false) }

    SculptedClayCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("unified_dialer_search_bar"),
        cornerRadius = 28.dp,
        containerColor = palette.surface,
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
                tint = palette.textSecondary,
                modifier = Modifier.size(20.dp)
            )

            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(palette.terracotta),
                textStyle = TextStyle(
                    fontFamily = PlusJakartaSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.5.sp,
                    color = palette.textPrimary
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
                            color = palette.textMuted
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
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                // Subtle Bridge Connection Indicator Dot
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isBridgeConnected) palette.teal else palette.textMuted.copy(alpha = 0.55f))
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
                            tint = palette.amberDark,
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
                        tint = palette.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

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
                            tint = palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = palette.surface
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Call history",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = "Call history",
                                    tint = palette.textSecondary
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
                                    color = palette.terracottaDark
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Clear call history",
                                    tint = palette.terracottaDark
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
                                    text = "JARVIS Voice Bridge",
                                    fontFamily = PlusJakartaSansFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.tealDark
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Hub,
                                    contentDescription = "JARVIS Voice Bridge",
                                    tint = palette.teal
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
                                    color = palette.textPrimary
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    tint = palette.textSecondary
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
    val palette = JarvisTheme.colors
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
                color = palette.textMuted,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
            )
        }
        items(results, key = { it.id }) { contact ->
            SculptedClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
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
                                color = palette.textPrimary
                            )
                            Text(
                                text = contact.phoneNumber,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                    CeramicCircleActionButton(
                        icon = Icons.Rounded.Call,
                        contentDescription = "Call ${contact.name}",
                        size = 42.dp,
                        containerColor = palette.emeraldSoft,
                        contentColor = palette.emeraldDark,
                        onClick = { onPlaceCall(contact.phoneNumber, 1) }
                    )
                }
            }
        }
    }
}

/**
 * Clean Flat Material 3 Bottom Navigation Bar with Warm Terracotta active pill
 * and edge-to-edge navigation bar safe insets.
 */
@Composable
private fun FlatMaterialBottomNavDock(
    currentTab: JarvisBottomTab,
    onSelectTab: (JarvisBottomTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = JarvisTheme.colors

    SculptedClayCard(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        cornerRadius = 28.dp,
        containerColor = palette.surface,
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
                            .background(if (selected) palette.terracottaSoft else palette.canvas.copy(alpha = 0f))
                            .padding(horizontal = 18.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            tint = if (selected) palette.terracotta else palette.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = tab.title,
                        fontFamily = PlusJakartaSansFamily,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp,
                        color = if (selected) palette.terracottaDark else palette.textSecondary,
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
