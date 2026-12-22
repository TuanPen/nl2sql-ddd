<template>
  <div class="app-container">
    <el-row :gutter="10" class="mb8 platform-bar">
      <el-radio-group v-model="days" :disabled="loading" @change="load">
        <el-radio-button :value="7">近 7 天</el-radio-button>
        <el-radio-button :value="30">近 30 天</el-radio-button>
        <el-radio-button :value="90">近 90 天</el-radio-button>
      </el-radio-group>
      <right-toolbar :search="false" @queryTable="load" />
    </el-row>

    <el-alert
      v-if="error"
      class="err"
      type="error"
      :closable="false"
      show-icon
      :title="error"
      :description="errorHint"
    />

    <template v-if="d">
      <div class="cards">
        <div class="card">
          <div class="card-k">租户</div>
          <div class="card-v">{{ d.tenants.total }}</div>
          <div class="card-sub">
            启用 {{ d.tenants.active }} · 停用 {{ d.tenants.suspended }}
            <span v-if="d.tenants.expired" class="warn-text">· 已过期 {{ d.tenants.expired }}</span>
          </div>
        </div>
        <div class="card">
          <div class="card-k">问答量（{{ d.days }} 天）</div>
          <div class="card-v mono">{{ num(d.usage.queries) }}</div>
          <div class="card-sub">答错 {{ num(d.usage.errors) }}</div>
        </div>
        <div class="card">
          <div class="card-k">答错率</div>
          <div class="card-v mono" :class="d.usage.errorRate > 20 ? 'warn' : ''">
            {{ pct(d.usage.errorRate) }}
          </div>
          <div class="card-sub">outcome ≠ OK</div>
        </div>
        <div class="card">
          <div class="card-k">平均耗时</div>
          <div class="card-v mono">{{ ms(d.usage.avgMs) }}</div>
          <div class="card-sub">含拒答与报错</div>
        </div>
        <div class="card">
          <div class="card-k">缓存命中率</div>
          <div class="card-v mono">{{ pct(d.usage.cacheHitRate) }}</div>
          <div class="card-sub">语义缓存 hit</div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <b>每日问答量</b>
          <span class="panel-sub">柱高按问答量，红色部分是答错</span>
        </div>
        <div class="bars">
          <div v-for="p in d.series" :key="p.date" class="bar-slot" :title="`${p.date}：${p.queries} 问 / ${p.errors} 错`">
            <div class="bar-track">
              <div class="bar-ok" :style="{ height: barH(p.queries - p.errors) }" />
              <div class="bar-bad" :style="{ height: barH(p.errors) }" />
            </div>
            <div class="bar-label">{{ p.date }}</div>
          </div>
        </div>
        <div v-if="!maxQueries" class="page-note">窗口内没有问答记录。</div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <b>按租户</b>
          <span class="panel-sub">含 0 行的租户——刚开通还没人问也要能看见</span>
        </div>
        <MetaTable :rows="d.byTenant" empty-text="平台下还没有租户">
          <el-table-column label="租户" min-width="200">
            <template #default="{ row }">
              <span>{{ row.name }}</span>
              <div class="sub mono">{{ row.code || '—' }} · #{{ row.tenantId }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.status === '0'" type="success" size="small" effect="plain">启用</el-tag>
              <el-tag v-else-if="row.status" type="info" size="small" effect="plain">停用</el-tag>
              <span v-else class="sub">平台</span>
            </template>
          </el-table-column>
          <el-table-column label="问答量" width="100" align="right">
            <template #default="{ row }"><span class="mono">{{ num(row.queries) }}</span></template>
          </el-table-column>
          <el-table-column label="答错率" width="110" align="right">
            <template #default="{ row }">
              <span class="mono" :class="row.errorRate > 20 ? 'warn-text' : ''">{{ pct(row.errorRate) }}</span>
              <div class="sub mono">{{ num(row.errors) }} 条</div>
            </template>
          </el-table-column>
          <el-table-column label="平均耗时" width="100" align="right">
            <template #default="{ row }"><span class="mono">{{ ms(row.avgMs) }}</span></template>
          </el-table-column>
          <el-table-column label="缓存命中" width="100" align="right">
            <template #default="{ row }"><span class="mono">{{ pct(row.cacheHitRate) }}</span></template>
          </el-table-column>
          <el-table-column label="最后活跃" width="130">
            <template #default="{ row }">
              <span class="mono">{{ row.lastAt || '从未提问' }}</span>
            </template>
          </el-table-column>
        </MetaTable>
      </div>

      <div class="panel">
        <div class="panel-head">
          <b>连接池占用</b>
          <span class="panel-sub">
            按租户分组，展开看数据集 · 只读内存快照，不建池、不建连
          </span>
          <div class="pool-live">
            <span class="sub mono">{{ board ? '生成于 ' + board.generatedAt : '' }}</span>
            <el-select v-model="pollMs" size="small" style="width: 118px">
              <el-option :value="0" label="不自动刷新" />
              <el-option :value="3000" label="每 3 秒刷新" />
              <el-option :value="5000" label="每 5 秒刷新" />
            </el-select>
          </div>
        </div>

        <!-- 三个汇总数：池的个数、连接的占用、以及唯一能提前发现"池不够"的信号 -->
        <div v-if="board" class="pool-cards">
          <div class="pool-card">
            <div class="pool-k">已建池 / 池数上限</div>
            <div class="pool-v mono">{{ board.pooled }} / {{ board.maxPools }}</div>
            <div class="pool-sub">共 {{ board.datasets }} 个已登记数据集</div>
          </div>
          <div class="pool-card">
            <div class="pool-k">借出连接 / 理论上限</div>
            <div class="pool-v mono">{{ board.active }} / {{ board.sumMax }}</div>
            <div class="pool-sub">整体占用 {{ pct(board.usage) }} · 空闲 {{ board.idle }}</div>
          </div>
          <div class="pool-card">
            <div class="pool-k">等连接的线程</div>
            <div class="pool-v mono" :class="board.waiting ? 'warn-text' : ''">{{ board.waiting }}</div>
            <div class="pool-sub">持续大于 0 = 池上限不够</div>
          </div>
        </div>

        <MetaTable
          :rows="tenantRows"
          row-key="key"
          :tree-props="{ children: 'children' }"
          empty-text="还没有任何已登记的数据集"
        >
          <el-table-column label="租户 / 数据集" min-width="240">
            <template #default="{ row }">
              <template v-if="row.dataset">
                <code>{{ row.dataset }}</code>
              </template>
              <template v-else>
                <span class="mono">{{ row.title }}</span>
                <div class="sub">{{ row.sub }}</div>
              </template>
            </template>
          </el-table-column>
          <el-table-column label="池数" width="80" align="right">
            <template #default="{ row }">
              <span v-if="row.dataset" class="sub">—</span>
              <span v-else class="mono">{{ row.pooled }} / {{ row.datasets }}</span>
            </template>
          </el-table-column>
          <el-table-column label="借出 / 空闲 / 总数" width="170">
            <template #default="{ row }">
              <span class="mono">{{ row.active }} / {{ row.idle }} / {{ row.total }}</span>
            </template>
          </el-table-column>
          <el-table-column label="上限" width="90" align="right">
            <template #default="{ row }">
              <!-- 数据集行上 max=0 是"还没有池"（这个域从未被问过），不是上限 0 -->
              <span v-if="row.dataset && !row.max" class="sub">未建池</span>
              <span v-else class="mono">{{ row.max }}</span>
            </template>
          </el-table-column>
          <el-table-column label="等连接的线程" width="120" align="right">
            <template #default="{ row }">
              <span class="mono" :class="row.waiting ? 'warn-text' : ''">{{ row.waiting }}</span>
            </template>
          </el-table-column>
          <el-table-column label="占用率" min-width="160">
            <template #default="{ row }">
              <div class="usage">
                <div class="usage-fill" :class="{ hot: row.usage > 80 }" :style="{ width: Math.min(100, row.usage) + '%' }" />
              </div>
              <span class="sub mono">{{ pct(row.usage) }}</span>
            </template>
          </el-table-column>
        </MetaTable>
        <div class="page-note">
          「未建池」= 该数据集自进程启动以来还没被问过（建池是懒的）。重启后由启动预热统一建好，
          所以正常情况下这里不该再出现「未建池」；出现了就说明预热失败，去日志搜「数据源池已创建」。
        </div>
      </div>

      <!-- 开放平台（docs/36 §3.2）。 -->
      <div class="panel">
        <div class="panel-head">
          <b>开放平台</b>
          <span class="panel-sub">近 {{ d.days }} 天</span>
          <span class="panel-sub">
            接入 {{ openapi.apps }} 个 · 活跃 {{ openapi.active }} · 停用 {{ openapi.disabled }} ·
            <span :class="openapi.stale ? 'warn-text' : ''">{{ d.days }} 天未用 {{ openapi.stale }}</span>
          </span>
          <span class="panel-sub">
            调用 {{ openapi.totalCalls }}，占全平台 {{ pct(openapi.share * 100) }}
          </span>
        </div>
        <MetaTable :rows="openapi.top" empty-text="还没有开放应用">
          <el-table-column prop="name" label="应用" min-width="180" />
          <el-table-column label="调用量" width="100" align="right">
            <template #default="{ row }">{{ row.total }}</template>
          </el-table-column>
          <el-table-column label="成功率" width="100" align="right">
            <template #default="{ row }">{{ row.total ? pct(row.okRate * 100) : '—' }}</template>
          </el-table-column>
          <el-table-column label="最近调用" width="130">
            <template #default="{ row }">{{ row.lastUsedAt || '从未' }}</template>
          </el-table-column>
        </MetaTable>
        <div class="page-note">
          「停用也计数」是配额口径：停用不计数时"停用旧应用→新建"可以无限套用。
          上面那个「未用」只算启用中的 —— 它们才是该谈回收配额的对象。
        </div>
      </div>

      <div class="foot">生成于 {{ d.generatedAt }} · 窗口 {{ d.days }} 天</div>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import admin from '@/utils/adminApi'
