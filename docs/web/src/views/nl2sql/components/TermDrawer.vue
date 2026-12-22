<template>
  <el-drawer
    :model-value="modelValue"
    :size="620"
    :title="'业务词典 · ' + (ds || '')"
    append-to-body
    @update:model-value="v => $emit('update:modelValue', v)"
    @open="load"
  >
    <div class="head">
      <div class="hint">
        同一句话里出现下面这些说法时，按它指向的对象去理解和取数。
        <b>与列上填的别名并存</b>：别名描述"这一列还叫什么"，词典补的是
        "一个说法指向多个对象"和"某个岗位的方言"。
      </div>
      <div class="ops">
        <el-input v-model="keyword" size="small" placeholder="筛词 / 目标" clearable style="width: 160px" />
        <el-button size="small" @click="openImport">批量导入…</el-button>
        <el-button size="small" type="primary" :disabled="!canAdd" @click="add">添加</el-button>
      </div>
    </div>

    <el-form :inline="true" size="small" class="add-form">
      <el-form-item label="说法">
        <el-input v-model="form.term" placeholder="流水 / 料号" style="width: 150px" />
      </el-form-item>
      <el-form-item label="指向">
        <el-cascader
          v-model="form.target"
          :options="options"
          :props="{ expandTrigger: 'click' }"
          popper-class="term-cascader-popper"
          placement="bottom-end"
          placeholder="指标 / 表 / 列"
          clearable
          style="width: 260px"
        />
      </el-form-item>
      <el-form-item label="性质">
        <el-select v-model="form.kind" style="width: 110px">
          <el-option v-for="k in KINDS" :key="k.v" :label="k.label" :value="k.v" />
        </el-select>
      </el-form-item>
      <el-form-item label="说明">
        <el-input v-model="form.note" placeholder="谁这么叫（可空）" style="width: 180px" />
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="shown" size="small" height="calc(100vh - 300px)">
      <el-table-column prop="term" label="说法" width="130" />
      <el-table-column label="指向" min-width="180">
        <template #default="{ row }">
          <span v-if="row.targetLabel">{{ row.targetLabel }}</span>
          <!-- 目标被删掉了但词还留着：不自动删，只标出来，那个说法可能还要指到别处 -->
          <el-tag v-else type="danger" size="small" effect="plain">对象已不存在</el-tag>
          <div class="sub">{{ row.targetType }} · {{ row.targetRef }}</div>
        </template>
      </el-table-column>
      <el-table-column label="性质" width="90">
        <template #default="{ row }">{{ kindLabel(row.kind) }}</template>
      </el-table-column>
      <el-table-column prop="note" label="说明" min-width="140" show-overflow-tooltip />
      <el-table-column label="启用" width="70">
        <template #default="{ row }">
          <el-switch :model-value="row.enabled" @change="v => toggle(row, v)" />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="70">
        <template #default="{ row }">
          <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <span class="note">还没有词条。上面的「说法 + 指向」填一行就能加。</span>
      </template>
    </el-table>

    <!-- 批量导入：真实项目的词表是客户给的一张 Excel，一条条录不现实 -->
    <el-dialog v-model="importDlg" title="批量导入词条" width="720px" append-to-body
               :close-on-click-modal="false">
      <div class="hint">
        一行一条，从 Excel 复制也行（Tab 分隔）；也认英文/中文逗号。<code>#</code> 开头的行和空行会被跳过。<br>
        格式：<code>说法, 指向[, 性质][, 说明]</code>　指向写 <code>表名</code>、<code>表名.列名</code>
        或指标 code；性质可省（同义/缩写/方言/错写）。
      </div>
      <el-input v-model="raw" type="textarea" :rows="10" spellcheck="false"
                placeholder="流水号,sd_sales_order.order_no,同义,华东区管这叫流水&#10;料号,md_material.code&#10;销售额,order_amount" />

      <div class="preview-head">
        <span>识别到 <b>{{ parsed.length }}</b> 条</span>
        <span v-if="badLines" class="bad">· {{ badLines }} 条有问题</span>
        <span v-else-if="parsed.length" class="good">· 格式检查通过</span>
        <span class="sub">提交后若任何一行不合法，整批都不会写入</span>
      </div>
      <el-table v-if="parsed.length" :data="parsed" size="small" max-height="220" class="preview">
        <el-table-column prop="line" label="行" width="52" align="right" />
        <el-table-column prop="term" label="说法" width="120" show-overflow-tooltip />
        <el-table-column label="指向" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.targetRef }}
            <span class="sub">{{ typeLabel(row.targetType) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="kind" label="性质" width="80" />
        <el-table-column label="问题" min-width="160">
          <template #default="{ row }">
            <span :class="row.error ? 'bad' : 'good'">{{ row.error || '可以导入' }}</span>
          </template>
        </el-table-column>
      </el-table>

      <template #footer>
        <div class="dialog-footer">
          <el-button :loading="importing" :disabled="!parsed.length || !!badLines" @click="submitImport">
            导入 {{ parsed.length }} 条
          </el-button>
          <el-button @click="importDlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import admin, { dsPath } from '@/utils/adminApi'

/** 业务词典维护抽屉。 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  ds: { type: String, default: '' },
  /** 元数据快照（含 tables / metrics），用来生成"指向"的候选 */
  snap: { type: Object, default: () => ({}) }
})

