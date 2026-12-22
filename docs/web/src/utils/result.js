/** 结果区的纯函数（负责表格渲染，并在此之上提供 decide()/图表能力）。 */

/** 指标列（= 需要右对齐、需要按数值排序、需要画进图里的那几列）。 */
export function metricColsOf(result) {
  if (!result) return []
  if (Array.isArray(result.metricCols) && result.metricCols.length) {
    return result.metricCols.filter(Boolean)
  }
  const fromList = (result.metrics || []).map(m => m && m.code).filter(Boolean)
  if (fromList.length) return fromList
  if (result.metric && result.metric.code) return [result.metric.code]
  return []
}

/** 维度列（= 除指标列以外的列）。 */
export function dimColsOf(result) {
  const cols = (result && result.columns) || []
  const metrics = metricColsOf(result)
  return cols.filter(c => !metrics.includes(c))
}

/** 结果行排序。 */
export function sortRows(rows, firstCol) {
  if (!rows || !rows.length) return
  if (/^dt_/i.test(firstCol)) {
    rows.sort((a, b) => String(a[firstCol] == null ? '' : a[firstCol])
      .localeCompare(String(b[firstCol] == null ? '' : b[firstCol]), 'zh-CN'))
    return
  }
  if (/^bk_/i.test(firstCol)) {
    const key = v => {
      const s = String(v == null ? '' : v)
      if (s.charAt(0) === '<') return -Infinity
      const m = s.match(/-?\d+(\.\d+)?/)
      return m ? Number(m[0]) : Infinity
    }
    rows.sort((a, b) => key(a[firstCol]) - key(b[firstCol]))
  }
}

/** 单元格文本。 */
export function cellText(v) {
  if (v === null || v === undefined) return '-'
  if (typeof v === 'number') return v.toLocaleString('zh-CN', { maximumFractionDigits: 4 })
  return String(v)
}

/** 列名 → 表头文字。 */
export function labelOf(result, col) {
  const labels = (result && result.labels) || {}
  return labels[col] || col
}

/** 时间范围文案。 */
export function timeText(result) {
  if (!result) return '—'
  return result.timeRangeText || '—'
}

/** 有没有结果行（空结果与"没查过"是两种状态，页面要分开处理） */
export function hasRows(result) {
  return !!(result && result.rows && result.rows.length)
}

/** 决定用哪种视图。 */
export function decide(spec) {
  const cols = spec.columns || []
  const rows = spec.rows || []
  const metricCols = (spec.metricCols || []).filter(c => cols.indexOf(c) >= 0)
  const dimCols = cols.filter(c => metricCols.indexOf(c) < 0)
  const hint = spec.vizHint || null

  // 空行必须第一个判。
  if (!rows.length) {
    return { view: 'V0', kind: 'none', reason: '没有符合条件的记录' }
  }

  // 列表模式：只有维度、没有指标 → 它要的是"一份名单"，不是表格
  if (!metricCols.length) {
    return { view: 'V7', kind: 'list', reason: '' }
  }

  // 空态第二种形态：每行指标全是 null（SUM 在空集上会返回一行 NULL）
  const allNull = rows.every(r =>
    metricCols.every(c => r[c] === null || r[c] === undefined))
  if (allNull) {
    return { view: 'V0', kind: 'none', reason: '没有符合条件的记录' }
  }

  // 一个数就是答案
  if (!dimCols.length && rows.length === 1) {
    return { view: 'V1', kind: 'kpi', reason: '' }
  }

  // 服务端已判定画不了（维度交叉 / 无可画数值），用它给的理由
  if (hint && hint.kind === 'none') {
    return { view: 'V6', kind: 'none', reason: hint.reason || '这个结果不方便画成图' }
  }

  // 二维交叉：一维轴表达不了。
  if (dimCols.length >= 2) {
    return {
      view: 'V6',
      kind: 'none',
      reason: '按 ' + dimCols.length + ' 个维度交叉分组，一维图表表达不了'
    }
  }

  // 只剩指标列：多行数字没有 x 轴。
  if (!dimCols.length) {
    return { view: 'V6', kind: 'none', reason: '结果只有指标列，没有可对比的维度' }
  }

  // x 轴取值必须唯一：这一条是上面那条的兜底（服务端 metricCols 给错、维度值脏时靠它拦）
  const dim = dimCols[0]
  const uniq = new Set(rows.map(r => String(r[dim] == null ? '' : r[dim])))
  if (uniq.size < 2) {
    const name = (spec.labels && spec.labels[dim]) || dim
    return { view: 'V6', kind: 'none', reason: '「' + name + '」只有 1 个取值，没有对比可画' }
  }

  if (/^dt_/i.test(dim)) return { view: 'V4', kind: 'line', reason: '' }
  if (/^bk_/i.test(dim)) return { view: 'V5', kind: 'bar', reason: '' }
  if (hint && hint.kind === 'donut') return { view: 'V3', kind: 'donut', reason: '' }
  return { view: 'V2', kind: 'bar', reason: '' }
}

function shortNum(v) {
  const a = Math.abs(v)
  if (a >= 1e8) return Math.round(v / 1e8 * 100) / 100 + '亿'
  if (a >= 1e4) return Math.round(v / 1e4 * 100) / 100 + '万'
  if (a >= 100) return String(Math.round(v))
  if (a >= 1) return String(Math.round(v * 100) / 100)
  if (a === 0) return '0'
  // 占比、均值这类小数原样保留：换成"‱"读起来反而要换算
  return String(Math.round(v * 1000) / 1000)
}

/** 轴刻度用的短数字。 */
export { shortNum }

/** 提示框与数据标签用的完整数字（千分位，最多 2 位小数） */
export function fullNum(v) {
  if (v === null || v === undefined || v === '') return '—'
  const n = Number(v)
  if (!isFinite(n)) return String(v)
  return n.toLocaleString('zh-CN', { maximumFractionDigits: 2 })
}
