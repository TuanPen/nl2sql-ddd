<template>
  <el-card shadow="never" class="result-card">
    <!-- 答案：流式时逐字长出来；done 之后由服务端那一份覆盖 -->
    <div class="answer">
      <div class="answer-text">
        <span v-if="answer">{{ answer }}</span>
        <span v-else-if="streaming" class="muted">正在生成答案…</span>
        <span v-if="streaming" class="caret" />
      </div>

      <!-- 通道 B 的"未套用指标口径"只在答案句里说一次（服务端 freeformAnswer）， 这里不再铺一条同样意思的黄条 —— 同一屏两段同义提示，用户只会两段都不读 -->

      <!-- 提醒黄条：必须出现在结果旁边，而不是只躺在响应里。 -->
      <el-alert
        v-for="(w, i) in otherWarnings"
        :key="'w' + i"
        class="warn"
        type="warning"
        :closable="false"
        show-icon
        :title="w"
      />

      <!-- 脱敏说明：单元格里出现一片 * 却不解释，用户只会认为"查坏了"。 -->
      <el-alert
        v-if="maskedColumns.length"
        class="warn"
        type="info"
        :closable="false"
        show-icon
        :title="maskTitle"
      />

      <div class="meta">
        <span v-if="metricName">指标：<b>{{ metricName }}</b></span>
        <span v-if="caliber">口径：<b>{{ caliber }}</b></span>
        <span v-if="isFreeform">通道：<b>模型直写 SQL</b></span>
        <span>时间范围：<b>{{ timeText }}</b></span>
        <span>结果行数：<b>{{ rowCount }}</b></span>
        <span v-if="elapsedMs">耗时：<b>{{ elapsedMs }} ms</b></span>

        <!-- 用户自己定的口径：必须在结果页也看得见。 -->
        <el-popover
          v-if="confirmed.length"
          placement="top-start"
          :width="380"
          trigger="hover"
          popper-class="assume-pop"
        >
          <template #reference>
            <span class="assume-q">
              <el-icon class="q"><CircleCheckFilled /></el-icon>
              已确认口径 {{ confirmed.length }} 条
            </span>
          </template>
          <div class="ap-title">已确认口径（本次按这些前提生成）</div>
          <ul class="ap-list">
            <li v-for="(c, i) in confirmed" :key="'cf' + i">{{ c }}</li>
          </ul>
          <div class="ap-tip">这些是用户自己给的（澄清答过或改写过的假设），比模型的假设更硬。</div>
        </el-popover>

        <!-- 模型的假设：执行后确实该让人看得见（它是"这个数按什么前提算的"）， 但一条一个黄条会把结果压到屏幕外，而它又不是错误提示 —— 收成一枚问号，悬停展开。 -->
        <el-popover
          v-if="assumptions.length"
          placement="top-start"
          :width="380"
          trigger="hover"
          popper-class="assume-pop"
        >
          <template #reference>
            <span class="assume-q">
              <el-icon class="q"><QuestionFilled /></el-icon>
              模型的假设 {{ assumptions.length }} 条
            </span>
          </template>
          <div class="ap-title">模型的假设（这次查询替你定下的前提）</div>
          <ul class="ap-list">
            <li v-for="(a, i) in assumptions" :key="'as' + i">{{ a }}</li>
          </ul>
          <div class="ap-tip">结果未套用指标口径；这些前提若不对，数字会跟着变。</div>
        </el-popover>
      </div>
    </div>

    <template v-if="result">
      <div class="resbar">
        <span class="ptitle">查询结果</span>
        <div class="tools">
          <!-- 只有真的画出图时才给切换：给一个点了没反应的按钮比不给更差 -->
          <el-radio-group v-if="hasChart" v-model="pane" size="small">
            <el-radio-button value="chart">图表</el-radio-button>
            <el-radio-button value="table">表格</el-radio-button>
          </el-radio-group>
          <el-button link type="primary" :disabled="!rows.length" @click="exportCsv">
            导出 CSV
          </el-button>
        </div>
      </div>

      <!-- V0：空结果。 -->
      <div v-if="decision.view === 'V0'" class="empty-card">
        <div class="empty-title">没有符合条件的记录</div>
        <div class="empty-cond">
          {{ conditions.length ? '已应用的条件：' + conditions.join('；') : '这次没有加时间或筛选条件' }}
        </div>
        <el-button size="small" @click="$emit('retry')">换个问法</el-button>
      </div>

      <!-- V1：一个数就是答案 -->
      <div v-else-if="decision.view === 'V1'" class="kpi">
        <div class="kpi-num">{{ kpiValue }}</div>
        <div class="kpi-lbl">{{ kpiLabel }}<template v-if="timeText"> · {{ timeText }}</template></div>
        <div v-if="caliber" class="kpi-cal">{{ caliber }}</div>
      </div>

      <!-- V7：取值清单。 -->
      <div v-else-if="decision.view === 'V7'" class="list-card">
        <div class="list-title">{{ listLabel }} · 共 {{ listValues.length }} 个</div>
        <div class="list-chips">
          <el-tag v-for="(v, i) in listValues" :key="'v' + i" effect="plain">{{ v }}</el-tag>
        </div>
        <el-button size="small" style="margin-top: 10px" @click="copyList">复制全部</el-button>
      </div>

      <!-- V2~V6：图 + 表。 -->
      <div v-else>
        <div v-if="decision.reason" class="viz-note">
          为什么没画图：{{ decision.reason }}
        </div>

        <ResultChart
          v-if="hasChart && pane === 'chart'"
          :spec="spec"
          :dim-col="dimCol"
          :can-drill="canDrill"
          @drill="$emit('drill', $event)"
        />

        <ResultTable
          v-if="!hasChart || pane === 'table'"
          :result="result"
          :rows="rows"
          :drillable="drillable"
          @drill="$emit('drill', $event)"
        />

        <div v-if="canDrill && (!hasChart || pane === 'table')" class="viz-note">
          点「{{ dimLabel }}」的单元格，可以在这一行的范围里继续下钻。
        </div>
      </div>

      <!-- 反馈只能在 done 之后出现：queryLogId 是日志落库后才有的 -->
      <FeedbackBar v-if="queryLogId && !streaming" :query-log-id="queryLogId" />
    </template>
  </el-card>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { CircleCheckFilled, QuestionFilled } from '@element-plus/icons-vue'
