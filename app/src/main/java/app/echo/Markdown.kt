package app.echo

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Markdown + LaTeX 的纯 Compose 渲染。
 *
 * 文件分两层：
 * 1. 纯 Kotlin 解析器（MdParser / MathParser 与它们的数据模型）——不依赖 Compose，
 *    可以直接放进 JVM 单测（app/src/test/java/app/echo/MarkdownTest.kt）。
 * 2. Compose 渲染层（MarkdownText 与内部组件）——标题、粗斜体、行内代码、围栏代码、
 *    列表、引用、分隔线、链接、行内公式与块级公式；块级公式用 Canvas + TextMeasurer
 *    自绘，不上 WebView、不加第三方依赖。
 *
 * 流式安全：按「空行 / 非围栏非公式内」切段，稳定段用 remember(segment.text) 缓存解析结果，
 * 只有最后一段随 token 变化；超长单段退化为纯文本直出，避免每 token 全量排版。
 */

// ---------------------------------------------------------------------------
// 四、Compose 渲染：Markdown 文本
// ---------------------------------------------------------------------------

private data class MdCaret(val alpha: Float, val color: Color)

@Composable
internal fun MarkdownText(text: String, live: Boolean = false, accent: Color = C.Blue) {
    if (text.isBlank()) return
    val base = TextStyle(
        color = C.Ivory,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        fontFamily = FontFamily.Default,
    )
    if (!live) {
        val blocks = remember(text) { MdParser.parse(text) }
        Column(Modifier.fillMaxWidth()) {
            blocks.forEachIndexed { index, block ->
                MdBlockView(
                    block = block,
                    first = index == 0,
                    caret = false,
                    accent = accent,
                    base = base,
                )
            }
        }
        return
    }
    // 流式尾部：只在「围栏/公式外的空行」或围栏闭合处提交稳定前缀，避免每新增
    // 一行就把全文重跑一遍切段与解析（P2-1）；未提交部分按纯文本渲染，不隐藏内容。
    val split = remember { StreamSplit() }
    val frame = remember(text) { split.frame(text) }
    Column(Modifier.fillMaxWidth()) {
        frame.stable.forEachIndexed { segmentIndex, segment ->
            key(segment.start) {
                val blocks = remember(segment.text) { MdParser.parse(segment.text) }
                blocks.forEachIndexed { blockIndex, block ->
                    MdBlockView(
                        block = block,
                        first = blockIndex == 0 && segmentIndex == 0,
                        caret = false,
                        accent = accent,
                        base = base,
                    )
                }
            }
        }
        if (frame.tail.isNotEmpty()) StreamingTail(frame.tail, accent)
    }
}

/**
 * 流式渲染的增量切段状态（P2-1）。
 *
 * 提交点只取「代码围栏/块级公式之外的空行」与围栏/公式闭合行：这些位置的
 * 前缀已经完整，可以一次解析成稳定块；其余部分留在 tail 里按纯文本渲染。
 * 这样完整前缀不会随每个 token 重新切段（原先每遇到一个换行就全量重扫），
 * 同时 tail 不截断、不隐藏任何已生成内容。
 */
internal class StreamSplit {
    data class Frame(val stable: List<MdSegment>, val tail: String)

    private var scanPos = 0
    private var lineStart = 0
    private var fenceMark: String? = null
    private var mathOpen = false
    private var committed = 0
    private var stableLen = 0
    private var stable: List<MdSegment> = emptyList()

    fun frame(text: String): Frame {
        if (text.length < scanPos || text.length < committed) reset()
        extend(text)
        if (committed > stableLen) {
            val delta = MdParser.splitSegments(text.substring(stableLen, committed))
            if (delta.isNotEmpty()) {
                val offset = stableLen
                val merged = ArrayList<MdSegment>(stable.size + delta.size)
                merged.addAll(stable)
                for (seg in delta) merged.add(seg.copy(start = seg.start + offset))
                stable = merged
            }
            stableLen = committed
        }
        return Frame(stable, text.substring(committed))
    }

