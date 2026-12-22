<template>
  <div class="page">
    <div v-if="error" class="page-err">{{ error }}</div>
    <Workbench
      v-if="draftRef"
      ref="wbRef"
      :draft="draftRef"
      :ds="ds"
      :datasets="datasets"
      title="表与列"
      @update:ds="switchDs"
      @reload="afterChange"
      @saved="afterChange"
      @changed="afterChange"
    >
      <!-- 左栏：表 ---------------- -->
      <template #nav>
        <div class="pane-head">
          表 <span class="pane-sub">{{ shownTables.length }}/{{ tables.length }}</span>
        </div>
        <el-input v-model="search" size="small" placeholder="搜表名 / 业务名" clearable class="mb6" />
        <div
          v-for="t in shownTables"
          :key="t.name"
          class="row-item"
          :class="{ on: t.name === selTable && !tableForm, chg: tableChanged(t.name) }"
          :title="tableChanged(t.name) ? '这张表有未提交的改动' : ''"
          @click="pickTable(t.name)"
        >
          <span class="row-name">{{ t.name }}</span>
          <el-tag v-if="gapCount(t)" type="warning" size="small" effect="plain" :title="gapCount(t) + ' 个业务列缺业务名'">
            {{ gapCount(t) }}
          </el-tag>
          <span class="row-sub">{{ t.bizName || '' }}</span>
        </div>
        <div v-if="!shownTables.length" class="pane-empty">没有匹配的表</div>
        <el-button size="small" class="mt6" @click="addTable" v-hasPermi="['nl2sql:meta:edit']">
          + 新增表
        </el-button>
        <!-- 词典放在这里而不是新开菜单：维护它的人此刻正看着表和列， 跳走再回来反而丢了上下文 -->
        <el-button size="small" class="mt6" @click="termDlg = true">业务词典…</el-button>
      </template>

      <!-- 中栏：列 / 筛选结果 ---------------- -->
      <template #mid>
        <template v-if="filter">
          <!-- 筛选条必须显眼：否则用户看到的是一个「少了 300 多列」的列表， 会以为导入漏了，而不是「我正在看筛选结果」 -->
          <div class="filter-bar">
            <span>
              正在筛选：<b>{{ filterDef.label }}</b> — {{ filtered.length }} 项
              <span v-if="filterDef.bulk !== 'confirm'" class="pane-sub">
                · 这一项要逐条填内容，不能批量确认
              </span>
            </span>
            <span class="pane-spacer" />
            <template v-if="filterDef.bulk === 'confirm'">
              <el-button size="small" @click="pickAll">
                {{ picked.size === filtered.length ? '取消全选' : '全选' }}
              </el-button>
              <el-button size="small" type="primary" :disabled="!picked.size" @click="confirmPicked">
                确认选中（{{ picked.size }}）
              </el-button>
            </template>
            <el-button link size="small" @click="clearFilter">清除筛选</el-button>
          </div>
          <div class="pane-head">
            <span>{{ filterDef.label }}</span>
            <span class="pane-sub">{{ filtered.length }} 项</span>
          </div>
          <MetaTable
            dense
            :rows="filtered"
            :height="'100%'"
            :row-class-name="filterRowClass"
            @row-click="r => pickFiltered(r)"
          >
            <el-table-column v-if="filterDef.bulk === 'confirm'" width="44">
              <template #default="{ row }">
                <el-checkbox
                  :model-value="picked.has(row.key)"
                  @change="v => togglePick(row.key, v)"
                  @click.stop
                />
              </template>
            </el-table-column>
            <el-table-column label="表.列" min-width="220">
              <template #default="{ row }">
                <code>{{ row.key }}</code>
              </template>
            </el-table-column>
            <el-table-column label="业务名" min-width="180">
              <template #default="{ row }">
                {{ row.col.bizName || '' }}
                <el-tag v-if="!row.col.bizName && row.col.queryable !== false" type="warning" size="small" effect="plain">缺</el-tag>
                <el-tag v-if="row.col.queryable === false" size="small" effect="plain">技术字段</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="角色" width="100">
              <template #default="{ row }">{{ row.col.role || '' }}</template>
            </el-table-column>
          </MetaTable>
        </template>

        <template v-else-if="table">
          <div class="pane-head">
            <span>{{ table.name }}</span>
            <span class="pane-sub">{{ (table.columns || []).length }} 列</span>
            <el-tag v-if="tableChanged(table.name)" type="warning" size="small" effect="plain">有未提交改动</el-tag>
            <span class="pane-spacer" />
            <el-button size="small" @click="tableForm = true">表属性</el-button>
          </div>
          <!-- 点整行即选中右栏（不再用勾选框表达"当前行"，勾选框只能表达"要批量干什么"） -->
          <MetaTable
            dense
            :rows="table.columns || []"
            :height="'100%'"
            empty-text="这张表还没有列"
            :row-class-name="colRowClass"
            @row-click="row => pickColumn(row.name)"
          >
            <el-table-column label="列名" min-width="130">
              <template #default="{ row }"><code>{{ row.name }}</code></template>
            </el-table-column>
            <el-table-column label="业务名" min-width="140">
              <template #default="{ row }">
                {{ row.bizName || '' }}
                <el-tag v-if="row.queryable !== false && !row.bizName" type="warning" size="small" effect="plain">!</el-tag>
                <el-tag v-if="row.reviewed === false" size="small" effect="plain" title="规则或注释生成，尚未人工确认">待</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="角色" width="88">
              <template #default="{ row }">{{ row.role || '' }}</template>
            </el-table-column>
            <el-table-column label="类型" width="88">
              <template #default="{ row }">{{ row.dataType || '' }}</template>
            </el-table-column>
            <el-table-column label="单位" width="66">
              <template #default="{ row }">{{ row.unit || '' }}</template>
            </el-table-column>
            <!-- fixed：中栏只有 600 出头，六列加起来一定溢出；不钉住的话 「操作」会被推到横向滚动区外面，等于列头白加 -->
            <el-table-column label="操作" width="70" align="center" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click.stop="pickColumn(row.name)">编辑</el-button>
              </template>
            </el-table-column>
          </MetaTable>
          <el-button size="small" class="mt6" @click="addColumn" v-hasPermi="['nl2sql:meta:edit']">
            + 新增列
          </el-button>
        </template>

        <div v-else class="pane-empty">左侧没有表</div>
      </template>

      <!-- 右栏：属性 ---------------- -->
      <template #side>
        <template v-if="tableForm && table">
          <div class="pane-head">
            表 · <code>{{ table.name }}</code>
            <span class="pane-spacer" />
            <el-button link size="small" @click="tableForm = false">回到列</el-button>
          </div>
          <el-form label-position="top" size="small">
            <el-form-item label="业务名">
              <el-input v-model="table.bizName" @input="touch" />
            </el-form-item>
            <el-form-item label="别名（逗号分隔）">
              <el-input :model-value="joinList(table.aliases)" @update:model-value="v => setList(table, 'aliases', v)" />
            </el-form-item>
            <el-form-item label="粒度：一行代表什么">
              <el-input v-model="table.grain" placeholder="一笔订单 / 一笔订单明细" @input="touch" />
            </el-form-item>
            <el-form-item label="说明">
              <el-input v-model="table.description" type="textarea" :rows="3" @input="touch" />
            </el-form-item>
            <el-checkbox
              :model-value="table.queryable !== false"
              @change="v => setFlag(table, 'queryable', v)"
            >可被问句命中</el-checkbox>
            <el-checkbox
              :model-value="!!table.sensitive"
              @change="v => setFlag(table, 'sensitive', v)"
            >整表敏感</el-checkbox>
          </el-form>
        </template>

        <template v-else-if="column">
          <div class="pane-head">列 · <code>{{ column.name }}</code></div>
          <div v-if="column.reviewed === false" class="note warn">
            ⚠ 这一列的内容由注释或规则生成，尚未人工确认
            <div class="note-act">
              <el-button size="small" type="warning" plain :loading="confirming" @click="confirmColumn">
                内容无误，确认
              </el-button>
            </div>
          </div>

          <div class="sec">人填</div>
          <el-form label-position="top" size="small">
            <el-form-item label="业务名">
              <el-input v-model="column.bizName" @input="touch" />
            </el-form-item>
            <el-row :gutter="8">
              <el-col :span="12">
                <el-form-item label="角色">
                  <el-select :model-value="column.role" @update:model-value="v => setVal(column, 'role', v)">
                    <el-option v-for="r in ROLES" :key="r" :label="r" :value="r" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="类型">
                  <el-select :model-value="column.dataType" @update:model-value="v => setVal(column, 'dataType', v)">
                    <el-option v-for="r in TYPES" :key="r" :label="r" :value="r" />
                  </el-select>
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="单位（可空）">
              <el-input v-model="column.unit" placeholder="元 / 人 / 次" @input="touch" />
            </el-form-item>
            <el-form-item label="别名（逗号分隔）">
              <el-input :model-value="joinList(column.aliases)" @update:model-value="v => setList(column, 'aliases', v)" />
            </el-form-item>
            <el-form-item label="说明（会进 prompt）">
              <el-input v-model="column.description" type="textarea" :rows="2" @input="touch" />
            </el-form-item>
          </el-form>

          <template v-if="isEnum">
            <div class="sec">枚举字典</div>
            <el-form label-position="top" size="small">
              <el-form-item label="每行 编码=中文">
                <el-input
                  :model-value="optionsText(column.options)"
                  type="textarea"
                  :rows="4"
                  @update:model-value="v => setOptions(column, v)"
                />
              </el-form-item>
            </el-form>
          </template>

          <div v-if="sampleKeys.length" class="sec">采样到的真实取值（只缺中文标签）</div>
          <div v-if="sampleKeys.length" class="samples">
            <span v-for="k in sampleKeys" :key="k">{{ k }}<i v-if="sampleCount(k) != null">({{ sampleCount(k) }})</i></span>
          </div>
          <el-button v-if="sampleKeys.length" size="small" class="mt6" @click="fillOptions">按采样值填入字典骨架</el-button>

          <div class="sec">参与问答</div>
          <el-checkbox
            :model-value="column.queryable !== false"
            @change="v => setFlag(column, 'queryable', v)"
          >这一列可以被模型看到</el-checkbox>

          <div class="sec">合规</div>
          <el-checkbox
            :model-value="!!column.sensitive"
            @change="v => setFlag(column, 'sensitive', v)"
          >这一列的值要脱敏</el-checkbox>
          <div class="note">
            勾上之后，问句查出这一列时单元格显示 <code>***</code>，
            答案文案里出现的原值也会被擦掉。勾掉（而不是不勾）表示
            "人工确认过不敏感"，抽取规则下次不会再把它标回来。
          </div>

          <el-button size="small" type="danger" plain class="mt10" @click="delColumn">删除列</el-button>
        </template>

        <div v-else class="pane-empty">选一个列</div>
      </template>
    </Workbench>

    <el-empty v-else-if="!loading" description="还没有数据集">
      <span class="note">先到「数据集」建一个，再回来维护表与列。</span>
    </el-empty>

    <TermDrawer v-model="termDlg" :ds="ds" :snap="snap" />

    <!-- 新增走弹窗、编辑留右栏：新增是"造一个对象"（字段少、一次性）， 编辑是"连续调参"（要边看列表边改，且改动要进草稿）。 -->
    <el-dialog title="添加表" v-model="addTableDlg" width="500px" append-to-body :close-on-click-modal="false">      <el-form ref="tRef" :model="newTable" :rules="tableRules" label-width="100px">
        <el-form-item label="物理表名" prop="name">
          <el-input v-model="newTable.name" placeholder="与业务库一致，如 t_order" />
        </el-form-item>
        <el-form-item label="业务名" prop="bizName">
          <el-input v-model="newTable.bizName" placeholder="订单" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="newTable.description" type="textarea" :rows="2" placeholder="这张表一行代表什么" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitTable">确 定</el-button>
          <el-button @click="addTableDlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog title="添加列" v-model="addColDlg" width="500px" append-to-body :close-on-click-modal="false">
      <el-form ref="cRef" :model="newColumn" :rules="colRules" label-width="100px">
        <el-form-item label="物理列名" prop="name">
          <el-input v-model="newColumn.name" placeholder="与业务库一致，如 order_amount" />
        </el-form-item>
        <el-form-item label="数据类型" prop="dataType">
          <el-select v-model="newColumn.dataType" style="width: 100%">
            <el-option v-for="t in TYPES" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="角色" prop="role">
          <el-select v-model="newColumn.role" style="width: 100%">
            <el-option v-for="r in ROLES" :key="r" :label="r" :value="r" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务名">
          <el-input v-model="newColumn.bizName" placeholder="订单金额" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitColumn">确 定</el-button>
          <el-button @click="addColDlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, getCurrentInstance, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import admin, { dsPath } from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import { ROLES, TYPES, splitList, joinList, optionsText, parseOptions, changeSet } from '@/utils/metaCore'
