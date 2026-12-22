import admin, { dsPath } from '@/utils/adminApi'

/** 元数据工作台的核心：把"改了"和"存了"分成两个状态。 */

export const ROLES = ['ID', 'FK', 'MEASURE', 'DIM', 'ENUM', 'TIME']
export const TYPES = ['NUMBER', 'MONEY', 'DIM', 'ENUM', 'DATETIME']
export const RELS = ['MANY_TO_ONE', 'ONE_TO_MANY', 'ONE_TO_ONE']

export const splitList = s => (s || '').split(/[,，\s]+/).map(x => x.trim()).filter(Boolean)
export const joinList = a => (a || []).join(', ')

/** 枚举字典文本 → 对象。 */
export const parseOptions = text => {
  const out = {}
  for (const line of (text || '').split('\n')) {
    const t = line.trim()
    if (!t) continue
    const i = t.indexOf('=')
    if (i <= 0) continue
    const k = t.slice(0, i).trim()
    const v = t.slice(i + 1).trim()
    if (!k || !v) continue
    out[k] = v
  }
  return Object.keys(out).length ? out : null
}

export const optionsText = o =>
  (o ? Object.entries(o).map(([k, v]) => `${k}=${v}`).join('\n') : '')

// 差异

const FIELD_LABELS = {
  bizName: '业务名', description: '说明', aliases: '别名', options: '枚举字典', unit: '单位',
  role: '角色', dataType: '类型', queryable: '参与问答', reviewed: '已确认', ord: '顺序',
  nullable: '可空',
  expr: '表达式', requires: '依赖表', baseFilter: '口径', defaultTimeCol: '默认时间列',
  caliberDesc: '人话口径', priority: '同义词优先级',
  grain: '粒度', sensitive: '敏感标记',
  leftTable: '左表', leftColumn: '左列', rightTable: '右表', rightColumn: '右列', type: '基数'
}

/** 会让向量索引失效的字段。 */
const REINDEX_FIELDS = {
  column: ['bizName', 'description', 'aliases', 'options', 'queryable'],
  table: ['bizName', 'description', 'aliases'],
  metric: ['bizName', 'expr', 'unit', 'description', 'aliases'],
  relation: []
}

// reviewed 不进 diff：它只有一个写入路径（确认接口），提交时后端也会强制置 TRUE， 列进"待提交"只会让人以为不提交就不生效。
const SKIP = new Set(['sampleValues', 'nullable', 'columns', '__rid', 'reviewed'])

/** 拆「表名.列名」。 */
const splitQualified = key => {
  const str = String(key)
  const dot = str.lastIndexOf('.')
  return dot <= 0 ? ['', str] : [str.slice(0, dot), str.slice(dot + 1)]
}

const deepClone = s => JSON.parse(JSON.stringify(s))

/** 快照内容指纹：内容一变就变，用来判断"服务端有没有被别处改过"。 */
function checksumOf(snap) {
  const text = JSON.stringify({
    tables: snap.tables || [],
    metrics: snap.metrics || [],
    relations: (snap.relations || []).map(({ __rid, ...rest }) => rest)
  })
  let h = 0
  for (let i = 0; i < text.length; i++) {
    h = ((h << 5) - h + text.charCodeAt(i)) | 0
  }
  return 'c' + (h >>> 0).toString(16) + '-' + text.length
}

/** 给关系补一个运行期 id：快照里的关系没有主键，靠自然键匹配改一个列名就变成"删+增"。 */
function stamp(snap) {
  (snap.relations || []).forEach((r, i) => {
    if (!r.__rid) r.__rid = 'r' + i + '-' + r.leftTable + '.' + r.leftColumn
  })
  return snap
}

export const stripRid = snap => ({
  tables: snap.tables || [],
  metrics: snap.metrics || [],
  relations: (snap.relations || []).map(({ __rid, ...rest }) => rest)
})

