<template>
  <el-dialog
    v-model="open"
    :title="title || '构造口径'"
    width="880px"
    top="6vh"
    append-to-body
    :close-on-click-modal="false"
    class="fb-dlg"
  >
    <div class="fb-body">
      <!-- 左：检索表与列 -->
      <div class="fb-left">
        <el-input
          v-model="kw"
          size="small"
          placeholder="搜表名 / 列名 / 业务名 / 别名"
          clearable
          @keyup.enter="addFirst"
        />
        <div class="fb-scope">
          <el-radio-group v-model="scope" size="small">
            <el-radio-button value="main">主表</el-radio-button>
            <el-radio-button value="all">全部表</el-radio-button>
          </el-radio-group>
          <span class="fb-hint">{{ scopeHint }}</span>
        </div>
        <div class="fb-cols">
          <div
            v-for="x in results"
            :key="x.table + '.' + x.col.name"
            class="fb-col"
            :title="'点一下加入条件：' + x.table + '.' + x.col.name"
            @click="addCol(x)"
          >
            <code class="fb-col-name">{{ x.table }}.{{ x.col.name }}</code>
            <span class="fb-biz">{{ x.col.bizName || '未命名' }}</span>
            <span class="fb-type">{{ x.col.dataType || '' }}</span>
          </div>
          <div v-if="!results.length" class="fb-empty">没有匹配的列</div>
        </div>
        <div class="fb-note">点一列加到右边</div>
      </div>

      <!-- 右：条件 + 预览 -->
      <div class="fb-right">
        <div class="fb-conds">
          <div v-if="!conds.length" class="fb-empty">还没有条件 —— 从左边点一列开始</div>
          <div v-for="(c, i) in conds" :key="c.__id" class="fb-cond">
            <el-select v-if="i" v-model="c.connector" size="small" class="fb-conn">
              <el-option label="且" value="AND" />
              <el-option label="或" value="OR" />
            </el-select>
            <span v-else class="fb-conn fb-conn-first">当</span>

            <code class="fb-cond-col" :title="c.table + '.' + c.column">{{ c.table }}.{{ c.column }}</code>

            <el-select v-model="c.op" size="small" class="fb-op" @change="onOpChange(c)">
              <el-option v-for="o in OPS" :key="o" :label="o" :value="o" />
            </el-select>

            <el-select
              v-if="multi(c)"
              v-model="c.values"
              size="small"
              multiple
              filterable
              allow-create
              default-first-option
              collapse-tags
              class="fb-val"
              placeholder="选值或输入后回车"
            >
              <el-option v-for="o in valueOptions(c)" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
            <span v-else-if="noValue(c)" class="fb-noval">无需填值</span>
            <el-autocomplete
              v-else
              v-model="c.v1"
              size="small"
              class="fb-val"
              clearable
              :fetch-suggestions="(q, cb) => cb(suggest(c, q))"
              placeholder="值"
            />

            <el-button link type="danger" size="small" class="fb-del" @click="conds.splice(i, 1)">×</el-button>
          </div>
        </div>

        <div class="fb-prev">
          <div class="fb-prev-head">生成的口径</div>
          <pre v-if="sql" class="fb-sql">{{ sql }}</pre>
          <div v-else class="fb-empty">空条件 —— 应用会清空口径框（整表所有行都算）</div>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="fb-foot">
        <span v-if="parseFailed" class="fb-warn">
          现有口径不是这里生成的写法，看不懂的部分没有载入 —— 点「应用」会整体替换它。
        </span>
        <span class="fb-spacer" />
        <el-button size="small" @click="conds = []">清空条件</el-button>
        <el-button size="small" @click="open = false">取消</el-button>
        <el-button size="small" type="primary" @click="apply">应用到口径框</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'

