package com.simplebook.parser

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** 仅消费用户选中文件的表格值。不执行公式，不跟随链接，不解压到文件系统。 */
internal object StatementFiles {
    private const val MB = 1024 * 1024
    private const val MAX_ROWS = 10_100
    private const val MAX_COLUMNS = 40
    private const val MAX_CELL = 4096
    private const val SHARED = "xl/sharedStrings.xml"
    private const val FIRST = "xl/worksheets/sheet1.xml"
    private const val WORKBOOK = "xl/workbook.xml"

    fun rows(stream: InputStream): List<List<String>> {
        val data = stream.bounded(8 * MB)
        require(data.isNotEmpty())
        if (data.size >= 4 && data[0] == 80.toByte() && data[1] == 75.toByte()) return xlsx(data)
        val content = try {
            data.decode(Charsets.UTF_8)
        } catch (_: CharacterCodingException) {
            data.decode(Charset.forName("GB18030"))
        }
        require('\u0000' !in content)
        return csv(content.removePrefix("\uFEFF"))
    }

    private fun ByteArray.decode(charset: Charset) = charset.newDecoder().decode(ByteBuffer.wrap(this)).toString()

    private fun InputStream.bounded(max: Int, keep: Boolean = true, count: (Int) -> Unit = {}): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var length = 0
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            require(n > 0)
            length += n
            require(length <= max)
            if (keep) output.write(buffer, 0, n)
        }
        count(length)
        return output.toByteArray()
    }

    // 兼容逗号、双引号转义、单元格内换行和账单开头的多行说明。
    private fun csv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        var quoted = false
        var closedQuote = false
        val field = StringBuilder()
        fun finishField() {
            require(row.size < MAX_COLUMNS)
            row.add(field.toString())
            field.setLength(0)
            closedQuote = false
        }
        fun finishRow() {
            finishField()
            require(rows.size < MAX_ROWS)
            if (row.any(String::isNotBlank)) rows.add(row)
            row = ArrayList()
        }
        var i = 0
        while (i < text.length) {
            val ch = text[i++]
            when {
                quoted && ch == '"' && text.getOrNull(i) == '"' -> { field.append('"'); i++ }
                quoted && ch == '"' -> { quoted = false; closedQuote = true }
                quoted -> field.append(ch)
                ch == ',' -> finishField()
                ch == '\r' || ch == '\n' -> {
                    finishRow()
                    if (ch == '\r' && text.getOrNull(i) == '\n') i++
                }
                closedQuote -> require(ch.isWhitespace())
                ch == '"' && field.isBlank() -> { field.setLength(0); quoted = true }
                else -> field.append(ch)
            }
            require(field.length <= MAX_CELL)
        }
        require(!quoted)
        if (field.isNotEmpty() || row.isNotEmpty() || closedQuote) finishRow()
        return rows
    }

    private fun xlsx(data: ByteArray): List<List<String>> {
        val parts = mutableMapOf<String, ByteArray>()
        var remaining = 28 * MB
        var files = 0
        ZipInputStream(data.inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(++files <= 256)
                val keep = name == SHARED || name == FIRST || name == WORKBOOK
                val part = zip.bounded(minOf(remaining, 18 * MB), keep) { remaining -= it }
                if (keep) require(parts.put(name, part) == null)
            }
        }
        val shared = ArrayList<String>()
        val rows = ArrayList<List<String>>()
        // 数值日期只按 1900 日期系统解释，避免误记相差四年的交易。
        parts[WORKBOOK]?.let {
            require(!Regex("""date1904\s*=\s*["'](?:true|1)["']""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it.decode(Charsets.UTF_8)))
        }
        parts[SHARED]?.let { parseXml(it, SheetHandler(shared, rows, strings = true)) }
        parseXml(requireNotNull(parts[FIRST]), SheetHandler(shared, rows, strings = false))
        return rows
    }

    private fun parseXml(bytes: ByteArray, handler: SheetHandler) {
        val xml = bytes.decode(Charsets.UTF_8).removePrefix("\uFEFF")
        require('\u0000' !in xml && "<!DOCTYPE" !in xml && "<!ENTITY" !in xml)
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        parser.parse(InputSource(StringReader(xml)), handler)
    }

    private class SheetHandler(
        val shared: MutableList<String>, val rows: MutableList<List<String>>, val strings: Boolean
    ) : DefaultHandler() {
        private var row: MutableList<String>? = null
        private var kind = ""
        private var column = -1
        private var collecting = false
        private var inString = false
        private var depth = 0
        private val value = StringBuilder()

        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            throw SAXException("External entities are disabled")

        override fun startElement(uri: String?, localName: String, qName: String?, attrs: Attributes) {
            require(++depth < 80)
            if (strings) {
                if (localName == "si") { inString = true; value.setLength(0) }
                if (localName == "t" && inString) collecting = true
                return
            }
            when (localName) {
                "row" -> { require(row == null); row = ArrayList() }
                "c" -> {
                    val fields = requireNotNull(row)
                    val ref = attrs.getValue("r").orEmpty()
                    val letters = ref.takeWhile { it in 'A'..'Z' }
                    require(letters.length <= 2)
                    column = if (ref.isEmpty()) fields.size
                        else letters.fold(0) { n, ch -> n * 26 + (ch - 'A') + 1 } - 1
                    require(column in fields.size until MAX_COLUMNS)
                    kind = attrs.getValue("t").orEmpty()
                    value.setLength(0)
                }
                "t", "v" -> if (column >= 0) collecting = true
                "f" -> throw SAXException("Expected an exported statement with literal values")
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (collecting) {
                require(value.length + length <= MAX_CELL)
                value.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String, qName: String?) {
            depth--
            if (localName == "t" || localName == "v") collecting = false
            if (strings) {
                if (localName == "si") {
                    require(shared.size < 120_000)
                    shared.add(value.toString())
                    inString = false
                }
                return
            }
            when (localName) {
                "c" -> {
                    val fields = requireNotNull(row)
                    while (fields.size < column) fields.add("")
                    val literal = value.toString()
                    fields.add(if (kind == "s") shared[literal.toInt()] else literal)
                    column = -1
                }
                "row" -> {
                    require(rows.size < MAX_ROWS)
                    val fields = requireNotNull(row)
                    if (fields.any(String::isNotBlank)) rows.add(fields)
                    row = null
                }
            }
        }
    }
}