    private fun reset() {
        scanPos = 0
        lineStart = 0
        fenceMark = null
        mathOpen = false
        committed = 0
        stableLen = 0
        stable = emptyList()
    }

    /** 已扫描到的下标；测试用于验证不会每个 token 重扫全文（P2-2）。 */
    internal val scannedLength: Int get() = scanPos

    private fun extend(text: String) {
        var i = scanPos
        var ls = lineStart
        while (true) {
            val nl = text.indexOf('\n', i)
            if (nl < 0) {
                // 没有完整行：只把扫描指针推到末尾，下一 token 从新增字符继续；
                // 否则每个 token 都会从旧 scanPos 重扫全文（P2-2）。
                scanPos = text.length
                lineStart = ls
                return
            }
            val line = text.substring(ls, nl)
            val trim = line.trim()
            var commitAt = -1
            val open = fenceMark
            if (open != null) {
                if (trim.startsWith(open)) {
                    fenceMark = null
                    commitAt = nl + 1
                }
            } else if (mathOpen) {
                if (trim == "$$" || trim.endsWith("\\]") || (trim.startsWith("$$") && trim.length > 2)) {
                    mathOpen = false
                    commitAt = nl + 1
                }
            } else {
                val fence = fenceLine(line)
                if (fence != null) {
                    fenceMark = fence
                } else if (trim == "$$" || (trim.startsWith("$$") && !trim.endsWith("$$"))) {
                    mathOpen = true
                } else if (trim.startsWith("\\[") && !trim.contains("\\]")) {
                    mathOpen = true
                } else if (trim.isEmpty()) {
                    commitAt = nl + 1
                }
            }
            if (commitAt > committed) committed = commitAt
            i = nl + 1
            ls = i
        }
    }

    private fun fenceLine(line: String): String? {
        val t = line.trimStart()
        return when {
            t.startsWith("\u0060\u0060\u0060") -> "\u0060\u0060\u0060"
            t.startsWith("~~~") -> "~~~"
            else -> null
        }
    }
}

/** 未提交尾部超过该长度时按块渲染，旧块字符串不变可跳过重排（P2-1）。 */
private const val TAIL_CHUNK = 1200

@Composable
private fun StreamingTail(text: String, accent: Color) {
    if (text.length <= TAIL_CHUNK * 2) {
        PlainStreamText(text, accent)
        return
    }
    // 只缓存「已经写满的整块」：块边界不移动时字符串与列表都不重建，
    // 每个 token 只重排最后一段增长中的尾部（R8-P2-3）。
    // 稳定前缀边界若落在代理对中间则回退一格，避免 emoji 被两个 Text 各显示半个（R9-P2-4）。
    val stableLength = streamStableLength(text, TAIL_CHUNK)
    val stable = remember(stableLength) {
        if (stableLength == 0) emptyList() else chunkText(text.substring(0, stableLength), TAIL_CHUNK)
    }
    val tail = text.substring(stableLength)
    Column(Modifier.fillMaxWidth()) {
        if (tail.isEmpty() && stable.isNotEmpty()) {
            // 恰好停在块边界：不留一行空尾，把最后一块也交给带光标的纯文本渲染。
            stable.dropLast(1).forEach { block -> StableStreamText(block) }
            PlainStreamText(stable.last(), accent)
        } else {
            stable.forEach { block -> StableStreamText(block) }
            if (tail.isNotEmpty()) PlainStreamText(tail, accent)
        }
    }
}

