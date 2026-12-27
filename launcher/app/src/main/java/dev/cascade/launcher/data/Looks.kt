package dev.cascade.launcher.data

/** Outline of the icon tiles. */
enum class IconShape { SQUIRCLE, CIRCLE, ROUNDED, LEAF, HEXAGON }

/** Typeface of the whole launcher; see ui/Fonts.kt. */
enum class FontStyle { SYSTEM, ROUNDED, SERIF, MODERN, HAND }

/** The face of the clock on the home page. */
enum class ClockStyle { CLASSIC, STACKED, ANALOG, WORDS, COMPACT }

/** Favorites as a list with big names, or as a grid of icons. */
enum class HomeLayout { LIST, GRID }

/** What a gesture on the home page does. */
enum class HomeGesture { NONE, NOTIFICATIONS, SEARCH, TASKS, NEXT_LOOK }

/** [LauncherSettings.appIcons] value: keep this app's own, original icon in every style. */
const val ICON_ORIGINAL = "original"

/**
 * A complete theme: everything that decides how the phone looks, applied with one tap.
 * [name] is only set for looks the user saved; built-in ones are named by their id.
 */
data class Look(
    val id: String,
    val scene: Scene,
    val theme: AppTheme,
    val icons: IconStyle,
    val shape: IconShape,
    val font: FontStyle,
    val clock: ClockStyle,
    val layout: HomeLayout,
    val name: String = "",
)

const val MAX_OWN_LOOKS = 6
private const val OWN = "own-"
val Look.isOwn: Boolean get() = id.startsWith(OWN)

val BUILT_IN_LOOKS: List<Look> = listOf(
    Look("lake", Scene.LAKE, AppTheme.MIDNIGHT, IconStyle.GLASS, IconShape.SQUIRCLE, FontStyle.ROUNDED, ClockStyle.CLASSIC, HomeLayout.LIST),
    Look("village", Scene.VILLAGE, AppTheme.MIDNIGHT, IconStyle.PASTEL, IconShape.CIRCLE, FontStyle.ROUNDED, ClockStyle.STACKED, HomeLayout.LIST),
    Look("magic", Scene.MAGIC, AppTheme.FOREST, IconStyle.GLASS, IconShape.LEAF, FontStyle.HAND, ClockStyle.CLASSIC, HomeLayout.LIST),
    Look("cabin", Scene.CABIN, AppTheme.GRAPHITE, IconStyle.THEMED, IconShape.SQUIRCLE, FontStyle.ROUNDED, ClockStyle.CLASSIC, HomeLayout.LIST),
    Look("campfire", Scene.CAMPFIRE, AppTheme.GRAPHITE, IconStyle.DARK, IconShape.CIRCLE, FontStyle.SERIF, ClockStyle.WORDS, HomeLayout.LIST),
    Look("rain", Scene.WINDOW, AppTheme.GRAPHITE, IconStyle.GLASS, IconShape.ROUNDED, FontStyle.SERIF, ClockStyle.CLASSIC, HomeLayout.GRID),
    Look("lanterns", Scene.LANTERNS, AppTheme.MIDNIGHT, IconStyle.PASTEL, IconShape.LEAF, FontStyle.HAND, ClockStyle.CLASSIC, HomeLayout.GRID),
    Look("forest", Scene.FOREST, AppTheme.FOREST, IconStyle.DARK, IconShape.LEAF, FontStyle.ROUNDED, ClockStyle.ANALOG, HomeLayout.LIST),
    Look("blossom", Scene.SAKURA, AppTheme.GRAPHITE, IconStyle.PASTEL, IconShape.CIRCLE, FontStyle.ROUNDED, ClockStyle.STACKED, HomeLayout.GRID),
    Look("aurora", Scene.AURORA, AppTheme.MIDNIGHT, IconStyle.GLASS, IconShape.HEXAGON, FontStyle.MODERN, ClockStyle.STACKED, HomeLayout.LIST),
    Look("space", Scene.NEBULA, AppTheme.MIDNIGHT, IconStyle.THEMED, IconShape.CIRCLE, FontStyle.MODERN, ClockStyle.ANALOG, HomeLayout.GRID),
    Look("pure", Scene.NONE, AppTheme.AMOLED, IconStyle.MONOCHROME, IconShape.SQUIRCLE, FontStyle.MODERN, ClockStyle.CLASSIC, HomeLayout.LIST),
    Look("paper", Scene.NONE, AppTheme.SAND, IconStyle.THEMED, IconShape.SQUIRCLE, FontStyle.SERIF, ClockStyle.WORDS, HomeLayout.LIST),
)

val LauncherSettings.looks: List<Look> get() = BUILT_IN_LOOKS + ownLooks

fun LauncherSettings.lookById(id: String): Look? = looks.firstOrNull { it.id == id }

