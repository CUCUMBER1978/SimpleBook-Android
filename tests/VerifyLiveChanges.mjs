// Confirm each event's delta. Retain earlier failures, without counting them again.
import { readFileSync } from 'node:fs'
const mixed = process.argv.includes('--mixed')
const expected = mixed ? [
  ["mixCorrect","图片在读取时页面改为新华书店",["19.28|0|教育|新华书店"]],
  ["mixReverse","图片读完前出现已撤销",[]],
  ["mixPending","图片读完前出现正在处理",[]],
  ["mixHistory","图片读完前显示过期时间",[]],
  ["mixNodes","价格先显示，随后载入更正金额及商家",["18.25|0|餐饮|肯德基"]],
  ["mixDark","深色图片后出现明确的商家及话费用途",["22.39|0|通讯|中国移动"]],
] : [
  ["cancelSlow","830 毫秒后出现撤销",[]],
  ["waitSlow","780 毫秒后付款状态显示处理中",[]],
  ["changeTotal","先显示订单价再补实付和折扣",["39.28|0|餐饮|星巴克"]],
  ["changeAmount","相同交易号更正金额",["39.31|0|餐饮|星巴克"]],
  ["changeShop","相同交易号更正商家",["52.08|0|餐饮|星巴克"]],
  ["twoOrders","同店同价快速切换至另一个交易号",["52.09|0|餐饮|星巴克","52.09|0|餐饮|星巴克"]],
  ["sameOrder","同一交易号只追加完成按钮",["52.10|0|餐饮|星巴克"]],
]
const path = process.argv.slice(2).find(s => s !== '--mixed') ||
  (mixed ? 'build/audit/flow/mixed.jsonl' : 'build/audit/flow/live-new.jsonl')
const events = readFileSync(path,'utf8').trim().split(/\r?\n/).map(line => JSON.parse(line))
if(events.length !== expected.length) throw Error('Expected ' + expected.length + ' events, got ' + events.length)
let failed=0
let previous=[]
console.log('序号\t样例\t内容\t应新增的记录\t实际新增的记录\t原有记录未变\t结果')
for(let i=0; i<events.length;i++) {
  const [name, description, additions] = expected[i]
  const item = events[i]
  const ledger = item.ledger
  const changed = !previous.every((s,k) => ledger[k] === s)
  const delta = ledger.slice(previous.length).map(s => s.split('|').slice(1,5).join('|'))
  const correct = item.case === name && item.package === (mixed?'wallet':'store') &&
    /^LaunchState: (?:WARM|COLD|HOT)$/.test(item.launch) &&
    ledger.length === item.count && !changed && JSON.stringify(delta) === JSON.stringify(additions)
  if(!correct) failed++
  console.log([i+1,name,description, additions.join('，')||'无', delta.join('，')||'无',
    changed?'否':'是',correct?'通过':'未通过'].join('\t'))
  previous = ledger
}
console.error((mixed?'图文交替 ':'同窗更新 ') + (events.length - failed) + '/' + events.length + '。实际 ' + previous.length + ' 笔。')
if (failed) process.exitCode=1
