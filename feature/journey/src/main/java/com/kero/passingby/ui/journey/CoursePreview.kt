package com.kero.passingby.ui.journey

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.unit.dp
import com.kero.passingby.experience.ExperienceProgram
import com.kero.passingby.feature.journey.R
import com.kero.passingby.journey.SessionPhase
import com.kero.passingby.ui.theme.Pb
import com.kero.passingby.ui.theme.PbType
import kotlin.math.ceil

private const val PREVIEW_SECONDS = 30

/** A presentation clock independent of the completed journey and its saved state. */
internal class CoursePreview(val program: ExperienceProgram) : AutoCloseable {
    private val startSeconds = program.previewStartSeconds(PREVIEW_SECONDS.toDouble())
    private var elapsed = 0.0
    private var skipInterval = true
    private var closed = false
    val renderer get() = if (closed) null else program.renderer
    var remainingSeconds by mutableIntStateOf(PREVIEW_SECONDS)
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
        remainingSeconds = ceil((PREVIEW_SECONDS - elapsed).coerceAtLeast(0.0)).toInt()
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
internal fun CoursePreviewScreen(preview: CoursePreview, frameTick: () -> Long, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    Box(Modifier.fillMaxSize()) {
        Spacer(Modifier.fillMaxSize().drawBehind {
            if (frameTick() >= 0L) {
                drawIntoCanvas {
                    preview.renderer?.render(it.nativeCanvas, size.width.toInt(), size.height.toInt())
                }
            }
        })
        Row(
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .background(Pb.Scrim, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                stringResource(R.string.course_preview_remaining, preview.remainingSeconds),
                modifier = Modifier.weight(1f, fill = false),
                style = PbType.kicker.copy(color = Pb.OnScrim),
            )
            QuietButton(stringResource(R.string.course_preview_exit), onExit, color = Pb.OnScrim)
        }
    }
}