defineEmits(['update:modelValue'])

const KINDS = [
  { v: 'SYNONYM', label: '同义' },
  { v: 'ABBR', label: '缩写' },
  { v: 'DIALECT', label: '方言' },
  { v: 'MISTAKE', label: '错写' }
]

const loading = ref(false)
const rows = ref([])
const keyword = ref('')
const form = ref({ term: '', target: null, kind: 'SYNONYM', note: '' })

/** 指向的候选：三级级联（指标 / 表 / 表下的列）。 */
const options = computed(() => {
  const metrics = (props.snap.metrics || []).map(m => ({
    value: m.code, label: m.bizName || m.code
  }))
  const tables = (props.snap.tables || []).map(t => ({
    value: t.name,
    label: t.bizName || t.name,
    children: (t.columns || []).map(c => ({ value: c.name, label: c.bizName || c.name }))
  }))
  return [
    { value: 'METRIC', label: '指标', children: metrics },
    { value: 'TABLE', label: '表', children: tables }
  ]
})

const shown = computed(() => {
  const kw = (keyword.value || '').trim().toLowerCase()
  if (!kw) return rows.value
  return rows.value.filter(r =>
    (r.term || '').toLowerCase().includes(kw) ||
    (r.targetLabel || '').toLowerCase().includes(kw) ||
    (r.targetRef || '').toLowerCase().includes(kw))
})

const canAdd = computed(() => (form.value.term || '').trim().length >= 2 && !!targetOf())

function targetOf() {
  const v = form.value.target
  if (!v || !v.length) return null
  // 三级 = 表下的列，type 必须换成 COLUMN：后端按 type 分派校验， 传 TABLE 加 "表.列" 的 ref 会被当成表名去查。
  if (v.length >= 3) return { type: 'COLUMN', ref: v[1] + '.' + v[2] }
  return { type: v[0], ref: v[1] }
}

function kindLabel(k) {
  return (KINDS.find(x => x.v === k) || { label: k || '同义' }).label
}

async function load() {
  if (!props.ds) return
  loading.value = true
  try {
    rows.value = await admin.get(dsPath(props.ds) + '/meta/terms')
  } catch (e) {
    ElMessage.error(e.message || '读取词典失败')
  } finally {
    loading.value = false
  }
}

async function save(payload) {
  await admin.post(dsPath(props.ds) + '/meta/terms', payload)
  await load()
}

async function add() {
  const t = targetOf()
  if (!t) return
  try {
    await save({
      term: form.value.term.trim(),
      targetType: t.type,
      targetRef: t.ref,
      kind: form.value.kind,
      note: form.value.note || null,
      enabled: true
    })
    form.value = { term: '', target: null, kind: 'SYNONYM', note: '' }
    ElMessage.success('已保存')
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  }
}

/** 停用而不是删除：改回主意时不用重填说明；停用的词不参与联想与召回 */
async function toggle(row, v) {
  try {
    await save({
      term: row.term,
      targetType: row.targetType,
      targetRef: row.targetRef,
      kind: row.kind,
      note: row.note,
      enabled: !!v
    })
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  }
}

