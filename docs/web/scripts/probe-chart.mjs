/** 前端检查用例：八种视图判定 + 图表配置。 */
import { decide } from '../src/utils/result.js'
import { buildChartSpec } from '../src/utils/chartOption.js'

const BASE = process.argv[2] || process.env.NL2SQL_BASE || 'http://127.0.0.1:18080'
const USER = process.argv[3] || 'admin'
const PASS = process.argv[4] || 'admin123'

let pass = 0
let fail = 0

function check(name, actual, expected) {
  if (actual === expected) {
    pass++
    console.log(`  ✓ ${name} → ${actual}`)
  } else {
    fail++
    console.log(`  ✗ ${name} → ${actual}（期望 ${expected}）`)
  }
}

// 一、合成用例

function caseOf(columns, rows, metricCols, vizHint) {
  const d = decide({ columns, rows, metricCols, labels: {}, vizHint })
  const spec = buildChartSpec({ columns, rows, metricCols, labels: {}, hintKind: d.kind })
  return { decision: d, spec }
}

console.log('# 一、八种视图判定（合成数据）')

{
  const { decision } = caseOf(['region', 'amt'], [], ['amt'])
  check('V0 无行', decision.view, 'V0')
}
{
  // 空结果 + 空 columns（历史版本的真实形态）：不能被判成"取值清单"
  const { decision } = caseOf([], [], ['refund_amount'])
  check('V0 空行空列', decision.view, 'V0')
}
{
  // 不分组 SUM 在空集上返回 1 行 NULL —— rowCount=1 看起来"有结果"，其实是空的
  const { decision } = caseOf(['amt'], [{ amt: null }], ['amt'])
  check('V0 全 NULL', decision.view, 'V0')
}
{
  const { decision, spec } = caseOf(['amt'], [{ amt: 1720000 }], ['amt'])
  check('V1 一个数', decision.view, 'V1')
  check('V1 不画图', spec, null)
}
{
  const rows = [{ region: '华东', amt: 10 }, { region: '华北', amt: 20 }]
  const { decision, spec } = caseOf(['region', 'amt'], rows, ['amt'])
  check('V2 普通维度', decision.view, 'V2')
  check('V2 柱状', spec && spec.kind, 'bar')
  check('V2 单图', spec && spec.mode, 'single')
}
{
  const rows = [{ region: '华东', amt: 10 }, { region: '华北', amt: 20 }]
  const { decision, spec } = caseOf(['region', 'amt'], rows, ['amt'], { kind: 'donut' })
  check('V3 占比', decision.view, 'V3')
  check('V3 环形', spec && spec.kind, 'donut')
}
{
  const rows = [{ dt_month: '2024-01', amt: 10 }, { dt_month: '2024-02', amt: 20 }]
  const { decision, spec } = caseOf(['dt_month', 'amt'], rows, ['amt'])
  check('V4 时间维度', decision.view, 'V4')
  check('V4 折线', spec && spec.kind, 'line')
}
{
  const rows = [{ bk_amount: '>=150000', amt: 1 }, { bk_amount: '<50000', amt: 3 },
    { bk_amount: '50000-100000', amt: 2 }]
  const { decision, spec } = caseOf(['bk_amount', 'amt'], rows, ['amt'])
  check('V5 分档', decision.view, 'V5')
  check('V5 柱状', spec && spec.kind, 'bar')
  // 分档必须按区间下界重排，而不是保留 SQL 按指标值排出来的顺序
  check('V5 分档已排序', spec && spec.option.xAxis.data.join('|'), '<50000|50000-100000|>=150000')
}
{
  const rows = [
    { city: '上海', dt_month: '2024-01', amt: 1 },
    { city: '上海', dt_month: '2024-02', amt: 2 },
    { city: '北京', dt_month: '2024-01', amt: 3 }
  ]
  const { decision, spec } = caseOf(['city', 'dt_month', 'amt'], rows, ['amt'])
  check('V6 二维交叉', decision.view, 'V6')
  check('V6 画不出来', spec, null)
  check('V6 有原因', decision.reason.length > 0, true)
}
{
  const rows = [{ region: '华东', amt: 10 }]
  const { decision } = caseOf(['region', 'amt'], rows, ['amt'])
  check('V6 单取值', decision.view, 'V6')
}
{
  const rows = [{ customer_name: '甲公司' }, { customer_name: '乙公司' }]
  const { decision } = caseOf(['customer_name'], rows, [])
  check('V7 名单', decision.view, 'V7')
}
{
  // 多指标 → 小倍数，绝不同轴
  const rows = [
    { region: '华东', orders: 10, amount: 1000 },
    { region: '华北', orders: 20, amount: 2000 }
  ]
  const { decision, spec } = caseOf(['region', 'orders', 'amount'], rows, ['orders', 'amount'])
  check('多指标 判定', decision.view, 'V2')
  check('多指标 小倍数', spec && spec.mode, 'panels')
  check('多指标 面板数', spec && spec.panels.length, 2)
  // 每幅图必须取不同的 valueIndex，否则三幅图画的是同一个指标
  check('多指标 取列不同',
    spec && spec.panels.map(p => p.option.series[0].data.join(',')).join('/'),
    '10,20/1000,2000')
}

