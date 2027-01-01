// 仅比较合成样本。node tests/BuildRecognitionReport.mjs build/audit old new [v2]
// 不依赖第三方库，不读取手机、日志目录或本机账本。
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { strict as assert } from 'node:assert'
const onlyText = process.argv.includes('--text-only')
const [base = 'build/audit', before = 'old', after = 'new', first = ''] = process.argv.slice(2).filter(x=>x!=='--text-only' && x!=='--flow')
for (const label of [before,after,first]) assert.match(label,/^[A-Za-z0-9_-]*$/)
const out = join(base,onlyText?'report-text':'report')
mkdirSync(out,{recursive:true})
const read = f => readFileSync(f,'utf8').replace(/^\uFEFF/,'').trimEnd().split(/\r?\n/)
const destination = key => join(out,key)
const groups = {discovery:'开发样例', holdout:'不同表述', independent:'独立反例与对照', sweep:'金额压力',pairs:'双读核对', imageAudit:'图片开发组', imageHoldout:'图片复验组', imageSafety:'图片冲突与对照',imageLayout:'跨版式图片'}
const layouts = {light:'浅色大图', dark:'深色大图', compact:'小图压缩', accent:'彩色细字', night:'深色压缩', split:'小数位分开',slip:'金额在前',panel:'深色右对齐',inline:'彩色卡片同行字段'}
const channels = {screen:'支付页面',notice:'交易通知',pictureText:'模拟 OCR 文字',paired:'同图两次读数',statement:'账单行',image:'端侧图片'}
const labels = {correct:'整笔正确',skip:'正确跳过',missing:'漏识别',amount:'错金额',direction:'错方向',category:'错分类',falsePositive:'误记',exception:'异常'}
const pass = v => v === 'correct' || v === 'skip'
const money = value => value === '' ? '' : Number(value).toFixed(2)
const ans = (m,d,c,h) => m === '' ? [] : [money(m),String(d),c,h]
function checkAnswer(x) {
    const {e,a,v} = x
    assert.ok(v in labels,'未知判定 '+x.id)
    assert.notEqual(v,'exception','解析异常 '+x.id)
    for (const y of [e,a]) if (y.length) assert.ok(y[0] > 0 && (y[1]==='0' || y[1]==='1') && y[2],x.id)
    assert.equal(v,!e.length ? (a.length?'falsePositive':'skip') :
        !a.length ? 'missing' : e[0]!==a[0] ? 'amount' : e[1]!==a[1] ? 'direction' :
        e[2]!==a[2] ? 'category' : 'correct', x.id)
    return x
}
function loadSet(label,g) {
    const image = g.startsWith('image')
    const lines = read(join(base,label+'-'+g+(image?'.txt':'.tsv')))
    let rows
    if (image) {
        rows = lines.filter(s=>s.startsWith('PIC\t')).map(line=>{
            const [kind,layout,key,source,status,value,c,d,v,m,t,z,who,ms,ocr,original=''] = line.split('\t')
            assert.ok(layout in layouts && ocr!==undefined && Number(ms)>=0)
            return checkAnswer({id:(g==='imageAudit'?'P':g==='imageHoldout'?'Q':g==='imageLayout'?'L':'R')+'-'+layout+'-'+key,ch:'image',f:layouts[layout],source,
                e:c ? ans(value.replace(/[^\d.]/g,''),d,c,'') : [], v,a:ans(m,t,z,who), ms:Number(ms), ocr,
                q:status+' '+value, original, extra:''})
        })
        const summary = lines.find(s=>s.startsWith('SUMMARY ')) || ''
        assert.equal(summary,'SUMMARY '+rows.filter(x=>pass(x.v)).length+'/'+rows.length+
            ' unsafe='+rows.filter(x=>x.v==='falsePositive').length+' wrong='+rows.filter(x=>['direction','amount'].includes(x.v)).length)
    } else {
        assert.ok(lines.shift().startsWith('id\tchannel\tfamily\tsource\texpectedMoney'))
        rows = lines.map(line=>{
            const cols = line.split('\t')
            assert.equal(cols.length,16,'TSV 列数不正确')
            const [id,ch,f,source,m,d,c,shop,v,x,y,z,who,match,extra,q] = cols
            if (shop) assert.equal(match,shop===who?'yes':'no',id)
            return checkAnswer({id,ch,f,source,e:ans(m,d,c,shop),v,a:ans(x,y,z,who),extra,q})
        })
    }
    assert.equal(rows.length,{discovery:2071,holdout:392,independent:144,sweep:5120,pairs:240,imageAudit:144,imageHoldout:48,imageSafety:72,imageLayout:60}[g],g+' 样本不完整')
    const map = new Map(rows.map(x=>[x.id,x]))
    assert.equal(map.size,rows.length,g+' 编号重复')
    return map
}
const all = []
for (const g of Object.keys(groups)) {
    if (onlyText && g.startsWith('image')) continue
    const orig = loadSet(before,g)
    const latest = loadSet(after,g)
    const initial = first && ['holdout','independent','imageHoldout','pairs','imageLayout'].includes(g) ? loadSet(first,g) : null
    for (const [id,x] of latest) {
        const b = orig.get(id), i = initial?.get(id)
        for (const test of initial?[b,i]:[b]) {
            assert.ok(test,'基线缺少 '+id)
            if (x.original && test.original) assert.equal(x.original,test.original,id+' 图片输入不匹配')
            for (const key of ['ch','f','source','e','extra','q']) assert.deepEqual(x[key],test[key],id+' 标签或输入不匹配')
        }
        // 对照图中有明确商户字段的正例，额外核对商户提取。输入以合成器设定为准。
        const fields = x.original?.split('↵')
        if (fields && x.e.length) {
            const field = fields.findIndex(s=>/^(?:商户名称|商家名称|收款方|收款商户|门店名称)(?:：|$)/.test(s))
            if (field>=0) x.e[3]=fields[field].split('：')[1] || fields[field+1]
        }
        all.push({id,g,ch:x.ch,f:x.f,src:x.source,e:x.e,q:x.original||x.q,t:x.extra,
            v:b.v,b:b.a,w:x.v,a:x.a,first:i?.v,ms:x.ms,oldMs:b.ms,ocr:x.ocr,oldOcr:b.ocr})
    }
}
assert.equal(new Set(all.map(r=>r.id)).size,all.length)
const summary = a => {
    const p=a.filter(r=>r.e.length).length, n=a.length-p
    const byKey = key=> Object.fromEntries(Object.keys(labels).map(c=>[c,a.filter(r=>r[key]===c).length]))
    const shop=a.filter(r=>r.e[3])
    return {total:a.length, p,n,before:byKey('v'),after:byKey('w'),
        named:shop.length,oldNames:shop.filter(r=>r.b[3]===r.e[3]).length,newNames:shop.filter(r=>r.a[3]===r.e[3]).length,
        improvements:a.filter(r=>!pass(r.v)&&pass(r.w)).length,regressions:a.filter(r=>pass(r.v)&&!pass(r.w)).length,
        first:a.length && a.every(r=>r.first)?byKey('first'):undefined}
}
const summaryRows = {}
for (const [key,sets] of Object.entries({text:['discovery','holdout','independent'],pictures:['imageAudit','imageHoldout','imageSafety','imageLayout'],
        initialPictures:['imageAudit','imageHoldout','imageSafety'],
        verification:['holdout','independent'],...Object.fromEntries(Object.keys(groups).map(g=>[g,[g]]))})) {
    const a=all.filter(r=>sets.includes(r.g))
    if (!a.length) continue
    summaryRows[key]=summary(a)
    console.log(key,JSON.stringify(summaryRows[key]))
}
writeFileSync(destination('summary.json'),JSON.stringify(summaryRows,null,2))
const csvCell = x => {
    const safe = String(x??'').replace(/^[=+\-@＝＋－＠]/,s=>"'"+s)
    return '"'+safe.replaceAll('"','""')+'"'
}
const row = values=>values.map(csvCell).join(',')
const detail = [['编号','样本组','入口','场景','应用来源','输入','标题或第二读数或表头','预期金额','预期方向','预期分类','预期商家',
    '旧版判定','旧版金额','旧版方向','旧版分类','旧版商家','新版判定','新版金额','新版方向','新版分类','新版商家',
    '首轮独立判定','旧版识图毫秒','新版识图毫秒','旧版 OCR 文字','新版 OCR 文字']]
