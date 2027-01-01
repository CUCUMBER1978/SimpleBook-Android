// 只读测试程序自己生成的 PIC / WTEST 文件。不要把用户账单、录屏或手机调试日志放入报告。
import { strict as assert } from 'node:assert'
import { readFileSync, writeFileSync, mkdirSync, readdirSync, existsSync } from 'node:fs'
import { join } from 'node:path'

const [base = 'build/audit', before = 'before', after = 'after', folder = join(base,'phone')] = process.argv.slice(2)
const sets = { imageAudit:144, imageHoldout:48, imageSafety:72, imageLayout:60, walletMatrix:48 }
const words = {correct:'金额、方向和分类正确', skip:'正确跳过', missing:'漏识别', amount:'金额错误',
    direction:'收支方向错误', category:'分类错误', falsePositive:'误记'}
const ok = r => r.v === 'correct' || r.v === 'skip'
const labels = { 'com.tencent.mm':'微信', 'com.eg.android.AlipayGphone':'支付宝', screenshot:'截图' }
function read(label, repeatFile = '') {
    assert.match(label,/^[\w-]+$/)
    const map = new Map()
    for (const [group,size] of Object.entries(sets)) {
        const wallet = group === 'walletMatrix'
        if (repeatFile && !wallet) continue
        const lines = readFileSync(repeatFile || join(base,label+'-'+group+'.txt'),'utf8').replace(/^\uFEFF/,'').split(/\r?\n/)
        const rows = lines.filter(x=>x.startsWith(wallet?'WTEST\t':'PIC\t'))
        assert.equal(rows.length,size,group)
        const batch = []
        for (const line of rows) {
            const c = line.split('\t')
            const [,layout,scene,source,status,shown,category,direction,v,amount,kind,actual,name,ms,ocr,input] = c
            const id = [group,layout,scene].join('/')
            assert(!map.has(id) && v in words && input && Number.isFinite(+ms) && +ms >= 0,id)
            const due = !category ? '' : wallet ? c[23] : shown.replace(/[^\d.]/g,'')
            if(category) assert(+due > 0 && /^(0|1)$/.test(direction),id)
            if(amount) assert(+amount > 0 && /^(0|1)$/.test(kind) && actual,id)
            const observed = !category ? (amount ? 'falsePositive' : 'skip') : !amount ? 'missing' :
                Math.round(+due*100)!==Math.round(+amount*100) ? 'amount' :
                direction!==kind ? 'direction' : category!==actual ? 'category' : 'correct'
            assert.equal(v,observed,id)
            const merchant = category && direction==='0' ?
                /(?:^|↵)(?:商户名称|商户全称|商家名称|门店名称|店铺名称|收款商户|收款方)[：:↵]([^↵]+)/.exec(input)?.[1] || '' : ''
            const entry = {id,group,layout,scene,source,status,shown,category,direction,v,amount,kind,actual,name,
                ms:+ms,ocr,input,due,merchant,history:c[16]==='true',blocked:c[17]==='true'}
            map.set(id,entry)
            batch.push(entry)
        }
        const summary = lines.filter(x=>x.startsWith('SUMMARY '))
        assert.equal(summary.length,1)
        const s = stats(batch)
        const expected = 'SUMMARY '+s.ok+'/'+s.n+' unsafe='+s.falsePositive+' wrong='+(s.direction+s.amount)+
            (wallet?' history='+s.historyBlocked+'/'+s.history+' ':'')
        assert(summary[0].startsWith(expected),summary[0]+' vs '+expected)
    }
    return map
}
function stats(rows) {
    const count = cb=>rows.filter(cb).length
    const t = rows.map(x=>x.ms).sort((a,b)=>a-b)
    const p = q=>t[Math.ceil(q*t.length)-1]
    return {n:rows.length,ok:count(ok),shouldRecord:count(x=>x.category),
        ...Object.fromEntries(Object.keys(words).map(k=>[k,count(x=>x.v===k)])),
        named:count(x=>x.merchant),nameExact:count(x=>x.merchant && x.merchant===x.name),
        history:count(x=>x.history),historyBlocked:count(x=>x.history && x.blocked),
        medianMs:p(0.5),p95Ms:p(0.95),maxMs:p(1)}
}
const a = read(before)
const b = read(after)
function compare(list) {
    const baseline = list.map(r=>a.get(r.id))
    for(const r of list) {
        const prior=a.get(r.id)
        assert(prior,r.id)
        for(const key of ['category','due','direction','merchant','status','source','history'])
            assert.equal(r[key],prior[key],r.id+' / '+key)
        // 钱包组有相对当前时刻的时间，常规组图片的绘制文本固定。
        if(r.group!=='walletMatrix') assert.equal(r.input,prior.input,r.id)
    }
    return {before:stats(baseline),after:stats(list),fixed:list.filter(x=>ok(x)&&!ok(a.get(x.id))).length,
        regressions:list.filter(x=>!ok(x)&&ok(a.get(x.id))).map(x=>x.id),
        remaining:list.filter(x=>!ok(x)).map(x=>x.id+' '+x.v),
        nameMismatches:list.filter(x=>x.merchant && x.name!==x.merchant).map(x=>x.id)}
}
const all = [...b.values()]
const report = {
    standard:compare(all.filter(r=>r.group!=='walletMatrix')),
    wallets:compare(all.filter(r=>r.group==='walletMatrix')),
    byGroup:Object.fromEntries(Object.keys(sets).map(k=>[k,compare(all.filter(r=>r.group===k))])),
    byWallet:Object.fromEntries(Object.keys(labels).slice(0,2).map(k=>[labels[k],compare(
        all.filter(r=>r.group==='walletMatrix' && r.source===k))]))
}
// 复跑保留全部轮次，避免挑选无误的一次代替波动情况。套件生成相对当前时间的账单。
const repeatRoot = join(base,'repeat')
const repeats = existsSync(repeatRoot) ? readdirSync(repeatRoot).filter(f=>/^repeat\d+\.txt$/.test(f))
    .map(f=>join(repeatRoot,f)) :
    readdirSync(base).filter(f=>f.startsWith(after+'-') && /^repeat\d+\.txt$/.test(f.slice(after.length+1)))
    .map(f=>join(base,f))
