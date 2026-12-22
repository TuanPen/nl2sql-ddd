/** 问答页的表格渲染探针（用于验证表格渲染输出）。 */
import { cellText, labelOf, metricColsOf, sortRows } from '../src/utils/result.js'

const BASE = process.argv[2] || process.env.NL2SQL_BASE || 'http://127.0.0.1:18080'
const USER = process.argv[3] || 'admin'
const PASS = process.argv[4] || 'admin123'

const QUESTIONS = [
  '2024年华东区的销售额是多少',
  '今年各地区的销售额排名',
  '每个月有多少订单',
  '各行业下单客户数',
  '销售额前3的客户',
  '去年已完成的订单金额',
  '华东区制造业客户今年的订单总额',
  '医药健康行业的客单价',
  '2024年各月的退款金额',
  '订单量最多的前5个销售员'
]

async function login () {
  const resp = await fetch(BASE + '/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS })
  })
  const body = await resp.json()
  if (!body.token) throw new Error('登录失败: ' + JSON.stringify(body))
  return body.token
}

async function ask (token, question) {
  const resp = await fetch(BASE + '/api/ask', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: 'Bearer ' + token,
      // 与页面一致：会话头用于历史，域头用于上下文
      'X-Session-Id': 'probe-' + Date.now(),
      'X-Dataset': process.env.NL2SQL_DATASET || 'default'
    },
    body: JSON.stringify({ question })
  })
  if (!resp.ok) {
    return { error: await resp.text(), status: resp.status }
  }
  return resp.json()
}

/** 与 ResultTable.vue 完全相同的渲染规则 */
function renderTable (result) {
  const cols = result.columns || []
  const metricCols = metricColsOf(result)
  const rows = [...(result.rows || [])]
  sortRows(rows, cols[0] || '')

  const head = cols.map(c => {
    const label = labelOf(result, c)
    return metricCols.includes(c) ? label + '(数值)' : label
  }).join(' | ')
  const body = rows.map(r => cols.map(c => cellText(r[c])).join(' | '))
  return { head, body, metricCols }
}

const token = await login()
console.log('# base=' + BASE + ' dataset=' + (process.env.NL2SQL_DATASET || 'default'))

let ok = 0
for (const q of QUESTIONS) {
  const r = await ask(token, q)
  console.log('\n## ' + q)
  if (r.error) {
    console.log('  !! 失败 status=' + r.status + ' ' + String(r.error).slice(0, 200))
    continue
  }
  console.log('  答案：' + r.answer)
  const labels = r.labels || {}
  const missing = (r.columns || []).filter(c => !labels[c])
  if (missing.length) {
    console.log('  !! 缺业务名的列: ' + missing.join(', '))
  } else {
    ok++
  }
  const t = renderTable(r)
  console.log('  ' + t.head)
  t.body.forEach((line, i) => {
    console.log('  ' + line + (i === t.body.length - 1 ? '' : ''))
  })
  console.log('  行数=' + r.rowCount + ' 指标列=' + t.metricCols.join(',') + ' 耗时=' + r.elapsedMs + 'ms')
}

console.log('\n业务名齐全的问句: ' + ok + '/' + QUESTIONS.length)