// 二、真实问句

async function login() {
  const resp = await fetch(BASE + '/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS })
  })
  const body = await resp.json()
  if (!body.token) throw new Error('登录失败: ' + JSON.stringify(body))
  return body.token
}

/** 最小 SSE 解析：只取 result 与 done 两个事件 */
async function stream(token, question) {
  const resp = await fetch(BASE + '/api/ask/stream?question=' + encodeURIComponent(question), {
    headers: {
      Accept: 'text/event-stream',
      Authorization: 'Bearer ' + token,
      'X-Session-Id': 'probe-chart-' + Date.now(),
      'X-Dataset': process.env.NL2SQL_DATASET || 'default'
    }
  })
  const ct = resp.headers.get('content-type') || ''
  if (!resp.ok || !ct.includes('text/event-stream')) {
    throw new Error('不是 SSE 响应（' + resp.status + ' ' + ct + '）：'
      + (await resp.text()).slice(0, 200))
  }
  const reader = resp.body.getReader()
  const dec = new TextDecoder()
  let buf = ''
  let result = null
  let done = null
  let failure = null
  while (true) {
    const { done: end, value } = await reader.read()
    if (end) break
    buf += dec.decode(value, { stream: true })
    let i
    while ((i = buf.indexOf('\n\n')) >= 0) {
      const raw = buf.slice(0, i)
      buf = buf.slice(i + 2)
      let name = 'message'
      const data = []
      for (const line of raw.split('\n')) {
        if (line.startsWith('event:')) name = line.slice(6).trim()
        else if (line.startsWith('data:')) data.push(line.slice(5).trim())
      }
      if (!data.length) continue
      let payload
      try {
        payload = JSON.parse(data.join('\n'))
      } catch (e) {
        continue
      }
      if (name === 'stage' && payload.stage === 'result') result = payload.detail
      else if (name === 'done') done = payload
      else if (name === 'fail') failure = payload
    }
  }
  return { result, done, failure }
}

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

console.log('\n# 二、真实问句（' + BASE + '）')
const token = await login()
const views = {}

for (const q of QUESTIONS) {
  const { result, done, failure } = await stream(token, q)
  console.log('\n## ' + q)
  if (failure) {
    console.log('  !! ' + failure.stage + ': ' + failure.message)
    continue
  }
  if (!result) {
    console.log('  !! 没有 result 事件')
    continue
  }
  const d = decide({
    columns: result.columns,
    rows: result.rows,
    metricCols: result.metricCols,
    labels: result.labels,
    vizHint: result.vizHint
  })
  const spec = buildChartSpec({
    columns: result.columns,
    rows: result.rows,
    labels: result.labels,
    metricCols: result.metricCols,
    hintKind: d.kind
  })
  views[d.view] = (views[d.view] || 0) + 1
  console.log('  answer: ' + String((done && done.answer) || '').slice(0, 70))
  console.log('  columns=' + result.columns.join(',')
    + '  metricCols=' + (result.metricCols || []).join(','))
  console.log('  vizHint=' + JSON.stringify(result.vizHint)
    + '  drillable=' + JSON.stringify(result.drillable)
    + '  token=' + (result.drillToken ? '有' : '无'))
  console.log('  => ' + d.view + ' / ' + d.kind
    + (spec ? ' / 画 ' + spec.kind + (spec.note ? '（' + spec.note + '）' : '') : ' / 不画')
    + (d.reason ? ' / 原因：' + d.reason : ''))
}

console.log('\n# 三、汇总')
console.log('覆盖到的视图：' + Object.entries(views).map(([k, v]) => k + '×' + v).join(' '))
console.log('合成用例：' + pass + ' 通过 / ' + fail + ' 失败')
if (fail > 0) process.exitCode = 1
