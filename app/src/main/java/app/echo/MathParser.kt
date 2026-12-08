package app.echo

// ---------------------------------------------------------------------------
// 三、纯 Kotlin：LaTeX 解析与行内降级
// ---------------------------------------------------------------------------

internal enum class MathKind { Normal, Letter, Text, Big, Operator }

internal sealed interface MathNode {
    data class Run(val text: String, val kind: MathKind = MathKind.Normal) : MathNode
    data class Row(val children: List<MathNode>) : MathNode
    data class Frac(val num: List<MathNode>, val den: List<MathNode>) : MathNode
    data class Sqrt(val index: List<MathNode>?, val body: List<MathNode>) : MathNode
    data class Script(
        val base: List<MathNode>,
        val sup: List<MathNode>? = null,
        val sub: List<MathNode>? = null,
    ) : MathNode
    data class Big(
        val symbol: String,
        val above: List<MathNode>? = null,
        val below: List<MathNode>? = null,
    ) : MathNode
    data class Space(val em: Float) : MathNode
}

internal object MathParser {

    private val greek: Map<String, String> = mapOf(
        "alpha" to "\u03b1", "beta" to "\u03b2", "gamma" to "\u03b3", "delta" to "\u03b4",
        "epsilon" to "\u03f5", "varepsilon" to "\u03b5", "zeta" to "\u03b6", "eta" to "\u03b7",
        "theta" to "\u03b8", "vartheta" to "\u03d1", "iota" to "\u03b9", "kappa" to "\u03ba",
        "lambda" to "\u03bb", "mu" to "\u03bc", "nu" to "\u03bd", "xi" to "\u03be",
        "omicron" to "\u03bf", "pi" to "\u03c0", "varpi" to "\u03d6", "rho" to "\u03c1",
        "varrho" to "\u03f1", "sigma" to "\u03c3", "varsigma" to "\u03c2", "tau" to "\u03c4",
        "upsilon" to "\u03c5", "phi" to "\u03d5", "varphi" to "\u03c6", "chi" to "\u03c7",
        "psi" to "\u03c8", "omega" to "\u03c9",
        "Gamma" to "\u0393", "Delta" to "\u0394", "Theta" to "\u0398", "Lambda" to "\u039b",
        "Xi" to "\u039e", "Pi" to "\u03a0", "Sigma" to "\u03a3", "Upsilon" to "\u03a5",
        "Phi" to "\u03a6", "Psi" to "\u03a8", "Omega" to "\u03a9",
    )

    private val operators: Map<String, String> = mapOf(
        "times" to "\u00d7", "div" to "\u00f7", "cdot" to "\u00b7", "pm" to "\u00b1",
        "mp" to "\u2213", "le" to "\u2264", "leq" to "\u2264", "ge" to "\u2265",
        "geq" to "\u2265", "neq" to "\u2260", "ne" to "\u2260", "approx" to "\u2248",
        "equiv" to "\u2261", "sim" to "\u223c", "propto" to "\u221d", "to" to "\u2192",
        "rightarrow" to "\u2192", "leftarrow" to "\u2190", "Rightarrow" to "\u21d2",
        "Leftarrow" to "\u21d0", "leftrightarrow" to "\u2194", "infty" to "\u221e",
        "partial" to "\u2202", "nabla" to "\u2207", "in" to "\u2208", "notin" to "\u2209",
        "subset" to "\u2282", "subseteq" to "\u2286", "cup" to "\u222a", "cap" to "\u2229",
        "forall" to "\u2200", "exists" to "\u2203", "emptyset" to "\u2205", "angle" to "\u2220",
        "degree" to "\u00b0", "prime" to "\u2032", "dots" to "\u2026", "ldots" to "\u2026",
        "cdots" to "\u22ef", "ast" to "\u2217", "star" to "\u22c6", "circ" to "\u2218",
        "bullet" to "\u2022", "neg" to "\u00ac", "land" to "\u2227", "lor" to "\u2228",
        "therefore" to "\u2234", "because" to "\u2235", "perp" to "\u22a5", "parallel" to "\u2225",
    )

    private val bigs: Map<String, String> = mapOf(
        "sum" to "\u2211", "prod" to "\u220f", "coprod" to "\u2210",
        "int" to "\u222b", "iint" to "\u222c", "iiint" to "\u222d", "oint" to "\u222e",
        "lim" to "lim", "max" to "max", "min" to "min", "sup" to "sup", "inf" to "inf",
    )

    private val envRegex = Regex("""\\begin\{([a-zA-Z*]+)\}([\s\S]*?)\\end\{\1\}""")

