import com.simplebook.parser.StatementFiles
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun main() {
    var passed = 0
    fun read(bytes: ByteArray) = StatementFiles.rows(bytes.inputStream())
    fun ok(condition: Boolean) { check(condition); passed++ }
    fun reject(bytes: ByteArray) = ok(runCatching { read(bytes) }.isFailure)
    val csv = "说明\r\n交易时间,交易类型,交易对方,金额(元)\r\n\"2026-08-21 08:21:30\",商户消费,\"餐厅,分店\"\"一号\"\"\n2楼\",\"1,295.02\"\r\n"
    for (charset in listOf(Charsets.UTF_8, charset("GB18030"))) {
        val rows = read(csv.toByteArray(charset))
        ok(rows.size == 3 && rows[1].first() == "交易时间")
        ok(rows.last()[2] == "餐厅,分店\"一号\"\n2楼" && rows.last()[3] == "1,295.02")
    }
    ok(read("\uFEFF表头,金额\n测试,12.3".toByteArray()).first()[0] == "表头")
    ok(read("a,,c,\nb,b,\"c\"  ,".toByteArray()).all { it.size == 4 && it[3].isEmpty() })
    reject(ByteArray(0))
    reject("a,b,\"c".toByteArray())
    reject("a,\"b\"c".toByteArray())
    reject("n,".repeat(50).toByteArray())
    reject("a\n".repeat(11_000).toByteArray())
    reject("a".repeat(5_000).toByteArray())

    fun book(sheet: String, shared: String = "<sst/>", workbook: String = "<workbook/>"): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in mapOf("xl/worksheets/sheet1.xml" to sheet, "xl/sharedStrings.xml" to shared,
                "xl/workbook.xml" to workbook, "xl/a.xml" to "ignored")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
    val sheet = """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="inlineStr"><is><t>实付</t></is></c></row>
        <row r="2"><c r="A2"><v>45600.5</v></c><c r="B2" t="s"><v>1</v></c><c r="C2"><v>12.30</v></c></row>
        </sheetData></worksheet>"""
    val shared = "<sst><si><t>交易时间</t></si><si><r><t>星</t></r><r><t>巴克</t></r></si></sst>"
    ok(read(book(sheet, shared)) == listOf(listOf("交易时间", "", "实付"), listOf("45600.5", "星巴克", "12.30")))
    reject(book(sheet))
    reject(book(sheet, shared, """<workbook><workbookPr date1904="1"/></workbook>"""))
    reject(book(sheet.replace("C1", "XFD1"), shared))
    reject(book(sheet.replace("<v>0", "<f>1+1</f><v>0"), shared))
    reject(book("<!DOCTYPE sheet><worksheet/>"))
    reject(book("<!ENTITY foo 'fake'><worksheet/>"))
    println("Statement files: $passed passed")
}
