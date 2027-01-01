import {strict as assert} from 'node:assert'
import fs from 'node:fs'
import vm from 'node:vm'
// 无需联网或安装浏览器依赖，验证离线报告中筛选、计数、翻页与搜索逻辑。
const file=process.argv[2]||'build/audit/report/index.html'
const html=fs.readFileSync(file,'utf8')
const data=html.split('id="data">')[1].split('</script>')[0]
const cases=JSON.parse(data).all
const nodes={}
const buttons=['pictures','text','sweep','pairs'].map(view=>({dataset:{view},setAttribute(k,v){this[k]=v},addEventListener(k,a){this[k]=a}}))
for (const [,id] of html.matchAll(/ id="([^"]+)"/g)) nodes[id]={value:'',textContent:'',attrs:[],_html:'',
    get innerHTML(){return this._html},set innerHTML(t){this._html=t;this.value=''},
    addEventListener(k,fn){this[k]=fn},add(v){this.attrs.push(v)},scrollIntoView(){}}
nodes.data.textContent=data
nodes.nav.querySelectorAll=()=>buttons
nodes.nav.querySelector=()=>buttons[0]
const document={getElementById:x=>nodes[x]}
function Option(label,value){this.label=label;this.value=value}
const script=html.split('<script>')[1].split('</script>')[0]
vm.runInNewContext(script,{document,Option},{timeout:6000})
for (const b of buttons){
    const items=cases.filter(t=>['sweep','pairs'].includes(b.dataset.view)?t.g===b.dataset.view:b.dataset.view==='pictures'?t.ch==='image':t.ch!=='image'&&!['sweep','pairs'].includes(t.g))
    if(!items.length){assert.ok(b.hidden);continue}
    b.click()
    assert.equal(b['aria-pressed'],'true')
    assert.ok(nodes.lead.innerHTML.includes('整笔正确率'))
    const set=(id,value)=>{nodes[id].value=value;nodes[id].input()}
    set('verdict','all')
    assert.equal(nodes.count.textContent,items.length.toLocaleString('zh-CN')+' 条匹配')
    assert.equal((nodes.rows.innerHTML.match(/<details>/g)||[]).length,12)
    nodes.next.click()
    assert.ok(nodes.page.textContent.match('第 2 '))
    nodes.prev.click()
    assert.ok(nodes.page.textContent.match('第 1 '))
    set('search',items.at(-1).id)
    assert.ok(nodes.rows.innerHTML.includes(items.at(-1).id))
    set('search','xxxxnever')
    assert.ok(nodes.next.disabled&&nodes.prev.disabled&&nodes.rows.innerHTML.includes('没有匹配'))
    set('search','')
    for(const opt of nodes.verdict.attrs){
        set('verdict',opt.value)
        const [key,label]=opt.value.split('-')
        assert.equal(nodes.count.textContent,items.filter(t=>t[key]===label).length.toLocaleString('zh-CN')+' 条匹配')
    }
    set('verdict','all')
    const name=nodes.kind.innerHTML.match(/<option>([^<]*)<\/option>/)[1]
    set('kind',name)
    assert.notEqual(nodes.count.textContent,'0 条匹配')
    assert.ok(!nodes.rows.innerHTML.includes('undefined'))
    set('grouping','category')
    assert.equal(nodes.kind.value,'')
    assert.equal(nodes.dimension.textContent,'收支与分类')
    const categories=new Map()
    for(const {e} of items) {
        const cat=e.length?(e[1]==='1'?'收入 · ':'支出 · ')+e[2]:'应跳过'
        categories.set(cat,(categories.get(cat)||0)+1)
    }
    for (const [cat,size] of categories) {
        assert.ok(nodes.breakdown.innerHTML.includes(cat))
        assert.ok(nodes.kind.innerHTML.includes(cat))
        set('kind',cat)
        assert.equal(nodes.count.textContent,size.toLocaleString('zh-CN')+' 条匹配')
    }
    set('grouping','default')
    assert.equal(nodes.kind.value,'')
    assert.equal(nodes.count.textContent,items.length.toLocaleString('zh-CN')+' 条匹配')
    console.log('OK',b.dataset.view,items.length,name,'class groups',categories.size)
}
if (html.includes('<section id="live">')) {
    const part=html.split('<section id="live">')[1].split('</section>')[0]
    const items=part.match(/<details>[\s\S]*?<\/details>/g) || []
    assert.equal(items.length,7)
    for(const row of items) {
        assert.equal((row.match(/<summary>/g)||[]).length,1)
        assert.equal((row.match(/<small>3\.1\.[23]<\/small>/g)||[]).length,2)
        assert.ok(row.includes('应有结果') && !row.includes('undefined'))
    }
    assert.ok(part.includes('3.1.2 通过 ') && part.includes('3.1.3 通过 '))
    console.log('OK', 'live comparisons',items.length)
}
console.log('Viewer data and interaction verified')