import useDatasetStore from '@/store/modules/dataset'
import { buildChartSpec } from '@/utils/chartOption'
import { cellText, decide, dimColsOf, hasRows, labelOf, metricColsOf, sortRows } from '@/utils/result'
import ResultTable from './ResultTable.vue'
import ResultChart from './charts/ResultChart.vue'
import FeedbackBar from './FeedbackBar.vue'

/** 结果卡：先决定用什么读法，再渲染。 */
const props = defineProps({
  answer: { type: String, default: '' },
  /** SSE result 事件的 detail；还在流式、尚未执行完时为 null */
  result: { type: Object, default: null },
  warnings: { type: Array, default: () => [] },
  queryLogId: { type: Number, default: null },
  elapsedMs: { type: Number, default: 0 },
  streaming: { type: Boolean, default: false }
})

defineEmits(['drill', 'retry'])

const datasetStore = useDatasetStore()
const pane = ref('chart')

const columns = computed(() => (props.result && props.result.columns) || [])
const metricCols = computed(() => metricColsOf(props.result))
const labels = computed(() => (props.result && props.result.labels) || {})
const drillable = computed(() => (props.result && props.result.drillable) || [])

/** 排序在副本上做，图与表用同一份顺序。 */
const rows = computed(() => {
  const copy = [...((props.result && props.result.rows) || [])]
  sortRows(copy, columns.value[0] || '')
  return copy
})

const decision = computed(() => {
  if (!props.result) return { view: '', kind: 'none', reason: '' }
  return decide({
    columns: columns.value,
    rows: rows.value,
    metricCols: metricCols.value,
    labels: labels.value,
    vizHint: props.result.vizHint
  })
})