function diffObjects(before, after) {
  const out = []
  const keys = new Set([...Object.keys(before || {}), ...Object.keys(after || {})])
  for (const k of keys) {
    if (SKIP.has(k)) continue
    const a = before ? before[k] : undefined
    const b = after ? after[k] : undefined
    if (JSON.stringify(a ?? null) === JSON.stringify(b ?? null)) continue
    out.push({ name: k, label: FIELD_LABELS[k] || k, from: a, to: b })
  }
  return out
}

function relKey(r) {
  return `${r.leftTable}.${r.leftColumn}->${r.rightTable}.${r.rightColumn}`
}

/** 比较两个快照，产出可逐条撤销的改动清单。 */
export function diffSnapshots(base, work) {
  const changes = []

  const bTables = new Map((base.tables || []).map(t => [t.name, t]))
  const wTables = new Map((work.tables || []).map(t => [t.name, t]))
  for (const [k, t] of wTables) {
    if (!bTables.has(k)) {
      changes.push({ id: 'table:' + k, kind: 'table', action: 'add', key: k, label: t.bizName || k, fields: [], reindex: true })
    } else {
      const f = diffObjects(bTables.get(k), t)
      if (f.length) {
        changes.push({ id: 'table:' + k, kind: 'table', action: 'update', key: k, label: t.bizName || k, fields: f, reindex: true })
      }
    }
  }
  for (const [k, t] of bTables) {
    if (!wTables.has(k)) changes.push({ id: 'table:' + k, kind: 'table', action: 'remove', key: k, label: t.bizName || k, fields: [], reindex: true })
  }

  const bCols = new Map()
  const wCols = new Map()
  for (const t of base.tables || []) for (const c of t.columns || []) bCols.set(t.name + '.' + c.name, c)
  for (const t of work.tables || []) for (const c of t.columns || []) wCols.set(t.name + '.' + c.name, c)
  for (const [k, c] of wCols) {
    if (!bCols.has(k)) {
      changes.push({ id: 'col:' + k, kind: 'column', action: 'add', key: k, label: c.bizName || c.name, fields: [], reindex: true })
    } else {
      const f = diffObjects(bCols.get(k), c)
      if (f.length) {
        const reindex = f.some(x => REINDEX_FIELDS.column.includes(x.name))
        changes.push({ id: 'col:' + k, kind: 'column', action: 'update', key: k, label: c.bizName || c.name, fields: f, reindex })
      }
    }
  }
  for (const [k, c] of bCols) {
    if (!wCols.has(k)) changes.push({ id: 'col:' + k, kind: 'column', action: 'remove', key: k, label: c.bizName || c.name, fields: [], reindex: true })
  }

  const bMet = new Map((base.metrics || []).map(m => [m.code, m]))
  const wMet = new Map((work.metrics || []).map(m => [m.code, m]))
  for (const [k, m] of wMet) {
    if (!bMet.has(k)) {
      changes.push({ id: 'metric:' + k, kind: 'metric', action: 'add', key: k, label: m.bizName || k, fields: [], reindex: true })
    } else {
      const f = diffObjects(bMet.get(k), m)
      if (f.length) {
        const reindex = f.some(x => REINDEX_FIELDS.metric.includes(x.name))
        changes.push({ id: 'metric:' + k, kind: 'metric', action: 'update', key: k, label: m.bizName || k, fields: f, reindex })
      }
    }
  }
  for (const [k, m] of bMet) {
    if (!wMet.has(k)) changes.push({ id: 'metric:' + k, kind: 'metric', action: 'remove', key: k, label: m.bizName || k, fields: [], reindex: true })
  }

  const bRel = new Map((base.relations || []).map(r => [r.__rid || relKey(r), r]))
  const wRel = new Map((work.relations || []).map(r => [r.__rid || relKey(r), r]))
  for (const [k, r] of wRel) {
    if (!bRel.has(k)) {
      changes.push({ id: 'rel:' + k, kind: 'relation', action: 'add', key: relKey(r), label: relKey(r), fields: [], reindex: false })
    } else {
      const f = diffObjects(bRel.get(k), r)
      if (f.length) {
        changes.push({ id: 'rel:' + k, kind: 'relation', action: 'update', key: relKey(r), label: relKey(r), fields: f, reindex: false })
      }
    }
  }
  for (const [k, r] of bRel) {
    if (!wRel.has(k)) changes.push({ id: 'rel:' + k, kind: 'relation', action: 'remove', key: relKey(r), label: relKey(r), fields: [], reindex: false })
  }

  return summarize(changes)
}