/** 口径（baseFilter）的可视化构造器。 */
const props = defineProps({
  /** 是否显示。 */
  visible: { type: Boolean, default: false },
  /** 现有口径文本，打开时尽量解析回条件。 */
  modelValue: { type: String, default: '' },
  /** 快照里的表（含 columns），与「表与列」页同一份数据。 */
  tables: { type: Array, default: () => [] },
  /** 主表物理名（metric.requires[0]），决定默认只看哪张表。 */
  mainTable: { type: String, default: '' },
  /** 弹窗标题。 */
  title: { type: String, default: '' }
})

const emit = defineEmits(['update:visible', 'update:modelValue'])

const open = computed({
  get: () => props.visible,
  set: v => emit('update:visible', v)
})

/** 操作符。 */
const OPS = ['=', '<>', '>', '>=', '<', '<=', 'IN', 'NOT IN', 'LIKE', 'NOT LIKE', 'IS NULL', 'IS NOT NULL']

const NO_VALUE = new Set(['IS NULL', 'IS NOT NULL'])
const MULTI = new Set(['IN', 'NOT IN'])

const kw = ref('')
const scope = ref('main')
const conds = ref([])
const parseFailed = ref(false)
let seq = 0

const mainTable = computed(() => props.mainTable || '')
const scopeHint = computed(() => (scope.value === 'main' ? (mainTable.value || '未指定主表') : '全部表'))

/** 打开时载入：先试着把现有口径解析回条件，"改两个字"不该变成"重写一遍"。 */
watch(() => props.visible, v => {
  if (!v) return
  kw.value = ''
  scope.value = mainTable.value ? 'main' : 'all'
  const parsed = parseFilter(props.modelValue)
  parseFailed.value = parsed === null
  conds.value = parsed || []
})

/* 检索 */

const allCols = computed(() => {
  const main = mainTable.value
  const out = []
  for (const t of props.tables) {
    for (const c of (t.columns || [])) {
      out.push({ table: t.name, tableBiz: t.bizName, col: c, main: t.name === main })
    }
  }
  // 主表的列排前面：口径 90% 用的是主表，让它们不用搜就出现在第一屏
  return main ? [...out].sort((a, b) => Number(b.main) - Number(a.main)) : out
})

const candidates = computed(() =>
  (scope.value === 'main' && mainTable.value)
    ? allCols.value.filter(x => x.main)
    : allCols.value)

const results = computed(() => {
  const q = (kw.value || '').trim().toLowerCase()
  const pool = candidates.value
  if (!q) return pool.slice(0, 120)
  const hit = []
  for (const x of pool) {
    const c = x.col
    const hay = [
      x.table + '.' + c.name, c.name, c.bizName, x.tableBiz,
      ...(c.aliases || [])
    ]
    if (hay.some(s => (s || '').toLowerCase().includes(q))) hit.push(x)
    if (hit.length >= 120) break
  }
  return hit
})

function addFirst() {
  if (results.value.length) addCol(results.value[0])
}

/** 列 → 一个默认条件。 */
function addCol(x) {
  const c = x.col
  conds.value.push({
    __id: ++seq,
    table: x.table,
    column: c.name,
    dataType: c.dataType || '',
    options: c.options || null,
    sampleValues: c.sampleValues || null,
    op: '=',
    connector: 'AND',
    values: [],
    v1: ''
  })
}

/* 值 */

const numeric = c => /^(NUMBER|MONEY|INT|INTEGER|BIGINT|SMALLINT|DECIMAL|NUMERIC|FLOAT|DOUBLE|REAL|SERIAL)$/i.test(c.dataType || '')

const multi = c => MULTI.has(c.op)
const noValue = c => NO_VALUE.has(c.op)

function valueOptions(c) {
  const out = []
  const seen = new Set()
  for (const [k, v] of Object.entries(c.options || {})) {
    out.push({ value: k, label: v ? k + ' = ' + v : k })
    seen.add(k)
  }
  // 字典缺失时 sampleValues 是把值域摆到眼前的唯一来源。
  const samples = c.sampleValues || {}
  const entries = Array.isArray(samples) ? samples.map((v) => [v, null]) : Object.entries(samples)
  for (const [k, n] of entries) {
    if (seen.has(k)) continue
    out.push({ value: k, label: k + (n ? '（约 ' + n + ' 行）' : '') })
  }
  return out
}