const spec = computed(() => {
  if (!props.result) return null
  if (!['V2', 'V3', 'V4', 'V5'].includes(decision.value.view)) return null
  return buildChartSpec({
    columns: columns.value,
    rows: rows.value,
    labels: labels.value,
    metricCols: metricCols.value,
    hintKind: decision.value.kind
  })
})

const hasChart = computed(() => !!spec.value)
const dimCol = computed(() => dimColsOf(props.result)[0] || '')
const dimLabel = computed(() => (dimCol.value ? labelOf(props.result, dimCol.value) : ''))

/** 图能不能点：维度列必须可下钻，且有 drillToken。 */
const canDrill = computed(() =>
  !!dimCol.value
  && drillable.value.includes(dimCol.value)
  && !!(props.result && props.result.drillToken))

// 新结果到了默认回到图表；上一问停在"表格"不该延续到这一问
watch(() => props.result, () => {
  pane.value = 'chart'
})

const metricName = computed(() => props.result && props.result.metricName)
const caliber = computed(() => props.result && props.result.caliber)

/** 通道 B（模型直接写的 SQL）。 */
const isFreeform = computed(() => !!(props.result && props.result.channel === 'freeform'))

/** 被打码的列（服务端下发的业务名）。 */
const maskedColumns = computed(() => (props.result && props.result.maskedColumns) || [])
const maskTitle = computed(() =>
  '以下字段属于敏感信息，值已用 *** 代替：' + maskedColumns.value.join('、'))

/** 模型的假设（通道 B 才有）。 */
const ASSUME_PREFIX = '模型假设：'
const assumptions = computed(() => {
  const fromApi = props.result && props.result.assumptions
  if (Array.isArray(fromApi) && fromApi.length) {
    return fromApi
  }
  return props.warnings
    .filter(w => typeof w === 'string' && w.startsWith(ASSUME_PREFIX))
    .map(w => w.slice(ASSUME_PREFIX.length))
})

/** 用户自己确认过的口径：确认卡那块的执行后版本，同样读后端独立字段 */
const confirmed = computed(() => {
  const fromApi = props.result && props.result.confirmed
  return Array.isArray(fromApi) ? fromApi : []
})
/** 其余 warning 照旧铺黄条：它们是"结果可能有问题"，不该被一起折叠 */
const otherWarnings = computed(() => props.warnings
  .filter(w => !(typeof w === 'string' && w.startsWith(ASSUME_PREFIX))))

/** 时间范围文案。 */
const timeText = computed(() => {
  const r = props.result
  if (!r) return ''
  return r.timeRangeText || r.timeText || ''
})
const rowCount = computed(() => (props.result && props.result.rowCount) || 0)

const kpiValue = computed(() => {
  const m = metricCols.value[0]
  return m ? cellText((rows.value[0] || {})[m]) : '—'
})
const kpiLabel = computed(() => (metricCols.value[0] ? labelOf(props.result, metricCols.value[0]) : ''))

const listValues = computed(() => {
  const dim = columns.value[0]
  return rows.value.map(r => r[dim]).filter(v => v !== null && v !== undefined)
})
const listLabel = computed(() => labelOf(props.result, columns.value[0]))

/** 空态要列"已应用的条件"：没有它们，用户分不清"确实没数据"和"筛错了" */
const conditions = computed(() => {
  const out = []
  if (timeText.value) out.push('时间范围：' + timeText.value)
  const filters = (props.result && props.result.ir && props.result.ir.filters) || []
  filters.forEach(f => out.push(labels.value[f.field] || f.field))
  return out
})

async function copyList() {
  try {
    await navigator.clipboard.writeText(listValues.value.join('\n'))
    ElMessage.success('已复制 ' + listValues.value.length + ' 项')
  } catch (e) {
    ElMessage.warning('复制失败，请手动选择')
  }
}

