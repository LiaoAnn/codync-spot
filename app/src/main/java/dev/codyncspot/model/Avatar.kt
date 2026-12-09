package dev.codyncspot.model

/** A bot's character silhouette, from its `avatarShape` (upstream `AvatarPalette.shapes`). Drawing is #16's. */
enum class AvatarShape(
    val wire: String,
) {
    BLOB("blob"),
    PEBBLE("pebble"),
    SQUIRCLE("squircle"),
    TABLET("tablet"),
    WEDGE("wedge"),
    HEX("hex"),
    CLOUD("cloud"),
    TEARDROP("teardrop"),
    ;

    companion object {
        /** The shape for [raw]; unknown or missing is [BLOB], as upstream draws it. */
        fun fromWire(raw: String?): AvatarShape = entries.firstOrNull { it.wire == raw } ?: BLOB
    }
}

/** A bot's color name, from its `avatarColor` (upstream `AvatarPalette.colors`). The color values are #16's. */
enum class AvatarColor(
    val wire: String,
) {
    BLACK("black"),
    BROWN("brown"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    CYAN("cyan"),
    BLUE("blue"),
    VIOLET("violet"),
    MAGENTA("magenta"),
    GRAY("gray"),
    ;

    companion object {
        /** The color for [raw]; unknown or missing is [BLUE], as upstream draws it. */
        fun fromWire(raw: String?): AvatarColor = entries.firstOrNull { it.wire == raw } ?: BLUE
    }
}