import Workbench from '../components/Workbench.vue'
import MetaTable from '../components/MetaTable.vue'
import TermDrawer from '../components/TermDrawer.vue'
import { useMetaDraft } from '../composables/useMetaDraft'

const { proxy } = getCurrentInstance()
const route = useRoute()
const router = useRouter()
const meta = useMetaStore()

/** 新增表 / 新增列的弹窗。 */
const addTableDlg = ref(false)
const addColDlg = ref(false)
/** 业务词典抽屉：词条不在快照里（它是独立资源），所以单独一套读写 */
const termDlg = ref(false)
const newTable = ref({ name: '', bizName: '', description: '' })
const newColumn = ref({ name: '', dataType: 'DIM', role: 'DIM', bizName: '' })
const tableRules = {
  name: [{ required: true, message: '物理表名不能为空', trigger: 'blur' }]
}
const colRules = {
  name: [{ required: true, message: '物理列名不能为空', trigger: 'blur' }],
  dataType: [{ required: true, message: '请选择数据类型', trigger: 'change' }],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }]
}

/** 待办页「去处理」带过来的筛选。 */
const FILTERS = {
  noBizName: {
    label: '缺业务名',
    test: c => c.queryable !== false && !(c.bizName || '').trim()
  },
  enumNoDict: {
    label: '枚举缺字典',
    test: c => (c.role || '').toUpperCase() === 'ENUM' && !(c.options && Object.keys(c.options).length)
  },
  notQueryable: {
    label: '技术字段（不进 prompt）',
    test: c => c.queryable === false
  },
  pending: {
    label: '待确认', bulk: 'confirm',
    test: c => c.reviewed === false
  }
}

