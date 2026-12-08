package app.echo

// ---------------------------------------------------------------------------
// 一、纯 Kotlin：块级模型
// ---------------------------------------------------------------------------

internal sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Styled(
        val children: List<MdInline>,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
    ) : MdInline
    data class Code(val text: String) : MdInline
    data class Math(val latex: String) : MdInline
    data class Link(val children: List<MdInline>, val url: String) : MdInline
}

internal sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Fence(val lang: String, val code: String) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data class Bullet(val items: List<String>) : MdBlock
    data class Numbered(val start: Int, val items: List<String>) : MdBlock
    data object Rule : MdBlock
    data class Math(val latex: String) : MdBlock
}

internal data class MdSegment(val start: Int, val text: String)

// ---------------------------------------------------------------------------
// 二、纯 Kotlin：Markdown 解析器
// ---------------------------------------------------------------------------

internal object MdParser {

    private const val TICK = "\u0060"

    private val escapes = "\\" + TICK + "*_{}[]()#+-.!~|$><"

    fun parse(src: String): List<MdBlock> {
        val text = normalize(src)
        if (text.isEmpty()) return emptyList()
        val lines = text.split("\n")
        val out = ArrayList<MdBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trim = line.trim()
            if (trim.isEmpty()) { i++; continue }

            val fence = fenceInfo(line)
            if (fence != null) {
                val marker = fence.first
                val lang = fence.second
                val body = ArrayList<String>()
                i++
                while (i < lines.size) {
                    if (isFenceClose(lines[i], marker)) { i++; break }
                    body.add(lines[i])
                    i++
                }
                out.add(MdBlock.Fence(lang, body.joinToString("\n")))
                continue
            }

            val math = readMathBlock(lines, i)
            if (math != null) {
                out.add(MdBlock.Math(math.second))
                i = math.first
                continue
            }

            val level = headingLevel(line)
            if (level > 0) {
                out.add(MdBlock.Heading(level, line.trimStart().substring(level).trim()))
                i++
                continue
            }
            if (isRule(trim)) {
                out.add(MdBlock.Rule)
                i++
                continue
            }
            if (line.trimStart().startsWith(">")) {
                val inner = ArrayList<String>()
                while (i < lines.size) {
                    val candidate = lines[i]
                    val candidateTrim = candidate.trimStart()
                    if (candidateTrim.startsWith(">")) {
                        var rest = candidateTrim.substring(1)
                        if (rest.startsWith(" ")) rest = rest.substring(1)
                        inner.add(rest)
                        i++
                    } else if (candidateTrim.isEmpty() && i + 1 < lines.size && lines[i + 1].trimStart().startsWith(">")) {
                        inner.add("")
                        i++
                    } else {
                        break
                    }
                }
                out.add(MdBlock.Quote(parse(inner.joinToString("\n"))))
                continue
            }
            if (bulletContent(line) != null) {
                i = parseList(lines, i, ordered = false, start = 1, out = out)
                continue
            }
            val ordered = orderedContent(line)
            if (ordered != null) {
                i = parseList(lines, i, ordered = true, start = ordered.first, out = out)
                continue
            }

            val para = ArrayList<String>()
            while (i < lines.size) {
                val candidate = lines[i]
                if (candidate.trim().isEmpty()) break
                if (para.isNotEmpty() && startsBlock(candidate)) break
                para.add(candidate.trim())
                i++
            }
            if (para.isEmpty()) { i++; continue }
            out.add(MdBlock.Paragraph(para.joinToString("\n")))
        }
        return out
    }

    /** 只在不进入代码围栏 / 块级公式的位置切段，保证前缀稳定。 */
    fun splitSegments(src: String): List<MdSegment> {
        val text = normalize(src)
        if (text.isEmpty()) return emptyList()
        val lines = text.split("\n")
        val out = ArrayList<MdSegment>()
        var segStart = 0
        var offset = 0
        var fenceMark: String? = null
        var mathOpen = false
        for (index in lines.indices) {
            val line = lines[index]
            val lineStart = offset
            offset += line.length + 1
            val trim = line.trim()
            if (fenceMark != null) {
                if (trim.startsWith(fenceMark)) fenceMark = null
                continue
            }
            if (mathOpen) {
                if (trim == "$$" || trim.endsWith("\\]") || (trim.startsWith("$$") && trim.length > 2)) mathOpen = false
                continue
            }
            val fence = fenceInfo(line)
            if (fence != null) { fenceMark = fence.first; continue }
            if (trim == "$$" || (trim.startsWith("$$") && !trim.endsWith("$$"))) { mathOpen = true; continue }
            if (trim.startsWith("\\[") && !trim.contains("\\]")) { mathOpen = true; continue }
            if (trim.isEmpty() && index < lines.size - 1) {
                val end = lineStart + line.length + 1
                if (end > segStart && end <= text.length) {
                    out.add(MdSegment(segStart, text.substring(segStart, end)))
                    segStart = end
                }
            }
        }
        if (segStart < text.length) out.add(MdSegment(segStart, text.substring(segStart)))
        if (out.isEmpty()) out.add(MdSegment(0, text))
        return out
    }

    // -- 行内 --

    fun parseInline(src: String): List<MdInline> = parseInlineDepth(src, 0)

    private fun parseInlineDepth(src: String, depth: Int): List<MdInline> {
        if (src.isEmpty()) return emptyList()
        if (depth > 8) return listOf(MdInline.Text(src))
        val out = ArrayList<MdInline>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) {
                out.add(MdInline.Text(buf.toString()))
                buf.setLength(0)
            }
        }
        var i = 0
        while (i < src.length) {
            val c = src[i]
            if (c == '\\' && i + 1 < src.length) {
                val next = src[i + 1]
                if (next == '(') {
                    val end = src.indexOf("\\)", i + 2)
                    if (end > i + 2) {
                        flush()
                        out.add(MdInline.Math(src.substring(i + 2, end)))
                        i = end + 2
                        continue
                    }
                }
                if (escapes.indexOf(next) >= 0) {
                    buf.append(next)
                    i += 2
                    continue
                }
                buf.append(c)
                i++
                continue
            }
            if (c == TICK[0]) {
                var run = 0
                while (i + run < src.length && src[i + run] == TICK[0]) run++
                val token = TICK.repeat(run)
                val end = src.indexOf(token, i + run)
                if (end >= 0) {
                    flush()
                    var code = src.substring(i + run, end)
                    if (code.length > 2 && code.startsWith(" ") && code.endsWith(" ")) {
                        code = code.substring(1, code.length - 1)
                    }
                    out.add(MdInline.Code(code))
                    i = end + run
                } else {
                    buf.append(src, i, i + run)
                    i += run
                }
                continue
            }
            if (c == '$') {
                val end = findUnescaped(src, i + 1, '$', 400)
                if (end > i + 1) {
                    val body = src.substring(i + 1, end)
                    if (body.isNotBlank() && !body.startsWith(" ") && !body.endsWith(" ") && !body.contains('\n')) {
                        flush()
                        out.add(MdInline.Math(body))
                        i = end + 1
                        continue
                    }
                }
                buf.append(c)
                i++
                continue
            }
            if (c == '*' || c == '_') {
                val double = i + 1 < src.length && src[i + 1] == c
                if (c == '_' && i > 0 && src[i - 1].isLetterOrDigit()) {
                    buf.append(c)
                    i++
                    continue
                }
                val token = if (double) "" + c + c else "" + c
                val close = findDelimiter(src, i + token.length, token)
                if (close > i + token.length) {
                    val inner = src.substring(i + token.length, close)
                    if (inner.isNotBlank() && !inner.startsWith(" ") && !inner.endsWith(" ")) {
                        flush()
                        val children = parseInlineDepth(inner, depth + 1)
                        out.add(
                            if (double) MdInline.Styled(children, bold = true)
                            else MdInline.Styled(children, italic = true),
                        )
                        i = close + token.length
                        continue
                    }
                }
                buf.append(c)
                i++
                continue
            }
            if (c == '~' && i + 1 < src.length && src[i + 1] == '~') {
                val close = findDelimiter(src, i + 2, "~~")
                if (close > i + 2) {
                    val inner = src.substring(i + 2, close)
                    if (inner.isNotBlank()) {
                        flush()
                        out.add(MdInline.Styled(parseInlineDepth(inner, depth + 1), strike = true))
                        i = close + 2
                        continue
                    }
                }
                buf.append(c)
                i++
                continue
            }
            if (c == '[') {
                val closeLabel = src.indexOf("](", i + 1)
                if (closeLabel > i + 1) {
                    val closeUrl = src.indexOf(')', closeLabel + 2)
                    if (closeUrl > closeLabel + 2) {
                        val label = src.substring(i + 1, closeLabel)
                        val url = src.substring(closeLabel + 2, closeUrl).trim()
                        if (url.isNotEmpty() && !url.contains(' ')) {
                            flush()
                            out.add(MdInline.Link(parseInlineDepth(label, depth + 1), url))
                            i = closeUrl + 1
                            continue
                        }
                    }
                }
                buf.append(c)
                i++
                continue
            }
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    fun plainText(parts: List<MdInline>): String {
        val sb = StringBuilder()
        fun put(list: List<MdInline>) {
            list.forEach { part ->
                when (part) {
                    is MdInline.Text -> sb.append(part.text)
                    is MdInline.Styled -> put(part.children)
                    is MdInline.Code -> sb.append(part.text)
                    is MdInline.Math -> sb.append(MathParser.toUnicodeInline(part.latex))
                    is MdInline.Link -> put(part.children)
                }
            }
        }
        put(parts)
        return sb.toString()
    }

    // -- 行内辅助 --

    private fun findUnescaped(src: String, from: Int, ch: Char, limit: Int): Int {
        val end = (from + limit).coerceAtMost(src.length)
        var i = from
        while (i < end) {
            if (src[i] == ch && (i == 0 || src[i - 1] != '\\')) return i
            i++
        }
        return -1
    }

    private fun findDelimiter(src: String, from: Int, token: String): Int {
        var i = from
        val last = src.length - token.length
        while (i <= last) {
            if (src.startsWith(token, i) && (i == 0 || src[i - 1] != '\\')) {
                if (i > from) return i
            }
            i++
        }
        return -1
    }

    // -- 块级辅助 --

    private fun normalize(src: String): String = src.replace("\r\n", "\n").replace('\r', '\n')

    private fun fenceInfo(line: String): Pair<String, String>? {
        val t = line.trimStart()
        if (t.length < 3) return null
        val marker = if (t.startsWith(TICK + TICK + TICK)) TICK + TICK + TICK
        else if (t.startsWith("~~~")) "~~~" else return null
        val lang = t.substring(marker.length).trim().split(" ").firstOrNull()?.trim().orEmpty()
        return marker to lang
    }

    private fun isFenceClose(line: String, marker: String): Boolean {
        val t = line.trimStart()
        return t.startsWith(marker)
    }

    private fun headingLevel(line: String): Int {
        val t = line.trimStart()
        var count = 0
        while (count < t.length && t[count] == '#') count++
        if (count == 0 || count > 6) return 0
        if (count < t.length && t[count] != ' ') return 0
        return count
    }

    private fun isRule(trim: String): Boolean {
        if (trim.length < 3) return false
        val c = trim[0]
        if (c != '-' && c != '*' && c != '_') return false
        for (ch in trim) if (ch != c) return false
        return true
    }

    private fun bulletContent(line: String): String? {
        val t = line.trimStart()
        if (t.length < 2) return null
        val c = t[0]
        if (c != '-' && c != '*' && c != '+') return null
        if (t[1] != ' ') return null
        return t.substring(2)
    }

    private fun orderedContent(line: String): Pair<Int, String>? {
        val t = line.trimStart()
        var i = 0
        while (i < t.length && t[i].isDigit()) i++
        if (i == 0 || i > 9 || i >= t.length) return null
        val dot = t[i]
        if (dot != '.' && dot != ')') return null
        if (i + 1 >= t.length || t[i + 1] != ' ') return null
        val start = t.substring(0, i).toIntOrNull() ?: return null
        return start to t.substring(i + 2)
    }

    private fun startsBlock(line: String): Boolean {
        val trim = line.trim()
        if (trim.isEmpty()) return true
        if (fenceInfo(line) != null) return true
        if (headingLevel(line) > 0) return true
        if (trim.startsWith(">")) return true
        if (bulletContent(line) != null) return true
        if (orderedContent(line) != null) return true
        if (isRule(trim)) return true
        if (trim == "$$" || trim.startsWith("$$")) return true
        if (trim.startsWith("\\[")) return true
        return false
    }

    private fun parseList(
        lines: List<String>,
        from: Int,
        ordered: Boolean,
        start: Int,
        out: MutableList<MdBlock>,
    ): Int {
        val items = ArrayList<String>()
        var i = from
        while (i < lines.size) {
            val line = lines[i]
            val content = if (ordered) orderedContent(line)?.second else bulletContent(line)
            if (content == null) break
            var item = content.trim()
            i++
            while (i < lines.size) {
                val candidate = lines[i]
                val t = candidate.trim()
                if (t.isEmpty()) break
                if (bulletContent(candidate) != null) break
                if (orderedContent(candidate) != null) break
                if (startsBlock(candidate)) break
                item = item + "\n" + t
                i++
            }
            items.add(item)
            var next = i
            while (next < lines.size && lines[next].trim().isEmpty()) next++
            if (next >= lines.size) break
            val nextLine = lines[next]
            val same = if (ordered) orderedContent(nextLine) != null else bulletContent(nextLine) != null
            if (!same) break
            i = next
        }
        if (items.isNotEmpty()) {
            out.add(if (ordered) MdBlock.Numbered(start, items) else MdBlock.Bullet(items))
        }
        return i
    }

    private fun readMathBlock(lines: List<String>, from: Int): Pair<Int, String>? {
        val trim = lines[from].trim()
        if (trim.startsWith("$$")) {
            val rest = trim.substring(2).trim()
            if (rest.endsWith("$$") && rest.length > 2) {
                return from + 1 to rest.substring(0, rest.length - 2).trim()
            }
            if (rest.isNotEmpty() && trim.endsWith("$$")) {
                return from + 1 to rest.removeSuffix("$$").trim()
            }
            val body = ArrayList<String>()
            var i = from + 1
            while (i < lines.size) {
                val t = lines[i].trim()
                if (t == "$$" || t.endsWith("$$")) {
                    if (t != "$$") body.add(t.removeSuffix("$$"))
                    return i + 1 to body.joinToString("\n").trim()
                }
                body.add(lines[i])
                i++
            }
            return lines.size to body.joinToString("\n").trim()
        }
        if (trim.startsWith("\\[")) {
            val rest = trim.substring(2).trim()
            if (rest.endsWith("\\]") && rest.length > 2) {
                return from + 1 to rest.substring(0, rest.length - 2).trim()
            }
            val body = ArrayList<String>()
            var i = from + 1
            while (i < lines.size) {
                val t = lines[i].trim()
                if (t.endsWith("\\]")) {
                    body.add(t.removeSuffix("\\]"))
                    return i + 1 to body.joinToString("\n").trim()
                }
                body.add(lines[i])
                i++
            }
            return lines.size to body.joinToString("\n").trim()
        }
        return null
    }
}