/** 决定提交走哪条路、要不要重建索引。 */
function summarize(changes) {
  const count = changes.length
  const hasClearOptions = changes.some(c => c.kind === 'column'
    && c.fields.some(f => f.name === 'options' && !f.to))

  const onlyUpdates = changes.every(c => c.action === 'update')
  const allColumns = onlyUpdates && changes.every(c => c.kind === 'column')
  const allMetrics = onlyUpdates && changes.every(c => c.kind === 'metric')

  let mode = 'full'
  if (count && !hasClearOptions && allColumns) mode = 'columns'
  else if (count && !hasClearOptions && allMetrics) mode = 'metrics'
  else if (!count) mode = 'none'

  const willReindex = mode === 'columns' ? true
    : mode === 'metrics' ? changes.some(c => c.reindex)
      : mode === 'full'

  return { changes, count, mode, willReindex }
}

// 草稿

/** 草稿在 localStorage 里的键。 */
export const draftStorageKey = ds => 'nl2sql.meta.draft.' + ds
const storageKey = draftStorageKey

/** 一个域的工作副本。 */
export class Draft {
  /** ElMessageBox，是为了这个类不依赖 Vue，能在裸 node 里测。 */
  constructor(ds, view, opts = {}) {
    this.ds = ds
    this.view = view
    /** 快照形状兼容。 */
    const snapshot = (view && view.meta) || {
      tables: (view && view.tables) || [],
      metrics: (view && view.metrics) || [],
      relations: (view && view.relations) || []
    }
    // checksum 后端不返回。
    this.checksum = (view && view.checksum) || checksumOf(snapshot)
    this.baseline = stamp(deepClone(snapshot))
    this.snap = stamp(deepClone(snapshot))
    this.summary = summarize([])
    this.listeners = []
    this.restored = false
    /** 草稿最后一次落本地的时间戳（ms）。 */
    this.savedAt = null
    this.problems = null
    this.confirm = opts.confirm || (() => false)
  }

  subscribe(fn) {
    this.listeners.push(fn)
    return () => {
      this.listeners = this.listeners.filter(x => x !== fn)
    }
  }

  emit() {
    this.summary = diffSnapshots(this.baseline, this.snap)
    this.listeners.forEach(f => f(this))
  }

  touch() {
    this.emit()
    this.persist()
  }

  persist() {
    try {
      if (!this.summary.count) {
        localStorage.removeItem(storageKey(this.ds))
        this.savedAt = null
      } else {
        // 时间戳记在这里而不是调用方：所有写入路径都经过 persist， 记在 touch() 里会漏掉 replace() 这类"不走 touch 的写入"。
        const at = Date.now()
        localStorage.setItem(storageKey(this.ds), JSON.stringify({
          checksum: this.checksum, at, snap: this.snap
        }))
        this.savedAt = at
      }
    } catch (e) {
      // 存储满 / 隐私模式：草稿丢失不该影响编辑
    }
  }

  /** 恢复上次没提交的草稿。 */
  restore() {
    let raw = null
    try {
      raw = localStorage.getItem(storageKey(this.ds))
    } catch (e) {
      return false
    }
    if (!raw) return false
    try {
      const d = JSON.parse(raw)
      if (d.checksum !== this.checksum) {
        localStorage.removeItem(storageKey(this.ds))
        return false
      }
      this.snap = stamp(d.snap)
      this.savedAt = d.at || null
      this.restored = true
      this.emit()
      return true
    } catch (e) {
      localStorage.removeItem(storageKey(this.ds))
      return false
    }
  }