const datasets = ref([])
const ds = ref(route.query.ds || '')
const filterKey = computed(() => (FILTERS[route.query.filter] ? route.query.filter : ''))
const filterDef = computed(() => FILTERS[filterKey.value] || {})
const filter = computed(() => !!filterKey.value)

const { draft: draftRef, loading, error, snap, ver, summary } = useMetaDraft(ds)

const selTable = ref(null)
const selColumn = ref(null)
const tableForm = ref(false)
const search = ref('')
const picked = ref(new Set())
const confirming = ref(false)

const tables = computed(() => (ver.value, snap.value.tables || []))
const shownTables = computed(() => {
  const kw = (search.value || '').trim().toLowerCase()
  if (!kw) return tables.value
  return tables.value.filter(t =>
    (t.name || '').toLowerCase().includes(kw) || (t.bizName || '').toLowerCase().includes(kw))
})
const table = computed(() => tables.value.find(t => t.name === selTable.value) || null)
const column = computed(() => {
  const t = table.value
  return t ? (t.columns || []).find(c => c.name === selColumn.value) || null : null
})
const isEnum = computed(() => {
  const c = column.value
  return !!c && ((c.role || '').toUpperCase() === 'ENUM' || !!c.options)
})
/** 采样值有两种形状：本工程内省写的是数组 ["A","B"]，库注释与旧数据约定是 对象 {"A": 12}（值 → 出现行数）。 */
const sampleKeys = computed(() => {
  const s = column.value && column.value.sampleValues
  if (!s) return []
  return Array.isArray(s) ? s : Object.keys(s)
})