function suggest(c, q) {
  const s = (q || '').trim().toLowerCase()
  return valueOptions(c)
    .filter(o => !s || o.value.toLowerCase().includes(s) || o.label.toLowerCase().includes(s))
    .slice(0, 50)
    .map(o => ({ value: o.value }))
}

/** 切换操作符时把值搬过去，避免"选了 IN 发现刚才填的值没了"。 */
function onOpChange(c) {
  if (multi(c) && c.v1) {
    c.values = [c.v1]
    c.v1 = ''
  } else if (!multi(c) && !noValue(c) && c.values.length) {
    c.v1 = c.values[0]
    c.values = []
  }
}

/* 生成 */

const blank = v => v === undefined || v === null || String(v).trim() === ''

function lit(c, v) {
  const s = String(v)
  if (numeric(c) && /^-?\d+(\.\d+)?$/.test(s)) return s
  return "'" + s.replace(/'/g, "''") + "'"
}

function sqlOf(c) {
  const col = c.table + '.' + c.column
  if (noValue(c)) return col + ' ' + c.op
  if (multi(c)) {
    const vals = (c.values || []).map(v => String(v)).filter(v => v.trim() !== '')
    if (!vals.length) return ''
    return col + ' ' + c.op + ' (' + vals.map(v => lit(c, v)).join(', ') + ')'
  }
  if (blank(c.v1)) return ''
  return col + ' ' + c.op + ' ' + lit(c, c.v1)
}

/**
 * 条件 → SQL。
 *
 * <p>出现「或」时按 AND 分段，段内用 OR 连接并加括号：`A OR B AND C` 在 SQL 里
 * 是 `A OR (B AND C)`，与"从上往下写"的直觉相反。加括号把优先级写在文本里，
 * 人复制走这段口径时不会得到另一套语义。
 */
const sql = computed(() => {
  const parts = []
  let group = []
  for (const c of conds.value) {
    const s = sqlOf(c)
    if (!s) continue
    if (c.connector === 'OR' && group.length) group.push(s)
    else {
      if (group.length) parts.push(group)
      group = [s]
    }
  }
  if (group.length) parts.push(group)
  return parts
    .map(g => (g.length === 1 ? g[0] : g.reduce((a, b) => '(' + a + ' OR ' + b + ')')))
    .join('\n  AND ')
})

function apply() {
  emit('update:modelValue', sql.value)
  open.value = false
}

/* ---------------------------------------------------------------- 反解 */

const COND_RE = /^\s*([A-Za-z_][\w$]*\.[A-Za-z_][\w$]*)\s*(NOT\s+IN|IN|NOT\s+LIKE|LIKE|IS\s+NOT\s+NULL|IS\s+NULL|>=|<=|<>|!=|=|>|<)\s*(.*)$/i

/**
 * 把已有口径解析回条件。返回 `null` 表示"看不懂"，调用方据此提示会被整体替换。
 *
 * <p>刻意只认构造器自己会生成的形态（`列 比较符 值`，用 AND 连接）。想覆盖全部 SQL
 * 就得写一个解析器，而半懂的解析比不懂更危险：把 `a OR b` 拆成两条 AND 条件，
 * 生成出来的口径会静默变成另一个意思。
 */
function parseFilter(text) {
  const raw = (text || '').trim()
  if (!raw) return []
  const chunks = raw.split(/\s+AND\s+/i)
  const out = []
  for (const chunk of chunks) {
    const m = COND_RE.exec(chunk.trim())
    if (!m) return null
    const [table, column] = m[1].split('.')
    const t = props.tables.find(x => x.name.toLowerCase() === table.toLowerCase())
    const c = t ? (t.columns || []).find(x => x.name.toLowerCase() === column.toLowerCase()) : null
    if (!c) return null
    const op = m[2].replace(/\s+/g, ' ').toUpperCase()
    const vals = parseValues(m[3])
    out.push({
      __id: ++seq,
      table: t.name,
      column: c.name,
      dataType: c.dataType || '',
      options: c.options || null,
      sampleValues: c.sampleValues || null,
      op,
      connector: 'AND',
      values: MULTI.has(op) ? vals : [],
      v1: MULTI.has(op) || NO_VALUE.has(op) ? '' : (vals[0] || '')
    })
  }
  return out
}

/** `('1', '2')` / `'x'` / `123` → 字符串数组。引号内的逗号不会被切开。 */
function parseValues(raw) {
  const s = (raw || '').trim()
  if (!s) return []
  const inner = s.startsWith('(') ? s.replace(/^\(/, '').replace(/\)$/, '') : s
  const tokens = inner.match(/'([^']|'')*'|[^,\s]+/g) || []
  return tokens.map(x => x.replace(/^'/, '').replace(/'$/, '').replace(/''/g, "'"))
}
</script>