  /** 逐条撤销：只把这一个对象的字段改回基线，其余改动保留。 */
  revert(id) {
    const change = this.summary.changes.find(c => c.id === id)
    if (!change) return
    if (change.action === 'update') {
      const target = this.find(change.kind, change.key)
      if (target) {
        for (const f of change.fields) {
          if (f.from === undefined) delete target[f.name]
          else target[f.name] = deepClone(f.from)
        }
      }
    } else if (change.action === 'add') {
      this.removeByKey(change.kind, change.key)
    } else if (change.action === 'remove') {
      const origin = this.findIn(this.baseline, change.kind, change.key)
      if (origin) this.addBack(change.kind, deepClone(origin))
    }
    this.touch()
  }

  revertAll() {
    this.snap = stamp(deepClone(this.baseline))
    this.touch()
  }

  find(kind, key) {
    return this.findIn(this.snap, kind, key)
  }

  findIn(snap, kind, key) {
    if (kind === 'table') return (snap.tables || []).find(t => t.name === key)
    if (kind === 'metric') return (snap.metrics || []).find(m => m.code === key)
    if (kind === 'relation') return (snap.relations || []).find(r => r.__rid === key || relKey(r) === key)
    if (kind === 'column') {
      const [t, c] = String(key).split('.')
      const table = (snap.tables || []).find(x => x.name === t)
      return table ? (table.columns || []).find(x => x.name === c) : null
    }
    return null
  }

  removeByKey(kind, key) {
    if (kind === 'table') this.snap.tables = this.snap.tables.filter(t => t.name !== key)
    else if (kind === 'metric') this.snap.metrics = this.snap.metrics.filter(m => m.code !== key)
    else if (kind === 'relation') this.snap.relations = this.snap.relations.filter(r => r.__rid !== key && relKey(r) !== key)
    else if (kind === 'column') {
      const [t, c] = String(key).split('.')
      const table = this.snap.tables.find(x => x.name === t)
      if (table) table.columns = (table.columns || []).filter(x => x.name !== c)
    }
  }

  addBack(kind, obj) {
    if (kind === 'table') this.snap.tables.push(obj)
    else if (kind === 'metric') this.snap.metrics.push(obj)
    else if (kind === 'relation') this.snap.relations.push(obj)
    else if (kind === 'column') {
      const table = this.snap.tables.find(x => x.name === obj.__table)
      if (table) {
        table.columns = table.columns || []
        table.columns.push(obj)
      }
    }
  }

  // 提交

  columnItems() {
    return this.summary.changes
      .filter(c => c.kind === 'column' && c.action === 'update')
      .map(c => {
        // ★ 表名可能带 schema 前缀（biz_demo.customer），所以从最后一个点切。
        const [table, column] = splitQualified(c.key)
        // 字段名必须是 tableName / name：后端 DTO 是 MetaSnapshotDTO.Column， 发 table/column 会被静默读成 null。
        const item = { tableName: table, name: column }
        // 只带改动过的字段：把整列都发过去会把没碰过的字段也重写一遍， 而后端对 null 的语义是"这次不动"，两者语义不同，混用会掩盖真实意图。
        for (const f of c.fields) item[f.name] = f.to === undefined ? null : f.to
        return item
      })
  }

  metricItems() {
    return this.summary.changes
      .filter(c => c.kind === 'metric' && c.action === 'update')
      .map(c => {
        const item = { code: c.key }
        for (const f of c.fields) item[f.name] = f.to === undefined ? null : f.to
        return item
      })
  }

  /** 提交。 */
  async submit() {
    const s = this.summary
    if (!s.count) return { ok: true }

    try {
      let res
      if (s.mode === 'columns') {
        res = await admin.patch(`${dsPath(this.ds)}/meta/columns`, { items: this.columnItems() })
      } else if (s.mode === 'metrics') {
        res = await admin.patch(`${dsPath(this.ds)}/meta/metrics`, { items: this.metricItems() })
      } else {
        const report = await admin.post(`${dsPath(this.ds)}/meta/validate`, stripRid(this.snap))
        this.problems = report
        if (report.errors.length) return { ok: false, report }
        res = await this.put(false)
      }
      await this.accept(res)
      return { ok: true, res }
    } catch (e) {
      if (e.status === 409) {
        // 乐观锁冲突：服务端说"别人改过了"。
        const yes = await this.confirm(`${e.message}\n${e.hint || ''}\n\n要以当前页面的内容覆盖吗？`)
        if (!yes) return { ok: false, aborted: true }
        const res = await this.put(true)
        await this.accept(res)
        return { ok: true, res, forced: true }
      }
      return { ok: false, error: e }
    }
  }