/** 只有对象形状带出现行数；数组形状不显示括号，免得出现 "(undefined)" */
const sampleCount = (k) => {
  const s = column.value && column.value.sampleValues
  return s && !Array.isArray(s) ? s[k] : null
}

/** 筛选结果（跨表）。 */
const filtered = computed(() => {
  const f = FILTERS[filterKey.value]
  if (!f) return []
  ver.value
  const dirty = changeSet(summary.value)
  const out = []
  for (const t of snap.value.tables || []) {
    for (const c of t.columns || []) {
      const key = t.name + '.' + c.name
      if (f.test(c) || dirty.has('col:' + key)) out.push({ key, table: t.name, col: c })
    }
  }
  return out
})

const gapCount = t => (t.columns || []).filter(c => c.queryable !== false && !(c.bizName || '').trim()).length

/* 改动高亮 */

/** 改动索引（col:表.列 / table:表）。 */
const changed = computed(() => changeSet(summary.value))

/** 表自己有改动，或它下面有列改动，都算这张表"动了" */
function tableChanged(name) {
  if (changed.value.has('table:' + name)) return true
  const t = tables.value.find(x => x.name === name)
  return !!t && (t.columns || []).some(c => changed.value.has('col:' + name + '.' + c.name))
}

/** 列行的改动态。 */
const colRowClass = ({ row }) => {
  const cls = []
  const t = table.value
  if (t && changed.value.has('col:' + t.name + '.' + row.name)) cls.push('row-chg')
  // 勾选框删掉之后，行底色是"当前在看哪一列"的唯一提示
  if (!tableForm.value && row.name === selColumn.value) cls.push('row-on')
  return cls.join(' ')
}

