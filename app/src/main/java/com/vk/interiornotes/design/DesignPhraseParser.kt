package com.vk.interiornotes.design

/**
 * Offline understanding of short spoken design requests, e.g.
 * "wardrobe with center bed and full wall loft", "make the wardrobe 8 feet tall", "room is 12 by 10 feet",
 * "move bed to right wall", "white wardrobe", "remove dresser", "king size bed".
 */
object DesignPhraseParser {

    private val wordNumbers = mapOf(
        "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7",
        "eight" to "8", "nine" to "9", "ten" to "10", "eleven" to "11", "twelve" to "12", "thirteen" to "13",
        "fourteen" to "14", "fifteen" to "15", "sixteen" to "16", "eighteen" to "18", "twenty" to "20",
    )
    private const val UNIT = """(feet|foot|ft|'|inches|inch|in|"|mm|cm|metres|meters|metre|meter|m)"""
    private val feetInches = Regex("""(\d+(?:\.\d+)?)\s*(?:feet|foot|ft|')\s*(\d+(?:\.\d+)?)\s*(?:inches|inch|in|")?(?![\d.])""")
    private val single = Regex("""(\d+(?:\.\d+)?)\s*$UNIT?(?![a-z])""")
    private val roomDims = Regex(
        """(\d+(?:\.\d+)?)\s*$UNIT?\s*(?:x|by|\*)\s*(\d+(?:\.\d+)?)\s*$UNIT?(?:\s*(?:x|by|\*)\s*(\d+(?:\.\d+)?)\s*$UNIT?)?""",
    )
    private val clauseSplit = Regex("""\s*(?:,|;|\.\s|\band\b|\bwith\b|\bthen\b|\bplus\b|\balso\b)\s*""")

    fun parse(text: String, design: RoomDesign): List<DesignCommand> {
        var t = " " + text.lowercase()
            .replace("centre", "center").replace('×', 'x').replace('-', ' ')
            .replace("bedroom", "room").replace("full length", "full wall").replace("wall to wall", "full wall")
            .replace("one more", "another").replace(Regex("""\b(a|an|one)\s+(?=(wardrobe|loft|bed|dresser|side table))"""), "") + " "
        for ((w, n) in wordNumbers) t = t.replace(Regex("\\b$w\\b"), n)
        t = t.replace(Regex("""(\d+)\s+and\s+a\s+half"""), "$1.5").replace(Regex("""(\d+)\s+and\s+half"""), "$1.5").trim()

        val commands = mutableListOf<DesignCommand>()
        val known = design.items.map { it.kind }.toMutableSet()
        var lastKind: FurnitureKind? = null

        if (Regex("""\b(clear|reset|start over|remove everything|remove all|delete all|empty the room)\b""").containsMatchIn(t)) {
            return listOf(DesignCommand(action = "clear"))
        }

        for (raw in t.split(clauseSplit)) {
            // "2 side tables" is a count, not a size.
            val clause = raw.trim().replace(Regex("""\b\d+\s+(?=(side tables?|bedside|wardrobes?|lofts?|beds?|dressers?)\b)"""), "")
            if (clause.isEmpty()) continue

            if (Regex("""\broom\b""").containsMatchIn(clause)) {
                val room = roomCommand(clause)
                if (room != null) { commands += room; continue }
            }

            val explicitKind = parseKind(clause)
            val kind = explicitKind ?: lastKind
            val wall = wallOf(clause)
            val position = positionOf(clause, explicitWallNamed = wall != null && Regex("""\bwall\b""").containsMatchIn(clause))
            val fullWall = Regex("""\b(full|entire|whole|complete)\s+wall\b""").containsMatchIn(clause)
            val toCeiling = Regex("""\b(full height|till (the )?ceiling|up ?to (the )?ceiling|to (the )?ceiling|floor to ceiling)\b""").containsMatchIn(clause)
            val bed = Regex("""\b(single|double|queen|king)\b""").find(clause)?.value
            val style = when {
                Regex("""\b(round|circle|circular)\b""").containsMatchIn(clause) -> "round"
                Regex("""\b(arch|arched)\b""").containsMatchIn(clause) -> "arch"
                Regex("""\b(oval|capsule)\b""").containsMatchIn(clause) -> "oval"
                else -> null
            }
            val finish = parseFinish(clause)?.name?.lowercase()
            val sizes = sizesOf(clause, kind)

            val hasContent = explicitKind != null || wall != null || position != null || fullWall || toCeiling ||
                bed != null || style != null || finish != null || sizes.isNotEmpty()
            if (kind == null || !hasContent) continue

            val remove = Regex("""\b(remove|delete|no|without|take out|get rid)\b""").containsMatchIn(clause)
            val explicitAdd = Regex("""\b(another|one more|second|extra|additional)\b""").containsMatchIn(clause)
            val action = when {
                remove -> "remove"
                kind in known && !explicitAdd -> "update"
                explicitKind == null -> "update"
                else -> "add"
            }
            commands += DesignCommand(
                action = action,
                item = kind.name.lowercase(),
                wall = wall?.name?.lowercase(),
                position = position,
                fullWall = fullWall.takeIf { it },
                toCeiling = toCeiling.takeIf { it },
                lengthMm = sizes['L'],
                heightMm = sizes['H'],
                depthMm = sizes['D'],
                bedSize = bed,
                finish = finish,
                style = style,
            )
            if (action == "remove") known -= kind else known += kind
            lastKind = kind
        }
        return commands
    }