import MetaTable from '../components/MetaTable.vue'

const days = ref(7)
const loading = ref(false)
const error = ref('')
const errorHint = ref('')
const d = ref(null)

/** 连接池面板的独立载荷。 */
const board = ref(null)

/** 开放平台区块。 */
const openapi = ref({
  apps: 0, active: 0, disabled: 0, stale: 0, totalCalls: 0, share: 0, top: []
})
/** 自动刷新间隔（毫秒），0 = 不刷新。 */
const pollMs = ref(0)
let timer = null

function stopPoll() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

function startPoll() {
  stopPoll()
  if (pollMs.value > 0) timer = setInterval(loadPools, pollMs.value)
}

/** 只刷连接池面板。 */
async function loadPools() {
  try {
    board.value = await admin.get('/platform-stats/pools')
  } catch (e) {
    stopPoll()
    pollMs.value = 0
    error.value = e.message || '连接池状态读取失败'
    errorHint.value = e.hint || ''
  }
}

watch(pollMs, startPoll)

// 页面切到后台就别轮询了：标签页开着一天、看板在后台每秒打一次，纯浪费
function onVisible() {
  if (document.hidden) stopPoll()
  else startPoll()
}

async function load() {
  loading.value = true
  error.value = ''
  errorHint.value = ''
  try {
    const [ov, pb, oa] = await Promise.all([
      admin.get('/platform-stats/overview', { params: { days: days.value } }),
      admin.get('/platform-stats/pools'),
      // 单独降级：这块是观察用的，不该因为它挂了就把整张看板变成错误页
      admin.get('/platform-stats/openapi', { params: { days: days.value } })
        .catch(() => ({ apps: 0, active: 0, disabled: 0, stale: 0, totalCalls: 0, share: 0, top: [] }))
    ])
    d.value = ov
    board.value = pb
    openapi.value = oa
  } catch (e) {
    // 403 是"切到租户了"，不是坏请求 —— 把后端的 hint 原样显示， 否则运维看到"请求失败"只会去查网络
    error.value = e.message || '看板加载失败'
    errorHint.value = e.hint || ''
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  load()
  document.addEventListener('visibilitychange', onVisible)
})

