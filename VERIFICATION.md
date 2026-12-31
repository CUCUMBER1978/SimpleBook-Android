# 简记账 3.1.1 验证记录

## 安装包

- Android 包名为 `com.simplebook`，版本为 3.1.1（42），最低 Android 7.0。
- 安装包为 `SimpleBook-Android-v3.1.1-debug.apk`，SHA-256 为 `609f7e79a37d80dfcc55fa02090552b11ab4ea3bc4f7a2970f7eb189c750036b`。
- v3.1.1 的签名证书 SHA-256 为 `29fc014250570e8ab21b6ee7b7a2cc4005570e4ce483077d69ce51ce6e65c43c`。
- GitHub 公开版 v2.8.7 的签名证书 SHA-256 为 `7075323e059c5b7f08ba2d477478426e1d3b5827f2fa39f5c789a6a10a5fae0b`。两版签名不同，无法直接覆盖安装。请保留原应用和数据。[Android 应用签名说明](https://developer.android.com/studio/publish/app-signing)

## 测试范围

在 Android 16 真机上核对了同签名升级、账本完整性、安装包摘要和无障碍服务连接。v3.1.0 的设备测试覆盖了 9 套解析、31 张图片、数据迁移、账单选择预览、手动纠正和大批量导入。v3.1.1 在断网的 Android 17 模拟器中复测了解析、图片、数据库行为和一万行导入。

深色图片曾出现货币符号与金额首位同时漏读的情况。v3.1.1 先调整深色图片的明暗，必要时改变字号或对比度复查。若主金额只剩一行无单位的数字，必须两遍都能确认金额和收支方向。对退款标题形近字的纠错要求人民币主金额与退款金额字段完全一致。

公开测试采用示例数据，可以在独立测试设备上运行。测试没有涉及真实支付或登录银行账号。结果仅说明已覆盖样例和测试环境的表现，无法据此推断全部交易的识别准确率。


## 跨应用流程

在隔离的 Android 17 模拟器里使用 3.1.0 和 3.1.1 测试副本及三个本地样例应用。测试副本仅将三个来源的包名指向模拟商店、钱包和银行。交付版本不包含这些测试来源。两个版本分别核对无障碍事件、受保护窗口、图片识别、系统通知及最终数据库的 19 个步骤，均得到预期的 9 笔记录。

- 模拟商店显示 16.50 元的咖啡结算页时不写入。钱包付款成功后归为餐饮。同一单号再次出现仍为一笔，不同单号的同额付款另计一笔。
- 先出现付款成功随后被取消的页面没有入账。迟到的手机充值说明补成通讯。收款与转账分开处理，实际退回 3.20 元，原支付金额 16.50 元没有重复入账。转账说明写明房租时归为居住。
- 待本人确认收款、信用卡还款、历史支付、多笔列表、只有受保护图片的页面和支付失败通知均未记账。纯图片上的地铁乘车码归为交通。
- 书店通知归教育。33 元的银行扣款先记为其他，钱包随后提供药房名称，原记录补为医疗，账本仍只有一笔对应支出。

3.1.1 又增加 7 次核对，合计 26 个检查点。退款申请没有入账。工资、含优惠的地铁实付、付款后迅速跳回商店的咖啡消费、没有商家信息的付款分别归为工资、交通、餐饮和其他。连续展示的两张纯图片深色回执分别记录为 2.50 元和 12.50 元的交通支出。合成账本最终为 15 笔，逐行核对金额、方向和分类都符合预期。

## 可复核的验证

| 检查项 | 结果 |
| --- | --- |
| 3.1.1 电脑端 Kotlin 与 Android 17 解析回归 | 各运行 9 套相同样例，全部通过。共 9,360 项，重复运行不重复计数 |
| 3.1.0 真机、3.1.1 模拟器的图片识别 | 31 张合成图全部符合预期，含深浅背景、不同字号、收支方向相反的同额结果和应跳过的页面 |
| 3.1.1 金额图 | 另加 21 张全部符合预期。11 个不同金额含 0.01 元、2.50 元、12.50 元和带千位分隔符的金额。另有同一实付在 5 种字号与深浅两种底色下的 10 张对照图 |
| 电脑端语言与时区 | 中文上海、土耳其文伊斯坦布尔、英文洛杉矶和阿拉伯文开罗，各 9 套通过 |
| SQLite 内存账本 | 单号优先、同额分笔、银行先到、商家后到、迟到补全、用户编辑锁、旧账本升级和删除后清理均通过 |
| 手动选图 | 校验相同像素、相同流水号和同金额不同图片，覆盖截图与钱包两种先后顺序，验证删除后能再次导入 |
| 账单选择器与预览 | 7 行合成 CSV 排除 1 行失败和 1 行重复，预览含 4 笔支出 141.20 元、1 笔退款 5.50 元。取消一笔 23.20 元后支出变成 118.00 元。退出时未写正式账本，并已删除测试文件 |
| 手动备注与权限 | 备注填 12306 自动归为交通，改选餐饮后再次编辑备注仍保留手选分类。通知补记说明可正常取消，系统通知使用权仍关闭 |
| 大批量导入 | 10,000 行合成交易，金额相同，单号各异。分类正确，全部写入内存库，再次预览全部识别为重复。3.1.0 真机一次测量中解析 4349 毫秒、预览与写入 599 毫秒、再次查重 182 毫秒 |
| 权限与安装 | 验证签名、版本与安装文件摘要。安装包没有 INTERNET、READ_SMS、READ_CONTACTS、RECORD_AUDIO 权限 |
| 构建和静态检查 | 两个调试安装包构建成功，Android Lint 按本项目配置未报告问题 |

### 回归用例分布

| 测试文件 | 检查数 | 主要覆盖范围 |
| --- | ---: | --- |
| PaymentCheck | 5,373 | 成交、实付、优惠、转账、红包、图片重试、页面噪声 |
| MerchantCheck | 2,034 | 商户、商品、账单类别、类别码、混合订单、隐私过滤 |
| StatementCheck | 699 | 新旧账单表头、时间、金额、退款配对与乱序表头 |
| TransactionCheck | 562 | 支出、收入、工资、红包、退回与不计收支 |
| NoticeCheck | 276 | 来源、银行卡动账、过期、摘要、促销、失败及方向矛盾 |
| BoundaryCheck | 235 | 代付、转发、备注、商品面值、识别错字、同图矛盾与核对草稿 |
| EvidenceCheck | 106 | 单号摘要、快速离开结果页、跨渠道补全、结算过期、截图时间和备注 |
| TransferPurposeCheck | 56 | 转账用途、冲突、人名与借还款 |
| StatementFilesCheck | 19 | CSV 编码及引号、XLSX 共享字符串、类型和解析限制 |

包含 5,000 组随机拼接的支付文本、1,000 组随机商户字段和 500 组乱序表头。这些用例用于检测异常输入和程序稳定性，不等同于几千份真实交易凭证。

## 构建与复测

在工程根目录使用 JDK 17、Gradle 9.1.0 和 Android SDK 34。建议在独立测试设备运行设备测试。测试进程会中断应用和正在运行的无障碍连接。调试签名由本机 Android 工具链提供，源码包不含密钥。已有数据的设备不能通过卸载解决签名不一致。

```powershell
gradle :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
./tests/RunChecks.ps1
```

若本机 Gradle 的 lib 目录不同，可将实际路径传入 RunChecks.ps1 的参数 -GradleLib。设备测试包和正式应用分开安装。

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.simplebook.test/com.simplebook.RecognitionDeviceCheck
adb shell am instrument -w -e suite parser com.simplebook.test/com.simplebook.RecognitionDeviceCheck
adb shell am instrument -w -e suite amounts com.simplebook.test/com.simplebook.RecognitionDeviceCheck
adb shell am instrument -w -e suite large com.simplebook.test/com.simplebook.RecognitionDeviceCheck
adb uninstall com.simplebook.test
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.simplebook/.ui.MainActivity
adb shell dumpsys activity service com.simplebook/.service.PaymentAccessibilityService
```

请核对测试输出中每组的 OK、失败信息和异常堆栈，不能只看 adb 命令的退出码。另有只读的 suite integrity 用于已经存在的账本，仅返回摘要。测试结束后确认「设置 → 无障碍服务」显示已连接。

## 设计依据与公开资料

- Android 提供单个窗口的图像接口，也明确规定受保护内容会导致截图请求失败。应用在该条件下跳过图片识别。[Android 无障碍服务](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
- 应用使用随包提供的中文文字识别模型在本机处理图片。图片裁剪、清晰度和字体都会影响识别结果。[ML Kit Android 文字识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
- 可选的交易通知补记使用新通知回调，账单选择使用系统文件选择器。[Android 通知监听服务](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [Android 文档访问](https://developer.android.com/training/data-storage/shared/documents-files)
- 付款凭证与收款到账通知面向不同角色。退款时需要区分申请金额、优惠退回和实际退还金额。[微信支付二维码收款流程](https://pay.wechatpay.cn/doc/v3/partner/4012159796) · [微信支付退款金额字段](https://raw.githubusercontent.com/wechatpay-apiv3/wechatpay-go/main/docs/refunddomestic/Amount.md)
- 国内商户代码有明确的结构，普通流水号没有这个用途。程序仅使用部分含义明确的类别码作辅助。[银联商户代码录入规则](https://pcs.unionpay.com/ycb/pcweb/NEWbzzx/cjwt/bspt/ptczsy/SHRWPT/art/2023/art_902d93a7249a4d7dad472e45cba63aad.html) · [Visa 商户数据标准手册](https://www.visa.com/vcom-assets/content/dam/VCOM/download/merchants/visa-merchant-data-standards-manual.pdf)
- 支付宝全额退款有跨行处理的实际案例。这里采用保守匹配，只在同一文件中有可核实的原单关联时生效。公开项目的解析经验不代表平台对未来格式的承诺。[开源项目的支付宝退款处理变更](https://github.com/deb-sig/double-entry-generator/pull/137)
- Excel 支持不同日期系统。当前只按标准 1900 日期系统解释数值日期，检测到 1904 格式会停止导入。[Excel 日期系统](https://support.microsoft.com/en-us/excel/date-systems-in-excel) · [Open XML 单元格读取](https://learn.microsoft.com/en-us/office/open-xml/spreadsheet/how-to-retrieve-the-values-of-cells-in-a-spreadsheet)

这些资料用于设计判断和测试。应用不会直接调用支付平台的商户接口，也不要求提供登录凭据。
