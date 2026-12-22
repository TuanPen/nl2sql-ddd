<template>
  <div class="app-container">
    <el-form :inline="true">
      <el-form-item label="数据集">
        <el-select v-model="ds" placeholder="选数据集" style="width: 220px" @change="switchDs">
          <el-option v-for="d in datasets" :key="d.code" :label="d.code + ' · ' + (d.name || '')" :value="d.code" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button :loading="reindexing" icon="Refresh" @click="reindex" v-hasPermi="['nl2sql:dataset:reindex']">
          重建向量索引
        </el-button>
        <el-button icon="Download" @click="exportJson">导出元数据 JSON</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <right-toolbar :search="false" @queryTable="load" />
    </el-row>

    <el-alert v-if="error" type="error" :closable="false" show-icon :title="error" />

    <template v-if="todos">
      <el-alert
        v-for="b in todos.blockers"
        :key="b.key"
        type="error"
        :closable="false"
        show-icon
        class="blocker"
      >
        <template #title><b>{{ b.label }}</b>：{{ b.detail }}</template>
      </el-alert>
      <el-alert v-if="!todos.blockers.length" type="success" :closable="false" show-icon class="blocker">
        <template #title>
          <b>没有阻断项，可以回答问题。</b>指标与关系都在，索引也是最新的。
        </template>
      </el-alert>

      <div class="cards">
        <div v-for="c in cards" :key="c.k" class="card">
          <div class="card-k">{{ c.k }}</div>
          <div class="card-v" :class="c.bad ? 'warn' : ''">{{ c.v }}</div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <b>待办项</b>
          <el-tag size="small" effect="plain">{{ todos.items.length }}</el-tag>
          <span class="panel-sub">「去处理」会在工作台预置同样的筛选</span>
        </div>
        <MetaTable :rows="todos.items" empty-text="没有待办项">
          <el-table-column label="待办" width="220">
            <template #default="{ row }"><b>{{ row.label }}</b></template>
          </el-table-column>
          <el-table-column prop="count" label="数量" width="90" align="right" />
          <el-table-column prop="detail" label="为什么重要" min-width="380" />
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button v-if="row.filter" link type="primary" size="small" @click="goTodo(row.filter)">
                去处理 →
              </el-button>
              <span v-else class="sub">—</span>
            </template>
          </el-table-column>
        </MetaTable>
      </div>

      <div class="panel">
        <div class="panel-head">
          <b>校验结果</b>
          <el-tag :type="report.errors.length ? 'danger' : 'success'" size="small" effect="plain">
            {{ report.errors.length }} 错误
          </el-tag>
          <el-tag type="warning" size="small" effect="plain">{{ report.warnings.length }} 提示</el-tag>
          <span class="panel-sub">与提交前跑的是同一套规则</span>
        </div>
        <div v-if="!report.errors.length && !report.warnings.length" class="page-note">没有任何问题。</div>
        <div v-for="(p, i) in report.errors" :key="'e' + i" class="line">
          <el-tag type="danger" size="small" effect="dark">错误</el-tag>
          <span><b>{{ p.where }}</b> — {{ p.message }}<div v-if="p.hint" class="sub">{{ p.hint }}</div></span>
        </div>
        <div v-for="(p, i) in report.warnings" :key="'w' + i" class="line warn">
          <el-tag type="warning" size="small" effect="plain">提示</el-tag>
          <span><b>{{ p.where }}</b> — {{ p.message }}<div v-if="p.hint" class="sub">{{ p.hint }}</div></span>
        </div>
      </div>

      <div class="page-note">
        技术字段 {{ summary.notQueryable || 0 }} 列（create_time / del_flag 这类）默认不进 prompt 与召回。
        某个库拿它当业务时间时，去「表与列」按「技术字段」筛选，勾选后单独放出来。
      </div>
    </template>
  </div>
</template>

