package com.kero.passingby.ui.journey

import com.kero.passingby.feature.journey.R
import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.kero.passingby.journey.SessionPhase
import com.kero.passingby.experience.JourneyMode
import com.kero.passingby.locale.AppLanguage
import com.kero.passingby.telemetry.Telemetry
import com.kero.passingby.ui.debug.DevPanel
import com.kero.passingby.ui.theme.PbType
import com.kero.passingby.ui.theme.Pb
import kotlinx.coroutines.delay
import kotlin.math.abs

/** 화면 크기별 레이아웃(명세 5.3). 화면 방향이 아니라 창 크기로 정한다. */
enum class FormFactor { PORTRAIT, LANDSCAPE, EXPANDED, TABLETOP }

/**
 * 여행 화면. 앱의 유일한 화면이다. 출발·여행·도착·휴식을 화면 전환 없이 열차 상태로 보여 준다(명세 5.0).
 *
 * - 정차 중(DOCKED·ARRIVED·RESTING): 벽 패널이 올라와 창 일부를 가리고, 그 위에 카드를 놓는다.
 * - 주행 중(RUNNING·PAUSED): 지역을 지날 때 작은 안내가 잠깐 뜬다. 화면을 누르면 조작 오버레이가 나타났다가 4초 뒤 사라진다.
 * - 반접기(테이블탑): 위쪽 반은 창, 아래쪽 반은 늘 보이는 정보판.
 */
