package com.kero.passingby.ui.journey

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kero.passingby.experience.ExperienceProgram
import com.kero.passingby.feature.journey.R
import com.kero.passingby.journey.SessionPhase
import com.kero.passingby.ui.theme.Pb
import com.kero.passingby.ui.theme.PbType
import kotlin.math.ceil

internal const val COURSE_PREVIEW_SECONDS = 30

/** A presentation clock independent of the completed journey and its saved state. */
internal class CoursePreview(val program: ExperienceProgram) : AutoCloseable {
    private val startSeconds = program.previewStartSeconds(COURSE_PREVIEW_SECONDS.toDouble())
    private var elapsed = 0.0
    private var skipInterval = true
    private var closed = false
    val renderer get() = if (closed) null else program.renderer
    var remainingSeconds by mutableIntStateOf(COURSE_PREVIEW_SECONDS)
        private set

    init {
        program.frame(startSeconds, 1.0, SessionPhase.RUNNING, 0f)
        program.scene.snapWeather()
    }

    fun resetFrameInterval() {
        skipInterval = true
    }

    /** Returns true when all foreground playback time has elapsed. */
    fun advance(intervalNanos: Long, dt: Float): Boolean {
        if (!skipInterval) elapsed += intervalNanos / 1e9
        skipInterval = false
        remainingSeconds = ceil((COURSE_PREVIEW_SECONDS - elapsed).coerceAtLeast(0.0)).toInt()
        if (remainingSeconds == 0) return true
        program.frame(startSeconds + elapsed, 1.0, SessionPhase.RUNNING, dt)
        return false
    }

    override fun close() {
        closed = true
        program.close()
    }
}

@Composable
internal fun CoursePreviewScreen(preview: CoursePreview, frameTick: () -> Long, priceLabel: String?, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    Box(Modifier.fillMaxSize()) {
        Spacer(Modifier.fillMaxSize().drawBehind {
            if (frameTick() >= 0L) {
                drawIntoCanvas {
                    preview.renderer?.render(it.nativeCanvas, size.width.toInt(), size.height.toInt())
                }
            }
        })
        Column(
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .background(Pb.Scrim.copy(alpha = .76f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
        ) {
            if (priceLabel != null) {
                BasicText(
                    priceLabel,
                    modifier = Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = PbType.label.copy(color = Pb.OnScrim),
                )
                BasicText(stringResource(R.string.unlock_once), style = PbType.body.copy(color = Pb.OnScrimSoft))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    stringResource(R.string.course_preview_remaining, preview.remainingSeconds),
                    modifier = Modifier.weight(1f),
                    style = PbType.kicker.copy(color = Pb.OnScrim),
                )
                QuietButton(
                    stringResource(R.string.course_preview_exit),
                    onExit,
                    Modifier.weight(1f),
                    color = Pb.OnScrim,
                )
            }
        }
    }
}