    private fun roomCommand(clause: String): DesignCommand? {
        val m = roomDims.find(clause) ?: return null
        val g = m.groupValues
        val fallbackUnit = listOf(g[6], g[4], g[2]).firstOrNull { it.isNotEmpty() }
        fun mm(n: String, u: String) = n.takeIf { it.isNotEmpty() }?.toFloatOrNull()?.let { toMm(it, u.ifEmpty { fallbackUnit }) }
        val heightOnly = Regex("""(?:height|ceiling)\D{0,12}(\d+(?:\.\d+)?)\s*$UNIT?""").find(clause)
        return DesignCommand(
            action = "room",
            roomWidthMm = mm(g[1], g[2]),
            roomDepthMm = mm(g[3], g[4]),
            roomHeightMm = mm(g[5], g[6]) ?: heightOnly?.let { h -> h.groupValues[1].toFloatOrNull()?.let { toMm(it, h.groupValues[2]) } },
        )
    }

    private fun wallOf(c: String): Wall? {
        Regex("""\b(left|right|back|rear|front|entrance|door|far|opposite|main)\s+(?:side\s+)?wall\b""").find(c)?.let {
            return when (it.groupValues[1]) {
                "left" -> Wall.LEFT
                "right" -> Wall.RIGHT
                "front", "entrance", "door", "opposite" -> Wall.FRONT
                else -> Wall.BACK
            }
        }
        Regex("""\b(?:on|to|along|against|at)\s+(?:the\s+)?(left|right|back|front)\b(?!\s+(?:corner|end))""").find(c)?.let {
            return parseWall(it.groupValues[1])
        }
        Regex("""\b(left|right)\s+side\b""").find(c)?.let { return parseWall(it.groupValues[1]) }
        return null
    }

    private fun positionOf(c: String, explicitWallNamed: Boolean): String? = when {
        Regex("""\b(center|middle|centered)\b""").containsMatchIn(c) -> "center"
        Regex("""\bleft\s+(corner|end)\b""").containsMatchIn(c) -> "left"
        Regex("""\bright\s+(corner|end)\b""").containsMatchIn(c) -> "right"
        explicitWallNamed && Regex("""\bleft\s+(side\s+)?of\b""").containsMatchIn(c) -> "left"
        explicitWallNamed && Regex("""\bright\s+(side\s+)?of\b""").containsMatchIn(c) -> "right"
        Regex("""\bcorner\b""").containsMatchIn(c) -> "corner"
        Regex("""\bboth sides\b""").containsMatchIn(c) -> "both"
        else -> null
    }

    /** Sizes in the clause keyed L (along the wall), H (height) or D (depth). */
    private fun sizesOf(c: String, kind: FurnitureKind?): Map<Char, Float> {
        val found = mutableMapOf<Char, Float>()
        val taken = mutableListOf<IntRange>()
        fun qualifier(start: Int, end: Int): Char {
            val after = c.substring(end, minOf(c.length, end + 18))
            val before = c.substring(maxOf(0, start - 14), start)
            fun q(s: String): Char? = when {
                Regex("""\b(tall|high|height|heighted)\b""").containsMatchIn(s) -> 'H'
                Regex("""\b(deep|depth)\b""").containsMatchIn(s) -> 'D'
                Regex("""\b(wide|width|long|length|broad)\b""").containsMatchIn(s) -> 'L'
                else -> null
            }
            return q(after) ?: q(before) ?: if (kind == FurnitureKind.LOFT) 'H' else 'L'
        }
        for (m in feetInches.findAll(c)) {
            val mm = (m.groupValues[1].toFloat() * 304.8f) + (m.groupValues[2].toFloatOrNull() ?: 0f) * 25.4f
            found.putIfAbsent(qualifier(m.range.first, m.range.last + 1), mm)
            taken += m.range
        }
        for (m in single.findAll(c)) {
            if (taken.any { m.range.first in it }) continue
            val n = m.groupValues[1].toFloatOrNull() ?: continue
            found.putIfAbsent(qualifier(m.range.first, m.range.last + 1), toMm(n, m.groupValues[2].ifEmpty { null }))
        }
        return found
    }

    /** Spoken numbers without a unit: up to 30 are feet, up to 300 inches, larger millimetres. */
    fun toMm(n: Float, unit: String?): Float = when (unit?.trim()) {
        "feet", "foot", "ft", "'" -> n * 304.8f
        "inches", "inch", "in", "\"" -> n * 25.4f
        "mm" -> n
        "cm" -> n * 10f
        "m", "metre", "meter", "metres", "meters" -> n * 1000f
        else -> when {
            n <= 30f -> n * 304.8f
            n < 300f -> n * 25.4f
            else -> n
        }
    }
}
