package com.edgeplus

import kotlin.math.abs

enum class EdgeDirection(val title: String) {
    INWARD("Straight inward"),
    DIAGONAL_UP("Diagonal up"),
    DIAGONAL_DOWN("Diagonal down")
}

enum class EdgeLevel(val title: String) {
    SHORT("Short"), LONG("Long")
}

data class EdgeSwipe(val direction: EdgeDirection, val level: EdgeLevel)

internal class SystemEdgeFeedback {
    private var longReached = false

    private var trackedTilt: EdgeDirection? = null
    val tilt: EdgeDirection get() = trackedTilt ?: EdgeDirection.INWARD

    fun updateTilt(inwardDp: Float, verticalDp: Float, angleDegrees: Int = SystemEdgeConfig.DEFAULT_DIAGONAL_ANGLE): Boolean {
        if (!inwardDp.isFinite() || !verticalDp.isFinite()) return false
        val vertical = abs(verticalDp)
        val slope = if (inwardDp > 0f) vertical / inwardDp else Float.MAX_VALUE
        val diagonal = if (verticalDp < 0f) EdgeDirection.DIAGONAL_UP else EdgeDirection.DIAGONAL_DOWN
        val enterSlope = SystemEdgeConfig.diagonalSlope(angleDegrees)
        val exitSlope = SystemEdgeConfig.diagonalSlope((angleDegrees - TILT_HYSTERESIS_DEGREES).coerceAtLeast(SystemEdgeConfig.MIN_DIAGONAL_ANGLE))
        val next = when {
            tilt == EdgeDirection.INWARD ->
                if (inwardDp >= TILT_ENTER_INWARD_DP && vertical >= TILT_ENTER_VERTICAL_DP && slope >= enterSlope) diagonal
                else EdgeDirection.INWARD
            inwardDp < TILT_EXIT_INWARD_DP || vertical < TILT_EXIT_VERTICAL_DP || slope < exitSlope ->
                EdgeDirection.INWARD
            else -> diagonal
        }
        val changed = next != tilt
        if (changed || inwardDp >= TILT_ENTER_INWARD_DP) trackedTilt = next
        return changed
    }

    fun resolveSwipe(inwardDp: Float, verticalDp: Float, angleDegrees: Int = SystemEdgeConfig.DEFAULT_DIAGONAL_ANGLE): EdgeSwipe? =
        SystemEdgeConfig.classifySwipe(inwardDp, verticalDp, angleDegrees, trackedTilt)

    fun enterLong(level: EdgeLevel, action: Action): Boolean {
        if (longReached || level != EdgeLevel.LONG || action == Action.NONE) return false
        longReached = true
        return true
    }

    companion object {
        const val TILT_DEGREES = 45f
        private const val TILT_ENTER_INWARD_DP = 22f
        private const val TILT_ENTER_VERTICAL_DP = 12f
        private const val TILT_HYSTERESIS_DEGREES = 5
        private const val TILT_EXIT_INWARD_DP = 14f
        private const val TILT_EXIT_VERTICAL_DP = 8f

        fun rotationFor(tilt: EdgeDirection, left: Boolean): Float {
            val degrees = when (tilt) {
                EdgeDirection.INWARD -> 0f
                EdgeDirection.DIAGONAL_DOWN -> TILT_DEGREES
                EdgeDirection.DIAGONAL_UP -> -TILT_DEGREES
            }
            return if (left) degrees else -degrees
        }
    }
}