<script setup>
import { getCurrentInstance, computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import admin, { dsPath } from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import MetaTable from '../components/MetaTable.vue'

const { proxy } = getCurrentInstance()

const route = useRoute()
const router = useRouter()
const meta = useMetaStore()

const datasets = ref([])
const ds = ref(route.query.ds || '')
const todos = ref(null)
const report = ref({ errors: [], warnings: [] })
const view = ref(null)
const loading = ref(false)
const reindexing = ref(false)
const error = ref('')

const summary = computed(() => (todos.value && todos.value.summary) || {})
const answerable = computed(() => !!summary.value.answerable)

const cards = computed(() => {
  const s = summary.value
  return [
    { k: '表', v: s.tables },
    { k: '列', v: `${s.columns || 0}（业务列 ${s.businessColumns || 0}）` },
    { k: '关系', v: s.relations, bad: s.relations === 0 },
    { k: '指标', v: s.metrics, bad: s.metrics === 0 },
    { k: '指标缺口径', v: s.metricsWithoutFilter, bad: s.metricsWithoutFilter > 0 },
    { k: '业务名缺', v: s.columnsMissingBizName, bad: s.columnsMissingBizName > 0 },
    { k: '枚举缺字典', v: s.enumWithoutDict, bad: s.enumWithoutDict > 0 },
    { k: '待确认', v: s.pendingReview, bad: s.pendingReview > 0 }
  ]
})

/** 指标类的筛选落到 metric 页，其余（缺业务名/缺字典/待确认/技术字段）落到 columns */
// 点「去处理」跳到指标页的筛选值。
const METRIC_FILTERS = ['metricNoFilter', 'feedbackCaliber', 'metricGap']

async function load() {
  if (!ds.value) return
  loading.value = true
  error.value = ''
  try {
    const [t, v] = await Promise.all([
      admin.get(dsPath(ds.value) + '/meta/todos'),
      admin.get(dsPath(ds.value) + '/meta')
    ])
    todos.value = t
    view.value = v
    // 校验跑的是"当前库里的快照"，不是编辑器里的草稿 —— 这一页不做编辑。
    report.value = await admin.post(dsPath(ds.value) + '/meta/validate', v.meta || v)
  } catch (e) {
    error.value = e.message + (e.hint ? ' · ' + e.hint : '')
  } finally {
    loading.value = false
  }
}

function switchDs(code) {
  router.replace({ path: route.path, query: { ...route.query, ds: code } })
  load()
}

function goTodo(filter) {
  const page = METRIC_FILTERS.includes(filter) ? '/nl2sql/metric' : '/nl2sql/columns'
  router.push({ path: page, query: { ds: ds.value, filter } })
}

async function reindex() {
  try {
    await proxy.$modal.confirm(`是否确认重建"${ds.value}"的向量索引？`)
  } catch (e) {
    return
  }
  reindexing.value = true
  try {
    const r = await admin.post(`${dsPath(ds.value)}/reindex`)
    proxy.$modal.msgSuccess(`索引已重建：${r.chunks} 条 chunk`)
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  } finally {
    reindexing.value = false
  }
}

/** 导出与旧 JSON 同构的文件，只做备份与迁移用；运行时不再读文件。 */
function exportJson() {
  if (!view.value) return
  // 后端返回的是平铺快照 {tables,metrics,relations}，没有 meta 这一层。
  const snapshot = view.value.meta || view.value
  const payload = {
    version: 2,
    tables: snapshot.tables,
    metrics: snapshot.metrics,
    relations: snapshot.relations
  }
  const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = 'semantic-model-' + ds.value + '.json'
  a.click()
  URL.revokeObjectURL(a.href)
  proxy.$modal.msgSuccess('已导出')
}

watch(ds, v => { if (v) load() })

onMounted(async () => {
  // 读 store 而不是依赖返回值：force 刷新的返回值有过没拿到的情形， 而 store 里上一次成功的值还在——用它会显示"还没有数据集"，与实际不符
  await meta.ensureDatasets(true).catch(e => console.error('[meta] 数据集清单刷新失败:', e && (e.message || e)))
  datasets.value = meta.datasets || []
  if (!ds.value && datasets.value.length) {
    ds.value = datasets.value[0].code
    router.replace({ path: route.path, query: { ds: ds.value } })
  }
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
.blocker {
  margin-bottom: 8px;
}
.cards {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 10px;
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
  font-size: 15px;
  font-weight: 600;
  margin-top: 2px;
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
.line {
  display: flex;
  gap: 8px;
  padding: 5px 0;
  font-size: 12.5px;
  line-height: 1.6;
  border-top: 1px solid var(--el-border-color-lighter);
}
.line.warn {
  background: var(--el-color-warning-light-9);
}

</style>
