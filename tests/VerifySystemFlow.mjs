// Compare the complete projected ledger after every emulated front-end event.
// The app IDs are fixture aliases. All the amounts and shop names are synthetic.
import { readFileSync } from 'node:fs'

const plan = [
  ["checkout","store","结算页仅提供商品线索"],
  ["one","wallet","钱包确认并沿用结算页商家","16.58|0|餐饮|瑞幸咖啡"],
  ["oneAgain","wallet","同一交易号再出现"],
  ["two","wallet","同商家同金额新交易号","16.58|0|餐饮|瑞幸咖啡"],
  ["cancel","wallet","成功后 350 毫秒出现撤销"],
  ["lateShop","wallet","成功后 380 毫秒出现店名","13.28|0|餐饮|星巴克"],
  ["processing","wallet","交易成功但付款处理中"],
  ["failed","wallet","付款失败"],
  ["history","wallet","带旧支付时间的成功页"],
  ["conflict","wallet","两行实付金额矛盾"],
  ["refundWait","wallet","退款申请待到账"],
  ["refunded","wallet","部分退款到账只取退回金额","7.13|1|退款|"],
  ["rent","wallet","备注为房租的转账","1620.80|0|居住|"],
  ["awaiting","wallet","等自己确认的收款"],
  ["personal","wallet","余额充值"],
  ["mobile","wallet","话费充值折后实付","49.98|0|通讯|"],
  ["salary","wallet","千分位工资到账","7168.08|1|工资|"],
  ["unknown","wallet","有成交金额但没有用途","31.78|0|其他|"],
  ["internal","wallet","信用卡还款"],
  ["remark","wallet","商品名称及备注包含成功字样"],
  ["atStore","store","商店结果页区分优惠与实付","18.61|0|交通|"],
  ["noticeBank","bank","借记卡通知排除余额","33.00|0|其他|"],
  ["bankMatch","wallet","钱包回执补全银行通知","33.00|0|医疗|京东大药房","merge"],
  ["noticeSalary","bank","银行代发工资通知","6801.23|1|工资|"],
  ["noticeBook","wallet","书店消费通知","37.62|0|教育|新华书店"],
  ["noticeBook","wallet","同一通知再次推送"],
  ["noticeFailed","wallet","付款失败通知"],
  ["noticeChat","wallet","正文与成功通知相似的聊天消息"],
  ["noticeOld","wallet","延迟 8 分钟才送达的旧通知"],
  ["noticeOther","store","不在通知白名单内的应用"],
  ["canvasProtected","wallet","系统保护的纯图窗口"],
  ["canvasLight","wallet","无文字节点的浅色支付图","4.71|0|交通|"],
  ["canvasDark","wallet","无文字节点的深色支付图","22.39|0|通讯|"],
  ["canvasWait","wallet","无文字节点的处理中页面"],
]
const path = process.argv[2] || 'build/audit/flow/android-new.jsonl'
const log = readFileSync(path,'utf8').trim().split(/\r?\n/).map(s => JSON.parse(s))
if(log.length !== plan.length) throw Error('Expected ' + plan.length + ' events, got ' + log.length)
const expected = []
let failed = 0
let previous = []
console.log('序号\t样例\t内容\t预期动作\t预期明细\t预期笔数\t实际笔数\t结果\t实际末条明细')
for (let i=0; i<plan.length; i++) {
  const [test, app, description, details, update] = plan[i]
  const current = log[i]
  const before = expected.length
  if (update) expected[before-1] = details
  else if (details) expected.push(details)
  const ledger = current.ledger
  const projection = ledger.map(s => s.split('|').slice(1,5).join('|'))
  const correct = current.case === test && current.package === app &&
    /^LaunchState: (?:WARM|COLD|HOT)$/.test(current.launch) &&
    current.count === expected.length && current.count === ledger.length &&
    projection.every((row,index) => row === expected[index]) &&
    previous.slice(0,update ? -1 : previous.length).every((s,k) => ledger[k] === s) &&
    (!update || ledger.at(-1)?.split('|')[0] === previous.at(-1)?.split('|')[0] &&
      previous.at(-1)?.split('|')[7] === '1' && ledger.at(-1)?.split('|')[7] === '2') &&
    (test !== 'one' || ledger.at(-1)?.split('|')[6] === '结算页') &&
    (test !== 'canvasProtected' || current.screen.includes('受保护'))
  if (!correct) failed++
  console.log([i+1, test, description, update?'补全':details?'新增':'不变', details||'',expected.length,current.count,
    correct?'通过':'未通过',projection.at(-1)||''].join('\t'))
  previous = ledger
}
console.error('流程检查 ' + (plan.length - failed) + '/' + plan.length + '。最终预期 ' + expected.length + ' 笔。')
if (failed) process.exitCode = 1