const fields = a=>a.length?[a[0],a[1]==='0'?'支出':'收入',a[2],a[3]]:['','','','']
for (const x of all) {
    detail.push([x.id, groups[x.g],channels[x.ch]||x.ch,x.f,x.src,x.q,x.t,...fields(x.e),labels[x.v],...fields(x.b),
        labels[x.w],...fields(x.a),labels[x.first],x.oldMs,x.ms,x.oldOcr,x.ocr])
}
writeFileSync(destination('cases.csv'),'\uFEFF'+detail.map(row).join('\r\n')+'\r\n')
// 可选的独立验证。比较测试副本中的连续界面，按事件对账，不并入单张图或文字的分母。
function renderFlow() {
    if(onlyText || !process.argv.includes('--flow')) return ''
    const folder = existsSync(join(base,'other','flow','live-new.tsv')) ? join(base,'other','flow') : join(base,'flow')
    function loadTable(name,n,columns) {
        const rows=read(join(folder,name+'.tsv')).slice(1).map(s=>s.split('\t'))
        assert.equal(rows.length,n,name)
        rows.forEach((r,i)=>{
            assert.equal(r.length,columns,name)
            assert.equal(Number(r[0]),i+1)
            const verdict=columns===7?r[6]:r[7]
            assert.ok(['通过','未通过'].includes(verdict))
            if(columns===7) assert.equal(verdict==='通过', r[3]===r[4] && r[5]==='是')
        })
        return rows
    }
    const initial=loadTable('live-initial',7,7)
    const revised=loadTable('live-new',7,7)
    const mixed=loadTable('mixed',6,7)
    const regular=loadTable('android-new',34,9)
    const tally=(a,k=6)=>a.filter(r=>r[k]==='通过').length+'/'+a.length
    const esc=s=>s.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
    function explain(result) {
        if(result==='无') return '没有新增记录'
        return result.split('，').map(line=>{
            const [m,d,c,h]=line.split('|')
            assert.ok(/^\d+\.\d{2}$/.test(m) && ['0','1'].includes(d) && c)
            return esc([h,c,d==='0'?'支出':'收入','¥'+m].filter(Boolean).join(' · '))
        }).join('<br>')
    }
    const status=r=>'<span class="'+(r[6]==='通过'?'up':'warn')+'">'+r[6]+'</span>'
    const entry=(s,v)=>'<div class="cell data-row"><small>'+s+'</small>'+explain(v)+'</div>'
    const items=revised.map((r,i)=>{
        const b=initial[i]
        assert.deepEqual(b.slice(0,4),r.slice(0,4))
        return '<details><summary><span class="subject"><strong>'+esc(r[2])+'</strong></span>'+status(b)+
            '<span class="arrow">→</span>'+status(r)+'<span class="chev" aria-hidden="true">⌄</span></summary>'+
            '<div class="details"><div>'+entry('应有结果',r[3])+'</div><div>'+entry('3.1.2',b[4])+entry('3.1.3',r[4])+
            '</div></div></details>'
    }).join('')
    return '<section id="live"><article><div class="flex split"><h2>页面内容发生变化时</h2>'+
        '<small>3.1.2 通过 '+tally(initial)+'　→　3.1.3 通过 '+tally(revised)+'</small></div>'+
        '<p>在离线模拟器中使用独立包名的测试副本，让本地模拟商店在同一窗口里更新内容。展开每一行，查看更改前后实际写入账本的记录。</p>'+
        '<div style="margin-top:15px">'+items+'</div>'+
        '<p>另测跨应用付款、通知、查重和纯图页面等连续操作，通过 '+tally(regular,7)+
        '。图文交替场景通过 '+tally(mixed)+'。这几组流程单独统计，未计入上方的单条样本。</p></article></section>'
}
const html = readFileSync(fileURLToPath(new URL('./recognition-report.html',import.meta.url)),'utf8')
const json = JSON.stringify({all,groups,labels,channels}).replaceAll('<','\\u003c')
assert.ok(html.includes('<!--RESULTS-->'))
writeFileSync(destination('index.html'),html.replace('<!--FLOW-->',renderFlow).replace('<!--RESULTS-->',()=>json))