  put(force) {
    return admin.put(dsPath(this.ds) + '/meta', {
      baseChecksum: this.checksum,
      force: !!force,
      ...stripRid(this.snap)
    })
  }

  /** 提交成功：重新拉一次服务端快照当新基线，别拿本地副本当基线（后端可能做过归一化）。 */
  async accept(res) {
    const fresh = await admin.get(dsPath(this.ds) + '/meta')
    this.view = fresh
    this.checksum = (fresh && fresh.checksum) || checksumOf(fresh && fresh.meta ? fresh.meta : fresh || {})
    // 同构造：后端返回平铺快照，没有 meta 这一层
    const freshSnap = (fresh && fresh.meta) || fresh || {}
    this.baseline = stamp(deepClone(freshSnap))
    this.snap = stamp(deepClone(freshSnap))
    this.restored = false
    this.savedAt = null
    this.summary = summarize([])
    localStorage.removeItem(storageKey(this.ds))
    this.listeners.forEach(f => f(this))
    return res
  }

  async reload() {
    const fresh = await admin.get(dsPath(this.ds) + '/meta')
    this.view = fresh
    this.checksum = (fresh && fresh.checksum) || checksumOf(fresh && fresh.meta ? fresh.meta : fresh || {})
    // 同构造：后端返回平铺快照，没有 meta 这一层
    const freshSnap = (fresh && fresh.meta) || fresh || {}
    this.baseline = stamp(deepClone(freshSnap))
    this.snap = stamp(deepClone(freshSnap))
    this.restored = false
    this.savedAt = null
    this.summary = summarize([])
    localStorage.removeItem(storageKey(this.ds))
    this.listeners.forEach(f => f(this))
  }

  /** 把服务端返回的新快照整体装进编辑器（采纳候选、从物理库生成之后用）。 */
  replace(snap) {
    this.snap = stamp(deepClone(snap))
    this.touch()
  }
}

// 展示辅助

export const CHANGE_TONE = { add: 'success', remove: 'danger', update: 'warning' }
export const ACTION_TEXT = { add: '新增', remove: '删除', update: '修改' }
export const KIND_TEXT = { table: '表', column: '列', metric: '指标', relation: '关系' }

/** 改动索引：id 的集合，给三个工作台做 O(1) 的行高亮判定。 */
export const changeSet = summary => new Set(((summary && summary.changes) || []).map(c => c.id))

/** 按对象类型汇总改动（提交确认框用）。 */
export function countByKind(summary) {
  const changes = (summary && summary.changes) || []
  const out = []
  for (const kind of ['table', 'column', 'metric', 'relation']) {
    const list = changes.filter(c => c.kind === kind)
    if (!list.length) continue
    out.push({
      kind,
      label: KIND_TEXT[kind],
      add: list.filter(c => c.action === 'add').length,
      update: list.filter(c => c.action === 'update').length,
      remove: list.filter(c => c.action === 'remove').length
    })
  }
  return out
}

/** 改动清单里的值怎么显示。 */
export function fmtVal(v, limit = 60) {
  if (v === undefined || v === null) return '（空）'
  if (Array.isArray(v)) return v.length ? v.join(' / ') : '（空）'
  if (typeof v === 'object') return Object.entries(v).map(([k, x]) => `${k}=${x}`).join('，') || '（空）'
  const s = String(v)
  if (s === '') return '（空）'
  if (!limit || s.length <= limit) return s
  return s.slice(0, limit) + '…'
}