const repeated = []
report.repeatedRuns = repeats.sort().map(file=>{
    const entries=[...read(after,file).values()]
    repeated.push(...entries)
    const {after:checks,remaining,nameMismatches} = compare(entries)
    return {checks,remaining,nameMismatches}
})
if (repeated.length) report.repeated = stats(repeated)
assert.equal(report.standard.after.n,324)
assert.equal(report.wallets.after.history,8)
mkdirSync(folder,{recursive:true})
writeFileSync(join(folder,'summary.json'),JSON.stringify(report,null,2)+'\n')
const csv = v=>{
    let s = String(v??'')
    if (/^\s*[=+@-]/.test(s) && !/^-?\d+(\.\d+)?$/.test(s)) s="'"+s
    return '"'+s.replaceAll('"','""')+'"'
}
const direction = v => v==='0'?'支出':v==='1'?'收入':''
const values = r=>[words[r.v],r.amount,direction(r.kind),r.actual,r.name,r.ms,
    r.group==='walletMatrix'?(r.blocked?'是':'否'):'',r.ocr]
const columns = ['结果','金额','方向','分类','商家','识图毫秒','判为旧账','识别文本']
const table = [['合成用例','来源','状态','预期金额','预期方向','预期分类','指定商家','应拦历史',
    ...columns.map(x=>'基线'+x),...columns.map(x=>'新版'+x),'基线绘制文本','新版绘制文本']]
for(const r of all) {
    const q = a.get(r.id)
    table.push([r.id,labels[r.source]||r.source,r.status,r.due,direction(r.direction),r.category,r.merchant,
        r.history?'是':'',...values(q),...values(r),q.input,r.input])
}
writeFileSync(join(folder,'images.csv'),'\uFEFF'+table.map(row=>row.map(csv).join(',')).join('\r\n')+'\r\n')
for (const [key,o] of Object.entries({standard:report.standard,wallets:report.wallets}))
    console.log(key,JSON.stringify(o.after), 'fixed',o.fixed,'regressions',o.regressions.length)
