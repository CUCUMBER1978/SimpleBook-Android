package com.simplebook

import android.app.Notification
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import com.simplebook.data.Db
import com.simplebook.data.importStatement
import com.simplebook.data.importReceipt
import com.simplebook.data.receiptKey
import com.simplebook.data.previewStatement
import com.simplebook.parser.StatementFiles
import com.simplebook.parser.StatementParser
import com.simplebook.parser.PendingPayment
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.service.PaymentNotificationService
import com.simplebook.util.Prefs
import java.security.MessageDigest

/** 单独运行的只读校验。用摘要比较升级前后的记录，日志不包含账单内容。 */
internal fun ledgerDigest(context: Context): String {
    val file = context.getDatabasePath("simplebook.db")
    check(file.isFile)
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        val digest = MessageDigest.getInstance("SHA-256")
        db.rawQuery("PRAGMA quick_check", null).use { check(it.moveToFirst() && it.getString(0) == "ok") }
        db.rawQuery("SELECT id,amount,type,category,note,source,time FROM records ORDER BY id", null).use { c ->
            while (c.moveToNext()) for (i in 0 until c.columnCount) {
                val bytes = c.getString(i).toByteArray()
                digest.update(bytes.size.toString().toByteArray())
                digest.update(':'.code.toByte())
                digest.update(bytes)
            }
        }
        return "records checksum=" + digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal fun checkRecognition(context: Context, report: StringBuilder) {
    val wx = "com.tencent.mm"
    val now = System.currentTimeMillis()
    fun paid(merchant: String = "", serial: String = "", pkg: String = wx, amount: String = "16.50"): PaymentInfo {
        val text = "付款成功\n实付金额 ¥$amount" +
            (if (merchant.isBlank()) "" else "\n商户名称：$merchant") +
            (if (serial.isBlank()) "" else "\n交易单号：$serial")
        val result = checkNotNull(PaymentParser.parseScreen(pkg, text)) { "synthetic paid: $text" }
        return result.copy(reference = PaymentEvidence.reference(text, result))
    }
    val one = paid("瑞幸咖啡", "420000201101000011112222")
    val two = paid("瑞幸咖啡", "420000201101000011112223")
    val shop = paid("京东大药房", pkg = "com.jingdong.app.mall")
    val bank = paid().copy(source = "招商银行")
    check(one.reference != null && two.reference != one.reference)

    val pending = PendingPayment(paid())
    check(pending.merge(paid(serial = "420000201101000011112222")))
    check(pending.info.reference == one.reference && !pending.merge(two))
    check(!PendingPayment(paid()).merge(paid().copy(category = "转账", guessed = true)))
    Db(context, null).use { db ->
        val id = db.capture(bank, now).id
        check(db.capture(one, now + 300).updated)
        check(db.capture(one, now + 700).id < 0)
        check(db.capture(two, now + 1200).id > 0)
        check(db.capture(paid("瑞幸咖啡", pkg = "com.eg.android.AlipayGphone"), now + 1500).id > 0)
        check(db.count() == 3L && db.getById(id)?.category == "餐饮")
        check(db.capture(one, now + 86400_000).id < 0)
    }
    Db(context, null).use { db ->
        val id = db.capture(bank, now).id
        val transfer = paid().copy(category = "转账", guessed = true, basis = "转账")
        check(db.capture(transfer, now + 500).updated && db.getById(id)?.category == "转账")
    }
    Db(context, null).use { db ->
        val row = db.capture(one.copy(merchant = null, category = "转账", basis = "转账"), now)
        check(row.id > 0 && db.capture(two.copy(type = 1, category = "红包"), now + 800).id > 0)
        db.update(checkNotNull(db.getById(row.id)).copy(type = 1, category = "其他收入"))
        check(db.capture(one, now + 3500).id < 0)
    }
    Db(context, null).use { db ->
        val first = db.capture(paid(), now)
        val editing = checkNotNull(db.getById(first.id))
        check(db.capture(shop, now + 1000).updated)
        val merged = db.update(editing.copy(time = now + 5000), initial = editing)
        check(merged.category == "医疗" && "京东大药房" in merged.note && merged.time == now + 5000)
    }
    for (edit in listOf(true, false)) Db(context, null).use { db ->
        val id = db.capture(paid("瑞幸咖啡"), now).id
        if (edit) db.update(checkNotNull(db.getById(id)).copy(category = "教育"))
        check(db.capture(one, now + 35_000).id < 0)
        check(db.capture(two, now + 60_000).id > 0)
        check(db.capture(one, now + 240_000).id < 0)
        check(db.count() == 2L && db.getById(id)?.category == if (edit) "教育" else "餐饮")
    }
    Db(context, null).use { db ->
        val raw = "待对方确认收款\n¥16.50"
        val simple = checkNotNull(PaymentParser.parseScreen(wx, raw))
        val rent = checkNotNull(PaymentParser.parseScreen(wx, raw + "\n转账说明：房租"))
        val id = db.capture(simple, now).id
        check(db.capture(rent, now + 500).updated && db.getById(id)?.category == "居住")
        check(db.classificationBasis(id) == "转账用途")
        check(db.capture(simple, now + 600).id < 0)
        check(db.capture(simple.copy(type = 1, category = "红包"), now + 700).id == Db.PACKET_CONFLICT)
        check(db.capture(one, now + 900).id > 0 && db.count() == 2L)
    }
    report.appendLine("Bank-first reconciliation, late references, equal transfers and stale editor: OK")

    Db(context, null).use { db ->
        val id = db.capture(one, now).id
        check(id > 0)
        check(db.capture(one, now + 200).id < 0)
        check(db.capture(two, now + 500).id > 0)
        check(db.capture(one, now + 3600_000).id < 0)
        check(db.capture(paid("中国移动"), now + 900).id > 0)
        check(db.capture(bank, now + 1200).id < 0)
        check(db.capture(paid("瑞幸咖啡", pkg = "com.eg.android.AlipayGphone"), now + 1400).id > 0)
        check(db.count() == 4L)
        check(db.classificationBasis(id) == "商户")
        check(db.delete(id))
        check(db.classificationBasis(id) == null)
        db.clearAll()
        db.readableDatabase.rawQuery("SELECT count(*) FROM recognition", null).use { check(it.moveToFirst() && it.getInt(0) == 0) }
    }
    Db(context, null).use { db ->
        val id = db.capture(bank, now).id
        check(db.capture(paid(amount = "23.00"), now + 100).id > 0)
        val supplemented = db.capture(shop, now + 6000)
        check(supplemented.id == id && supplemented.updated && supplemented.info?.category == "医疗") { "$supplemented" }
        check(db.getById(id)?.source == "招商银行")
        check(db.capture(paid(), now + 8000).id < 0)
        check(db.count() == 2L)
        val id2 = db.capture(paid(amount = "28.00"), now + 9000).id
        db.batch(setOf(id2), "教育", 0)
        check(db.capture(paid("瑞幸咖啡", amount = "28.00"), now + 9700).id < 0)
        check(db.getById(id2)?.category == "教育")
    }
    Db(context, null).use { db ->
        val id = db.capture(paid(), now).id
        val original = checkNotNull(db.getById(id))
        db.update(original.copy(category = "居住"), true)
        check(db.capture(shop, now + 3000).id < 0)
        check(db.getById(id)?.category == "居住")
        check(db.capture(paid(amount = "101.00"), now).id > 0)
        check(!db.capture(paid("瑞幸咖啡", amount = "101.00"), now + 31000).updated)
    }
    report.appendLine("References, equal payments, channel merge, manual locks, cascade: OK")

    Db(context, null).use { db ->
        val unknown = paid("甲乙科技有限公司")
        check(!unknown.guessed)
        for (i in 1..3) {
            val id = db.capture(unknown, now + 200_000L * i).id
            check(id > 0)
            val record = checkNotNull(db.getById(id))
            check(Prefs.recordMerchant(record) == unknown.merchant)
            db.update(record.copy(category = if (i == 3) "交通" else "教育"), true)
            val predicted = db.applyHistory(unknown)
            if (i == 2) {
                check(predicted.category == "教育" && predicted.basis == "历史纠正")
                check(db.applyHistory(unknown.copy(category = "医疗", basis = "商品", guessed = true)).category == "医疗")
                check(db.applyHistory(unknown.copy(merchant = "甲丙科技有限公司")) == unknown.copy(merchant = "甲丙科技有限公司"))
                check(db.applyHistory(unknown.copy(category = "退款", type = 1)).category == "退款")
            } else check(predicted == unknown)
        }
        check(!Prefs.canRemember("美团") && !Prefs.canRemember("北京三快在线科技有限公司"))
    }
    report.appendLine("Confirmed corrections, conflict handling and precedence: OK")
    Db(context, null).use { db ->
        val info = paid("甲乙科技有限公司")
        repeat(2) {
            val id = db.insert(info.amount, 0, info.category, info.note, info.source, now + it)
            db.update(checkNotNull(db.getById(id)).copy(category = "教育"), true)
        }
        check(db.applyHistory(info).category == "教育")
        db.clearAll()
        check(db.applyHistory(info) == info)
    }
    val csv = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注\n" +
        "2025-03-04 18:03:12,商户消费,瑞幸咖啡,拿铁,支出,16.50,零钱,支付成功,420000201101000011112222,/,/\n" +
        "2025-03-04 18:03:15,商户消费,瑞幸咖啡,拿铁,支出,16.50,零钱,支付成功,420000201101000011112223,/,/\n" +
        "2025-03-04 18:03:21,商户消费,瑞幸咖啡,拿铁,支出,16.50,零钱,支付失败,420000201101000011112224,/,/"
    val statement = checkNotNull(StatementParser.parse(StatementFiles.rows(csv.byteInputStream())))
    check(statement.entries.size == 2 && statement.skipped == 1)
    Db(context, null).use { db ->
        val plan = db.previewStatement(statement)
        check(db.count() == 0L && plan.entries.size == 2)
        check(db.importStatement(plan, setOf(0, 1)) == 2 && db.count() == 2L)
        check(db.importStatement(plan, setOf(0, 1)) == 0)
        check(db.previewStatement(statement).duplicates == 2)
        db.clearAll()
        check(db.capture(one, now).id > 0)
        check(db.importStatement(plan, setOf(0, 1)) == 1)
        check(db.all().all { it.category == "餐饮" })
    }
    for (reversed in listOf(false, true)) Db(context, null).use { db ->
        val file = if (reversed) statement.copy(entries = statement.entries.reversed()) else statement
        val older = statement.entries[0]
        val newer = statement.entries[1]
        val old = db.capture(older.payment.copy(reference = null), older.time)
        val plan = db.previewStatement(file)
        check(plan.duplicates == 1 && plan.entries == listOf(newer))
        check(db.importStatement(plan, setOf(0)) == 1 && db.count() == 2L)
        check(db.getById(old.id)?.time == older.time && db.previewStatement(file).entries.isEmpty())
        check(db.importStatement(plan, setOf(0)) == 0)
        db.clearAll()
        // 同号优先于时间相同的另一笔同额付款。
        db.capture(older.payment, newer.time)
        val second = db.previewStatement(file)
        check(second.duplicates == 1 && second.entries == listOf(newer))
        check(db.importStatement(second, emptySet()) == 0)
        check(db.importStatement(second, setOf(0)) == 1)
    }
    report.appendLine("Statement preview, one-to-one matching, selected records, race protection and repeat import: OK")

    val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(Color.WHITE)
    val fileOne = receiptKey(bitmap)
    check(fileOne == receiptKey(bitmap))
    bitmap.setPixel(1024, 1832, Color.BLACK)
    val fileTwo = receiptKey(bitmap)
    check(fileOne != fileTwo)
    bitmap.recycle()
    val pictureText = "微信支付\n付款成功\n¥16.50\n商户名称：瑞幸咖啡\n交易单号：420000201101000011112222"
    val scan = PaymentReading.read("screenshot", pictureText)
    val receipt = checkNotNull(scan.retry("screenshot", scan).payment)
    val wallet = checkNotNull(PaymentEvidence.receiptWallet(pictureText, receipt))
    check(wallet.reference == one.reference)
    Db(context, null).use { db ->
        val id = db.importReceipt(receipt, now, fileOne, wallet)
        check(id > 0 && db.importReceipt(receipt, now, fileTwo, wallet) < 0)
        check(db.capture(one, now + 86400_000L).id < 0)
        check(db.capture(two, now + 500L).id > 0)
        check(db.delete(id))
        check(db.importReceipt(receipt, now, fileOne, wallet) > 0)
        db.clearAll()
        check(db.capture(one, now).id > 0 && db.importReceipt(receipt, now, fileOne, wallet) < 0)
        check(db.count() == 1L)
        db.clearAll()
        val noId = receipt.copy(reference = null)
        check(db.importReceipt(noId, now, fileOne, null) > 0)
        check(db.importReceipt(noId, now + 20_000L, fileOne, null) < 0)
        check(db.importReceipt(noId, now + 20_000L, fileTwo, null) > 0)
        check(db.count() == 2L)
    }
    report.appendLine("Local image fingerprint, statement number, receipt import and equal amounts: OK")

    Db(context, null).use { helper ->
        SQLiteDatabase.create(null).use { db ->
            db.execSQL("CREATE TABLE records (id INTEGER PRIMARY KEY, amount REAL, type INTEGER, category TEXT, note TEXT, source TEXT, time INTEGER)")
            db.execSQL("INSERT INTO records VALUES (1, 7.50, 0, '餐饮', '测试', '手动', 100)")
            helper.onUpgrade(db, 1, 2)
            db.rawQuery("SELECT * FROM records", null).use { check(it.count == 1 && it.moveToFirst() && it.getString(4) == "测试") }
            db.rawQuery("SELECT * FROM recognition", null).use { check(it.count == 0) }
        }
    }
    report.appendLine("Schema 1 -> 2 preserves existing records: OK")

    val body = "支付成功，支付金额：¥16.50，商户名称：瑞幸咖啡"
    fun mock() = Notification().apply {
        this.`when` = now
        extras = Bundle().apply {
            putCharSequence(Notification.EXTRA_TITLE, "微信支付")
            putCharSequence(Notification.EXTRA_TEXT, body)
        }
    }
    fun decode(n: Notification, pkg: String = wx, posted: Long = now) =
        PaymentNotificationService.decode(pkg, n, posted, now)
    val valid = checkNotNull(decode(mock()))
    check(valid.category == "餐饮" && valid.merchant == "瑞幸咖啡" && valid.amount == 16.50)
    check(decode(mock(), "com.simplebook") == null)
    check(decode(mock(), posted = now - 100_000) == null)
    check(decode(mock().apply { flags = Notification.FLAG_GROUP_SUMMARY }) == null)
    check(decode(mock().apply { category = Notification.CATEGORY_MESSAGE }) == null)
    check(decode(mock().apply { extras.putString(Notification.EXTRA_BIG_TEXT, "支付失败，支付金额：¥16.50") }) == null)
    check(decode(mock().apply { extras.putString(Notification.EXTRA_TEXT, "内容已隐藏") }) == null)
    check(decode(mock().apply { extras.putString(Notification.EXTRA_MESSAGES, "ignored") }) == null)
    check(decode(mock().apply { extras.putString(Notification.EXTRA_TITLE, "普通联系人") }) == null)
    check(decode(mock().apply { extras.putString(Notification.EXTRA_TEXT, "验证码 123456，$body") }) == null)
    report.appendLine("Notification extras, source filtering, stale and hidden notifications: OK")
}

/** 大批量补记的慢路径。只使用构造的数据和 SQLite 内存库，不读手机中的原账本。 */
internal fun checkLargeStatement(context: Context, report: StringBuilder) {
    val count = 10000
    val input = buildString {
        appendLine("交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注")
        for (i in 0 until count) {
            val time = "2025-03-" + (i / 1440 + 10) + " " + (i / 60 % 24).toString().padStart(2, '0') +
                ":" + (i % 60).toString().padStart(2, '0') + ":05"
            val item = if (i % 2 == 0) "美团单车,骑行费" else "瑞幸咖啡,拿铁"
            appendLine("$time,商户消费,$item,支出,16.50,零钱,支付成功,42000020110100001111${i+100000},/,/")
        }
    }.toByteArray()
    val start = android.os.SystemClock.elapsedRealtime()
    val parsed = checkNotNull(StatementParser.parse(StatementFiles.rows(input.inputStream())))
    check(parsed.entries.size == count && parsed.skipped == 0)
    for ((i, e) in parsed.entries.withIndex()) {
        check(e.payment.category == if (i % 2 == 0) "交通" else "餐饮")
        check(e.payment.reference != null)
    }
    val decoded = android.os.SystemClock.elapsedRealtime()
    Db(context, null).use { db ->
        val plan = db.previewStatement(parsed)
        check(plan.duplicates == 0 && plan.entries.size == count && db.count() == 0L)
        check(db.importStatement(plan, plan.entries.indices.toSet()) == count)
        val imported = android.os.SystemClock.elapsedRealtime()
        val repeat = db.previewStatement(parsed)
        check(repeat.entries.isEmpty() && repeat.duplicates == count && db.count() == count.toLong())
        val matched = android.os.SystemClock.elapsedRealtime()
        report.appendLine("$count rows · decode ${decoded - start}ms · import ${imported - decoded}ms · duplicate scan ${matched - imported}ms OK")
    }
}