    private fun preprocessEnvironments(src: String): String {
        var out = src
        repeat(4) {
            val next = envRegex.replace(out) { m ->
                val env = m.groupValues[1]
                val body = m.groupValues[2]
                    .replace("""\\""", " ; ")
                    .replace("&", " , ")
                    .trim()
                when (env) {
                    "cases" -> "\\{ $body"
                    "pmatrix" -> "( $body )"
                    "bmatrix" -> "[ $body ]"
                    "vmatrix" -> "| $body |"
                    else -> body
                }
            }
            if (next == out) return out
            out = next
        }
        return out
    }

    fun parse(src: String): List<MathNode> {
        val clean = preprocessEnvironments(src).replace("\r", " ").replace("\n", " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length > 4000) return listOf(MathNode.Run(clean))
        return Parser(clean).sequence(stopAtBrace = false)
    }

    fun toUnicodeInline(src: String): String {
        val nodes = parse(src)
        val sb = StringBuilder()
        renderInline(nodes, sb)
        return sb.toString()
    }

    private fun restyle(nodes: List<MathNode>, kind: MathKind): List<MathNode> = nodes.map { node ->
        when (node) {
            is MathNode.Run -> if (node.kind == MathKind.Letter || node.kind == MathKind.Normal) node.copy(kind = kind) else node
            is MathNode.Row -> node.copy(children = restyle(node.children, kind))
            is MathNode.Frac -> node.copy(num = restyle(node.num, kind), den = restyle(node.den, kind))
            is MathNode.Sqrt -> node.copy(index = node.index?.let { restyle(it, kind) }, body = restyle(node.body, kind))
            is MathNode.Script -> node.copy(
                base = restyle(node.base, kind),
                sup = node.sup?.let { restyle(it, kind) },
                sub = node.sub?.let { restyle(it, kind) },
            )
            is MathNode.Big -> node.copy(
                below = node.below?.let { restyle(it, kind) },
                above = node.above?.let { restyle(it, kind) },
            )
            is MathNode.Space -> node
        }
    }

    private fun renderInline(nodes: List<MathNode>, sb: StringBuilder) {
        nodes.forEach { node ->
            when (node) {
                is MathNode.Run -> sb.append(node.text)
                is MathNode.Row -> renderInline(node.children, sb)
                is MathNode.Space -> if (node.em > 0f) sb.append(' ')
                is MathNode.Frac -> {
                    val num = inlineOf(node.num)
                    val den = inlineOf(node.den)
                    sb.append(if (num.length > 1) "(" + num + ")" else num)
                    sb.append('\u2044')
                    sb.append(if (den.length > 1) "(" + den + ")" else den)
                }
                is MathNode.Sqrt -> {
                    val body = inlineOf(node.body)
                    sb.append('\u221a')
                    sb.append(if (body.length > 1) "(" + body + ")" else body)
                }
                is MathNode.Script -> {
                    renderInline(node.base, sb)
                    node.sup?.let {
                        val text = inlineOf(it)
                        val sup = superscript(text)
                        if (sup != null) sb.append(sup) else sb.append("^(").append(text).append(')')
                    }
                    node.sub?.let {
                        val text = inlineOf(it)
                        val sub = subscript(text)
                        if (sub != null) sb.append(sub) else sb.append("_(").append(text).append(')')
                    }
                }
                is MathNode.Big -> {
                    sb.append(node.symbol)
                    val pieces = ArrayList<String>()
                    node.below?.let { pieces.add(inlineOf(it)) }
                    node.above?.let { pieces.add(inlineOf(it)) }
                    if (pieces.isNotEmpty()) sb.append('(').append(pieces.joinToString("\u2192")).append(')')
                }
            }
        }
    }

    private fun inlineOf(nodes: List<MathNode>): String {
        val sb = StringBuilder()
        renderInline(nodes, sb)
        return sb.toString().trim()
    }

    private fun superscript(text: String): String? {
        if (text.isEmpty()) return null
        val sb = StringBuilder()
        for (ch in text) {
            val mapped = when (ch) {
                '0' -> "\u2070"; '1' -> "\u00b9"; '2' -> "\u00b2"; '3' -> "\u00b3"; '4' -> "\u2074"
                '5' -> "\u2075"; '6' -> "\u2076"; '7' -> "\u2077"; '8' -> "\u2078"; '9' -> "\u2079"
                '+' -> "\u207a"; '-' -> "\u207b"; '=' -> "\u207c"; '(' -> "\u207d"; ')' -> "\u207e"
                'n' -> "\u207f"; 'i' -> "\u2071"; 'x' -> "\u02e3"; 'a' -> "\u1d43"; 'b' -> "\u1d47"
                'c' -> "\u1d9c"; 'd' -> "\u1d48"; 'e' -> "\u1d49"; 'k' -> "\u1d4f"; 'm' -> "\u1d50"
                'p' -> "\u1d56"; 't' -> "\u1d57"; 'u' -> "\u1d58"; 'v' -> "\u1d5b"; 'w' -> "\u02b7"
                else -> return null
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun subscript(text: String): String? {
        if (text.isEmpty()) return null
        val sb = StringBuilder()
        for (ch in text) {
            val mapped = when (ch) {
                '0' -> "\u2080"; '1' -> "\u2081"; '2' -> "\u2082"; '3' -> "\u2083"; '4' -> "\u2084"
                '5' -> "\u2085"; '6' -> "\u2086"; '7' -> "\u2087"; '8' -> "\u2088"; '9' -> "\u2089"
                '+' -> "\u208a"; '-' -> "\u208b"; '=' -> "\u208c"; '(' -> "\u208d"; ')' -> "\u208e"
                'a' -> "\u2090"; 'e' -> "\u2091"; 'i' -> "\u1d62"; 'j' -> "\u2c7c"; 'k' -> "\u2096"
                'n' -> "\u2099"; 'o' -> "\u2092"; 'p' -> "\u209a"; 'r' -> "\u1d63"; 's' -> "\u209b"
                't' -> "\u209c"; 'u' -> "\u1d64"; 'v' -> "\u1d65"; 'x' -> "\u2093"
                else -> return null
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private class Parser(private val s: String) {

        private var i = 0

        fun sequence(stopAtBrace: Boolean): List<MathNode> {
            val out = ArrayList<MathNode>()
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '}' && stopAtBrace -> { i++; break }
                    c == '{' -> {
                        i++
                        out.add(MathNode.Row(sequence(stopAtBrace = true)))
                    }
                    c == ' ' || c == '\n' || c == '\t' -> { i++; space(out, .18f) }
                    c == '\\' -> out.add(command())
                    c == '^' || c == '_' -> script(out, c)
                    c == '\'' -> {
                        i++
                        val primes = StringBuilder("\u2032")
                        while (i < s.length && s[i] == '\'') { primes.append('\u2032'); i++ }
                        scriptText(out, primes.toString())
                    }
                    c.isDigit() -> {
                        val start = i
                        while (i < s.length && s[i].isDigit()) i++
                        out.add(MathNode.Run(s.substring(start, i)))
                    }
                    c.isLetter() && c.code < 128 -> {
                        val start = i
                        while (i < s.length && s[i].isLetter() && s[i].code < 128) i++
                        out.add(MathNode.Run(s.substring(start, i), MathKind.Letter))
                    }
                    c in "+-=<>|/" -> {
                        space(out, .14f)
                        i++
                        out.add(MathNode.Run(c.toString(), MathKind.Operator))
                        space(out, .14f)
                    }
                    c == ',' || c == ';' -> {
                        i++
                        out.add(MathNode.Run(c.toString(), MathKind.Operator))
                        space(out, .22f)
                    }
                    else -> { i++; out.add(MathNode.Run(c.toString())) }
                }
            }
            return out
        }

        private fun space(out: MutableList<MathNode>, em: Float) {
            val last = out.lastOrNull()
            if (last is MathNode.Space) out[out.size - 1] = MathNode.Space(last.em + em)
            else out.add(MathNode.Space(em))
        }

        private fun command(): MathNode {
            i++
            if (i >= s.length) return MathNode.Run("\\")
            if (!s[i].isLetter()) {
                val ch = s[i]
                i++
                return when (ch) {
                    ',', ':', ';' -> MathNode.Space(.18f)
                    '!' -> MathNode.Space(0f)
                    ' ' -> MathNode.Space(.3f)
                    '\\' -> MathNode.Space(.5f)
                    else -> MathNode.Run(ch.toString())
                }
            }
            val start = i
            while (i < s.length && s[i].isLetter()) i++
            val name = s.substring(start, i)
            return when {
                name == "frac" || name == "dfrac" || name == "tfrac" -> {
                    MathNode.Frac(argument(), argument())
                }
                name == "sqrt" -> MathNode.Sqrt(bracketArgument(), argument())
                bigs.containsKey(name) -> big(name)
                name == "text" || name == "operatorname" || name == "mbox" -> {
                    val raw = rawArgument()
                    MathNode.Run(raw, MathKind.Text)
                }
                name == "mathrm" || name == "mathbf" || name == "mathit" ||
                    name == "mathsf" || name == "mathtt" || name == "mathbb" || name == "mathcal" -> {
                    val targetKind = when (name) {
                        "mathbf" -> MathKind.Big
                        "mathit" -> MathKind.Letter
                        else -> MathKind.Text
                    }
                    MathNode.Row(restyle(argument(), targetKind))
                }
                name == "ce" -> {
                    val raw = rawArgument()
                        .replace("<=>", "\\leftrightarrow ")
                        .replace("->", "\\rightarrow ")
                        .replace("<-", "\\leftarrow ")
                    MathNode.Row(restyle(parse(raw), MathKind.Text))
                }
                greek.containsKey(name) -> MathNode.Run(greek.getValue(name))
                operators.containsKey(name) -> MathNode.Run(operators.getValue(name), MathKind.Operator)
                name == "quad" -> MathNode.Space(1f)
                name == "qquad" -> MathNode.Space(1.8f)
                name == "space" -> MathNode.Space(.3f)
                name == "left" || name == "right" -> {
                    skipSpaces()
                    if (i >= s.length) MathNode.Run("")
                    else if (s[i] == '\\') command() else { val ch = s[i]; i++; MathNode.Run(ch.toString()) }
                }
                name == "begin" || name == "end" -> { rawArgument(); MathNode.Run("") }
                name == "displaystyle" || name == "textstyle" || name == "scriptstyle" -> MathNode.Run("")
                else -> MathNode.Run(name)
            }
        }

        private fun bracketArgument(): List<MathNode>? {
            skipSpaces()
            if (i >= s.length || s[i] != '[') return null
            i++
            val start = i
            var depth = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '{') depth++
                else if (c == '}') depth--
                else if (c == ']' && depth <= 0) break
                i++
            }
            val raw = s.substring(start, i)
            if (i < s.length) i++
            return MathParser.parse(raw)
        }

        private fun big(name: String): MathNode {
            val symbol = bigs.getValue(name)
            var above: List<MathNode>? = null
            var below: List<MathNode>? = null
            while (true) {
                skipSpaces()
                if (i >= s.length) break
                val c = s[i]
                if (c != '^' && c != '_') break
                i++
                val arg = argument()
                if (c == '^') above = arg else below = arg
            }
            return MathNode.Big(symbol, above, below)
        }

        private fun script(out: MutableList<MathNode>, marker: Char) {
            i++
            val arg = argument()
            if (out.isEmpty()) {
                out.add(MathNode.Script(emptyList(), if (marker == '^') arg else null, if (marker == '_') arg else null))
                return
            }
            val base = out.removeAt(out.size - 1)
            val previous = base as? MathNode.Script
            out.add(
                if (previous != null) {
                    previous.copy(
                        sup = if (marker == '^') arg else previous.sup,
                        sub = if (marker == '_') arg else previous.sub,
                    )
                } else {
                    MathNode.Script(
                        listOf(base),
                        if (marker == '^') arg else null,
                        if (marker == '_') arg else null,
                    )
                },
            )
        }

        private fun scriptText(out: MutableList<MathNode>, text: String) {
            val node = MathNode.Run(text)
            if (out.isEmpty()) {
                out.add(MathNode.Script(emptyList(), listOf(node)))
                return
            }
            val base = out.removeAt(out.size - 1)
            val previous = base as? MathNode.Script
            out.add(
                if (previous != null) previous.copy(sup = (previous.sup ?: emptyList()) + node)
                else MathNode.Script(listOf(base), listOf(node)),
            )
        }

        private fun argument(): List<MathNode> {
            skipSpaces()
            if (i >= s.length) return emptyList()
            if (s[i] == '{') {
                i++
                return sequence(stopAtBrace = true)
            }
            if (s[i] == '\\') return listOf(command())
            if (s[i].isDigit()) {
                val start = i
                while (i < s.length && s[i].isDigit()) i++
                return listOf(MathNode.Run(s.substring(start, i)))
            }
            if (s[i].isLetter() && s[i].code < 128) {
                i++
                return listOf(MathNode.Run(s[i - 1].toString(), MathKind.Letter))
            }
            val ch = s[i]
            i++
            return listOf(MathNode.Run(ch.toString()))
        }

        private fun rawArgument(): String {
            skipSpaces()
            if (i >= s.length) return ""
            if (s[i] != '{') {
                if (s[i] == '\\') {
                    val node = command()
                    return when (node) {
                        is MathNode.Run -> node.text
                        else -> ""
                    }
                }
                val ch = s[i]
                i++
                return ch.toString()
            }
            i++
            val sb = StringBuilder()
            var depth = 1
            while (i < s.length && depth > 0) {
                val ch = s[i]
                when (ch) {
                    '{' -> { depth++; sb.append(ch) }
                    '}' -> { depth--; if (depth > 0) sb.append(ch) }
                    '\\' -> {
                        i++
                        if (i < s.length) {
                            val next = s[i]
                            if (next == ' ' || next == '\\' || next == '_' || next == '^') sb.append(next)
                            else { sb.append('\\'); sb.append(next) }
                        }
                    }
                    else -> sb.append(ch)
                }
                i++
            }
            return sb.toString()
        }

        private fun skipSpaces() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\t')) i++
        }
    }
}