<style scoped>
/* 高度由内容决定（列多时左栏列表封顶），不要固定最小高度 —— 只有一条条件时
   下半屏全是空的，看起来像加载失败 */
.fb-body {
  display: flex;
  gap: 12px;
  min-height: 0;
  max-height: 62vh;
}
.fb-left {
  width: 320px;
  flex: 0 0 320px;
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid var(--el-border-color-lighter);
  padding-right: 12px;
}
.fb-scope {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 8px 0 6px;
}
.fb-scope :deep(.el-radio-button__inner) {
  padding: 4px 9px;
}
.fb-cols {
  flex: 1;
  overflow: auto;
  min-height: 140px;
  max-height: 340px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  padding: 2px;
}
.fb-col {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 3px 6px;
  border-radius: 3px;
  cursor: pointer;
  font-size: 12px;
  line-height: 18px;
}
.fb-col:hover {
  background: var(--el-color-primary-light-9);
}
.fb-col-name {
  font-size: 11.5px;
  color: var(--el-color-primary);
  white-space: nowrap;
}
.fb-biz {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-regular);
}
.fb-type {
  font-size: 10.5px;
  color: var(--el-text-color-secondary);
}
.fb-note,
.fb-hint {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.fb-note {
  margin-top: 6px;
}
.fb-right {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.fb-conds {
  flex: 0 1 auto;
  overflow: auto;
  min-height: 0;
  max-height: 46vh;
}
.fb-cond {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-bottom: 6px;
}
.fb-conn {
  width: 56px;
  flex: 0 0 56px;
}
.fb-conn-first {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
.fb-cond-col {
  width: 168px;
  flex: 0 0 168px;
  font-size: 11.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-color-primary);
}
.fb-op {
  width: 100px;
  flex: 0 0 100px;
}
.fb-val {
  flex: 1;
  min-width: 90px;
}
.fb-noval {
  flex: 1;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.fb-del {
  flex: 0 0 20px;
  padding: 0;
}
.fb-prev {
  border-top: 1px dashed var(--el-border-color-lighter);
  padding-top: 8px;
  margin-top: 4px;
}
.fb-prev-head {
  display: flex;
  gap: 8px;
  align-items: baseline;
  font-size: 12px;
  font-weight: 600;
  margin-bottom: 4px;
}
.fb-sql {
  margin: 0;
  padding: 8px;
  max-height: 150px;
  overflow: auto;
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
  font-size: 11.5px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
.fb-empty {
  padding: 10px 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.fb-foot {
  display: flex;
  align-items: center;
  gap: 8px;
}
.fb-spacer {
  flex: 1;
}
.fb-warn {
  font-size: 11.5px;
  color: var(--el-color-warning);
}
</style>