const filterRowClass = ({ row }) => (changed.value.has('col:' + row.key) ? 'row-chg' : '')

/* 装载 */

async function boot() {
  // 读 store 而不是依赖返回值：force 刷新的返回值有过没拿到的情形， 而 store 里上一次成功的值还在——用它会显示"还没有数据集"，与实际不符
  await meta.ensureDatasets(true).catch(e => console.error('[meta] 数据集清单刷新失败:', e && (e.message || e)))
  datasets.value = meta.datasets || []
  if (!ds.value && datasets.value.length) {
    // 没有指定域时落到第一个：直接给空页面等于让用户先学会改 URL
    switchDs(datasets.value[0].code)
  }
}

function switchDs(code) {
  if (!code) return
  ds.value = code
  router.replace({ path: route.path, query: { ...route.query, ds: code } })
}

/** 校验/提交/撤销之后：选中项可能指向已被删掉的表或列，要重新对齐 */
function afterChange() {
  ensureSelection()
}

/** 选中项校验。 */
function ensureSelection() {
  const ts = tables.value
  if (!ts.some(t => t.name === selTable.value)) {
    selTable.value = ts.length ? ts[0].name : null
  }
  const t = table.value
  if (!t || !(t.columns || []).some(c => c.name === selColumn.value)) {
    selColumn.value = t && t.columns && t.columns.length ? t.columns[0].name : null
  }
}

// 带筛选进来时把选中项对准筛选结果的第一条：否则列表里是 md_bom.id、 右栏却显示 sys_user.id 的属性，用户会以为自己点错了行。
watch(filtered, rows => {
  if (!filter.value || !rows.length) return
  const inList = rows.some(r => r.table === selTable.value && r.col.name === selColumn.value)
  if (!inList) {
    selTable.value = rows[0].table
    selColumn.value = rows[0].col.name
  }
}, { immediate: true })

watch(tables, ensureSelection, { immediate: true })
watch(ds, () => {
  selTable.value = null
  selColumn.value = null
  tableForm.value = false
  picked.value = new Set()
})

/* 编辑 */

function touch() {
  if (draftRef.value) draftRef.value.touch()
}

function setVal(obj, key, v) {
  obj[key] = v
  touch()
}

function setList(obj, key, text) {
  obj[key] = splitList(text)
  touch()
}

function setFlag(obj, key, v) {
  obj[key] = !!v
  touch()
}

function setOptions(obj, text) {
  obj.options = parseOptions(text)
  touch()
}

function pickTable(name) {
  selTable.value = name
  tableForm.value = false
  const t = tables.value.find(x => x.name === name)
  selColumn.value = t && t.columns && t.columns.length ? t.columns[0].name : null
}

function pickColumn(name) {
  tableForm.value = false
  selColumn.value = name
}

