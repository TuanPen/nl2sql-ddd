// 这里用相对路径而不是 @/ 别名：scripts/probe-chart.mjs 会用裸 node 直接 import 本文件做"配置对不对"的比对，而裸 node 不认 vite 的别名。
import { fullNum, shortNum } from './result.js'

/** 结果表 → ECharts 配置。 */

/** 顺序即取色顺序：第一色与页面主色一致，单指标时不会显得"另起一套配色" */
const COLORS = ['#2f5bea', '#f59e0b', '#0f9d58', '#8b5cf6', '#0891b2', '#ef4444']

/** 柱状图最多画这么多项：再多柱子就细得看不见，横轴标签也挤成一团 */
export const MAX_BARS = 18
/** 折线最多画这么多点：超过之后每个点已经没有像素可分 */
export const MAX_POINTS = 60
/** 小倍数里每幅小图的像素高度 */
export const PANEL_HEIGHT = 132

/** 结果里的数值可能是 number，也可能是 BigDecimal 序列化出来的字符串 */
function num(v) {
  if (v === null || v === undefined || v === '') return null
  const n = Number(v)
  return isFinite(n) ? n : null
}

function text(v) {
  if (v === null || v === undefined || v === '') return '（空）'
  return String(v)
}

/** 中文类目名一旦超过 5 个字，横排必然互相压住 */
function truncate(s, n) {
  const t = String(s)
  return t.length > n ? t.slice(0, n - 1) + '…' : t
}

/** 分档标签 → 排序键。 */
function bucketKey(label) {
  const s = String(label)
  if (s.charAt(0) === '<') return -Infinity
  const m = s.match(/-?\d+(\.\d+)?/)
  return m ? Number(m[0]) : Infinity
}

// 单图 option

/** 柱状图 / 折线图的 option。 */
function cartesianOption(o) {
  const data = o.data
  const categories = data.map(d => d.label)
  const dense = categories.length > 12
  const rotate = !o.line && (categories.length > 8 || categories.some(l => l.length > 5))

  const bottom = o.hideX ? (o.compact ? 8 : 10) : (rotate ? (o.compact ? 30 : 62) : 34)
  const grid = {
    left: o.compact ? 56 : 66,
    right: o.compact ? 14 : 20,
    top: o.compact ? 10 : 18,
    bottom
  }

  // 折线的横轴标签隔几个显示一个；柱状图靠旋转，不必隔
  const xInterval = o.line ? Math.max(0, Math.ceil(categories.length / 10) - 1) : 0

  const series = {
    name: (o.labels && o.labels[o.metricCol]) || o.metricCol || '',
    type: o.line ? 'line' : 'bar',
    data: data.map(d => d.values[o.valueIndex]),
    // 同一个类目下多条线要能分开看，所以折线给空心点； 点太多时不给点（60 个点连成一条毛毛虫）
    smooth: false,
    symbol: 'circle',
    symbolSize: categories.length <= MAX_POINTS ? 5 : 1,
    showSymbol: o.line && categories.length <= 40,
    connectNulls: false,
    lineStyle: { width: 2 },
    itemStyle: { color: COLORS[0] },
    emphasis: { focus: 'series' }
  }

  if (o.line) {
    // 面积填充只在单条线时给：多条线叠在一起会互相遮住，看不出谁是谁
    series.areaStyle = { opacity: 0.10 }
  } else {
    series.barMaxWidth = o.compact ? 38 : 56
    series.itemStyle.borderRadius = [3, 3, 0, 0]
    series.label = {
      // 值标签只在稀疏时给：18 根柱子每根都标数字就成了一片噪点
      show: !o.compact && categories.length <= 12,
      position: 'top',
      fontSize: 10,
      color: '#6b7280',
      formatter: p => (p.value === null || p.value === undefined) ? '' : shortNum(p.value)
    }
  }

  return {
    animationDuration: 240,
    grid,
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: o.line ? 'line' : 'shadow' },
      valueFormatter: v => (v === null || v === undefined ? '—' : fullNum(v))
    },
    xAxis: {
      type: 'category',
      data: categories,
      axisTick: { alignWithLabel: true },
      axisLine: { lineStyle: { color: '#dfe3ec' } },
      axisLabel: {
        show: !o.hideX,
        interval: xInterval,
        rotate,
        fontSize: 10.5,
        color: '#6b7280',
        formatter: v => truncate(v, dense ? 8 : 12)
      }
    },
    yAxis: {
      type: 'value',
      axisLabel: { fontSize: 10.5, color: '#8b93a3', formatter: v => shortNum(v) },
      splitLine: { lineStyle: { color: '#eef1f6' } }
    },
    series: [series]
  }
}