/** Tasks, favorites, limits … stay as they are; only the appearance changes. */
fun LauncherSettings.withLook(look: Look): LauncherSettings = copy(
    scene = look.scene, theme = look.theme, iconStyle = look.icons, iconShape = look.shape,
    font = look.font, clockStyle = look.clock, homeLayout = look.layout, sceneAccent = true,
)

private fun LauncherSettings.shows(look: Look) =
    scene == look.scene && theme == look.theme && iconStyle == look.icons && iconShape == look.shape &&
        font == look.font && clockStyle == look.clock && homeLayout == look.layout

/** The look on screen right now, or null when the user mixed their own. */
val LauncherSettings.currentLook: Look? get() = looks.firstOrNull { shows(it) }

fun LauncherSettings.nextLook(): LauncherSettings {
    val i = looks.indexOf(currentLook) // -1 (own mix) starts with the first one
    return withLook(looks[(i + 1) % looks.size])
}

/** Keeps the current mix as a look of its own. */
fun LauncherSettings.saveLook(id: String, name: String): LauncherSettings {
    val clean = name.trim().take(24)
    if (clean.isEmpty() || ownLooks.size >= MAX_OWN_LOOKS) return this
    return copy(ownLooks = ownLooks + Look(OWN + id, scene, theme, iconStyle, iconShape, font, clockStyle, homeLayout, clean))
}

fun LauncherSettings.deleteLook(id: String): LauncherSettings = copy(
    ownLooks = ownLooks.filter { it.id != id },
    dayLook = if (dayLook == id) DEFAULT_DAY_LOOK else dayLook,
    nightLook = if (nightLook == id) DEFAULT_NIGHT_LOOK else nightLook,
)

const val DEFAULT_DAY_LOOK = "forest"
const val DEFAULT_NIGHT_LOOK = "cabin"
/** The day look starts at 7:00; the evening look at [LauncherSettings.nightLookFrom]. */
const val DAY_LOOK_FROM = 7 * 60

/**
 * Day and evening look: switches once when the time comes. In between, whatever the user picks
 * by hand stays, until the next change.
 */
fun LauncherSettings.autoLook(minuteOfDay: Int): LauncherSettings {
    if (!autoLooks) return if (autoPhase.isEmpty()) this else copy(autoPhase = "")
    val phase = if (minuteOfDay in DAY_LOOK_FROM until nightLookFrom) "day" else "night"
    if (phase == autoPhase) return this
    val look = lookById(if (phase == "day") dayLook else nightLook) ?: return copy(autoPhase = phase)
    return withLook(look).copy(autoPhase = phase)
}

fun LauncherSettings.renameApp(key: String, name: String): LauncherSettings {
    val clean = name.trim().take(40)
    return copy(appNames = if (clean.isEmpty()) appNames - key else appNames + (key to clean))
}

/** [icon]: an emoji, [ICON_ORIGINAL], or null for the icon of the chosen style. */
fun LauncherSettings.setAppIcon(key: String, icon: String?): LauncherSettings {
    val clean = icon?.trim().orEmpty()
    return copy(appIcons = if (clean.isEmpty()) appIcons - key else appIcons + (key to clean))
}

/** The time in words, as one would say it, to the nearest five minutes. */
fun timeInWords(hour: Int, minute: Int, german: Boolean): String {
    val step = ((minute + 2) / 5) % 12
    val next = minute >= 58
    fun name(h: Int) = (if (german) HOURS_DE else HOURS_EN)[((h % 12) + 12) % 12]
    val h = if (next) hour + 1 else hour
    return if (german) {
        when (step) {
            0 -> if (h % 12 == 1) "ein Uhr" else "${name(h)} Uhr"
            1 -> "fünf nach ${name(h)}"
            2 -> "zehn nach ${name(h)}"
            3 -> "Viertel nach ${name(h)}"
            4 -> "zwanzig nach ${name(h)}"
            5 -> "fünf vor halb ${name(h + 1)}"
            6 -> "halb ${name(h + 1)}"
            7 -> "fünf nach halb ${name(h + 1)}"
            8 -> "zwanzig vor ${name(h + 1)}"
            9 -> "Viertel vor ${name(h + 1)}"
            10 -> "zehn vor ${name(h + 1)}"
            else -> "fünf vor ${name(h + 1)}"
        }
    } else {
        when (step) {
            0 -> "${name(h)} o’clock"
            1 -> "five past ${name(h)}"
            2 -> "ten past ${name(h)}"
            3 -> "quarter past ${name(h)}"
            4 -> "twenty past ${name(h)}"
            5 -> "twenty-five past ${name(h)}"
            6 -> "half past ${name(h)}"
            7 -> "twenty-five to ${name(h + 1)}"
            8 -> "twenty to ${name(h + 1)}"
            9 -> "quarter to ${name(h + 1)}"
            10 -> "ten to ${name(h + 1)}"
            else -> "five to ${name(h + 1)}"
        }
    }
}

private val HOURS_DE = listOf("zwölf", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf")
private val HOURS_EN = listOf("twelve", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven")