onBeforeUnmount(() => {
  stopPoll()
  document.removeEventListener('visibilitychange', onVisible)
})

/** 把"一个数据集一行"折成"一个租户一行 + 子行"。 */
const tenantRows = computed(() => {
  const ps = (board.value && board.value.pools) || []
  const groups = new Map()
  for (const p of ps) {
    const key = p.tenantId == null ? 'unknown' : 't' + p.tenantId
    let g = groups.get(key)
    if (!g) {
      g = {
        key,
        title: p.tenantId == null ? '未知租户' : '#' + p.tenantId + ' ' + (p.tenantName || '未命名'),
        sub: '',
        pooled: 0,
        datasets: 0,
        active: 0,
        idle: 0,
        total: 0,
        max: 0,
        waiting: 0,
        usage: 0,
        children: []
      }
      groups.set(key, g)
    }
    g.datasets++
    if (p.max > 0) g.pooled++
    g.active += p.active
    g.idle += p.idle
    g.total += p.total
    g.max += p.max
    g.waiting += p.waiting
    g.children.push({
      key,
      dataset: p.dataset,
      active: p.active,
      idle: p.idle,
      total: p.total,
      max: p.max,
      waiting: p.waiting,
      usage: p.usage
    })
  }
  const out = [...groups.values()]
  for (const g of out) {
    // 汇总占用按 Σ借出/Σ上限 算，而不是把各池的百分比平均 —— 后者会让 "1 个满池 + 4 个空池"算出 20%，而实际连接占用是 100/500 之外的另一回事
    g.usage = g.max ? Math.round((g.active * 10000) / g.max) / 100 : 0
    g.sub = g.datasets + ' 个数据集 · 已建池 ' + g.pooled
  }
  // 平台在前，其余按租户号升序
  return out.sort((a, b) => (a.key === 'unknown' ? 1 : b.key === 'unknown' ? -1 : a.key.localeCompare(b.key, 'en', { numeric: true })))
})

