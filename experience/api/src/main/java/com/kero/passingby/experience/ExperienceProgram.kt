package com.kero.passingby.experience

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.kero.passingby.experience.api.R
import com.kero.passingby.journey.JourneyProgram
import com.kero.passingby.journey.SessionPhase
import com.kero.passingby.session.JourneyStore

interface JourneyStation { val name: Int; val local: String; val roman: String }

/** UI catalog metadata, without terrain, audio or rendering data. */
data class CourseReference(val title: String, val url: String)

data class CoursePurchasePreview(
    @DrawableRes val image: Int,
    @StringRes val caption: Int,
    /** Station at which the traveler can open this illustration as a destination postcard. */
    @StringRes val postcardStation: Int? = null,
)

interface JourneyCourse {
    val id: String
    val number: Int
    val region: Int
    val vehicle: Int
    val stations: List<JourneyStation>
    val productId: String?
    val purchasePreview: CoursePurchasePreview? get() = null
    val description: Int? get() = null
    val researchNote: Int? get() = null
    val distanceLightYears: Double? get() = null
    val references: List<CourseReference> get() = emptyList()
    val supportsSeasons: Boolean get() = true
    val supportsTimeOfDay: Boolean get() = true
    val stopsEnRoute: Boolean get() = true
    val flyby: Boolean get() = false
    val free: Boolean get() = productId == null
    fun ordered(direction: Int): List<JourneyStation> = if (direction < 0) stations.asReversed() else stations
    fun arrivalPostcard(direction: Int): CoursePurchasePreview? =
        purchasePreview?.takeIf { it.postcardStation == ordered(direction).last().name }
    fun title(res: Resources, direction: Int): String {
        val stops = ordered(direction)
        return "${res.getString(stops.first().name)} → ${res.getString(stops.last().name)}"
    }
    fun stopsLine(res: Resources, direction: Int): String {
        val middle = ordered(direction).drop(1).dropLast(1)
        return if (middle.isEmpty()) res.getString(R.string.nonstop)
        else res.getString(R.string.stops_line, middle.joinToString(" · ") { res.getString(it.name) })
    }
}

/** Read-only presentation data. The experience keeps its mutable rendering state private. */
interface ExperienceScene {
    val distanceU: Double
    val speed: Double
    val season: Season
    val timeOfDay: TimeOfDay
    val autoWeather: Boolean
    val rainAmount: Float
    val snowAmount: Float
    val panelColor: Int
    val urbanDensity: Float
    fun paperColor(baseColor: Int): Int
    fun setViewport(fromEnd: Boolean, edgePx: Float)
    fun snapTimeOfDay()
    fun snapWeather()
}

interface ExperienceProgram : JourneyProgram, AutoCloseable {
    val course: JourneyCourse
    val scene: ExperienceScene
    val renderer: ExperienceRenderer
    val stationMarks: FloatArray
    fun frame(seconds: Double, rate: Double, phase: SessionPhase, dt: Float)
    /** Optional route location, calculated by the experience using the session clock. */
    fun routeCaptionAt(seconds: Double): RouteCaption? = null
    fun stoppedAt(seconds: Double): Int
    fun nextStop(seconds: Double): Int
    fun arrivalAt(station: Int): Double
    fun secondsAtPosition(position: Double): Double
    /** Route seconds at which to start an independently rendered scenic preview. */
    fun previewStartSeconds(durationSeconds: Double): Double = 0.0
    fun setVisible(visible: Boolean, sound: Boolean)
    fun setSoundLevel(level: Int)
    fun chime()
    fun selectSeasonChoice(choice: SeasonChoice)
    fun selectTime(time: TimeOfDay?)
    fun selectWeather(weather: Weather?)
    fun selectLand(kind: SceneKind?)
    fun selectMode(mode: RenderMode)
    fun setBoxes(enabled: Boolean)
    fun setWindowFrame(enabled: Boolean)
    /** Releases UI resources; route/session state remains available to the headless runtime. */
    fun releasePresentation()
    override fun close() = releasePresentation()
}

interface ExperienceProvider {
    val id: String
    val courses: List<JourneyCourse>
    val courseAliases: Map<String, String> get() = emptyMap()
    val mode: JourneyMode get() = JourneyMode.TRAIN
    fun create(store: JourneyStore): ExperienceProgram
}

class ExperienceRegistry(providers: List<ExperienceProvider>) {
    private val providers = providers.toList()
    val courses = this.providers.flatMap { it.courses }
    private val aliases = this.providers.flatMap { it.courseAliases.entries }.associate { it.toPair() }
    init {
        require(this.providers.isNotEmpty())
        require(this.providers.all { it.courses.isNotEmpty() })
        require(this.providers.map { it.id }.distinct().size == this.providers.size)
        require(courses.isNotEmpty() && courses.map { it.id }.distinct().size == courses.size)
        require(aliases.keys.none { old -> courses.any { it.id == old } })
        require(this.providers.all { p -> p.courseAliases.values.all { target -> p.courses.any { it.id == target } } })
        require(this.providers.sumOf { it.courseAliases.size } == aliases.size)
    }
    val modes: List<JourneyMode> get() = providers.map { it.mode }.distinct()
    fun coursesFor(mode: JourneyMode): List<JourneyCourse> = providers.filter { it.mode == mode }.flatMap { it.courses }
    fun modeFor(courseId: String?): JourneyMode = providerFor(courseId).mode
    fun canonicalCourseId(id: String?): String? = aliases[id] ?: id
    fun providerFor(courseId: String?): ExperienceProvider = providers.firstOrNull { p -> p.courses.any { it.id == canonicalCourseId(courseId) } } ?: providers.first()
    fun findCourse(id: String?): JourneyCourse? = courses.firstOrNull { it.id == canonicalCourseId(id) }
    fun courseById(id: String?): JourneyCourse = findCourse(id) ?: courses.first()
    fun create(courseId: String?, store: JourneyStore): ExperienceProgram = providerFor(courseId).create(store)
}
