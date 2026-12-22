<template>
  <div class="app-container">
    <div class="page-bar">
      <!-- 操作说明收进问号：这些是"第一次接入才看一遍"的内容，常驻在页面上只是噪音 -->
      <el-button link type="primary" icon="QuestionFilled" @click="guideOpen = true">操作说明</el-button>
      <right-toolbar :search="false" @queryTable="load" />
    </div>

    <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" />

    <el-row :gutter="10" class="cards">
      <el-col v-for="c in cards" :key="c.k" :span="4">
        <div class="card">
          <div class="card-k">{{ c.k }}</div>
          <div class="card-v" :class="c.tone">{{ c.v }}</div>
        </div>
      </el-col>
    </el-row>

    <div v-if="anyTodosFailed" class="page-note">
      待办读不到：待处理项与索引状态未知（不影响上面的计数，那是快照里数出来的）。
    </div>
    <div v-else-if="!issues" class="page-note ok">没有待处理项。</div>

    <div class="panel">
      <div class="panel-head">
        <b>按数据集</b>
      </div>
      <MetaTable :rows="rows" empty-text="还没有数据集——先到「数据源 / 数据集」建一个">
        <el-table-column label="数据集" min-width="180">
          <template #default="{ row }">
            <code>{{ row.d.code }}</code>
            <div class="sub">{{ row.d.name }}</div>
          </template>
        </el-table-column>
        <el-table-column label="数据源" width="140">
          <template #default="{ row }"><code>{{ row.d.datasourceCode || '—' }}</code></template>
        </el-table-column>
        <el-table-column label="方言" width="110">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" :title="row.dialectHint">{{ row.dialectText }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="表 / 列 / 指标 / 关系" width="180">
          <template #default="{ row }">
            <span class="mono">
              {{ row.stats.tables }} / {{ row.stats.columns }} / {{ row.stats.metrics }} / {{ row.stats.relations }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="示例" width="70" align="right">
          <template #default="{ row }">{{ row.examples }}</template>
        </el-table-column>
        <el-table-column label="待处理" width="150">
          <template #default="{ row }">
            <!-- 待办读不到时不能显示 0：0 是"确实没事"的断言，会让用户放过真问题 -->
            <el-tag v-if="row.todosFailed" type="info" size="small" effect="plain">读不到</el-tag>
            <template v-else>
              <el-tag v-if="row.bad" type="danger" size="small">{{ row.bad }}</el-tag>
              <el-tag v-else type="success" size="small" effect="plain">0</el-tag>
              <div v-if="row.bad" class="sub">{{ row.badText }}</div>
            </template>
          </template>
        </el-table-column>
        <el-table-column label="索引" width="80">
          <template #default="{ row }">
            <el-tag :type="row.todosFailed ? 'info' : (row.stale ? 'danger' : 'success')" size="small" effect="plain">
              {{ row.todosFailed ? '未知' : (row.stale ? '落后' : '最新') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="go('columns', row.d.code)">编辑元数据</el-button>
            <el-button link type="primary" size="small" @click="go('todo', row.d.code)">待办</el-button>
          </template>
        </el-table-column>
      </MetaTable>
    </div>

    <el-dialog v-model="guideOpen" title="操作说明" width="680px" append-to-body class="guide-dlg">
      <p class="gd-lead">按顺序做一遍，就能把一个业务库接进来问数。标 <b>*</b> 的不能跳。</p>

      <ol class="gd-steps">
        <li>
          <b>数据源</b> *
          <span>登记业务库连接。必须用<b>只读账号</b>：保存时会真连一次库，可写的账号会被拒绝接入。</span>
        </li>
        <li>
          <b>数据集</b> *
          <span>把业务域绑到数据源上。编码由服务端生成，建好之后不能改绑数据源。</span>
        </li>
        <li>
          <b>表与列</b> *
          <span>点「从物理库生成」拉表与列，补业务名、说明、枚举字典，再点底部「提交」。</span>
        </li>
        <li>
          <b>指标</b>
          <span>写口径（baseFilter）与 requires。空口径 = 整表都算，退款/作废单会被一起统计。</span>
        </li>
        <li>
          <b>关系</b>
          <span>外键列要登记关系，否则跨表维度推不出 JOIN，模型只能拒答。</span>
        </li>
        <li>
          <b>示例</b>
          <span>从「问答日志」把答对过的问法回收成示例，比手抄准，也更贴近业务方说法。</span>
        </li>
        <li>
          <b>待办</b>
          <span>列出还差什么、该改哪几条；点「去处理」进去就是筛好的列表。</span>
        </li>
        <li>
          <b>问答日志</b>
          <span>答错了从哪里查：看 SQL 差在哪，再回上面某一步改，改完用同一句话复测。</span>
        </li>
      </ol>

      <div class="gd-tip">
        <div>提交元数据要过<b>二次确认</b>，确认后才写库并重建索引；没点那一下等于什么都没发生。</div>
        <div>同一个数据集<b>同一时间只让一个人改</b>：服务端没有并发控制，后提交的会覆盖前一个。</div>
        <div>看不到某个菜单，是角色没勾对应权限点（例如「指标」挂在「表与列」下），找租户管理员加。</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import admin, { dsPath } from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import MetaTable from '../components/MetaTable.vue'

const router = useRouter()
const meta = useMetaStore()

const rows = ref([])
const loading = ref(false)
const error = ref('')
/** 操作说明弹窗。 */
const guideOpen = ref(false)

const totals = computed(() => rows.value.reduce((a, r) => ({
  tables: a.tables + r.stats.tables,
  columns: a.columns + r.stats.columns,
  metrics: a.metrics + r.stats.metrics,
  relations: a.relations + r.stats.relations
}), { tables: 0, columns: 0, metrics: 0, relations: 0 }))

const issues = computed(() => rows.value.reduce((a, r) => a + r.bad + (r.stale ? 1 : 0), 0))

/** 有待办读不到的行：此时"没有待处理项"是假话，必须说明是未知 */
const anyTodosFailed = computed(() => rows.value.some(r => r.todosFailed))

const cards = computed(() => [
  { k: '数据集', v: rows.value.length },
  { k: '表', v: totals.value.tables },
  { k: '列', v: totals.value.columns },
  { k: '指标', v: totals.value.metrics },
  { k: '关系', v: totals.value.relations },
  { k: '待处理项', v: issues.value, tone: issues.value ? 'warn' : 'ok' }
])

/** 取第一个"确实是数字"的值。 */
function pickNum(...candidates) {
  for (const v of candidates) {
    if (typeof v === 'number' && Number.isFinite(v)) return v
  }
  return 0
}

/** 表 / 列 / 指标 / 关系的四个计数。 */
function statsOf(view, todos) {
  const sum = (todos && todos.summary) || {}
  const legacy = (view && view.stats) || {}
  const tables = Array.isArray(view && view.tables) ? view.tables : []
  return {
    tables: pickNum(sum.tables, legacy.tables, tables.length),
    columns: pickNum(sum.columns, legacy.columns,
      tables.reduce((n, t) => n + (Array.isArray(t && t.columns) ? t.columns.length : 0), 0)),
    metrics: pickNum(sum.metrics, legacy.metrics, Array.isArray(view && view.metrics) ? view.metrics.length : 0),
    relations: pickNum(sum.relations, legacy.relations, Array.isArray(view && view.relations) ? view.relations.length : 0)
  }
}

/** 方言：DDD 里数据集不再带 dialect 覆盖列（DatasetEntity 刻意去掉了）。 */
function dialectOf(src) {
  if (!src) return null
  const url = (src.jdbcUrl || '').toLowerCase()
  if (url.startsWith('jdbc:mysql')) return 'MySQL'
  if (url.startsWith('jdbc:postgresql')) return 'PG'
  const p = (src.dbProduct || '').toLowerCase()
  if (p.includes('mysql')) return 'MySQL'
  if (p.includes('postgre')) return 'PG'
  return null
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const list = await meta.ensureDatasets(true)
    // 方言在 DDD 里不由数据集覆盖（dataset.dialect 已删除）：真实方言由数据源的 JDBC URL 推断，所以按 datasourceCode 关联一次，不在每行重复请求。
    let sourcesOk = true
    const sources = await meta.ensureDatasources().catch(() => {
      sourcesOk = false
      return []
    })
    const byCode = new Map((sources || []).map(s => [s.code, s]))
    rows.value = await Promise.all(list.map(async d => {
      // 三个数从服务端取而不是前端自己数：待办页显示的是 todos.summary 的口径， 这里若自己按另一套规则数，迟早出现"概览说 37、点进去只有 35"。
      const [view, todos] = await Promise.all([
        admin.get(dsPath(d.code) + '/meta'),
        admin.get(dsPath(d.code) + '/meta/todos').catch(() => null)
      ])
      let examples = 0
      try {
        examples = (await admin.get('/examples?dataset=' + encodeURIComponent(d.code)) || []).length
      } catch (e) {
        // 示例读不到不影响概览
      }
      const sum = (todos && todos.summary) || {}
      const noBiz = sum.columnsMissingBizName || 0
      const noDict = sum.enumWithoutDict || 0
      const pending = sum.pendingReview || 0
      const bad = noBiz + noDict + pending
      const parts = []
      if (noBiz) parts.push(noBiz + ' 列无业务名')
      if (noDict) parts.push(noDict + ' 枚举无字典')
      if (pending) parts.push(pending + ' 待确认')
      const src = byCode.get(d.datasourceCode)
      const dialect = dialectOf(src)
      return {
        d,
        stats: statsOf(view, todos),
        todosFailed: !todos,
        dialectText: dialect || '—',
        dialectHint: dialect
          ? '按数据源 JDBC URL 推断（数据集不再单独设方言）'
          : !d.datasourceCode
            ? '这个数据集没有绑定数据源'
            : sourcesOk ? '数据源连接串识别不出方言，去「数据源」补 JDBC URL'
              : '看不到数据源：当前角色缺 nl2sql:datasource:list',
        stale: !!(todos && todos.indexStale),
        examples,
        bad,
        badText: parts.join(' · ')
      }
    }))
    await meta.loadRevision()
  } catch (e) {
    error.value = e.message + (e.hint ? ' · ' + e.hint : '')
  } finally {
    loading.value = false
  }
}

function go(page, code) {
  router.push({ path: '/nl2sql/' + page, query: { ds: code } })
}

onMounted(load)
</script>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  gap: 10px 12px;
  flex-wrap: wrap;
  row-gap: 8px;
  margin-bottom: 10px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.cards {
  margin-bottom: 10px;
}
.card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 10px 12px;
  background: var(--el-bg-color);
}
.card-k {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.card-v {
  font-size: 22px;
  font-weight: 600;
  margin-top: 2px;
  font-variant-numeric: tabular-nums;
}
.card-v.warn {
  color: var(--el-color-danger);
}
.card-v.ok {
  color: var(--el-color-success);
}
.panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  margin-bottom: 12px;
  background: var(--el-bg-color);
  padding: 10px 12px;
}
.panel-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 8px;
}
.page-note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 10px;
}
.page-note.ok {
  color: var(--el-color-success);
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.mono {
  font-variant-numeric: tabular-nums;
}
/* 左侧问号 + 右侧工具条：right-toolbar 自己是右浮动的，用 flex 摆一排更稳 */
.page-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.gd-lead {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.gd-steps {
  margin: 0;
  padding-left: 20px;
  font-size: 13px;
  line-height: 1.9;
}
.gd-steps li {
  margin-bottom: 2px;
}
.gd-steps li b {
  margin-right: 6px;
}
.gd-steps li span {
  color: var(--el-text-color-secondary);
}
.gd-tip {
  margin-top: 14px;
  padding: 10px 12px;
  border-radius: 4px;
  background: var(--el-fill-color-lighter);
  font-size: 12.5px;
  line-height: 1.9;
  color: var(--el-text-color-regular);
}

</style>