/** 已提交尾部块：字符串在块边界移动前保持不变，Compose 可跳过重排。 */
@Composable
private fun StableStreamText(text: String) {
    Text(
        text,
        color = C.Ivory,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 流式稳定前缀长度：整块数 × chunk；边界前一位若是高代理项则回退一格，
 * 保证稳定前缀与尾部不会各拿半个 emoji（R9-P2-4）。
 */
internal fun streamStableLength(text: String, chunk: Int): Int {
    if (chunk <= 0) return 0
    var boundary = (text.length / chunk) * chunk
    if (boundary > 0 && text[boundary - 1].isHighSurrogate()) boundary--
    return boundary
}

/** 按字符数切块，但不切断代理对，避免流式时出现半个 emoji（P3-1）。 */
internal fun chunkText(s: String, size: Int): List<String> {
    if (size <= 0 || s.length <= size) return listOf(s)
    val out = ArrayList<String>(s.length / size + 1)
    var i = 0
    while (i < s.length) {
        var end = minOf(i + size, s.length)
        if (end < s.length && s[end - 1].isHighSurrogate()) end++
        out.add(s.substring(i, end))
        i = end
    }
    return out
}

@Composable
private fun PlainStreamText(text: String, accent: Color) {
    // 光标是静态字符，不进无限闪烁动画：每帧重建 AnnotatedString 会让正文
    // 每 110 ms 重新排版一次，正是流式卡顿的一项成本（R4-P1-3）。
    val annotated = remember(text) {
        buildAnnotatedString {
            append(text)
            // 流式纯文本退化路径：同样使用末尾柔和淡入替代方块光标。
            val fadeCount = minOf(6, length)
            for (k in 0 until fadeCount) {
                val pos = length - 1 - k
                val alpha = 0.22f + (k.toFloat() / fadeCount.toFloat()) * 0.70f
                addStyle(SpanStyle(color = C.Ivory.copy(alpha = alpha)), pos, pos + 1)
            }
        }
    }
    Text(annotated, color = C.Ivory, fontSize = 16.sp, lineHeight = 26.sp, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun MdBlockView(
    block: MdBlock,
    first: Boolean,
    caret: Boolean,
    accent: Color,
    base: TextStyle,
) {
    val top = if (first) 0.dp else 10.dp
    when (block) {
        is MdBlock.Heading -> {
            val size = when (block.level) {
                1 -> 21.sp
                2 -> 19.sp
                3 -> 17.sp
                else -> 16.sp
            }
            val style = base.copy(
                fontSize = size,
                lineHeight = (size.value * 1.4f).sp,
                fontWeight = FontWeight.SemiBold,
            )
            val parts = remember(block.text) { MdParser.parseInline(block.text) }
            val caretMark = if (caret) MdCaret(1f, accent) else null
            Text(
                text = buildInlineText(parts, caretMark),
                style = style,
                modifier = Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 16.dp, bottom = 2.dp),
            )
        }

        is MdBlock.Paragraph -> {
            val parts = remember(block.text) { MdParser.parseInline(block.text) }
            val caretMark = if (caret) MdCaret(1f, accent) else null
            Text(
                text = buildInlineText(parts, caretMark),
                style = base,
                modifier = Modifier.fillMaxWidth().padding(top = top),
            )
        }

        is MdBlock.Fence -> {
            Surface(
                color = C.Panel,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 12.dp),
            ) {
                Column(Modifier.padding(vertical = 9.dp)) {
                    if (block.lang.isNotBlank()) {
                        Text(
                            block.lang.uppercase(),
                            color = C.Muted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 0.dp),
                        )
                        Spacer(Modifier.height(5.dp))
                    }
                    val scroll = rememberScrollState()
                    Box(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp)) {
                        Text(
                            block.code,
                            color = C.Ivory,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            fontFamily = FontFamily.Monospace,
                            softWrap = false,
                        )
                    }
                    if (caret) {
                        Text(
                            "\u258d",
                            color = accent,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        is MdBlock.Quote -> {
            Row(
                Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 12.dp).height(IntrinsicSize.Min),
            ) {
                Box(
                    Modifier.width(2.dp).fillMaxHeight().background(C.Muted.copy(alpha = .5f)),
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    block.blocks.forEachIndexed { index, child ->
                        MdBlockView(
                            block = child,
                            first = index == 0,
                            caret = caret && index == block.blocks.lastIndex,
                            accent = accent,
                            base = base,
                        )
                    }
                }
            }
        }

        is MdBlock.Bullet -> {
            Column(
                Modifier.fillMaxWidth().padding(top = top),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                block.items.forEachIndexed { index, item ->
                    ListRow(
                        marker = "\u2022",
                        item = item,
                        caret = caret && index == block.items.lastIndex,
                        accent = accent,
                        base = base,
                    )
                }
            }
        }

        is MdBlock.Numbered -> {
            Column(
                Modifier.fillMaxWidth().padding(top = top),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                block.items.forEachIndexed { index, item ->
                    ListRow(
                        marker = (block.start + index).toString() + ".",
                        item = item,
                        caret = caret && index == block.items.lastIndex,
                        accent = accent,
                        base = base,
                    )
                }
            }
        }

        MdBlock.Rule -> {
            Box(
                Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 12.dp, bottom = 4.dp)
                    .height(1.dp).background(C.Hair),
            )
        }

        is MdBlock.Math -> {
            MathBlockView(
                latex = block.latex,
                first = first,
                caret = caret,
                accent = accent,
            )
        }
    }
}

@Composable
private fun ListRow(
    marker: String,
    item: String,
    caret: Boolean,
    accent: Color,
    base: TextStyle,
) {
    val parts = remember(item) { MdParser.parseInline(item) }
    val caretMark = if (caret) MdCaret(1f, accent) else null
    Row(Modifier.fillMaxWidth()) {
        Text(
            marker,
            color = accent,
            fontSize = 16.sp,
            lineHeight = 26.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(24.dp),
        )
        Text(
            text = buildInlineText(parts, caretMark),
            style = base,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun buildInlineText(parts: List<MdInline>, caret: MdCaret?): AnnotatedString {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(color = C.Blue, textDecoration = TextDecoration.Underline),
    )
    return buildAnnotatedString {
        fun put(list: List<MdInline>, span: SpanStyle) {
            list.forEach { part ->
                when (part) {
                    is MdInline.Text -> withStyle(span) { append(part.text) }
                    is MdInline.Styled -> {
                        var next = span
                        if (part.bold) next = next.merge(SpanStyle(fontWeight = FontWeight.SemiBold))
                        if (part.italic) next = next.merge(SpanStyle(fontStyle = FontStyle.Italic))
                        if (part.strike) next = next.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        put(part.children, next)
                    }
                    is MdInline.Code -> withStyle(
                        span.merge(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                background = C.PanelHigh,
                            ),
                        ),
                    ) { append(part.text) }
                    is MdInline.Math -> withStyle(
                        span.merge(
                            SpanStyle(
                                fontFamily = FontFamily.Serif,
                                fontSize = 15.sp,
                                fontStyle = FontStyle.Italic,
                            ),
                        ),
                    ) { append(MathParser.toUnicodeInline(part.latex)) }
                    is MdInline.Link -> {
                        if (part.url.isBlank()) {
                            put(part.children, span)
                        } else {
                            withLink(LinkAnnotation.Url(part.url, linkStyles)) {
                                put(part.children, span)
                            }
                        }
                    }
                }
            }
        }
        put(parts, SpanStyle())
        if (caret != null) {
            // 官方同款流式柔光渐显：最新吐出的末尾字符柔和淡入，告别生硬方块光标。
            val fadeCount = minOf(6, length)
            for (k in 0 until fadeCount) {
                val pos = length - 1 - k
                val alpha = 0.22f + (k.toFloat() / fadeCount.toFloat()) * 0.70f
                addStyle(SpanStyle(color = C.Ivory.copy(alpha = alpha)), pos, pos + 1)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 五、Compose 渲染：块级公式（Canvas 自绘基线排版）
// ---------------------------------------------------------------------------

private class MBody(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val draw: (DrawScope, Float, Float) -> Unit,
) {
    val height: Float get() = ascent + descent
}

private class MathLayout(
    private val measurer: TextMeasurer,
    private val base: Float,
    private val color: Color,
    private val density: Density,
) {

    private val empty = MBody(0f, 0f, 0f) { _, _, _ -> }

    fun build(latex: String): MBody = row(MathParser.parse(latex), 1f)

    private fun row(nodes: List<MathNode>, scale: Float): MBody {
        val children = ArrayList<MBody>(nodes.size)
        nodes.forEach { node ->
            val body = one(node, scale)
            if (body.width > 0.01f || body.ascent > 0.01f || body.descent > 0.01f) children.add(body)
        }
        if (children.isEmpty()) return empty
        var width = 0f
        var ascent = 0f
        var descent = 0f
        children.forEach {
            width += it.width
            ascent = max(ascent, it.ascent)
            descent = max(descent, it.descent)
        }
        return MBody(width, ascent, descent) { canvas, x, baseline ->
            var cursor = x
            children.forEach {
                it.draw(canvas, cursor, baseline)
                cursor += it.width
            }
        }
    }

    private fun one(node: MathNode, scale: Float): MBody = when (node) {
        is MathNode.Run -> text(node.text, scale, node.kind)
        is MathNode.Row -> row(node.children, scale)
        is MathNode.Frac -> frac(node, scale)
        is MathNode.Sqrt -> sqrt(node, scale)
        is MathNode.Script -> script(node, scale)
        is MathNode.Big -> big(node, scale)
        is MathNode.Space -> MBody((node.em * base * scale).coerceAtLeast(0f), 0f, 0f) { _, _, _ -> }
    }

    private fun text(raw: String, scale: Float, kind: MathKind): MBody {
        if (raw.isEmpty()) return empty
        val style = TextStyle(
            color = color,
            fontSize = (base * scale / (density.density * density.fontScale)).sp,
            fontFamily = FontFamily.Serif,
            fontStyle = if (kind == MathKind.Letter) FontStyle.Italic else FontStyle.Normal,
            fontWeight = when (kind) {
                MathKind.Big -> FontWeight.Medium
                MathKind.Operator -> FontWeight.Normal
                else -> FontWeight.Normal
            },
        )
        val result = measurer.measure(
            text = AnnotatedString(raw),
            style = style,
            softWrap = false,
            maxLines = 1,
            constraints = Constraints(),
        )
        val width = result.size.width.toFloat()
        val baseline = result.getLineBaseline(0)
        val height = result.size.height.toFloat()
        val ascent = baseline
        val descent = (height - baseline).coerceAtLeast(0f)
        return MBody(width, ascent, descent) { canvas, x, y ->
            with(canvas) { drawText(result, topLeft = Offset(x, y - baseline)) }
        }
    }

    private fun frac(node: MathNode.Frac, scale: Float): MBody {
        val num = row(node.num, scale * .96f)
        val den = row(node.den, scale * .96f)
        val gap = base * scale * .10f
        val thick = (base * scale * .05f).coerceAtLeast(1f)
        val axis = base * scale * .26f
        val width = max(num.width, den.width) + base * scale * .18f
        val numBaseline = -axis - thick / 2f - gap - num.descent
        val denBaseline = -axis + thick / 2f + gap + den.ascent
        val ascent = axis + thick / 2f + gap + num.height
        val descent = max(-axis + thick / 2f + gap + den.height, base * scale * .10f)
        return MBody(width, ascent, descent) { canvas, x, baseline ->
            val left = x + (width - max(num.width, den.width)) / 2f
            canvas.drawLine(
                color = color.copy(alpha = .9f),
                start = Offset(left, baseline - axis),
                end = Offset(left + max(num.width, den.width), baseline - axis),
                strokeWidth = thick,
            )
            num.draw(canvas, x + (width - num.width) / 2f, baseline + numBaseline)
            den.draw(canvas, x + (width - den.width) / 2f, baseline + denBaseline)
        }
    }

    private fun sqrt(node: MathNode.Sqrt, scale: Float): MBody {
        val body = row(node.body, scale)
        val index = node.index?.let { row(it, scale * .55f) }
        val pad = base * scale * .09f
        val indexWidth = index?.width ?: 0f
        val radicalWidth = base * scale * .5f
        val stroke = (base * scale * .055f).coerceAtLeast(1f)
        val ascent = body.ascent + pad * 1.6f
        val descent = body.descent + pad * .3f
        val width = indexWidth + radicalWidth + body.width + base * scale * .18f
        return MBody(width, ascent, descent) { canvas, x, baseline ->
            val start = x + indexWidth
            val top = baseline - ascent + stroke
            val path = Path().apply {
                moveTo(start + radicalWidth * .05f, baseline - body.ascent * .34f)
                lineTo(start + radicalWidth * .34f, baseline - body.ascent * .08f)
                lineTo(start + radicalWidth, top)
                lineTo(x + width, top)
            }
            canvas.drawPath(path, color = color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
            body.draw(canvas, start + radicalWidth, baseline)
            index?.let { it.draw(canvas, x, baseline - ascent + it.height) }
        }
    }

    private fun script(node: MathNode.Script, scale: Float): MBody {
        val baseBody = row(node.base, scale)
        val sup = node.sup?.let { row(it, scale * .68f) }
        val sub = node.sub?.let { row(it, scale * .68f) }
        val shiftUp = base * scale * .42f
        val shiftDown = base * scale * .30f
        val tailWidth = max(sup?.width ?: 0f, sub?.width ?: 0f)
        val width = baseBody.width + tailWidth + base * scale * .03f
        val ascent = max(baseBody.ascent, shiftUp + (sup?.ascent ?: 0f) + (sup?.descent ?: 0f))
        val descent = max(baseBody.descent, (sub?.height ?: 0f) - shiftDown)
        return MBody(width, ascent, descent) { canvas, x, baseline ->
            baseBody.draw(canvas, x, baseline)
            sup?.draw(canvas, x + baseBody.width, baseline - shiftUp)
            sub?.draw(canvas, x + baseBody.width, baseline + shiftDown)
        }
    }

    private fun big(node: MathNode.Big, scale: Float): MBody {
        val symbol = text(node.symbol, scale * 1.5f, MathKind.Big)
        val above = node.above?.let { row(it, scale * .6f) }
        val below = node.below?.let { row(it, scale * .6f) }
        val gap = base * scale * .08f
        val innerWidth = max(symbol.width, max(above?.width ?: 0f, below?.width ?: 0f)) + base * scale * .12f
        val ascent = (above?.height ?: 0f) + (if (above != null) gap else 0f) + symbol.ascent
        val descent = symbol.descent + (if (below != null) gap else 0f) + (below?.height ?: 0f)
        return MBody(innerWidth, ascent, descent) { canvas, x, baseline ->
            symbol.draw(canvas, x + (innerWidth - symbol.width) / 2f, baseline)
            above?.draw(canvas, x + (innerWidth - above.width) / 2f, baseline - symbol.ascent - gap - above.descent)
            below?.draw(canvas, x + (innerWidth - below.width) / 2f, baseline + symbol.descent + gap + below.ascent)
        }
    }
}

@Composable
private fun MathBlockView(latex: String, first: Boolean, caret: Boolean, accent: Color) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val color = C.Ivory
    val basePx = with(density) { 17.sp.toPx() }
    val layout = remember(latex, color, basePx, density) {
        MathLayout(measurer, basePx, color, density).build(latex)
    }
    Column(Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 12.dp)) {
        if (layout.width > 0.5f && layout.height > 0.5f) {
            val widthDp = with(density) { layout.width.toDp() }
            val heightDp = with(density) { layout.height.toDp() }
            val scroll = rememberScrollState()
            Box(
                Modifier.fillMaxWidth().horizontalScroll(scroll).padding(vertical = 6.dp),
            ) {
                Canvas(Modifier.size(widthDp, heightDp)) {
                    layout.draw(this, 0f, layout.ascent)
                }
            }
        } else {
            val parts = remember(latex) { listOf<MdInline>(MdInline.Math(latex)) }
            Text(buildInlineText(parts, null), color = C.Ivory, fontSize = 16.sp)
        }
        if (caret) {
            Text(
                "\u258d",
                color = accent,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
