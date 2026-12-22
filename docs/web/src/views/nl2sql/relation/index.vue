<template>
  <div class="page">
    <div v-if="error" class="page-err">{{ error }}</div>
    <Workbench
      v-if="draftRef"
      :draft="draftRef"
      :ds="ds"
      :datasets="datasets"
      title="关系"
      @update:ds="switchDs"
      @reload="afterChange"
      @saved="afterChange"
      @changed="afterChange"
    >
      <!-- 左栏：表（按表聚合边） ---------------- -->
      <template #nav>
        <div class="pane-head">表 <span class="pane-sub">{{ tables.length }}</span></div>
        <el-input v-model="search" size="small" placeholder="搜表名 / 业务名" clearable class="mb6" />
        <div
          v-for="t in shownTables"
          :key="t.name"
          class="row-item"
          :class="{ on: t.name === selTable, chg: tableRelChanged(t.name) }"
          @click="pickTable(t.name)"
        >
          <div class="row-text">
            <div class="row-name">{{ t.name }}</div>
            <div v-if="t.bizName" class="row-biz">{{ t.bizName }}</div>
          </div>
          <el-tag v-if="!outOf(t.name).length && !into(t.name).length" type="warning" size="small" effect="plain" title="没有任何关系，跨表问题问到它必然拒答">孤</el-tag>
          <span class="row-sub">↑{{ outOf(t.name).length }} ↓{{ into(t.name).length }}</span>
        </div>
        <div v-if="isolated" class="pane-note">
          {{ isolated }} 张表没有任何关系 —— 问到它们的跨表问题会直接拒答。
        </div>
      </template>

      <!-- 中栏：出边 / 入边 ---------------- -->
      <template #mid>
        <template v-if="table">
          <div class="pane-head">
            <span>{{ table.name }}</span>
            <span class="pane-sub">{{ outOf(table.name).length + into(table.name).length }} 条关系</span>
          </div>

          <div class="sec">指向别表（出边）<span class="pane-sub">{{ outs.length }}</span></div>
          <MetaTable dense :rows="outs" empty-text="这张表没有引用任何其他表" :row-class-name="relRowClass"
                      @row-click="pickRel">
            <el-table-column label="左端（多）" min-width="150">
              <template #default="{ row }"><code :title="colBiz(row.leftTable, row.leftColumn)">{{ row.leftTable }}.{{ row.leftColumn }}</code></template>
            </el-table-column>
            <el-table-column label="右端（一）" min-width="150">
              <template #default="{ row }"><code :title="colBiz(row.rightTable, row.rightColumn)">{{ row.rightTable }}.{{ row.rightColumn }}</code></template>
            </el-table-column>
            <!-- 128 是实测值：100 的时候「待」+ MANY_TO_ONE 会折成两行， 行高被撑到 35px，六条关系就要滚动 -->
            <el-table-column label="基数" width="128">
              <template #default="{ row }">
                <div class="type-cell">
                  <el-tag v-if="row.reviewed === false" type="warning" size="small" effect="plain"
                          title="外键推导，方向尚未人工确认">待</el-tag>
                  <span>{{ row.type || '' }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="96" align="center" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.reviewed === false" link type="warning" size="small"
                           @click.stop="confirmRel(row)">确认</el-button>
                <el-button link type="primary" size="small" @click.stop="pickRel(row)">编辑</el-button>
              </template>
            </el-table-column>
          </MetaTable>

          <div class="sec">被别表引用（入边）<span class="pane-sub">{{ ins.length }}</span></div>
          <MetaTable dense :rows="ins" empty-text="没有别的表引用它 —— 按它分组时不需要 JOIN" :row-class-name="relRowClass"
                      @row-click="pickRel">
            <el-table-column label="左端（多）" min-width="150">
              <template #default="{ row }"><code :title="colBiz(row.leftTable, row.leftColumn)">{{ row.leftTable }}.{{ row.leftColumn }}</code></template>
            </el-table-column>
            <el-table-column label="右端（一）" min-width="150">
              <template #default="{ row }"><code :title="colBiz(row.rightTable, row.rightColumn)">{{ row.rightTable }}.{{ row.rightColumn }}</code></template>
            </el-table-column>
            <!-- 128 是实测值：100 的时候「待」+ MANY_TO_ONE 会折成两行， 行高被撑到 35px，六条关系就要滚动 -->
            <el-table-column label="基数" width="128">
              <template #default="{ row }">
                <div class="type-cell">
                  <el-tag v-if="row.reviewed === false" type="warning" size="small" effect="plain"
                          title="外键推导，方向尚未人工确认">待</el-tag>
                  <span>{{ row.type || '' }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="96" align="center" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.reviewed === false" link type="warning" size="small"
                           @click.stop="confirmRel(row)">确认</el-button>
                <el-button link type="primary" size="small" @click.stop="pickRel(row)">编辑</el-button>
              </template>
            </el-table-column>
          </MetaTable>

          <el-button size="small" class="mt6" @click="addRel" v-hasPermi="['nl2sql:meta:edit']">
          + 新增关系
        </el-button>
        </template>
        <div v-else class="pane-empty">左侧没有表</div>
      </template>

      <!-- 右栏：关系编辑 ---------------- -->
      <template #side>
        <template v-if="rel">
          <div class="pane-head">
            关系
            <el-tag v-if="isNewRel" type="warning" size="small" effect="plain">新增</el-tag>
            <el-tag v-else-if="rel.reviewed === false" type="warning" size="small" effect="plain">待确认</el-tag>
          </div>

          <div v-if="isNewRel" class="note">
            草稿里新加的关系，点底部「提交」后才会落库。写入时 reviewed 仍是 false —— 方向要复核。
          </div>
          <div v-else-if="rel.reviewed === false" class="note warn">
            ⚠ 这条关系由外键推导，方向（谁是「多」）尚未人工确认
            <div class="note-act">
              <el-button size="small" type="warning" plain :loading="confirming" @click="confirmRel(rel)">
                方向无误，确认
              </el-button>
            </div>
          </div>

          <div class="sec">两端</div>
          <el-form label-position="top" size="small">
            <el-form-item label="左表（多端）">
              <el-select :model-value="relField('leftTable')" filterable popper-class="rel-select-popper"
                         @update:model-value="v => setTable(rel, 'left', v)">
                <el-option v-for="t in tables" :key="t.name" :label="optLabel(t.name, t.bizName)" :value="t.name">
                  <span class="opt-name">{{ t.name }}</span>
                  <span v-if="t.bizName" class="opt-biz">{{ t.bizName }}</span>
                </el-option>
              </el-select>
            </el-form-item>
            <div class="biz-hint">{{ bizName(relField('leftTable')) }}</div>
            <el-form-item label="左列（外键列）">
              <el-select :model-value="relField('leftColumn')" filterable popper-class="rel-select-popper"
                         @update:model-value="v => setVal(rel, 'leftColumn', v)">
                <el-option v-for="c in colsOf(relField('leftTable'))" :key="c.name" :label="optLabel(c.name, c.bizName)" :value="c.name">
                  <span class="opt-name">{{ c.name }}</span>
                  <span v-if="c.bizName" class="opt-biz">{{ c.bizName }}</span>
                </el-option>
              </el-select>
            </el-form-item>
            <el-form-item label="右表（一端）">
              <el-select :model-value="relField('rightTable')" filterable popper-class="rel-select-popper"
                         @update:model-value="v => setTable(rel, 'right', v)">
                <el-option v-for="t in tables" :key="t.name" :label="optLabel(t.name, t.bizName)" :value="t.name">
                  <span class="opt-name">{{ t.name }}</span>
                  <span v-if="t.bizName" class="opt-biz">{{ t.bizName }}</span>
                </el-option>
              </el-select>
            </el-form-item>
            <div class="biz-hint">{{ bizName(relField('rightTable')) }}</div>
            <el-form-item label="右列（通常是主键）">
              <el-select :model-value="relField('rightColumn')" filterable popper-class="rel-select-popper"
                         @update:model-value="v => setVal(rel, 'rightColumn', v)">
                <el-option v-for="c in colsOf(relField('rightTable'))" :key="c.name" :label="optLabel(c.name, c.bizName)" :value="c.name">
                  <span class="opt-name">{{ c.name }}</span>
                  <span v-if="c.bizName" class="opt-biz">{{ c.bizName }}</span>
                </el-option>
              </el-select>
            </el-form-item>
          </el-form>

          <div class="sec">基数</div>
          <el-form label-position="top" size="small">
            <el-form-item label="类型">
              <el-select :model-value="relField('type')" @update:model-value="v => setVal(rel, 'type', v)">
                <el-option v-for="r in RELS" :key="r" :label="r" :value="r" />
              </el-select>
            </el-form-item>
            <el-form-item label="说明">
              <!-- 不用 v-model：与其它字段统一走 setVal → obj[key] = v → touch() 这一条写路径， 取值走 relField 才有响应式依赖（见 relField 的注释）。 -->
              <el-input
                :model-value="relField('description')"
                @update:model-value="v => setVal(rel, 'description', v)"
              />
            </el-form-item>
          </el-form>

          <div class="note">
            <b>MANY_TO_ONE</b> 是绝大多数情况：一行订单明细指向一笔订单。
            标反了不会报错，只会让「按订单数」变成「按明细数」，数字翻几倍。
          </div>

          <el-button size="small" type="danger" plain class="mt10" @click="delRel">删除关系</el-button>
        </template>
        <div v-else class="pane-empty">选一条关系，或点中栏「+ 新增关系」</div>
      </template>
    </Workbench>

    <el-empty v-else-if="!loading" description="还没有数据集">
      <span class="note">先到「数据集」建一个，再回来维护关系。</span>
    </el-empty>

    <!-- 新增走弹窗、编辑留右栏。 -->
    <el-dialog title="添加关系" v-model="addDlg" width="600px" append-to-body :close-on-click-modal="false">
      <el-form ref="rRef" :model="newRel" :rules="relRules" label-width="100px">
        <el-form-item label="左表.列" prop="leftTable">
          <div class="pair">
            <el-select v-model="newRel.leftTable" style="width: 55%" filterable popper-class="rel-select-popper"
                       @change="onPickTable('left')">
              <el-option v-for="t in tables" :key="t.name" :label="optLabel(t.name, t.bizName)" :value="t.name">
                <span class="opt-name">{{ t.name }}</span>
                <span v-if="t.bizName" class="opt-biz">{{ t.bizName }}</span>
              </el-option>
            </el-select>
            <el-select v-model="newRel.leftColumn" placeholder="选列" style="width: 43%" filterable popper-class="rel-select-popper">
              <el-option v-for="c in colsOf(newRel.leftTable)" :key="c.name" :label="optLabel(c.name, c.bizName)" :value="c.name">
                <span class="opt-name">{{ c.name }}</span>
                <span v-if="c.bizName" class="opt-biz">{{ c.bizName }}</span>
              </el-option>
            </el-select>
          </div>
        </el-form-item>
        <el-form-item label="右表.列" prop="rightTable">
          <div class="pair">
            <el-select v-model="newRel.rightTable" style="width: 55%" filterable popper-class="rel-select-popper"
                       @change="onPickTable('right')">
              <el-option v-for="t in tables" :key="t.name" :label="optLabel(t.name, t.bizName)" :value="t.name">
                <span class="opt-name">{{ t.name }}</span>
                <span v-if="t.bizName" class="opt-biz">{{ t.bizName }}</span>
              </el-option>
            </el-select>
            <el-select v-model="newRel.rightColumn" placeholder="选列" style="width: 43%" filterable popper-class="rel-select-popper">
              <el-option v-for="c in colsOf(newRel.rightTable)" :key="c.name" :label="optLabel(c.name, c.bizName)" :value="c.name">
                <span class="opt-name">{{ c.name }}</span>
                <span v-if="c.bizName" class="opt-biz">{{ c.bizName }}</span>
              </el-option>
            </el-select>
          </div>
        </el-form-item>
        <el-form-item label="关系类型" prop="type">
          <el-select v-model="newRel.type" style="width: 100%">
            <el-option v-for="t in RELS" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="newRel.description" type="textarea" :rows="2" placeholder="订单.门店 = 门店.id" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitRel">确 定</el-button>
          <el-button @click="addDlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, getCurrentInstance, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import useMetaStore from '@/store/modules/meta'
import admin, { dsPath } from '@/utils/adminApi'
import { RELS, changeSet } from '@/utils/metaCore'
import Workbench from '../components/Workbench.vue'
import MetaTable from '../components/MetaTable.vue'
import { useMetaDraft } from '../composables/useMetaDraft'

const { proxy } = getCurrentInstance()
/** 新增关系的弹窗。 */
const addDlg = ref(false)
const newRel = ref({
  leftTable: '', leftColumn: '', rightTable: '', rightColumn: '', type: 'MANY_TO_ONE', description: ''
})
const relRules = {
  leftTable: [{ required: true, message: '请选择左表', trigger: 'change' }],
  leftColumn: [{ required: true, message: '请选择左列', trigger: 'change' }],
  rightTable: [{ required: true, message: '请选择右表', trigger: 'change' }],
  rightColumn: [{ required: true, message: '请选择右列', trigger: 'change' }]
}

const route = useRoute()
const router = useRouter()
const meta = useMetaStore()

const datasets = ref([])
const ds = ref(route.query.ds || '')
const { draft: draftRef, loading, error, snap, ver, summary } = useMetaDraft(ds)

/** 关系工作台 —— 表为中心，不是 66 行平铺。 */
const selTable = ref(null)
const selRid = ref(null)
const search = ref('')
let seq = 0

const tables = computed(() => (ver.value, snap.value.tables || []))
const rels = computed(() => (ver.value, snap.value.relations || []))

const shownTables = computed(() => {
  const kw = (search.value || '').trim().toLowerCase()
  if (!kw) return tables.value
  return tables.value.filter(t =>
    (t.name || '').toLowerCase().includes(kw) || (t.bizName || '').toLowerCase().includes(kw))
})

const table = computed(() => tables.value.find(t => t.name === selTable.value) || null)
const rel = computed(() => rels.value.find(r => r.__rid === selRid.value) || null)
const confirming = ref(false)

/** 草稿里新加、服务端还没有这一行 —— 确认无处可落，按钮只提示先提交 */
const isNewRel = computed(() => !!rel.value && String(rel.value.__rid).startsWith('new-'))

/** 右栏取值器：必须在这里读一次 ver。 */
const relField = key => (ver.value, rel.value ? rel.value[key] : '')
const outOf = t => rels.value.filter(r => r.leftTable === t)
const into = t => rels.value.filter(r => r.rightTable === t)
const outs = computed(() => (table.value ? outOf(table.value.name) : []))
const ins = computed(() => (table.value ? into(table.value.name) : []))
const isolated = computed(() => tables.value.filter(t => !outOf(t.name).length && !into(t.name).length).length)

/* 改动高亮 */

/** 改动索引（rel:rid）。 */
const changed = computed(() => changeSet(summary.value))

const relRowClass = ({ row }) => {
  const cls = []
  if (changed.value.has('rel:' + row.__rid)) cls.push('row-chg')
  // 两张表各有一列行尾按钮，没有底色就分不清右栏正在显示哪一条
  if (row.__rid === selRid.value) cls.push('row-on')
  return cls.join(' ')
}

/** 表上挂一条关系改过（任一端），左栏就标点 —— 否则"哪张表的关系动了"要逐表翻 */
const tableRelChanged = name => rels.value.some(r =>
  (r.leftTable === name || r.rightTable === name) && changed.value.has('rel:' + r.__rid))

const colsOf = t => {
  const x = tables.value.find(y => y.name === t)
  return (x && x.columns) || []
}
const bizName = t => (tables.value.find(x => x.name === t) || {}).bizName || ''

/** 下拉显示名：列名 · 业务名。 */
const optLabel = (name, biz) => (biz && biz.trim() ? `${name} · ${biz.trim()}` : name)

/** 关系列表里 表.列 的悬停提示。 */
const colBiz = (t, c) => {
  const x = tables.value.find(y => y.name === t)
  const col = x && (x.columns || []).find(z => z.name === c)
  return col && col.bizName ? `${t}.${c} · ${col.bizName}` : ''
}

async function boot() {
  // 读 store 而不是依赖返回值：force 刷新的返回值有过没拿到的情形， 而 store 里上一次成功的值还在——用它会显示"还没有数据集"，与实际不符
  await meta.ensureDatasets(true).catch(e => console.error('[meta] 数据集清单刷新失败:', e && (e.message || e)))
  datasets.value = meta.datasets || []
  if (!ds.value && datasets.value.length) switchDs(datasets.value[0].code)
}

function switchDs(code) {
  if (!code) return
  ds.value = code
  router.replace({ path: route.path, query: { ...route.query, ds: code } })
}

function ensureSel() {
  const ts = tables.value
  if (!ts.some(t => t.name === selTable.value)) selTable.value = ts.length ? ts[0].name : null
  if (!rels.value.some(r => r.__rid === selRid.value)) {
    const first = outOf(selTable.value)[0] || into(selTable.value)[0]
    selRid.value = first ? first.__rid : null
  }
}

function afterChange() {
  ensureSel()
}

watch(tables, ensureSel, { immediate: true })
watch(ds, () => {
  selTable.value = null
  selRid.value = null
  search.value = ''
})

function touch() {
  if (draftRef.value) draftRef.value.touch()
}

function setVal(obj, key, v) {
  obj[key] = v
  touch()
}

function firstCol(name) {
  const cols = colsOf(name)
  return cols.length ? cols[0].name : ''
}

function setTable(r, side, name) {
  if (side === 'left') {
    r.leftTable = name
    r.leftColumn = firstCol(name)
  } else {
    r.rightTable = name
    r.rightColumn = firstCol(name)
  }
  touch()
}

function pickTable(name) {
  selTable.value = name
  const first = outOf(name)[0] || into(name)[0]
  selRid.value = first ? first.__rid : null
}

function pickRel(r) {
  selTable.value = r.leftTable
  selRid.value = r.__rid
}

/** 服务端的自然键：左表.左列>右表.右列。 */
const relKey = r => `${r.leftTable}.${r.leftColumn}>${r.rightTable}.${r.rightColumn}`

/** 确认一条关系（reviewed = true）。 */
async function confirmRel(r) {
  if (!r) return
  if (String(r.__rid).startsWith('new-')) {
    ElMessage.warning('这条关系还没保存到服务端，先点底部「提交」')
    return
  }
  const key = relKey(r)
  confirming.value = true
  let updated = 0
  try {
    const res = await admin.post(`${dsPath(ds.value)}/meta/relations/confirm`, { keys: [key] })
    updated = (res && res.updated) || 0
  } catch (e) {
    ElMessage.error(e.message)
    return
  } finally {
    confirming.value = false
  }
  if (!updated) {
    ElMessage.warning('服务端没有这条关系，先点底部「提交」')
    return
  }
  if (changed.value.has('rel:' + r.__rid)) {
    r.reviewed = true
    ElMessage.success('已确认；关系改动还在草稿里，记得提交')
  } else {
    ElMessage.success('已确认')
    await draftRef.value.reload()
    ensureSel()
  }
}

function addRel() {
  const t = table.value
  if (!t) return
  const right = tables.value.find((x) => x.name !== t.name)
  newRel.value = {
    leftTable: t.name,
    leftColumn: firstCol(t.name),
    rightTable: right ? right.name : '',
    rightColumn: right ? firstCol(right.name) : '',
    type: 'MANY_TO_ONE',
    description: ''
  }
  addDlg.value = true
  nextTick().then(() => proxy.resetForm('rRef'))
}

/** 换表就把列重置成该表的第一列，避免留下"上一张表的列名"这种填不出来的组合 */
function onPickTable(side) {
  if (side === 'left') newRel.value.leftColumn = firstCol(newRel.value.leftTable)
  else newRel.value.rightColumn = firstCol(newRel.value.rightTable)
}

function submitRel() {
  proxy.$refs['rRef'].validate((valid) => {
    if (!valid) return
    const v = newRel.value
    // 同一对"表.列 → 表.列"重复登记，会让 JOIN 出现两条等价路径； 编译期看不出来，最后表现成"同一句问句有时多一行数据"
    const dup = snap.value.relations.some(
      (r) =>
        r.leftTable === v.leftTable &&
        r.leftColumn === v.leftColumn &&
        r.rightTable === v.rightTable &&
        r.rightColumn === v.rightColumn
    )
    if (dup) return proxy.$modal.msgError('这条关系已经存在')
    const r = {
      __rid: 'new-' + (++seq) + '-' + Date.now(),
      leftTable: v.leftTable,
      leftColumn: v.leftColumn,
      rightTable: v.rightTable,
      rightColumn: v.rightColumn,
      type: v.type,
      description: (v.description || '').trim(),
      reviewed: false
    }
    snap.value.relations.push(r)
    selRid.value = r.__rid
    touch()
    addDlg.value = false
  })
}

async function delRel() {
  const r = rel.value
  try {
    await ElMessageBox.confirm('删除这条关系？依赖它的跨表问题会立刻变成拒答。', '确认', { type: 'warning' })
  } catch (e) {
    return
  }
  snap.value.relations = rels.value.filter(x => x.__rid !== r.__rid)
  selRid.value = null
  touch()
}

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
.pane-empty {
  padding: 16px 4px;
  font-size: 12.5px;
  color: var(--el-text-color-secondary);
}
.pane-note {
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--el-color-warning);
  padding: 6px 2px;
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
/* 左栏一行放两组信息：表名在上、业务名在下。
   挤在同一行会和右侧的 ↑↓ 计数打架（那张表 30 条关系时计数本身就很宽） */
.row-text {
  min-width: 0;
  flex: 1 1 auto;
  line-height: 1.35;
}
.row-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.row-biz {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
/* 关系有未提交改动的表：名字后一个圆点 */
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
:deep(.el-table__row.row-chg > td.el-table__cell) {
  background: var(--el-color-warning-light-9) !important;
}
:deep(.el-table__row.row-chg > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-warning);
}
/* 选中的那一行。写在 row-chg 之后：两者同时命中时底色以选中为主，左侧色条仍是黄色 */
:deep(.el-table__row.row-on > td.el-table__cell) {
  background: var(--el-color-primary-light-9) !important;
}
:deep(.el-table__row.row-on > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-primary);
}
:deep(.el-table__row.row-chg.row-on > td.el-table__cell:first-child) {
  box-shadow: inset 3px 0 0 var(--el-color-warning);
}
/* 选中的那一行。写在 row-chg 之后：两者同时命中时底色以选中为主，左侧色条仍是黄色 */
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
}
.sec {
  margin: 10px 0 4px;
  font-size: 12px;
  font-weight: 600;
  border-left: 3px solid var(--el-color-primary-light-5);
  padding-left: 6px;
  display: flex;
  gap: 8px;
  align-items: baseline;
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
.type-cell {
  display: flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}
.note.warn {
  color: var(--el-color-warning);
}
.note-act {
  margin-top: 6px;
}
.biz-hint {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  margin: -12px 0 8px;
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
.pair {
  display: flex;
  gap: 8px;
  width: 100%;
}
/* 下拉项：列名深色在前，业务名浅色在后。
   这两个类在 <el-option> 的默认插槽里，元素本身带 data-v 属性，
   即使被 teleport 到 body 也能命中 scoped 样式 —— 不需要 :global。 */
.opt-name {
  color: var(--el-text-color-primary);
  margin-right: 8px;
}
.opt-biz {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
/* 下拉弹层本身由 el-select 内部渲染，不带本组件的 data-v，必须 :global。
   sel 的下拉是 teleport 到 body 的，scoped 选择器到这里已经失效。
   加宽到 320px：`order_id · 订单编号` 在默认宽度下会被截断。 */
:global(.rel-select-popper) {
  min-width: 320px;
}
:global(.rel-select-popper .el-select-dropdown__item) {
  height: auto;
  line-height: 1.5;
  padding: 6px 12px;
}
</style>