@Composable
fun JourneyScreen(
    vm: JourneyViewModel,
    onNotificationPermissionGranted: () -> Unit = {},
    notificationsEnabled: Boolean = true,
    onNotificationSettings: () -> Unit = {},
    onArrivalCardReady: (suspend () -> Unit)? = null,
    appUpdate: AppUpdateUiState? = null,
    onAppUpdate: () -> Unit = {},
    onAppUpdateLater: () -> Unit = {},
    onPurchaseInteraction: () -> Unit = {},
    purchaseScreenVisible: Boolean = false,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val activity = LocalActivity.current
    val context = LocalContext.current
    val res = LocalResources.current
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(vm.cap60) {
        activity?.let { applyRefreshCap(it, vm.cap60) }
    }

    // 절전 모드(설정 또는 기기 절전)에서는 1초에 30번만 장면을 갱신·그린다(명세 11장).
    val systemSaver = rememberSystemPowerSave()
    val saving by rememberUpdatedState(vm.powerSave || systemSaver)

    // 매 프레임 값이 바뀌는 상태. 그리기 단계에서만 읽으므로 재구성은 일어나지 않는다.
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) {
                    last = now
                    frameTick = now
                } else if (!saving || now - last >= SAVER_FRAME_NANOS) {
                    vm.onFrame(now - last, view.display?.refreshRate ?: 60f)
                    last = now
                    frameTick = now
                }
            }
        }
    }

    // 첫 출발 때 한 번만 알림 권한을 묻는다(Android 13 이상). 거절해도 여행은 그대로 출발한다.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Telemetry.event("notification_permission", "granted" to granted)
        if (granted) onNotificationPermissionGranted()
    }
    val depart = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !vm.notificationAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            vm.markNotificationAsked()
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.depart()
    }
    val enableNotifications = {
        when (notificationRecoveryAction(
            Build.VERSION.SDK_INT,
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            vm.notificationAsked,
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true,
        )) {
            NotificationRecoveryAction.REQUEST_PERMISSION -> {
                vm.markNotificationAsked()
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            NotificationRecoveryAction.OPEN_SETTINGS -> onNotificationSettings()
        }
    }

    val fold = rememberFold(activity)
    val hingeY = fold.tabletopY
    val screenReader = rememberTouchExploration()
    val phase = vm.phase
    val moving = phase == SessionPhase.RUNNING || phase == SessionPhase.PAUSED

    var overlay by remember { mutableStateOf(false) }
    var interactions by remember { mutableIntStateOf(0) }
    var devPanel by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    var backArmed by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    // 언어를 바꾸면 화면을 다시 만든다. 그때 설정 시트가 닫히지 않게 저장해 둔다.
    var sheet by rememberSaveable { mutableStateOf(SheetKind.NONE) }
    var recommendedCourseId by rememberSaveable { mutableStateOf<String?>(null) }
    val recommendedCourse = recommendedCourseId?.let(vm::findCourse)?.takeIf {
        phase == SessionPhase.ARRIVED && vm.canPreview(it)
    }
    val previewPurchase = vm.previewPurchaseCourse
    val previewEndSource = vm.previewPurchaseEntry?.let { "${it.surface}_end" } ?: "preview_end"
    val reminderId = vm.activeReminder
    val bundlePrice = vm.bundlePrice
    val showBundle = { sheet = SheetKind.BUNDLE }
    LaunchedEffect(sheet, vm.unlocked) {
        if (sheet == SheetKind.BUNDLE && vm.bundledCourses.any(vm::owns)) {
            sheet = if (previewPurchase != null) SheetKind.RECOMMENDATION else SheetKind.NONE
        }
    }
    val arrivalPostcard = if (phase == SessionPhase.ARRIVED) vm.course.arrivalPostcard(vm.direction) else null
    val dismissSheet = {
        val returnToList = sheet == SheetKind.RECOMMENDATION && vm.previewPurchaseEntry == PreviewEntry.LIST
        if (sheet == SheetKind.REMINDER) vm.dismissReminder()
        if (sheet == SheetKind.RECOMMENDATION) vm.dismissPreviewPurchase()
        sheet = when {
            sheet == SheetKind.BUNDLE && previewPurchase != null -> SheetKind.RECOMMENDATION
            returnToList -> SheetKind.COURSES
            else -> SheetKind.NONE
        }
    }
    LaunchedEffect(sheet, reminderId, vm.reminderUnavailable) {
        if (sheet == SheetKind.REMINDER && (reminderId == null || vm.reminderUnavailable)) dismissSheet()
    }
    LaunchedEffect(phase) {
        if (phase != SessionPhase.ARRIVED) recommendedCourseId = null
        if (phase != SessionPhase.ARRIVED && phase != SessionPhase.DOCKED) vm.dismissPreviewPurchase()
    }
    LaunchedEffect(previewPurchase) {
        if (previewPurchase != null && sheet != SheetKind.BUNDLE) sheet = SheetKind.RECOMMENDATION
        else if (sheet == SheetKind.RECOMMENDATION) sheet = SheetKind.NONE
    }
    LaunchedEffect(sheet, arrivalPostcard) {
        if (sheet == SheetKind.POSTCARD && arrivalPostcard == null) sheet = SheetKind.NONE
    }
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    var notice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(vm.messageTick) {
        val m = vm.message ?: return@LaunchedEffect
        notice = m
        delay(MESSAGE_MS)
        notice = null
    }

    LaunchedEffect(overlay, interactions, phase) {
        if (overlay && phase == SessionPhase.RUNNING) {
            delay(OVERLAY_HIDE_MS)
            overlay = false
        }
    }
    LaunchedEffect(phase) {
        overlay = phase == SessionPhase.PAUSED
        if (phase == SessionPhase.RUNNING && !vm.hintShown) {
            vm.markHintShown()
            hint = true
            delay(HINT_MS)
            hint = false
        }
    }
    LaunchedEffect(devPanel, interactions) {
        if (devPanel) {
            delay(DEV_HIDE_MS)
            devPanel = false
        }
    }
    // 뒤로가기: 첫 번째는 오버레이와 안내, 두 번째에 여행을 끝낸다(명세 5.5).
    BackHandler(enabled = moving) {
        if (backArmed) {
            backArmed = false
            vm.endTrip()
        } else {
            backArmed = true
            overlay = true
            interactions++
        }
    }
    BackHandler(enabled = sheet != SheetKind.NONE, onBack = dismissSheet)
    LaunchedEffect(backArmed) {
        if (backArmed) {
            delay(BACK_ARM_MS)
            backArmed = false
        }
    }
    // 여행 중간에 끝내면 장면이 출발역으로 순간 이동한다. 검은 화면에서 밝아지며 그 순간을 가린다.
    val cut = remember { Animatable(0f) }
    LaunchedEffect(vm.cutTick) {
        if (vm.cutTick > 0) {
            cut.snapTo(1f)
            cut.animateTo(0f, tween(700))
        }
    }

    vm.activeCoursePreview?.let { preview ->
        val course = preview.program.course
        val price = vm.priceOf(course)
        val pending = vm.paymentPending(course)
        val owned = vm.owns(course)
        val previewSource = preview.entry.surface
        ObserveOffer(vm, course.productId.takeIf { !owned && !pending && purchaseScreenVisible }, price, previewSource)
        Box(Modifier.fillMaxSize()) {
            CoursePreviewScreen(preview, { frameTick }, onExit = { vm.endCoursePreview() }) {
                if (owned) {
                    PrimaryButton(stringResource(R.string.course_preview_choose), {
                        vm.endCoursePreview()
                        if (preview.entry == PreviewEntry.REMINDER) vm.dismissReminder()
                        vm.getOff()
                        vm.selectCourse(course)
                        sheet = SheetKind.NONE
                    }, Modifier.fillMaxWidth())
                } else {
                    CoursePurchaseAction(price, vm.checkoutPriceStatus(course), onBuy = {
                        if (activity != null && vm.activeCoursePreview === preview) {
                            onPurchaseInteraction()
                            vm.buy(activity, course, price, previewSource)
                        }
                    }, pending = pending, onScrim = true)
                }
            }
            notice?.let { Notice(stringResource(it), Modifier.align(Alignment.Center)) }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val form = when {
            hingeY != null -> FormFactor.TABLETOP
            maxWidth < 600.dp -> FormFactor.PORTRAIT
            maxHeight < 480.dp -> FormFactor.LANDSCAPE
            else -> FormFactor.EXPANDED
        }
        val compactPurchasePreview = form == FormFactor.TABLETOP || maxHeight < 560.dp
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val insets = WindowInsets.safeDrawing
        val testMode = vm.journeyMode != JourneyMode.TRAIN
        var testBadgeHeight by remember { mutableIntStateOf(0) }
        val testHeaderPadding = if (testMode) with(density) { testBadgeHeight.toDp() } + 8.dp else 0.dp
        var cardSize by remember { mutableStateOf(IntSize.Zero) }
        val gap = with(density) { CARD_MARGIN.toPx() }
        val seatTarget = when {
            form == FormFactor.TABLETOP -> constraints.maxHeight - (hingeY ?: 0f)
            moving -> 0f
            form == FormFactor.LANDSCAPE -> cardSize.width + insets.getRight(density, layoutDirection) + gap * 2
            else -> cardSize.height + insets.getBottom(density) + gap * 2
        }
        val seatEdge = animateFloatAsState(seatTarget, tween(SEAT_MS, easing = FastOutSlowInEasing), label = "seat")
        val fromEnd = form == FormFactor.LANDSCAPE
        val onTap by rememberUpdatedState {
            interactions++
            if (moving && form != FormFactor.TABLETOP) overlay = !overlay
        }

        Spacer(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTap() },
                        onLongPress = {
                            if (vm.options.developerTools) {
                                devPanel = !devPanel
                                interactions++
                            }
                        },
                    )
                }
                .drawBehind {
                    val tick = frameTick
                    if (tick >= 0L) {
                        vm.scene.setViewport(fromEnd, seatEdge.value)
                        drawIntoCanvas { vm.renderer.render(it.nativeCanvas, size.width.toInt(), size.height.toInt()) }
                    }
                },
        )

        // 반접기에서는 아래쪽 반 화면의 가운데, 그 밖에는 화면 아래에 둔다.
        val lowerHalf = if (form == FormFactor.TABLETOP) {
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(with(density) { (constraints.maxHeight - (hingeY ?: 0f)).toDp() })
                // 앞의 fillMaxWidth·height가 고정 크기를 강제하므로, 안쪽이 최대 폭 제한을 지키도록 풀어 준다.
                .wrapContentSize(Alignment.Center)
        } else {
            Modifier.align(Alignment.BottomCenter)
        }
        // 세로로 접히는 선이 화면 가운데를 지나면 카드를 오른쪽 반에 둬서 버튼이 선 위에 걸치지 않게 한다(명세 5.3).
        val creaseX = fold.verticalX
        val endHalf = if (form == FormFactor.EXPANDED && creaseX != null) {
            with(density) { (constraints.maxWidth - creaseX).toDp() } - CARD_MARGIN * 2
        } else {
            null
        }

        // ── 정차 카드 ──
        val cardModifier = when {
            form == FormFactor.LANDSCAPE -> Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(insets)
                .padding(CARD_MARGIN)
                .width(300.dp)
            endHalf != null -> Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(insets)
                .padding(CARD_MARGIN)
                .width(minOf(420.dp, endHalf))
            else -> lowerHalf
                .windowInsetsPadding(insets)
                .padding(CARD_MARGIN)
                .widthIn(max = if (form == FormFactor.PORTRAIT) 480.dp else 420.dp)
                .fillMaxWidth()
        }
        val cardVisibility = remember { MutableTransitionState(!moving) }
        cardVisibility.targetState = !moving
        val arrivalReady = phase == SessionPhase.ARRIVED && cardVisibility.currentState && cardVisibility.isIdle &&
            sheet == SheetKind.NONE && previewPurchase == null
        val reminder = vm.readyReminder?.takeIf {
            purchaseScreenVisible && sheet == SheetKind.NONE && previewPurchase == null &&
                (arrivalReady || phase == SessionPhase.DOCKED) && notice == null && !confirmEnd && !devPanel
        }
        LaunchedEffect(reminder) {
            if (reminder != null && vm.presentReminder(reminder)) {
                onPurchaseInteraction()
                sheet = SheetKind.REMINDER
            }
        }
        LaunchedEffect(arrivalReady, purchaseScreenVisible, reminder) {
            if (arrivalReady && purchaseScreenVisible && reminder == null && recommendedCourseId == null) {
                vm.recommendCourseAfterArrival()?.let { course ->
                    recommendedCourseId = course.id
                    Telemetry.event("course_recommendation_view", "course" to course.id)
                }
            }
        }
        val paidOffer = when {
            !purchaseScreenVisible -> null
            sheet == SheetKind.RECOMMENDATION -> previewPurchase
            phase == SessionPhase.DOCKED && cardVisibility.currentState && sheet == SheetKind.NONE -> vm.course
            else -> null
        }?.takeIf { !vm.owns(it) && !vm.paymentPending(it) && it.productId != null }
        if (sheet == SheetKind.REMINDER) {
            ObserveOffer(vm, reminderId.takeIf { purchaseScreenVisible }, vm.prices[reminderId], REMINDER_SURFACE)
        } else if (sheet == SheetKind.BUNDLE) {
            ObserveOffer(vm, CourseBundle.ID.takeIf { purchaseScreenVisible && vm.canOfferBundle }, bundlePrice, "bundle")
        } else {
            ObserveOffer(vm, paidOffer?.productId, paidOffer?.let(vm::priceOf),
                if (sheet == SheetKind.RECOMMENDATION) previewEndSource else "ticket")
        }
        if (arrivalReady && reminder == null && onArrivalCardReady != null) {
            LaunchedEffect(onArrivalCardReady) { onArrivalCardReady() }
        }
        AnimatedVisibility(
            visibleState = cardVisibility,
            enter = fadeIn(tween(400, delayMillis = 250)),
            exit = fadeOut(tween(200)),
            modifier = cardModifier.onSizeChanged { cardSize = it },
        ) {
            val paper = Color(vm.paper)
            val terminus = stringResource(vm.stations.last().name)
            when (phase) {
                SessionPhase.ARRIVED -> ArrivalCard(
                    terminus, vm.tripMinutes, vm.today, paper, vm::rest,
                    onGetOff = vm::getOff,
                    onShare = { shareApp(context, "arrival") },
                    onViewPostcard = if (arrivalPostcard != null) ({ sheet = SheetKind.POSTCARD }) else null,
                    previewRegion = recommendedCourse?.let { stringResource(it.region) },
                    onPreviewCourse = recommendedCourse?.let { course -> { vm.startCoursePreview(course, PreviewEntry.ARRIVAL) } },
                )
                SessionPhase.RESTING -> RestCard(
                    terminus, vm.course.title(res, -vm.direction), vm.minutes, vm.restLeftSec, paper, depart, vm::getOff,
                )
                else -> {
                    val ticket = vm.course
                    val ticketPrice = vm.priceOf(ticket)
                    val featured = vm.firstTripPreview
                    val sample = featured ?: ticket.takeIf(vm::canPreview)
                    val entry = if (featured != null) PreviewEntry.FIRST_TRIP else PreviewEntry.TICKET
                    val visibleSample = sample?.takeIf {
                        purchaseScreenVisible && phase == SessionPhase.DOCKED && sheet == SheetKind.NONE &&
                            reminder == null && previewPurchase == null
                    }
                    LaunchedEffect(visibleSample?.id) {
                        if (visibleSample != null) Telemetry.event("course_preview_offer", "course" to visibleSample.id,
                            "product" to visibleSample.productId.orEmpty(), "offer_surface" to entry.surface)
                    }
                    TicketCard(
                        ticket, vm.direction, vm.minutes, vm.today, vm.restDone,
                        owned = vm.owns(ticket), price = ticketPrice,
                        pending = vm.paymentPending(ticket),
                        bundlePrice = bundlePrice.takeIf { ticket.productId in CourseBundle.members }, onBundle = showBundle,
                        priceStatus = vm.checkoutPriceStatus(vm.course),
                        paper = paper, panel = Color(vm.panel),
                        onMinutes = vm::selectMinutes, onDepart = depart,
                        onBuy = {
                            if (activity != null) {
                                onPurchaseInteraction()
                                vm.buy(activity, ticket, ticketPrice, "ticket")
                            }
                        },
                        onCourses = { sheet = SheetKind.COURSES },
                        onSettings = { sheet = SheetKind.SETTINGS },
                        onJournal = { sheet = SheetKind.JOURNAL },
                        notificationsEnabled = notificationsEnabled,
                        onEnableNotifications = enableNotifications,
                        compactPurchasePreview = compactPurchasePreview,
                        sample = sample,
                        onPreview = { vm.startCoursePreview(it, entry) },
                    )
                }
            }
        }

        if (appUpdate?.showPrompt == true && phase == SessionPhase.DOCKED &&
            sheet == SheetKind.NONE && notice == null && vm.owns(vm.course)) {
            AppUpdatePrompt(
                appUpdate.stage,
                onUpdate = onAppUpdate,
                onLater = onAppUpdateLater,
                modifier = Modifier
                    .align(if (form == FormFactor.LANDSCAPE) Alignment.TopStart else Alignment.TopCenter)
                    .windowInsetsPadding(insets)
                    .padding(horizontal = CARD_MARGIN, vertical = CARD_MARGIN)
                    .padding(top = testHeaderPadding),
            )
        }

        // ── 주행 중 ──
        val paused = phase == SessionPhase.PAUSED
        val togglePause = {
            interactions++
            if (paused) vm.resume() else vm.pause()
        }
        val ride = RideInfo(
            vm.stations.map { stringResource(it.name) }, vm.stationMarks, vm.progress, vm.remainingSec,
            vm.stoppedAt, vm.nextStop, vm.nextStopSec, paused, vm.soundOn,
            stopsEnRoute = vm.course.stopsEnRoute,
            flyby = vm.course.flyby,
            locationText = if (paused) null else routeCaptionText(vm.routeCaption),
        )
        val toggleSound = {
            interactions++
            vm.toggleSound()
        }
        if (form == FormFactor.TABLETOP) {
            var dim by remember { mutableStateOf(false) }
            LaunchedEffect(interactions, phase) {
                dim = false
                delay(TABLETOP_DIM_MS)
                dim = true
            }
            val alpha by animateFloatAsState(if (dim) .4f else 1f, tween(800), label = "dim")
            AnimatedVisibility(
                visible = moving,
                enter = fadeIn(tween(400)),
                exit = fadeOut(tween(200)),
                modifier = lowerHalf
                    .windowInsetsPadding(insets)
                    .padding(CARD_MARGIN)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .graphicsLayer { this.alpha = alpha },
            ) {
                TabletopPanel(ride, togglePause, toggleSound, onClose = { confirmEnd = true })
            }
        } else {
            AnimatedVisibility(
                visible = moving && (overlay || screenReader || vm.overlayAlways),
                enter = fadeIn(tween(300)),
                exit = fadeOut(tween(300)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(insets)
                        .padding(CARD_MARGIN),
                ) {
                    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = testHeaderPadding)) {
                        Capsule(vm.course.title(res, vm.direction))
                        Spacer(Modifier.weight(1f))
                        CloseButton({
                            interactions++
                            confirmEnd = true
                        })
                    }
                    if (form == FormFactor.PORTRAIT) {
                        StackedPanel(
                            ride, togglePause, toggleSound,
                            Modifier.align(Alignment.BottomCenter).widthIn(max = 480.dp).fillMaxWidth(),
                        )
                    } else {
                        RowPanel(
                            ride, togglePause, toggleSound,
                            Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (moving && !notificationsEnabled &&
            (overlay || vm.overlayAlways || screenReader || form == FormFactor.TABLETOP)) {
            NotificationPermissionPrompt(
                onEnable = { interactions++; enableNotifications() },
                color = Pb.OnScrim, detailColor = Pb.OnScrimSoft,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(insets)
                    .padding(horizontal = CARD_MARGIN)
                    .padding(top = CARD_MARGIN + 64.dp + testHeaderPadding)
                    .widthIn(max = 480.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Pb.Scrim)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        // ── 실제 노선 위 현재 지역. 조작 UI·창턱 안내와 겹치지 않는 작은 안내. ──
        RoutePassingNotice(
            caption = vm.routeCaption,
            enabled = phase == SessionPhase.RUNNING && form != FormFactor.TABLETOP &&
                !(overlay || vm.overlayAlways || screenReader || devPanel || hint || backArmed) &&
                sheet == SheetKind.NONE && notice == null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(insets)
                .padding(horizontal = 24.dp)
                .padding(bottom = if (vm.ledgeInfo) 36.dp else 12.dp),
        )

        // ── 창턱 안내: 창 아래 벽에 다음 역까지 남은 분(명세 6장) ──
        if (vm.ledgeInfo && moving && form != FormFactor.TABLETOP && !(overlay || vm.overlayAlways || screenReader)) {
            val next = stringResource(vm.stations[vm.nextStop].name)
            val mins = (vm.nextStopSec + 59) / 60
            BasicText(
                when {
                    vm.stoppedAt >= 0 -> stringResource(R.string.stopped_at, stringResource(vm.stations[vm.stoppedAt].name))
                    vm.nextStop == vm.stations.size - 1 -> stringResource(R.string.minutes_to_final, next, mins)
                    else -> stringResource(R.string.minutes_to, next, mins)
                },
                style = PbType.body.copy(color = Color(0x99E9E1D6)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(insets)
                    .padding(bottom = 6.dp),
            )
        }

        // 테스트 표시는 조작 UI의 자동 숨김과 무관하게 모든 여행 상태에서 유지한다.
        if (testMode) {
            BasicText(
                stringResource(R.string.preview_test_badge), style = PbType.kicker.copy(color = Pb.Ink),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(insets)
                    .padding(CARD_MARGIN)
                    .onSizeChanged { testBadgeHeight = it.height }
                    .clip(RoundedCornerShape(8.dp))
                    .background(Pb.Paper)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("test-mode-badge"),
            )
        }

        // ── 안내 ──
        val message = when {
            backArmed -> R.string.back_again_to_end
            notice != null -> notice
            hint && form != FormFactor.TABLETOP -> R.string.tap_for_menu
            else -> null
        }
        val purchaseSheet = sheet == SheetKind.RECOMMENDATION || sheet == SheetKind.BUNDLE || sheet == SheetKind.REMINDER
        if (message != null && !purchaseSheet) Notice(stringResource(message), Modifier.align(Alignment.Center))

        // ── 개발용 ──
        if (vm.options.developerTools && vm.showHud && vm.hud.isNotEmpty()) {
            BasicText(
                vm.hud,
                style = TextStyle(color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp),
                modifier = Modifier
                    .windowInsetsPadding(insets)
                    .padding(12.dp)
                    .background(Color(0x99000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (vm.options.developerTools && devPanel) {
            DevPanel(vm, onInteract = { interactions++ }, modifier = Modifier.align(Alignment.TopCenter))
        }

        // ── 시트 ── (올라오고 내려가는 움직임은 BottomSheet가 맡는다)
        AnimatedVisibility(
            visible = sheet != SheetKind.NONE,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            modifier = Modifier.fillMaxSize(),
        ) {
            val shown = remember { mutableStateOf(sheet) }
            val licenses = remember {
                fun read(name: String) = runCatching {
                    context.assets.open("licenses/$name").bufferedReader().use { it.readText() }
                }.getOrDefault("")
                listOf(
                    "Pretendard — SIL Open Font License 1.1" to read("pretendard.txt"),
                    "Gowun Batang(고운바탕) — SIL Open Font License 1.1" to read("gowun-batang.txt"),
                )
            }
            if (sheet != SheetKind.NONE) shown.value = sheet
            // 시트 종류가 바뀌면 스크롤 위치를 처음부터 다시 잡는다.
            key(shown.value) {
            BottomSheet(Color(vm.paper), maxHeight * .88f, onDismiss = dismissSheet) {
                when (shown.value) {
                    SheetKind.REMINDER -> if (reminderId == CourseBundle.ID) {
                        BundleSheetContent(
                            vm.bundledCourses, bundlePrice, vm.bundlePriceStatus, vm.canOfferBundle, vm.bundlePending,
                            onBuy = {
                                if (activity != null) vm.buyBundle(activity, bundlePrice, REMINDER_SURFACE)
                            }, onDismiss = dismissSheet, reminder = true)
                    } else reminderId?.let(vm::reminderCourse)?.let { course ->
                        val price = vm.priceOf(course)
                        PriceReminderSheetContent(
                            course, price, vm.checkoutPriceStatus(course), vm.paymentPending(course),
                            onBuy = {
                                if (activity != null) vm.buy(activity, course, price, REMINDER_SURFACE)
                            },
                            onPreview = { vm.startCoursePreview(course, PreviewEntry.REMINDER) },
                            onDismiss = dismissSheet,
                        )
                    }
                    SheetKind.BUNDLE -> BundleSheetContent(
                        vm.bundledCourses, bundlePrice, vm.bundlePriceStatus, vm.canOfferBundle, vm.bundlePending,
                        onBuy = {
                            if (activity != null) {
                                onPurchaseInteraction()
                                vm.buyBundle(activity, bundlePrice)
                            }
                        }, onDismiss = dismissSheet)
                    SheetKind.COURSES -> CourseSheetContent(vm.courses, vm.course, vm::owns, vm::priceOf,
                        bundlePrice.takeIf { vm.courses.containsAll(vm.bundledCourses) }, showBundle,
                        canPreview = vm::canPreview,
                        onPreview = { vm.startCoursePreview(it, PreviewEntry.LIST) }) {
                        vm.selectCourse(it)
                        sheet = SheetKind.NONE
                    }
                    SheetKind.RECOMMENDATION -> previewPurchase?.let { course ->
                        val price = vm.priceOf(course)
                        CoursePreviewPurchaseSheetContent(
                            course, vm.owns(course), price, vm.checkoutPriceStatus(course),
                            vm.paymentPending(course), bundlePrice, showBundle,
                            onBuy = {
                                if (activity != null) {
                                    onPurchaseInteraction()
                                    vm.buy(activity, course, price, previewEndSource)
                                }
                            },
                            onChoose = {
                                if (vm.owns(course)) {
                                    vm.getOff()
                                    vm.selectCourse(course)
                                    vm.dismissPreviewPurchase()
                                    sheet = SheetKind.NONE
                                }
                            },
                            onDismiss = dismissSheet,
                        )
                    }
                    SheetKind.POSTCARD -> arrivalPostcard?.let { postcard ->
                        DestinationPostcard(postcard, onDismiss = { sheet = SheetKind.NONE })
                    }
                    SheetKind.JOURNAL -> JournalSheetContent(vm.journalCourses, vm.today, vm.lifetime, vm.visited, vm::completions, vm::owns)
                    SheetKind.LICENSES -> LicenseSheetContent(licenses)
                    SheetKind.MODES -> ModeSheetContent(vm.availableModes, vm.journeyMode, vm.phase == SessionPhase.DOCKED) {
                        if (vm.selectJourneyMode(it)) sheet = SheetKind.NONE
                    }
                    else -> SettingsSheetContent(
                        vm.fixedTime, vm.soundOn, vm.soundLevel, vm.ledgeInfo, vm.overlayAlways, vm.powerSave, language,
                        vm.telemetryOn,
                        vm.devUnlockAll, vm.restoringPurchases,
                        developerTools = vm.options.developerTools,
                        season = vm.season, seasonChoice = vm.seasonChoice, onSeason = vm::selectSeasonChoice,
                        supportsSeasons = vm.course.supportsSeasons,
                        supportsTimeOfDay = vm.course.supportsTimeOfDay,
                        flyby = vm.course.flyby,
                        modeMenu = vm.showModeMenu,
                        onModes = { sheet = SheetKind.MODES },
                        onTime = vm::selectTime,
                        onSound = { vm.toggleSound() }, onSoundLevel = vm::selectSoundLevel,
                        onLedge = vm::setLedge, onOverlay = vm::setOverlay, onPower = vm::setPower,
                        onLanguage = { l ->
                            if (l != language) {
                                language = l
                                Telemetry.property("app_language", l.name.lowercase())
                                activity?.let { AppLanguage.set(it, l) }
                            }
                        },
                        onTelemetry = vm::setTelemetry,
                        notificationsEnabled = notificationsEnabled,
                        onNotifications = enableNotifications,
                        appUpdateStage = appUpdate?.stage,
                        onAppUpdate = onAppUpdate,
                        onRestore = vm::restorePurchases, onDevUnlock = vm::toggleDevUnlock,
                        onShare = { shareApp(context, "settings") },
                        onPlayStore = { openPlayStore(context, uriHandler) },
                        onLicenses = { sheet = SheetKind.LICENSES },
                        onPrivacy = { openPolicy(uriHandler, "privacy", language.documentTag(res.configuration.locales)) },
                        onTerms = { openPolicy(uriHandler, "terms", language.documentTag(res.configuration.locales)) },
                    )
                }
            }
            }
        }

        if (purchaseSheet && message != null) {
            Notice(stringResource(message), Modifier.align(Alignment.Center))
        }
        if (cut.value > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = cut.value }
                    .background(Color.Black),
            )
        }
    }

    if (confirmEnd) {
        Dialog(onDismissRequest = { confirmEnd = false }) {
            EndTripDialog(
                stringResource(vm.stations.first().name), Color(vm.paper),
                rail = vm.course.stopsEnRoute,
                onKeep = { confirmEnd = false },
                onEnd = {
                    confirmEnd = false
                    vm.endTrip()
                },
            )
        }
    }
}

/**
 * 접히는 선 정보(px, 창 좌표).
 * @param tabletopY 반접기(가로 힌지, 반쯤 열림)면 힌지의 세로 위치.
 * @param verticalX 세로로 접히는 선이 있으면(펼침·북 모드) 그 가로 위치. 카드·버튼을 이 선 위에 두지 않는다.
 */
private class Fold(val tabletopY: Float?, val verticalX: Float?)

@Composable
private fun rememberFold(activity: Activity?): Fold {
    if (activity == null) return NO_FOLD
    val flow = remember(activity) { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }
    val info by flow.collectAsState(initial = null)
    val f = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull() ?: return NO_FOLD
    val horizontal = f.orientation == FoldingFeature.Orientation.HORIZONTAL
    return Fold(
        tabletopY = if (horizontal && f.state == FoldingFeature.State.HALF_OPENED) f.bounds.exactCenterY() else null,
        verticalX = if (!horizontal) f.bounds.exactCenterX() else null,
    )
}

private val NO_FOLD = Fold(null, null)

/** One network listener per screen. Recover the catalog even when the route picker is open. */
@Composable
private fun ObserveOffer(vm: JourneyViewModel, productId: String?, price: String?, source: String) {
    val visibleProduct by rememberUpdatedState(productId)
    val context = LocalContext.current
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    DisposableEffect(connectivity, vm) {
        if (connectivity == null) return@DisposableEffect onDispose {}
        var disposed = false
        var current = connectivity.activeNetwork
        var validated = current?.let { connectivity.getNetworkCapabilities(it) }
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        vm.onBillingNetworkChanged(current != null, visibleProduct, initial = true)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (disposed) return
                val ready = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (current == null || (ready && (!validated || current != network))) {
                    vm.onBillingNetworkChanged(true, visibleProduct)
                }
                current = network
                validated = ready
            }

            override fun onLost(network: Network) {
                if (disposed || network != current) return
                current = null
                validated = false
                vm.onBillingNetworkChanged(false, visibleProduct)
            }
        }
        connectivity.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        onDispose {
            disposed = true
            connectivity.unregisterNetworkCallback(callback)
        }
    }
    LaunchedEffect(productId, source) {
        if (productId == null) return@LaunchedEffect
        vm.checkOfferPrice(productId)
        // Play may recover without the device switching networks. Try once after the normal retry window.
        delay(16_000)
        vm.retryOfferPrice(productId)
    }
    LaunchedEffect(productId, price, source, vm.telemetryOn) {
        val shown = price != null && productId != null && vm.prices[productId] == price
        vm.trackPaidOffer(productId.takeIf { vm.telemetryOn }, shown, source)
    }
}

/** 기기 절전 모드가 켜져 있으면 true. 켜고 끌 때 방송을 받아 갱신한다. */
@Composable
private fun rememberSystemPowerSave(): Boolean {
    val context = LocalContext.current
    val pm = remember(context) { context.getSystemService(PowerManager::class.java) }
    var on by remember { mutableStateOf(pm?.isPowerSaveMode == true) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                on = pm?.isPowerSaveMode == true
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return on
}

internal const val REMINDER_SURFACE = "offline_reminder"
private enum class SheetKind { NONE, COURSES, RECOMMENDATION, BUNDLE, REMINDER, SETTINGS, JOURNAL, LICENSES, MODES, POSTCARD }

/** 스크린리더(터치 탐색)가 켜져 있으면 true. 이때는 주행 중 오버레이를 늘 보여 준다(명세 6장). */
@Composable
private fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val am = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var on by remember { mutableStateOf(am?.isTouchExplorationEnabled == true) }
    DisposableEffect(am) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        am?.addTouchExplorationStateChangeListener(listener)
        onDispose { am?.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** policies 저장소에 게시한 처리방침. 주소를 바꾸면 Play Console에 등록한 주소도 함께 바꾼다. */
private const val POLICY_ROOT = "https://ywlee861009.github.io/policies/passingby/"

private fun openPolicy(uriHandler: UriHandler, document: String, language: String) {
    runCatching { uriHandler.openUri("$POLICY_ROOT$document/?lang=$language") }
}

/** Play 스토어 앱이 있으면 앱으로, 없으면 브라우저로 이 앱 페이지를 연다. 둘 다 없으면 아무 일도 하지 않는다. */
private fun openPlayStore(context: Context, uriHandler: UriHandler) {
    val id = context.packageName
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage("com.android.vending")
    runCatching { context.startActivity(app) }
        .recoverCatching { uriHandler.openUri(playStoreUrl(context.packageName)) }
}

private fun playStoreUrl(applicationId: String) = "https://play.google.com/store/apps/details?id=$applicationId"

private const val KAKAOTALK = "com.kakao.talk"

/**
 * 친구에게 이 앱의 Play 스토어 주소를 보낸다. 카카오톡이 있으면 카카오톡의 친구 고르기 화면을 바로 열고,
 * 없으면 시스템 공유 시트를 띄운다. 설치 여부는 미리 묻지 않고 열어 본다(그래서 <queries>가 필요 없다).
 * 통계는 공유 화면을 연 것까지만 센다. 실제로 보냈는지는 앱이 알 수 없다. [from]은 버튼 위치.
 */
private fun shareApp(context: Context, from: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_app_text, playStoreUrl(context.packageName)))
    val kakao = runCatching { context.startActivity(Intent(send).setPackage(KAKAOTALK)) }.isSuccess
    val opened = kakao || runCatching {
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_app)))
    }.isSuccess
    if (opened) Telemetry.event("share", "content_type" to "app", "method" to if (kakao) "kakaotalk" else "chooser", "from" to from)
}
private val CARD_MARGIN = 16.dp
private const val SAVER_FRAME_NANOS = 31_000_000L
private const val MESSAGE_MS = 3_200L
private const val SEAT_MS = 700
private const val OVERLAY_HIDE_MS = 4_000L
private const val HINT_MS = 4_000L
private const val BACK_ARM_MS = 2_500L
private const val DEV_HIDE_MS = 8_000L
private const val TABLETOP_DIM_MS = 8_000L

/**
 * 화면 주사율을 60Hz 근처로 요청한다. 코드에서 프레임을 건너뛰는 것만으로는
 * 디스플레이 주사율이 내려간다는 보장이 없어서, 창에 원하는 모드를 직접 알린다.
 */
private fun applyRefreshCap(activity: Activity, cap60: Boolean) {
    val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.display
    } else {
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay
    } ?: return
    val current = display.mode
    val modeId = if (cap60) {
        display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .minByOrNull { abs(it.refreshRate - 60f) }
            ?.modeId ?: 0
    } else 0
    val attrs = activity.window.attributes
    attrs.preferredDisplayModeId = modeId
    activity.window.attributes = attrs
}