const maxQueries = computed(() => {
  const s = d.value ? d.value.series : []
  return s.reduce((m, p) => Math.max(m, p.queries), 0)
})

/** 柱高按窗口内最大值的百分比。 */
function barH(v) {
  if (!maxQueries.value || !v) return '0px'
  return `max(2px, ${(v / maxQueries.value) * 100}%)`
}

const num = v => (v || 0).toLocaleString('zh-CN')
const pct = v => (v === null || v === undefined ? '—' : Number(v).toFixed(2) + '%')
const ms = v => {
  if (!v && v !== 0) return '—'
  return v >= 1000 ? (v / 1000).toFixed(2) + 's' : Math.round(v) + 'ms'
}
</script>

<style scoped>
.platform-bar {
  display: flex;
  align-items: center;
}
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
.err {
  margin-bottom: 10px;
}
.cards {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}
.card {
  flex: 1 1 160px;
  min-width: 150px;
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
.card-sub {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.warn-text {
  color: var(--el-color-danger);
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
.panel-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.pool-live {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 10px;
}
.pool-cards {
  display: flex;
  gap: 10px;
  margin-bottom: 10px;
}
.pool-card {
  flex: 1 1 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
}
.pool-k {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.pool-v {
  font-size: 18px;
  font-weight: 500;
  line-height: 1.5;
}
.pool-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.bars {
  display: flex;
  align-items: flex-end;
  gap: 2px;
  height: 120px;
  padding-top: 4px;
}
.bar-slot {
  flex: 1 1 0;
  min-width: 3px;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  height: 100%;
}
.bar-track {
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  height: 100%;
  border-radius: 2px;
  overflow: hidden;
  background: var(--el-fill-color-lighter);
}
.bar-ok {
  background: var(--el-color-primary-light-3);
}
.bar-bad {
  background: var(--el-color-danger);
}
.bar-label {
  font-size: 10px;
  color: var(--el-text-color-secondary);
  text-align: center;
  white-space: nowrap;
  overflow: hidden;
  margin-top: 3px;
  font-variant-numeric: tabular-nums;
}
.usage {
  height: 6px;
  border-radius: 3px;
  background: var(--el-fill-color-lighter);
  overflow: hidden;
}
.usage-fill {
  height: 100%;
  background: var(--el-color-primary-light-3);
}
.usage-fill.hot {
  background: var(--el-color-danger);
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.mono {
  font-variant-numeric: tabular-nums;
}
.page-note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 8px;
}
.foot {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
</style>
