<template>
  <div class="app-container">
    <el-form :inline="true">
      <el-form-item label="数据集">
        <el-select v-model="ds" placeholder="选数据集" style="width: 190px" @change="switchDs">
          <el-option v-for="d in datasets" :key="d.code" :label="dsLabel(d)" :value="d.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="结局">
        <el-select v-model="outcome" placeholder="全部结局" clearable style="width: 170px" @change="applyFilter">
          <el-option v-for="o in OUTCOMES" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="反馈">
        <el-checkbox v-model="onlyFeedback" @change="applyFilter">只看有人反馈过的</el-checkbox>
      </el-form-item>
      <el-form-item label="应用">
        <el-select v-model="appId" placeholder="全部应用" clearable style="width: 180px" @change="applyFilter">
          <el-option v-for="a in apps" :key="a.id" :label="a.name" :value="a.id" />
        </el-select>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <right-toolbar :search="false" @queryTable="load" />
    </el-row>

    <div class="cards">
      <div class="card"><div class="card-k">本页记录</div><div class="card-v">{{ rows.length }}</div></div>
      <div class="card"><div class="card-k">OK</div><div class="card-v ok">{{ countOf('OK') }}</div></div>
      <div class="card"><div class="card-k">无数据</div><div class="card-v">{{ countOf('EMPTY') }}</div></div>
      <div class="card"><div class="card-k">拒答</div><div class="card-v">{{ countOf('REFUSED') }}</div></div>
      <div class="card"><div class="card-k">失败</div><div class="card-v danger">{{ countOf('FAILED') }}</div></div>
      <div class="card"><div class="card-k">有反馈</div><div class="card-v warn">{{ withFeedback }}</div></div>
    </div>
    <div class="page-note">
      上面那排卡片刻的是当前这一屏（最多 200 条，倒序），拿它算比率样本偏差比数字本身大。
      要算率请看下面的「通道分布」—— 它按时间窗在库里聚合。
    </div>

    <!-- 通道分布：验证入口。 -->
    <div class="panel">
      <div class="panel-head">
        <b>通道分布</b>
        <el-radio-group v-model="statDays" size="small" @change="loadStats">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
          <el-radio-button :value="90">近 90 天</el-radio-button>
        </el-radio-group>
        <span class="panel-sub">
          共 {{ stats.total }} 条 · 生成于 {{ stats.generatedAt || '-' }}
        </span>
      </div>
      <div v-if="!stats.channels.length" class="page-note">
        这个域近 {{ statDays }} 天还没有问答记录。
      </div>
      <div v-else class="chans">
        <div v-for="c in stats.channels" :key="c.channel" class="chan">
          <div class="chan-top">
            <span class="chan-name">{{ c.label }}</span>
            <span class="chan-share">{{ pct(c.share) }}</span>
          </div>
          <el-progress
            :percentage="Math.round(c.share * 100)"
            :show-text="false"
            :stroke-width="8"
            :color="c.channel === 'freeform' ? '#e6a23c' : '#409eff'"
          />
          <div class="chan-meta">
            {{ c.queries }} 条 · 成功 {{ pct(c.okRate) }} · 平均 {{ c.avgMs }} ms
            <span v-if="c.refused"> · 拒答 {{ c.refused }}</span>
            <span v-if="c.failed" class="danger"> · 失败 {{ c.failed }}</span>
          </div>
        </div>
        <!-- 澄清与通道无关：B 会澄清，A 在语义层缺口径时也会反问，所以单列 -->
        <div class="chan">
          <div class="chan-top">
            <span class="chan-name">先问清再出数</span>
            <span class="chan-share">{{ pct(stats.clarify.rate) }}</span>
          </div>
          <el-progress
            :percentage="Math.round((stats.clarify.rate || 0) * 100)"
            :show-text="false"
            :stroke-width="8"
            color="#67c23a"
          />
          <div class="chan-meta">
            {{ stats.clarify.asked }} 条走过澄清 · 一轮 {{ stats.clarify.oneRound }} · 多轮 {{ stats.clarify.multiRound }}
          </div>
        </div>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head">
        <b>问题队列</b>
        <el-tag :type="queue.unhandled ? 'danger' : 'success'" size="small" effect="plain">
          未处理 {{ queue.unhandled }}
        </el-tag>
        <span class="panel-sub">{{ queue.items.length }} 类 · 按指纹聚类，处理一次等于处理一类</span>
      </div>

      <MetaTable v-if="queue.items.length" :rows="queue.items">
        <el-table-column label="阶段" width="110">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.stage || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="原因" min-width="380">
          <template #default="{ row }">
            {{ (row.reason || '(没有错误文本)').slice(0, 120) }}
            <div v-for="(s, i) in (row.samples || []).slice(0, 2)" :key="i" class="sub">· {{ s.question }}</div>
            <div v-if="row.metric" class="sub">指标 {{ row.metric }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="count" label="条数" width="70" align="right" />
        <el-table-column label="未处理" width="80" align="right">
          <template #default="{ row }">
            <span :class="row.newCount ? 'danger' : 'sub'">{{ row.newCount || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近" width="130">
          <template #default="{ row }">{{ when(row.lastSeen) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220">
          <template #default="{ row }">
            <el-button link type="primary" icon="Edit" @click="act(row, 'ACKED')"
                       v-hasPermi="['nl2sql:log:triage']">认领</el-button>
            <el-button link type="primary" icon="Select" @click="act(row, 'FIXED')"
                       v-hasPermi="['nl2sql:log:triage']">已修复</el-button>
            <el-button link type="primary" icon="Close" @click="act(row, 'IGNORED')"
                       v-hasPermi="['nl2sql:log:triage']">不处理</el-button>
          </template>
        </el-table-column>
      </MetaTable>
      <div v-else class="page-note">
        没有未处理的失败。修好之后如果同一类问题再次出现，新日志会自动把它顶回未处理 ——
        不需要手动复查：现实会替你重测。
      </div>
    </div>

    <div class="panel">
      <div class="panel-head"><b>明细</b><span class="panel-sub">{{ rows.length }} 条</span></div>
      <MetaTable :rows="rows" empty-text="这个筛选条件下没有记录">
        <el-table-column label="时间" width="130">
          <template #default="{ row }">{{ when(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="结局" width="100">
          <template #default="{ row }">
            <el-tag :type="PILL[row.outcome] || 'info'" size="small" effect="plain">{{ row.outcome }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="应用 / 用户" width="150">
          <template #default="{ row }">
            <span v-if="row.appName">{{ row.appName }}</span>
            <span v-else class="sub">内部</span>
            <!-- X-User-Ref 只有开放平台的调用才有；它由调用方自填，不是平台身份， 所以只灰字显示、不做成可点的实体 -->
            <div v-if="row.userRef" class="sub">{{ row.userRef }}</div>
          </template>
        </el-table-column>
        <el-table-column label="问句" min-width="340">
          <template #default="{ row }">
            {{ row.question }}
            <div v-if="row.error" class="sub warn">{{ row.stage }} · {{ row.error }}</div>
            <el-tag v-if="row.cacheHit" size="small" effect="plain">缓存</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="指标" width="150">
          <template #default="{ row }">{{ row.metric || '-' }}</template>
        </el-table-column>
        <el-table-column label="行数" width="70" align="right">
          <template #default="{ row }">{{ row.rowCount == null ? '-' : row.rowCount }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="90" align="right">
          <template #default="{ row }">{{ row.elapsedMs == null ? '-' : row.elapsedMs + 'ms' }}</template>
        </el-table-column>
        <el-table-column label="轮" width="60" align="right">
          <template #default="{ row }">{{ row.rounds == null ? '-' : row.rounds }}</template>
        </el-table-column>
        <el-table-column label="反馈" width="180">
          <template #default="{ row }">
            <el-tag
              v-for="v in (row.feedback || [])"
              :key="v"
              :type="FB[v] ? FB[v][1] : 'info'"
              size="small"
              effect="plain"
              class="mr4"
            >{{ FB[v] ? FB[v][0] : v }}</el-tag>
            <span v-if="!(row.feedback || []).length" class="sub">—</span>
          </template>
        </el-table-column>
        <el-table-column v-if="canDetail" label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" icon="View" @click="openLog(row.id)">详情</el-button>
          </template>
        </el-table-column>
      </MetaTable>
    </div>

    <QueryLogDetail v-model="detailOpen" :log-id="detailId" />
  </div>
</template>

<script setup>
import { getCurrentInstance, computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import admin from '@/utils/adminApi'
import auth from '@/plugins/auth'
import useMetaStore from '@/store/modules/meta'
import useTenantColumn from '@/composables/useTenantColumn'
import MetaTable from '../components/MetaTable.vue'
import QueryLogDetail from '../components/QueryLogDetail.vue'

const { proxy } = getCurrentInstance()

const OUTCOMES = [
  { value: '', label: '全部结局' },
  { value: 'OK', label: 'OK 有结果' },
  { value: 'EMPTY', label: 'EMPTY 查得到但 0 行' },
  { value: 'REFUSED', label: 'REFUSED 按设计拒答' },
  { value: 'FAILED', label: 'FAILED 链路失败' }
]
const PILL = { OK: 'success', EMPTY: 'warning', REFUSED: 'info', FAILED: 'danger' }
const FB = {
  WRONG_ANSWER: ['答错了', 'danger'],
  WRONG_CALIBER: ['口径不对', 'warning'],
  TOO_SLOW: ['太慢', 'info'],
  GOOD: ['有用', 'success']
}

const route = useRoute()
const router = useRouter()
const meta = useMetaStore()
// 平台视角下数据集下拉会列出所有租户的数据集，选项必须带租户名才能分辨
const { isPlatformView, tenantLabel, ensureTenantList } = useTenantColumn()

/** 数据集下拉的显示名。 */
function dsLabel(d) {
  const base = d.code
  return isPlatformView.value ? base + '（' + tenantLabel(d.tenantId) + '）' : base
}

const datasets = ref([])
const ds = ref(route.query.ds || '')
const outcome = ref(route.query.outcome || '')
const onlyFeedback = ref(route.query.fb === '1')
/** 应用筛选。 */
const appId = ref(route.query.app ? Number(route.query.app) : '')
const apps = ref([])
const rows = ref([])
const queue = ref({ items: [], unhandled: 0 })
const statDays = ref(7)
const stats = ref({ total: 0, channels: [], clarify: {}, generatedAt: '' })
const loading = ref(false)

/** 有「日志明细」权限才显示详情入口：没权限时点开只会吃 403，不如不出现 */
const canDetail = computed(() => auth.hasPermi('nl2sql:log:detail'))
const detailOpen = ref(false)
const detailId = ref(null)

function openLog(id) {
  detailId.value = id
  detailOpen.value = true
}

const countOf = k => rows.value.filter(r => r.outcome === k).length
/** 服务端给的是 0..1 的四位小数；百分比只在这里格式化一次，别处不要再乘 100 */
const pct = v => ((v || 0) * 100).toFixed(1) + '%'
const withFeedback = computed(() => rows.value.filter(r => (r.feedback || []).length).length)

/** 2026-10-26T11:22:33.123+08:00 → 10-26 11:22:33（表格里不需要年份和毫秒） */
function when(s) {
  return s ? String(s).slice(5, 19).replace('T', ' ') : '-'
}

/** 通道分布单独取：它统计的是"近 N 天"，与上面的筛选条件（结局 / 只看有反馈）无关。 */
async function loadStats() {
  if (!ds.value) return
  stats.value = await admin
    .get('/query-logs/stats?dataset=' + encodeURIComponent(ds.value) + '&days=' + statDays.value)
    .catch(() => ({ total: 0, channels: [], clarify: {}, generatedAt: '' }))
}

async function load() {
  if (!ds.value) return
  loading.value = true
  loadStats()
  try {
    // 队列单独取：它按指纹聚类，和下面的明细是两种粒度（一类问题 vs 一条问答）。
    queue.value = await admin.get('/query-logs/triage?dataset=' + encodeURIComponent(ds.value) + '&status=NEW')
      .then(r => (Array.isArray(r) ? { items: r, unhandled: r.length } : r))
      .catch(() => ({ items: [], unhandled: 0 }))
    // /query-logs 返回的是分页对象 {items, total}，不是数组。
    const page = await admin.get('/query-logs'
      + '?dataset=' + encodeURIComponent(ds.value)
      + '&outcome=' + encodeURIComponent(outcome.value)
      + '&onlyFeedback=' + onlyFeedback.value
      + (appId.value ? '&appId=' + appId.value : '')
      + '&limit=200')
    rows.value = Array.isArray(page) ? page : ((page && page.items) || [])
  } catch (e) {
    proxy.$modal.msgError(e.message)
  } finally {
    loading.value = false
  }
}

/** 应用下拉。 */
async function loadApps() {
  apps.value = await admin.get('/apps').catch(() => [])
}

function applyFilter() {
  router.replace({
    path: route.path,
    query: {
      ds: ds.value,
      outcome: outcome.value || undefined,
      fb: onlyFeedback.value ? '1' : undefined,
      app: appId.value || undefined
    }
  })
  load()
}

function switchDs(code) {
  ds.value = code
  applyFilter()
}

/** 三个动作都是"处理一整类"。 */
async function act(row, status) {
  const label = { ACKED: '认领', FIXED: '已修复', IGNORED: '不处理' }[status]
  const prompt = status === 'IGNORED'
    ? '不处理的理由（必填）'
    : `标记为「${label}」的说明（可留空）`
  let note = ''
  try {
    const r = await ElMessageBox.prompt(prompt, label, {
      inputPlaceholder: status === 'IGNORED' ? '例如：客户库本身停用了这个功能，不是我们答错' : '',
      inputValidator: v => (status !== 'IGNORED' || (v && v.trim()) ? true : '不处理必须写一句原因')
    })
    note = r.value || ''
  } catch (e) {
    return
  }
  try {
    const r = await admin.patch('/query-logs/triage', {
      dataset: ds.value, key: row.key, status, note, fixRef: ''
    })
    proxy.$modal.msgSuccess(`已把 ${r.updated} 条标记为「${label}」`)
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

watch(ds, v => { if (v) load() })

onMounted(async () => {
  datasets.value = await meta.ensureDatasets(true).catch(() => [])
  if (!ds.value && datasets.value.length) {
    ds.value = datasets.value[0].code
    router.replace({ path: route.path, query: { ...route.query, ds: ds.value } })
  }
  // 下拉里的租户名要查清单；不是超管时内部静默跳过
  ensureTenantList()
  // 应用下拉独立加载：它需要 nl2sql:app:list，没有就只是少一个筛选项
  loadApps()
  load()
})
</script>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  row-gap: 8px;
  margin-bottom: 10px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.cards {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 6px;
}
.card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
  background: var(--el-bg-color);
}
.card-k {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.card-v {
  font-size: 18px;
  font-weight: 600;
  margin-top: 2px;
}
.card-v.ok {
  color: var(--el-color-success);
}
.card-v.danger {
  color: var(--el-color-danger);
}
.card-v.warn {
  color: var(--el-color-warning);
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
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.panel-sub,
.page-note,
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}
.sub.warn,
.danger {
  color: var(--el-color-danger);
}
.mr4 {
  margin-right: 4px;
}

/* 通道分布：三条横条并排（窄屏自动换行）。用 flex 而不是 el-row：
   条目数是动态的（没有 B 通道时只有两条），栅格化的列宽会留出空白格 */
.chans {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}
.chan {
  flex: 1 1 220px;
  min-width: 200px;
}
.chan-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 4px;
}
.chan-name {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.chan-share {
  font-variant-numeric: tabular-nums;
  font-weight: 600;
}
.chan-meta {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

</style>
