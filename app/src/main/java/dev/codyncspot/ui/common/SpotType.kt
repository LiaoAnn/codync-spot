package dev.codyncspot.ui.common

import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.graphics.fonts.SystemFonts
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LineHeightSpan
import android.util.TypedValue
import android.widget.TextView
import java.io.File
import kotlin.math.roundToInt

/**
 * The app's one text face and its sizes (#68, the owner's design "2c": lighter, one face for Chinese, Latin and digits,
 * tighter details, the overview header kept airy).
 *
 * Android 11 draws Latin in Roboto and only falls back to Noto Sans CJK for Han, so "Code Review" and "CI 看門狗" mixed
 * two designs. The system already ships Noto Sans CJK (`NotoSansCJK-Regular.ttc`, Traditional Chinese at collection
 * index 3, weight 400 only), and that face has its own Latin and digits. [typeface] puts it first and keeps the system
 * fallback for anything it lacks (emoji, symbols, other scripts): no font is bundled and the APK does not grow. When a
 * system lacks the file, the old system default (Roboto + CJK fallback) is used at the same weight.
 *
 * Regular only: the device has no real Medium or Bold for this face, so anything heavier would be synthetic bold.
 * Sizes are sp (mdpi: 1 sp = 1 px at the normal font scale) and follow the system font scale.
 */
object SpotType {
    const val WEIGHT = 400
    const val TC_TTC_INDEX = 3
    private const val FILE = "NotoSansCJK-Regular.ttc"
    private const val SYSTEM_FONTS = "/system/fonts"

    // Design 2c (#68), in sp. Line pitches are the study's CSS line boxes.
    private const val COMPUTER_HEADER_SP = 18f
    private const val COMPUTER_HEADER_LINE_SP = 26f
    private const val HOST_SP = 20f
    private const val HOST_LINE_SP = 28f
    private const val NAME_SP = 23f
    private const val NAME_LINE_SP = 28f
    private const val BODY_SP = 23f
    private const val BODY_LINE_SP = 30f
    private const val BOT_NAME_SP = 25f
    private const val BOT_NAME_LINE_SP = 32f
    private const val TITLE_SP = 28f
    private const val TITLE_LINE_SP = 34f
    private const val CODE_SP = 80f

    /**
     * What each kind of text uses. [lineSp] is the line pitch of multi-line text; single-line text keeps the face's
     * own height (Android ignores line spacing there), and the layouts' gaps already account for that.
     */
    enum class Role(
        val sp: Float,
        val lineSp: Float,
    ) {
        /** Computer name in a header, page numbers, small secondary lines. */
        HOST(HOST_SP, HOST_LINE_SP),

        /** Computer headings on both page types; the same Regular face, quieter than bot names (#74). */
        COMPUTER_HEADER(COMPUTER_HEADER_SP, COMPUTER_HEADER_LINE_SP),

        /** A bot's name in the overview's 2×2 grid. */
        NAME(NAME_SP, NAME_LINE_SP),

        /** Help and notice text, buttons. */
        BODY(BODY_SP, BODY_LINE_SP),

        /** The bot's name under its large character on the single bot page. */
        BOT_NAME(BOT_NAME_SP, BOT_NAME_LINE_SP),

        /** Full-screen titles. */
        TITLE(TITLE_SP, TITLE_LINE_SP),

        /** The six-digit pairing check code (one line; digits drawn at one width). */
        CODE(CODE_SP, CODE_SP),
    }

    /** A system font as far as the choice cares: its file, its index in a collection and its weight. */
    data class Candidate(
        val fileName: String,
        val ttcIndex: Int,
        val weight: Int,
    )

    /** The Traditional Chinese Regular face of Noto Sans CJK, or null. */
    fun choose(candidates: List<Candidate>): Candidate? =
        candidates.firstOrNull { it.fileName == FILE && it.ttcIndex == TC_TTC_INDEX && it.weight == WEIGHT }

    /**
     * The same face straight from its file in [dir] (#82): one file opened instead of every system font parsed, which
     * on the Spot is what the first frame would otherwise wait for. Null when the file isn't there.
     */
    fun directFont(dir: File = File(SYSTEM_FONTS)): Font? {
        val file = File(dir, FILE)
        if (!file.isFile) return null
        return runCatching {
            Font.Builder(
                file,
            ).setTtcIndex(TC_TTC_INDEX).setWeight(WEIGHT).setSlant(FontStyle.FONT_SLANT_UPRIGHT).build()
        }.getOrNull()
    }

    /** The system's Noto Sans CJK TC Regular font, or null when this system has none. */
    fun systemFont(): Font? {
        val fonts = runCatching { SystemFonts.getAvailableFonts() }.getOrNull() ?: return null
        val pick = choose(fonts.map { Candidate(it.file?.name.orEmpty(), it.ttcIndex, it.style.weight) })
        return pick?.let { wanted -> fonts.firstOrNull { candidate(it) == wanted } }
    }

    private fun candidate(font: Font) = Candidate(font.file?.name.orEmpty(), font.ttcIndex, font.style.weight)

    /** How many times the system fonts were searched (#82: once per process) and on which thread. */
    @Volatile
    internal var lookups = 0
        private set

    @Volatile
    internal var lookupThread: Thread? = null
        private set

    // Searching the system fonts opens and parses every font file: slow on the Spot. Done once; SpotApp starts it
    // on a background thread at launch ([warm]) so the main thread at most waits for the rest of it.
    private val face: Typeface by lazy {
        lookups++
        lookupThread = Thread.currentThread()
        val font = directFont() ?: systemFont()
        val built =
            font?.let {
                runCatching {
                    Typeface
                        .CustomFallbackBuilder(FontFamily.Builder(it).build())
                        .setSystemFallback("sans-serif")
                        .build()
                }.getOrNull()
            }
        built ?: Typeface.create(Typeface.SANS_SERIF, WEIGHT, false)
    }

    /** The one face for every text in the app. */
    fun typeface(): Typeface = face

    /** Finds the face now; call it off the main thread at launch. */
    fun warm() {
        face
    }

    /**
     * [text] whose single line is [role]'s line pitch tall, like a CSS line box (Android ignores line spacing on one
     * line). For the big check code: the face's 1.45 em box would leave a band of empty air above and below the digits.
     */
    fun lineBoxed(
        text: CharSequence,
        view: TextView,
        role: Role,
    ): CharSequence {
        val metrics = view.resources.displayMetrics
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, role.lineSp, metrics).roundToInt()
        return SpannableString(text).apply {
            setSpan(LineHeightSpan.Standard(px), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
        }
    }

    /** Size, face and (for multi-line text) line pitch of [role]; colour, lines and gravity stay the caller's. */
    fun apply(
        view: TextView,
        role: Role,
    ) {
        view.typeface = face
        view.paint.isFakeBoldText = false
        // The face's own ascent and descent are already generous (1.45 em); the extra font padding would only add air.
        view.includeFontPadding = false
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, role.sp)
        if (view.maxLines != 1) {
            val metrics = view.resources.displayMetrics
            view.setLineHeight(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, role.lineSp, metrics).roundToInt())
        }
    }
}