/** 环形占比图。 */
function donutOption(o) {
  const total = o.data.reduce((s, d) => s + Math.abs(d.values[0] || 0), 0)
  const byName = {}
  o.data.forEach((d, i) => {
    byName[d.label] = {
      value: Math.abs(d.values[0] || 0),
      pct: total ? (Math.abs(d.values[0] || 0) / total * 100).toFixed(1) : '0.0',
      color: COLORS[i % COLORS.length],
      raw: d.values[0]
    }
  })

  return {
    animationDuration: 240,
    tooltip: {
      trigger: 'item',
      formatter: p => `${p.name}<br/>${(o.labels && o.labels[o.metricCol]) || o.metricCol}：`
        + `${fullNum(p.value)}（${p.percent}%）`
    },
    legend: {
      orient: 'vertical',
      right: 12,
      top: 16,
      itemWidth: 10,
      itemHeight: 10,
      itemGap: 10,
      textStyle: { fontSize: 12, color: '#374151' },
      formatter: name => {
        const d = byName[name]
        if (!d) return name
        return `${truncate(name, 12)}  ${fullNum(d.raw)} · ${d.pct}%`
      }
    },
    series: [{
      type: 'pie',
      radius: ['46%', '68%'],
      center: ['26%', '52%'],
      avoidLabelOverlap: false,
      label: { show: false },
      labelLine: { show: false },
      itemStyle: { borderColor: '#fff', borderWidth: 2 },
      data: o.data.map((d, i) => ({
        name: d.label,
        value: Math.abs(d.values[0] || 0),
        itemStyle: { color: COLORS[i % COLORS.length] }
      }))
    }]
  }
}

// 入口

/** 把结果表翻译成"怎么画"。 */
export function buildChartSpec(spec) {
  const cols = spec.columns || []
  const rows = spec.rows || []
  const labels = spec.labels || {}
  if (!rows.length) return null

  const metricCols = (spec.metricCols || []).filter(c => cols.indexOf(c) >= 0)
  const dimCols = cols.filter(c => metricCols.indexOf(c) < 0)

  // 维度 ≥2：一维轴表达不了二维交叉。
  if (dimCols.length !== 1) return null
  if (!metricCols.length) return null

  const dim = dimCols[0]
  const dimLabel = labels[dim] || dim

  let data = rows.map(r => ({
    label: text(r[dim]),
    values: metricCols.map(c => num(r[c])),
    row: r
  })).filter(d => d.values.some(v => v !== null))

  // 少于两项没有"对比"可画（一项就是 KPI，由 decide() 判成 V1/V6）
  if (data.length < 2) return null

  // x 轴取值必须唯一。
  const seen = new Set()
  for (const d of data) {
    if (seen.has(d.label)) return null
    seen.add(d.label)
  }

  const timeAxis = /^dt_/i.test(dim)
  const bucketAxis = /^bk_/i.test(dim)
  if (bucketAxis) {
    data = [...data].sort((a, b) => {
      const ka = bucketKey(a.label)
      const kb = bucketKey(b.label)
      if (ka === kb) return 0
      return ka < kb ? -1 : 1
    })
  }

  let note = ''
  const cap = timeAxis ? MAX_POINTS : MAX_BARS
  if (data.length > cap) {
    note = `共 ${data.length} 项，图里只画前 ${cap} 项；完整数据见表格。`
    data = data.slice(0, cap)
  }

  const negative = data.some(d => d.values.some(v => v !== null && v < 0))
  const total = data.reduce((s, d) => s + Math.abs(d.values[0] || 0), 0)
  const want = spec.hintKind || null

  // 多指标：小倍数。
  if (metricCols.length > 1) {
    const panels = metricCols.map((c, i) => {
      const drawable = data.some(d => d.values[i] !== null)
      return {
        label: labels[c] || c,
        empty: !drawable,
        option: drawable
          ? cartesianOption({
            data,
            valueIndex: i,
            metricCol: c,
            labels,
            compact: true,
            hideX: i !== metricCols.length - 1,
            line: timeAxis
          })
          : null
      }
    })
    return {
      mode: 'panels',
      kind: timeAxis ? 'line-multi' : 'grouped',
      note,
      data,
      panels,
      height: panels.length * PANEL_HEIGHT
    }
  }

  const base = { data, labels, metricCol: metricCols[0], dimLabel }

  if (timeAxis) {
    return {
      mode: 'single',
      kind: 'line',
      note,
      data,
      height: 300,
      option: cartesianOption({ ...base, valueIndex: 0, line: true })
    }
  }

  // 占比才有"环形"的意义：有负值、总量为 0 时扇形面积没有解释； 分档是有序区间，柱状图才看得出"两头小中间大"这种形状
  if (want === 'donut' && data.length <= 8 && !negative && total > 0 && !bucketAxis) {
    return {
      mode: 'single',
      kind: 'donut',
      note,
      data,
      height: 300,
      total,
      option: donutOption(base)
    }
  }

  return {
    mode: 'single',
    kind: 'bar',
    note,
    data,
    height: 300,
    option: cartesianOption({ ...base, valueIndex: 0, line: false })
  }
}