/** 筛选结果行：点行要把左栏的表也切过去，否则右栏显示的列和列表里点的不是同一列 */
function pickFiltered(row) {
  selTable.value = row.table
  tableForm.value = false
  selColumn.value = row.col.name
}

async function addTable() {
  newTable.value = { name: '', bizName: '', description: '' }
  addTableDlg.value = true
  await nextTick()
  proxy.resetForm('tRef')
}

function submitTable() {
  proxy.$refs['tRef'].validate((valid) => {
    if (!valid) return
    const name = newTable.value.name.trim()
    if (tables.value.some((t) => t.name === name)) {
      return proxy.$modal.msgError('表已存在：' + name)
    }
    const list = snap.value.tables
    list.push({
      name,
      bizName: newTable.value.bizName.trim(),
      aliases: [],
      description: newTable.value.description.trim(),
      ord: list.length,
      columns: []
    })
    selTable.value = name
    selColumn.value = null
    tableForm.value = false
    touch()
    addTableDlg.value = false
  })
}

async function addColumn() {
  const t = table.value
  if (!t) return
  newColumn.value = { name: '', dataType: 'DIM', role: 'DIM', bizName: '' }
  addColDlg.value = true
  await nextTick()
  proxy.resetForm('cRef')
}

function submitColumn() {
  proxy.$refs['cRef'].validate((valid) => {
    if (!valid) return
    const t = table.value
    if (!t) return
    const name = newColumn.value.name.trim()
    t.columns = t.columns || []
    if (t.columns.some((c) => c.name === name)) {
      return proxy.$modal.msgError('列已存在：' + name)
    }
    t.columns.push({
      name,
      bizName: newColumn.value.bizName.trim(),
      dataType: newColumn.value.dataType,
      role: newColumn.value.role,
      description: '',
      aliases: [],
      options: null,
      ord: t.columns.length
    })
    selColumn.value = name
    tableForm.value = false
    touch()
    addColDlg.value = false
  })
}

function fillOptions() {
  const c = column.value
  const lines = optionsText(c.options).split('\n').map(x => x.trim()).filter(Boolean)
  const has = new Set(lines.map(x => x.split('=')[0].trim()))
  sampleKeys.value.filter(k => !has.has(k)).forEach(k => lines.push(k + '='))
  c.options = parseOptions(lines.join('\n'))
  touch()
  ElMessage.info('已填入编码，补上中文即可')
}

async function delColumn() {
  const c = column.value
  const t = table.value
  try {
    await ElMessageBox.confirm(`删除列 ${c.name}？引用它的指标表达式不会自动修改。`, '确认', { type: 'warning' })
  } catch (e) {
    return
  }
  t.columns = (t.columns || []).filter(x => x.name !== c.name)
  selColumn.value = t.columns.length ? t.columns[0].name : null
  touch()
}

/* 单列确认 */

/** 单列「内容无误，确认」。 */
async function confirmColumn() {
  const c = column.value
  const t = table.value
  if (!c || !t) return
  const key = t.name + '.' + c.name
  confirming.value = true
  let updated = 0
  try {
    const r = await admin.post(`${dsPath(ds.value)}/meta/columns/confirm`, { keys: [key] })
    updated = (r && r.updated) || 0
  } catch (e) {
    ElMessage.error(e.message)
    return
  } finally {
    confirming.value = false
  }
  if (!updated) {
    // 草稿里新加、还没提交过的列在服务端不存在，确认无处可落
    ElMessage.warning('这一列还没保存到服务端，先点底部「提交」')
    return
  }
  if (changed.value.has('col:' + key)) {
    // 有未提交改动时不能 reload（会连草稿一起丢）。
    c.reviewed = true
    ElMessage.success('已确认；内容改动还在草稿里，记得提交')
  } else {
    ElMessage.success('已确认')
    await draftRef.value.reload()
    ensureSelection()
  }
}

/* 批量确认 */

function togglePick(key, on) {
  const s = new Set(picked.value)
  if (on) s.add(key)
  else s.delete(key)
  picked.value = s
}

/** 批量确认列。 */
function pickAll() {
  if (picked.value.size === filtered.value.length) {
    picked.value = new Set()
  } else {
    picked.value = new Set(filtered.value.map(r => r.key))
  }
}