/** 导出 CSV。 */
function exportCsv() {
  if (!hasRows(props.result)) return
  const cols = columns.value
  const head = cols.map(c => csvCell(labelOf(props.result, c))).join(',')
  const body = rows.value.map(r => cols.map(c => csvCell(cellText(r[c]))).join(',')).join('\r\n')
  const csv = '\ufeff' + head + '\r\n' + body
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  const stamp = new Date().toISOString().slice(0, 16).replace(/[-:T]/g, '')
  a.download = 'nl2sql-' + (datasetStore.code || 'default') + '-' + stamp + '.csv'
  a.click()
  URL.revokeObjectURL(url)
}

function csvCell(v) {
  let s = v === null || v === undefined ? '' : String(v)
  // CSV 注入：以 = + @ 开头的单元格会被 Excel/Sheets 当公式执行。
  if (/^[=+@]/.test(s) || (/^-/.test(s) && isNaN(Number(s)))) s = "'" + s
  if (/[",\r\n]/.test(s)) s = '"' + s.replace(/"/g, '""') + '"'
  return s
}
</script>

<style scoped>
.result-card {
  margin-top: 14px;
}

.result-card :deep(.el-card__body) {
  padding: 18px;
}

.answer-text {
  font-size: 15px;
  line-height: 1.8;
  color: #303133;
  white-space: pre-wrap;
}

.muted {
  color: #a8abb2;
}

/* 流式光标：让"还在输出"这件事有唯一的视觉出口 */
.caret {
  display: inline-block;
  width: 6px;
  height: 15px;
  margin-left: 2px;
  vertical-align: -2px;
  background: #2f5bea;
  animation: blink 1s steps(2, start) infinite;
}

@keyframes blink {
  to { visibility: hidden; }
}

.warn {
  margin-top: 10px;
}

.meta {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  font-size: 12.5px;
  color: #909399;
}

.meta b {
  color: #606266;
  font-weight: 600;
}

/* 假设入口：一行小字 + 问号，悬停才展开。
   用 help 光标 + 虚下划线而不是实心按钮：它是"备查"，不是"待办" */
.assume-q {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: #b08a3e;
  cursor: help;
  border-bottom: 1px dashed rgba(176, 138, 62, 0.55);
  line-height: 1.4;
}

.assume-q:hover {
  color: #e6a23c;
}

.assume-q .q {
  font-size: 13px;
}

/* popover 的内容被 teleport 到 body，scoped 选择器命中不了，只能 :global */
:global(.assume-pop.el-popover) {
  padding: 12px 14px;
}

:global(.assume-pop .ap-title) {
  font-size: 13px;
  font-weight: 600;
  color: #7a5b13;
  margin-bottom: 4px;
}

:global(.assume-pop .ap-list) {
  margin: 0;
  padding-left: 16px;
  font-size: 13px;
  line-height: 1.8;
  color: #303133;
}

:global(.assume-pop .ap-tip) {
  margin-top: 6px;
  font-size: 12px;
  color: #909399;
  line-height: 1.7;
}

.resbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 14px 0 8px;
}

.ptitle {
  font-weight: 600;
  font-size: 14px;
  color: #303133;
}

.tools {
  display: flex;
  align-items: center;
  gap: 12px;
}

.viz-note {
  font-size: 12px;
  color: #909399;
  margin: 6px 0;
  line-height: 1.7;
}

.empty-card {
  padding: 22px;
  background: #fafafa;
  border-radius: 4px;
}

.empty-title {
  font-weight: 600;
  margin-bottom: 6px;
}

.empty-cond {
  font-size: 12.5px;
  color: #6b7280;
  line-height: 1.7;
  margin-bottom: 12px;
}

.kpi {
  padding: 18px 22px;
  background: #f7f9ff;
  border-radius: 6px;
}

.kpi-num {
  font-size: 34px;
  font-weight: 700;
  color: #161a22;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.kpi-lbl {
  margin-top: 6px;
  font-size: 13px;
  color: #606266;
}

.kpi-cal {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
}

.list-card {
  padding: 14px 16px;
  background: #fafafa;
  border-radius: 4px;
}

.list-title {
  font-weight: 600;
  font-size: 13.5px;
  margin-bottom: 8px;
}

.list-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