data class SystemEdgeConfig(
    val enabled: Boolean = false,
    private val bindings: List<Binding> = defaults,
    val diagonalAngleDegrees: Int = DEFAULT_DIAGONAL_ANGLE
) {
    init {
        require(diagonalAngleDegrees in MIN_DIAGONAL_ANGLE..MAX_DIAGONAL_ANGLE)
    }
    data class Binding(val short: Action, val long: Action? = null)

    fun mapping(left: Boolean, direction: EdgeDirection, level: EdgeLevel): Action? {
        val binding = bindings[index(left, direction)]
        return if (level == EdgeLevel.SHORT) binding.short else binding.long
    }

    fun action(left: Boolean, direction: EdgeDirection, level: EdgeLevel): Action {
        val binding = bindings[index(left, direction)]
        return if (level == EdgeLevel.LONG) binding.long ?: binding.short else binding.short
    }

    fun withAction(left: Boolean, direction: EdgeDirection, level: EdgeLevel, action: Action?): SystemEdgeConfig {
        require(action in availableActions || (action == null && level == EdgeLevel.LONG))
        val index = index(left, direction)
        val updated = bindings.toMutableList()
        updated[index] = if (level == EdgeLevel.SHORT) updated[index].copy(short = checkNotNull(action))
            else updated[index].copy(long = action)
        return copy(bindings = updated)
    }

    fun encode(): String = buildList {
        add("3")
        add(if (enabled) "1" else "0")
        add(diagonalAngleDegrees.toString())
        bindings.forEach { binding ->
            add(binding.short.id)
            add(binding.long?.id ?: "-")
        }
    }.joinToString(":")

    companion object {
        const val PREF_GROUP = "edgeplus_systemui_v1"
        const val PREF_KEY = "config"
        const val LONG_DISTANCE_DP = 96f
        const val MIN_DIAGONAL_ANGLE = 15
        const val MAX_DIAGONAL_ANGLE = 55
        const val DEFAULT_DIAGONAL_ANGLE = 29
        private val angleSlopes = (MIN_DIAGONAL_ANGLE..MAX_DIAGONAL_ANGLE).map {
            kotlin.math.tan(Math.toRadians(it.toDouble())).toFloat()
        }

        internal fun diagonalSlope(angleDegrees: Int): Float {
            return if (angleDegrees == DEFAULT_DIAGONAL_ANGLE) 0.55f else
                angleSlopes[angleDegrees.coerceIn(MIN_DIAGONAL_ANGLE, MAX_DIAGONAL_ANGLE) - MIN_DIAGONAL_ANGLE]
        }
        private const val STRAIGHT_MIN_DP = 32f
        private const val DIAGONAL_MIN_INWARD_DP = 22f
        private const val DIAGONAL_MIN_VERTICAL_DP = 12f
        private const val DIAGONAL_MAX_SLOPE = 1.85f
        val availableActions = Action.entries.filter { it != Action.SWITCH_SIDE }
        private val defaults = List(2) { listOf(Action.BACK, Action.HOME, Action.RECENTS) }
            .flatten().map { Binding(it) }

        fun decode(raw: String?): SystemEdgeConfig {
            val values = raw?.split(':', limit = 16) ?: return SystemEdgeConfig()
            if (values.size == 7 && values[0] in listOf("0", "1")) {
                val legacy = values.drop(1).map { name ->
                    val action = availableActions.firstOrNull { it.name == name && it in legacyActions }
                        ?: return SystemEdgeConfig()
                    Binding(action)
                }
                return SystemEdgeConfig(values[0] == "1", legacy)
            }
            val angle: Int
            val firstBinding: Int
            when {
                values.size == 14 && values[0] == "2" && values[1] in listOf("0", "1") -> {
                    angle = DEFAULT_DIAGONAL_ANGLE
                    firstBinding = 2
                }
                values.size == 15 && values[0] == "3" && values[1] in listOf("0", "1") -> {
                    angle = values[2].toIntOrNull()?.takeIf { it in MIN_DIAGONAL_ANGLE..MAX_DIAGONAL_ANGLE }
                        ?: return SystemEdgeConfig()
                    firstBinding = 3
                }
                else -> return SystemEdgeConfig()
            }
            val bindings = values.drop(firstBinding).chunked(2).map { (short, long) ->
                val shortAction = availableActions.firstOrNull { it.id == short } ?: return SystemEdgeConfig()
                val longAction = if (long == "-") null else
                    availableActions.firstOrNull { it.id == long } ?: return SystemEdgeConfig()
                Binding(shortAction, longAction)
            }
            return SystemEdgeConfig(values[1] == "1", bindings, angle)
        }

        fun classifySwipe(
            inwardDp: Float,
            verticalDp: Float,
            angleDegrees: Int = DEFAULT_DIAGONAL_ANGLE,
            indicatedDirection: EdgeDirection? = null
        ): EdgeSwipe? {
            if (!inwardDp.isFinite() || !verticalDp.isFinite() || inwardDp < DIAGONAL_MIN_INWARD_DP) return null
            val slope = abs(verticalDp) / inwardDp
            if (slope > DIAGONAL_MAX_SLOPE) return null
            val direction = indicatedDirection ?: when {
                slope < diagonalSlope(angleDegrees) || abs(verticalDp) < DIAGONAL_MIN_VERTICAL_DP -> EdgeDirection.INWARD
                verticalDp < 0f -> EdgeDirection.DIAGONAL_UP
                else -> EdgeDirection.DIAGONAL_DOWN
            }
            if (direction == EdgeDirection.INWARD && inwardDp < STRAIGHT_MIN_DP) return null
            return EdgeSwipe(direction, if (inwardDp >= LONG_DISTANCE_DP) EdgeLevel.LONG else EdgeLevel.SHORT)
        }

        fun shouldFreezeVertical(inwardDp: Float, verticalDp: Float, stockSlopDp: Float): Boolean {
            if (!inwardDp.isFinite() || !verticalDp.isFinite() || !stockSlopDp.isFinite() ||
                inwardDp <= 0f || stockSlopDp <= 0f
            ) return false
            return abs(verticalDp) <= maxOf(inwardDp * DIAGONAL_MAX_SLOPE, stockSlopDp * 1.5f)
        }

        private val legacyActions = setOf(Action.BACK, Action.HOME, Action.RECENTS)

        private fun index(left: Boolean, direction: EdgeDirection): Int =
            (if (left) 0 else EdgeDirection.entries.size) + direction.ordinal
    }
}
