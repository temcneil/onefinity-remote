package com.toddshop.onefinity.cnc

/**
 * Tool names found in a G-code program, so the app can show which tool is (or will be) cutting.
 *
 * Understands the usual CAM conventions:
 *  - tool-change lines with a comment: `T1 M6 (1/4" downcut)` or `M6 T2 ; V-bit`
 *  - tool list comments in the header: `(T1 D=6.35 - flat end mill)`
 *  - tool comments: `(Tool: 1/4" Downcut)`, `; Tool name: 60 deg V-bit`
 * If the program names no tools (MillMage, for example), the last " - " part of the file name is used when it
 * looks like a tool, e.g. "Carl - Step 1 - Final Cut - 1/4 2 Flute Endmill.ngc".
 */
class ToolTable(
    /** Tool changes in program order: 1-based line number to tool name. */
    val changes: List<Pair<Int, String>>,
    /** Tool numbers described in the program header. */
    val byNumber: Map<Int, String>,
    /** Name taken from the file name when the program itself names no tool. */
    val fromFileName: String?,
) {
    /** The tool in use at [line] (0 = not started: the first tool), or for tool number [toolNumber]. */
    fun current(line: Int, toolNumber: Int?): ToolName? {
        if (changes.isNotEmpty()) {
            val c = changes.lastOrNull { it.first <= line } ?: changes.first()
            return ToolName(c.second, fromFile = false)
        }
        toolNumber?.let { n -> byNumber[n]?.let { return ToolName(it, fromFile = false) } }
        if (byNumber.size == 1) return ToolName(byNumber.values.first(), fromFile = false)
        return fromFileName?.let { ToolName(it, fromFile = true) }
    }

    data class ToolName(val name: String, val fromFile: Boolean)

    companion object {
        private val toolWord = Regex("""(?i)(?<![A-Z])T\s*(\d+)""")
        private val headerTool = Regex("""(?i)^\s*T\s*(\d+)\b[\s:=\-]*(.*)$""")
        private val toolComment = Regex("""(?i)^\s*tool(?:\s*name|\s*description)?\s*[:=]\s*(.+)$""")
        private val toolish = Regex("""(?i)(mill|bit|flute|ball|v-?bit|vbit|drill|engrav|cutter|chamfer|surfac|compression|downcut|upcut|end\s?mill|\d+\s*deg|°|\bin\b|mm|"|/)""")

        fun parse(fileName: String, lines: Sequence<String>): ToolTable {
            val changes = mutableListOf<Pair<Int, String>>()
            val byNumber = mutableMapOf<Int, String>()
            val pendingChanges = mutableListOf<Pair<Int, Int>>() // line, tool number without a same-line name
            var lineNo = 0
            for (raw in lines) {
                lineNo++
                if (raw.isBlank()) continue
                // Split code from comments: (...) anywhere, or everything after ';'.
                val comments = mutableListOf<String>()
                val code = StringBuilder()
                var i = 0
                while (i < raw.length) {
                    val ch = raw[i]
                    when (ch) {
                        '(' -> {
                            val end = raw.indexOf(')', i + 1)
                            comments += if (end < 0) raw.substring(i + 1) else raw.substring(i + 1, end)
                            i = if (end < 0) raw.length else end + 1
                            continue
                        }
                        ';' -> { comments += raw.substring(i + 1); i = raw.length; continue }
                        else -> code.append(ch)
                    }
                    i++
                }
                val commentText = comments.joinToString(" ").trim()

                // Header descriptions and tool comments.
                for (c in comments) {
                    headerTool.find(c)?.let { m ->
                        val desc = clean(m.groupValues[2])
                        if (desc.isNotEmpty()) byNumber.putIfAbsent(m.groupValues[1].toInt(), desc)
                    }
                    toolComment.find(c)?.let { m ->
                        val name = clean(m.groupValues[1])
                        if (name.isNotEmpty() && code.isBlank()) changes += lineNo to name
                    }
                }

                // A T word in the code is a tool change.
                val t = toolWord.find(code)
                if (t != null) {
                    val n = t.groupValues[1].toInt()
                    val sameLine = clean(commentText)
                    if (sameLine.isNotEmpty() && !sameLine.equals("T$n", ignoreCase = true)) changes += lineNo to sameLine
                    else pendingChanges += lineNo to n
                }
            }
            for ((line, n) in pendingChanges) changes += line to (byNumber[n] ?: "T$n")
            changes.sortBy { it.first }

            val fromName = if (changes.isEmpty() && byNumber.isEmpty()) {
                val base = fileName.substringBeforeLast('.')
                val parts = base.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
                parts.lastOrNull()?.takeIf { parts.size >= 2 && toolish.containsMatchIn(it) }
            } else null
            return ToolTable(changes.distinct(), byNumber, fromName)
        }

        private fun clean(s: String) = s.trim().trim('-', ':', '=', ' ').replace(Regex("\\s+"), " ")
    }
}