function clearFilter() {
  const q = { ...route.query }
  delete q.filter
  router.replace({ path: route.path, query: q })
}

async function confirmPicked() {
  const keys = Array.from(picked.value)
  if (!keys.length) return
  try {
    await ElMessageBox.confirm(
      `把选中的 ${keys.length} 列标记为「已确认」？此操作立即生效，且不能撤销。`,
      '批量确认', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    const r = await admin.post(`${dsPath(ds.value)}/meta/columns/confirm`, { keys })
    ElMessage.success(`已确认 ${r.updated} 项` + (r.updated < keys.length ? `（${keys.length - r.updated} 项已不存在，跳过）` : ''))
    picked.value = new Set()
    await draftRef.value.reload()
    ensureSelection()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

defineExpose({ confirmPicked })
boot()
</script>

<style scoped>
.page {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
  /* app-main 没有内边距（基座把 padding 交给页面）；工作台是满高的，
     所以这里要用 border-box，否则 12px 的上下内边距会把页面顶出 24px */
  box-sizing: border-box;
  padding: 12px 14px 0;
}
.page-err {
  padding: 8px 12px;
  border: 1px solid var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  border-radius: 6px;
  margin-bottom: 10px;
  font-size: 12.5px;
}
.pane-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  font-weight: 600;
  margin-bottom: 6px;
}
.pane-sub {
  font-weight: 400;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.pane-spacer {
  flex: 1;
}
.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 6px 9px;
  margin-bottom: 8px;
  border: 1px solid var(--el-color-warning-light-5);
  background: var(--el-color-warning-light-9);
  border-radius: 5px;
  font-size: 12.5px;
}
.pane-empty {
  padding: 16px 4px;
  font-size: 12.5px;
  color: var(--el-text-color-secondary);
}
.row-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 7px;
  border-radius: 4px;
  cursor: pointer;
  font-size: 12.5px;
}
.row-item:hover {
  background: var(--el-fill-color-light);
}
.row-item.on {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.row-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 110px;
}
/* 未提交改动的表：名字后面一个圆点。不能只用底色 —— 选中态（on）也要有底色，
   两者叠在一起就分不清「我选中的」和「我改过的」。 */
.row-item.chg .row-name::after {
  content: '';
  display: inline-block;
  width: 6px;
  height: 6px;
  margin-left: 5px;
  border-radius: 50%;
  background: var(--el-color-warning);
  vertical-align: middle;
}
/* el-table 的斑马纹背景优先级比普通类高，所以底色要 !important；
   左侧色条用 inset 阴影（td 上写 border-left 会被表格边框吃掉） */
:deep(.el-table__row.row-chg > td.el-table__cell) {
  background: var(--el-color-warning-light-9) !important;
}
:deep(.el-table__row.row-chg > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-warning);
}
/* 选中行。勾选框删掉之后，行底色是"当前在看哪一列"的唯一提示。
   写在 row-chg 之后：两者同时命中时底色以选中为主，左侧色条仍是黄色（表示改过）。 */
:deep(.el-table__row.row-on > td.el-table__cell) {
  background: var(--el-color-primary-light-9) !important;
}
:deep(.el-table__row.row-on > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-primary);
}
:deep(.el-table__row.row-chg.row-on > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-warning);
}
.row-sub {
  margin-left: auto;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 70px;
}
.sec {
  margin: 12px 0 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-regular);
  border-left: 3px solid var(--el-color-primary-light-5);
  padding-left: 6px;
}
.note {
  font-size: 11.5px;
  line-height: 1.7;
  color: var(--el-text-color-secondary);
  margin: 6px 0;
}
.note.warn {
  color: var(--el-color-warning);
}
.note-act {
  margin-top: 6px;
}
.samples {
  font-size: 11.5px;
  line-height: 1.9;
  max-height: 88px;
  overflow: auto;
  color: var(--el-text-color-regular);
}
.samples i {
  color: var(--el-text-color-secondary);
  font-style: normal;
}
.mb6 {
  margin-bottom: 6px;
}
.mt6 {
  margin-top: 6px;
}
.mt10 {
  margin-top: 10px;
}
</style>
