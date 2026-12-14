package com.kero.passingby.ui.journey

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.kero.passingby.experience.ExperienceRegistry
import com.kero.passingby.experience.TrainExperienceProvider
import com.kero.passingby.experience.train.R as TrainR
import com.kero.passingby.feature.journey.R
import com.kero.passingby.journey.SessionPhase
import com.kero.passingby.journey.SessionRuntime
import com.kero.passingby.journey.SessionScheduler
import com.kero.passingby.session.TripStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Hosts the production screen and train provider inside the library's isolated test APK. */
class PostcardTestActivity : ComponentActivity() {
    private lateinit var session: SessionRuntime
    lateinit var journey: JourneyViewModel
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getSharedPreferences("trip", MODE_PRIVATE).edit().clear().commit()
        val previewArrival = intent.getBooleanExtra("previewArrival", false)
        val course = if (previewArrival) "korea" else "usa-grand-canyon"
        val store = TripStore(this).apply {
            courseId = course
            if (!previewArrival) unlocked = setOf(course)
            overlayAlways = true
            hintShown = true
            soundOn = false
        }
        val registry = ExperienceRegistry(listOf(TrainExperienceProvider()))
        // The test advances both trips explicitly through the runtime.
        session = SessionRuntime(store, registry.create(course, store), SystemClock::elapsedRealtime,
            SessionScheduler { _, _ -> {} }).also { it.start() }
        val factory = JourneyViewModel.Factory(application, JourneyOptions(false), store, { session }, registry)
        journey = ViewModelProvider(this, factory)[JourneyViewModel::class.java]
        journey.seekFraction(1f)
        journey.setVisible(true)
        setContent { JourneyScreen(journey, purchaseScreenVisible = previewArrival) }
    }

    override fun onDestroy() {
        session.close()
        super.onDestroy()
    }
}

class ArrivalPostcardTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: PostcardTestActivity

    @Test fun opensAndDismissesTheCanyonPostcardOnlyAtTheCanyonTerminus() {
        host = launchHost()
        try {
            val postcardLink = host.getString(R.string.view_arrival_postcard)
            val caption = host.getString(TrainR.string.grand_canyon_purchase_preview_caption)
            val canyon = host.getString(TrainR.string.station_grand_canyon_depot)
            val williams = host.getString(TrainR.string.station_williams_depot)
            awaitVisible(host.getString(R.string.arrived_at, canyon))
            click(awaitVisible(postcardLink))
            awaitVisible(caption)
            click(awaitVisible(host.getString(R.string.close)))
            awaitCondition("Postcard dismissed") { visible(caption) == null }
            awaitVisible(postcardLink)

            inst.runOnMainSync {
                host.journey.getOff()
                host.journey.seekFraction(1f)
            }
            awaitVisible(host.getString(R.string.arrived_at, williams))
            assertNull(visible(postcardLink))
        } finally {
            inst.runOnMainSync { host.finish() }
        }
    }

    @Test fun firstArrivalPreviewPlaysIndependentlyAndOffersTheRouteAfterThirtySeconds() {
        host = launchHost(previewArrival = true)
        try {
            val previewActions = host.journey.courses.filter { it.purchasePreview != null }.map { course ->
                host.getString(R.string.course_preview_start, host.getString(course.region), COURSE_PREVIEW_SECONDS)
            }
            var startPreview = ""
            awaitCondition("Free preview button is visible") {
                startPreview = previewActions.firstOrNull { visible(it) != null }.orEmpty()
                startPreview.isNotEmpty()
            }
            val exitPreview = host.getString(R.string.course_preview_exit)
            click(awaitVisible(startPreview))
            assertEquals(CourseBundle.members, host.journey.bundledCourses.mapNotNull { it.productId }.toSet())
            awaitCondition("Purchase action during preview") {
                val vm = host.journey
                val price = vm.activeCoursePreview?.program?.course?.let(vm::priceOf)
                (price != null && visible(host.getString(R.string.unlock_course_price, price)) != null) ||
                    listOf(R.string.purchase_price_check, R.string.purchase_price_retry,
                        R.string.purchase_price_checking).any { visible(host.getString(it)) != null }
            }
            click(awaitVisible(exitPreview))
            inst.runOnMainSync {
                assertNull(host.journey.activeCoursePreview)
                assertNull(host.journey.previewPurchaseCourse)
            }

            click(awaitVisible(startPreview))
            awaitVisible(exitPreview)
            inst.runOnMainSync {
                val vm = host.journey
                val arrival = vm.lifetime
                val visited = vm.visited
                val unlocked = vm.unlocked
                val preview = requireNotNull(vm.activeCoursePreview)
                vm.onFrame(0L, 60f)
                val distance = preview.program.scene.distanceU
                vm.onFrame(2_000_000_000L, 60f)
                assertTrue(preview.program.scene.distanceU > distance)

                val remaining = preview.remainingSeconds
                vm.onPause()
                vm.onFrame(60_000_000_000L, 60f)
                vm.onResume()
                vm.onFrame(60_000_000_000L, 60f)
                assertEquals(remaining, preview.remainingSeconds)

                vm.onFrame((remaining - 1) * 1_000_000_000L, 60f)
                assertEquals(1, preview.remainingSeconds)
                vm.onFrame(1_000_000_000L, 60f)
                assertNull(vm.activeCoursePreview)
                assertEquals(preview.program.course.id, vm.previewPurchaseCourse?.id)
                assertEquals(SessionPhase.ARRIVED, vm.phase)
                assertEquals("korea", vm.course.id)
                assertEquals(arrival, vm.lifetime)
                assertEquals(visited, vm.visited)
                assertEquals(unlocked, vm.unlocked)
            }

            awaitVisible(host.getString(R.string.course_preview_finished))
            click(awaitVisible(host.getString(R.string.close)))
            awaitVisible(startPreview)
        } finally {
            inst.runOnMainSync { host.finish() }
        }
    }

    @Test fun bundleShowsThePlayPriceAndReplacesTheBuyButtonWhilePaymentIsPending() {
        host = launchHost(previewArrival = true)
        try {
            val price = "₩4,900"
            val pay = host.getString(R.string.bundle_price, price)
            val pending = mutableStateOf(false)
            inst.runOnMainSync {
                host.setContent {
                    Column {
                        BundleSheetContent(
                            host.journey.bundledCourses, price, null, eligible = !pending.value, pending = pending.value,
                            onBuy = { pending.value = true }, onDismiss = {},
                        )
                    }
                }
            }
            awaitVisible(host.getString(R.string.bundle_name))
            for (course in host.journey.bundledCourses) {
                awaitVisible(host.getString(R.string.course_label, course.number, host.getString(course.region)))
            }
            click(awaitVisible(pay))
            awaitVisible(host.getString(R.string.purchase_pending))
            assertNull(visible(pay))
        } finally {
            inst.runOnMainSync { host.finish() }
        }
    }

    private fun launchHost(previewArrival: Boolean = false): PostcardTestActivity {
        val intent = Intent(inst.context, PostcardTestActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("previewArrival", previewArrival)
        val resumed = ArrayBlockingQueue<PostcardTestActivity>(1)
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val listener = ActivityLifecycleCallback { activity, stage ->
            if (activity is PostcardTestActivity && stage == Stage.RESUMED) resumed.offer(activity)
        }
        // The train renderer keeps requesting frames, so waiting for a fully idle UI can time out.
        inst.runOnMainSync { monitor.addLifecycleCallback(listener) }
        try {
            inst.context.startActivity(intent)
            return checkNotNull(resumed.poll(15, TimeUnit.SECONDS)) { "Journey screen did not resume" }
        } finally {
            inst.runOnMainSync { monitor.removeLifecycleCallback(listener) }
        }
    }

    private fun visible(text: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.text?.toString() == text && node.isVisibleToUser) return node
            for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
            return null
        }
        return find(inst.uiAutomation.rootInActiveWindow)
    }

    private fun awaitCondition(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(80)
        }
        val root = inst.uiAutomation.rootInActiveWindow
        val texts = mutableListOf<String>()
        fun collect(node: AccessibilityNodeInfo?) {
            if (node == null || texts.size >= 20) return
            if (node.isVisibleToUser) node.text?.toString()?.let(texts::add)
            for (i in 0 until node.childCount) collect(node.getChild(i))
        }
        collect(root)
        var session = ""
        inst.runOnMainSync {
            val vm = host.journey
            session = "course=${vm.course.id}, phase=${vm.phase}, direction=${vm.direction}, focus=${host.hasWindowFocus()}"
        }
        error("$message ($session, activeWindow=${root?.packageName}, visibleText=$texts)")
    }

    private fun awaitVisible(text: String): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = null
        awaitCondition("Missing screen text: $text") { node = visible(text); node != null }
        return checkNotNull(node)
    }

    private fun click(node: AccessibilityNodeInfo) {
        var button: AccessibilityNodeInfo? = node
        while (button != null && !button.isClickable) button = button.parent
        assertTrue(button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
    }
}