async function remove(row) {
  const yes = await ElMessageBox.confirm(
    `删除「${row.term}」指向「${row.targetLabel || row.targetRef}」的这条词？`, '删除词条',
    { type: 'warning' }).catch(() => false)
  if (!yes) return
  try {
    await admin.delete(dsPath(props.ds) + '/meta/terms/' + row.id)
    await load()
    ElMessage.success('已删除')
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

// 批量导入

const importDlg = ref(false)
const importing = ref(false)
const raw = ref('')
const parsed = ref([])

const badLines = computed(() => parsed.value.filter(r => r.error).length)

/** 表名 / 指标 code / 表.列（小写）三个集合，用来判定"指向"该是什么类型 */
const tableSet = computed(() => new Set((props.snap.tables || []).map(t => t.name)))
const metricSet = computed(() => new Set((props.snap.metrics || []).map(m => m.code)))
const columnSet = computed(() => {
  const s = new Set()
  for (const t of props.snap.tables || []) {
    for (const c of t.columns || []) s.add((t.name + '.' + c.name).toLowerCase())
  }
  return s
})

const KIND_ALIAS = { 同义: 'SYNONYM', 缩写: 'ABBR', 方言: 'DIALECT', 错写: 'MISTAKE' }

/** 第三段到底是"性质"还是"说明"：认得就当性质，认不得整段算说明 */
function kindOf(token) {
  if (!token) return null
  const up = token.toUpperCase()
  if (KINDS.some(k => k.v === up)) return up
  return KIND_ALIAS[token] || null
}

function typeLabel(t) {
  return { COLUMN: '列', TABLE: '表', METRIC: '指标' }[t] || ''
}

/** 判定指向的类型；判不出来返回 null。 */
function resolveType(ref) {
  if (!ref) return null
  if (ref.includes('.')) return columnSet.value.has(ref.toLowerCase()) ? 'COLUMN' : null
  if (tableSet.value.has(ref)) return 'TABLE'
  if (metricSet.value.has(ref)) return 'METRIC'
  return null
}

/** 解析 textarea。 */
function parseRows() {
  const out = []
  const seen = new Map()
  const lines = (raw.value || '').split(/\r?\n/)
  for (let i = 0; i < lines.length; i++) {
    const text = lines[i].trim()
    if (!text || text.startsWith('#')) continue
    const cells = (text.includes('\t') ? text.split('\t') : text.split(/[,，]/)).map(c => c.trim())
    const term = cells[0] || ''
    const targetRef = cells[1] || ''
    const rest = cells.slice(2).filter(Boolean)
    let kind = 'SYNONYM'
    let note = null
    if (rest.length) {
      const k = kindOf(rest[0])
      if (k) {
        kind = k
        note = rest.slice(1).join(' ') || null
      } else {
        note = rest.join(' ')
      }
    }
    const type = resolveType(targetRef)
    const row = { line: i + 1, term, targetRef, targetType: type, kind, note, error: null }

    if (term.length < 2) {
      row.error = '说法至少要 2 个字'
    } else if (term.length > 32) {
      row.error = '说法最多 32 字'
    } else if (!targetRef) {
      row.error = '缺少指向（表名 / 表名.列名 / 指标 code）'
    } else if (!type) {
      row.error = targetRef.includes('.') ? '列不存在：' + targetRef : '表或指标不存在：' + targetRef
    } else {
      const key = type + '|' + targetRef + '|' + term
      if (seen.has(key)) {
        row.error = '与本批第 ' + seen.get(key) + ' 行重复'
      } else {
        seen.set(key, i + 1)
      }
    }
    out.push(row)
  }
  return out
}

watch(raw, () => {
  parsed.value = parseRows()
})

function openImport() {
  raw.value = ''
  parsed.value = []
  importDlg.value = true
}

async function submitImport() {
  importing.value = true
  try {
    const items = parsed.value.map(r => ({
      term: r.term, targetType: r.targetType, targetRef: r.targetRef,
      kind: r.kind, note: r.note, enabled: true
    }))
    const ack = await admin.post(dsPath(props.ds) + '/meta/terms/batch', { items })
    if (ack.ok) {
      ElMessage.success(`已导入 ${ack.saved} 条` + (ack.overwritten ? `（覆盖 ${ack.overwritten} 条）` : ''))
      importDlg.value = false
      raw.value = ''
      await load()
      return
    }
    // 服务端说不行：它给的是 items 下标，正好对上 parsed 的下标，标回对应行
    for (const e of ack.errors || []) {
      const row = parsed.value[e.index]
      if (row) row.error = e.message
    }
    ElMessage.error(`${(ack.errors || []).length} 行不合法，整批未写入`)
  } catch (e) {
    ElMessage.error(e.message || '导入失败')
  } finally {
    importing.value = false
  }
}
</script>

<style scoped>
.head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.hint {
  flex: 1;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.ops {
  display: flex;
  gap: 8px;
  flex: none;
}
.add-form {
  margin-top: 10px;
}
.sub {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.preview-head {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin: 10px 0 6px;
  font-size: 12px;
}
.preview-head .sub {
  margin-left: auto;
}
.preview {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}
/* 「有问题」比「可以导入」更需要被看见：这一列决定了整批能不能提交 */
.bad {
  color: var(--el-color-danger);
  font-size: 12px;
}
.good {
  color: var(--el-color-success);
  font-size: 12px;
}
.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>

<style>
/*
 * 「指向」级联面板。这段**不能 scoped**：面板 teleport 到 body，scoped 的
 * data-v 属性选不中它。
 *
 * 栏宽压到 150px 是关键：默认 180px × 三栏 = 540px，超过抽屉宽度（620px 且贴右），
 * 展开到第三层时面板只能向左溢出，并触发 popper 重算 —— 实测从 x1238,y217 跳到
 * x684,y90，整个盖住背后的表与列列表。450px 之后左移幅度小得多，且不再纵跳。
 */
.term-cascader-popper .el-cascader-menu {
  min-width: 150px;
  width: 150px;
}
.term-cascader-popper .el-cascader-menu__wrap {
  max-height: 260px;
}
.term-cascader-popper .el-cascader-node {
  padding-right: 10px;
  padding-left: 10px;
}
</style>
