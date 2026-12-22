<template>
  <div class="app-container">
    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch">
      <el-form-item label="数据集" prop="ds">
        <el-select v-model="queryParams.ds" placeholder="选数据集" style="width: 220px" @change="switchDs">
          <el-option
            v-for="d in datasets"
            :key="d.code"
            :label="dsLabel(d)"
            :value="d.code"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="loadAll">搜索</el-button>
        <el-button icon="Refresh" @click="loadAll">刷新</el-button>
      </el-form-item>
      <el-form-item>
        <span class="page-stats">{{ statsText }}</span>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button
          type="primary"
          plain
          icon="Plus"
          @click="handleAdd"
          v-hasPermi="['nl2sql:example:add']"
        >手动新增</el-button>
      </el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="loadAll" />
    </el-row>

    <!-- 候选：能转的 + 答不了的。 -->
    <div class="panel">
      <div class="panel-head">
        <b>从问答日志转示例</b>
        <el-tag size="small" effect="plain">{{ candidates.promote.length }} 条候选</el-tag>
        <span class="panel-sub">
          原始 {{ candidates.promotableTotal || 0 }} 条，已按相似度去重、每指标最多 3 条
        </span>
        <span class="panel-spacer" />
        <el-button
          size="small"
          type="primary"
          :disabled="!picked.length"
          :loading="adopting"
          @click="adopt"
          v-hasPermi="['nl2sql:example:adopt']"
        >采纳选中（{{ picked.length }}）</el-button>
      </div>

      <div v-if="candLoading" class="page-note">正在从问答日志里找候选…</div>
      <div v-else-if="candidateNotice" class="page-note">{{ candidateNotice }}</div>
      <div v-else-if="!candidates.promote.length && !candidates.retry.length" class="page-note">
        这个域还没有可用的问答日志。先去「问一问」问几句，答对的会自动出现在这里。
      </div>

      <template v-else>
        <el-table v-if="candidates.promote.length" :data="candidates.promote" row-key="queryLogId">
          <el-table-column width="50" align="center">
            <template #default="{ row }">
              <!-- 没「示例采纳」权限时勾选框不可用：能勾不能提交，只会让人以为按钮坏了 -->
              <el-checkbox
                :model-value="picked.includes(row.queryLogId)"
                :disabled="!canAdopt"
                @change="v => togglePick(row.queryLogId, v)"
              />
            </template>
          </el-table-column>
          <el-table-column label="问句" min-width="280">
            <template #default="{ row }">
              {{ row.question }}
              <div v-if="row.warn" class="sub warn">{{ row.warn }}</div>
              <div v-if="row.note" class="sub">{{ row.note }}</div>
            </template>
          </el-table-column>
          <el-table-column label="指标" align="center" width="150">
            <template #default="{ row }">{{ row.metricBizName || row.metric || '-' }}</template>
          </el-table-column>
          <!-- 两条通道喂的是不同的示例库：A 吃 IR，B 吃 SQL。 -->
          <el-table-column label="来源" align="center" width="110">
            <template #default="{ row }">
              <el-tag v-if="row.channel === 'freeform'" type="warning" size="small" effect="plain">
                模型直写 SQL
              </el-tag>
              <el-tag v-else size="small" effect="plain">指标 IR</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="分组" align="center" width="150">
            <template #default="{ row }">{{ (row.dims || []).join('、') || '-' }}</template>
          </el-table-column>
          <el-table-column label="时间" align="center" width="120">
            <template #default="{ row }">{{ row.timeHint || '-' }}</template>
          </el-table-column>
          <el-table-column label="行数" align="center" width="70">
            <template #default="{ row }">{{ row.rowCount == null ? '-' : row.rowCount }}</template>
          </el-table-column>
          <el-table-column label="反馈" align="center" width="160">
            <template #default="{ row }">
              <el-tag v-for="f in (row.feedback || [])" :key="f" type="success" size="small" effect="plain" class="mr4">
                {{ f }}
              </el-tag>
              <span v-if="!(row.feedback || []).length" class="sub">—</span>
            </template>
          </el-table-column>
          <!-- 只有拿到「日志明细」权限点才出现这一列：整列隐藏而不是按钮隐藏， 否则没权限的人会看到一列永远空白的「操作」 -->
          <el-table-column v-if="canDetail" label="原始日志" align="center" width="100">
            <template #default="{ row }">
              <el-button link type="primary" icon="View" @click="openLog(row.queryLogId)">查看</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-else class="page-note">没有新的候选了 —— 日志里答对的问题都已经转成示例。</div>

        <!-- 答不了的问法：没有 IR，自动化不了，但修完元数据照着问一遍就知道好没好 -->
        <div v-if="candidates.retry.length" class="fold" @click="showRetry = !showRetry">
          {{ showRetry ? '▾' : '▸' }} 答不了的问法 {{ candidates.retry.length }} 条（没有 IR，不能自动转）
        </div>
        <div v-if="showRetry">
          <div class="page-note">
            这批更值钱：它们说明系统现在还答不了这些问法。修完元数据后照着问一遍，
            答对了会自动回到上面的候选里。
          </div>
          <div v-for="(r, i) in candidates.retry" :key="i" class="retry-line">
            <el-tag size="small" effect="plain">{{ r.outcome || '' }}</el-tag>
            <span>
              {{ r.question }}
              <div class="sub">{{ r.stage }} · {{ (r.error || '').slice(0, 160) }}</div>
            </span>
          </div>
        </div>
      </template>
    </div>

    <div class="panel">
      <div class="panel-head">
        <b>已登记</b>
        <el-tag size="small" effect="plain">{{ examples.length }}</el-tag>
        <span class="panel-sub">seed 来自首次导入；promoted 来自日志，评测时必须排除</span>
      </div>
      <el-table v-loading="loading" :data="examples" row-key="id">
        <el-table-column label="类型" align="center" width="120">
          <template #default="{ row }">
            <el-tag :type="kindTone(row.kind)" size="small" effect="plain">{{ row.kind }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="question" label="问句" min-width="320" show-overflow-tooltip />
        <el-table-column label="指标" align="center" width="170">
          <template #default="{ row }">
            <code v-if="row.metric">{{ row.metric }}</code>
            <span v-else class="sub">-</span>
          </template>
        </el-table-column>
        <el-table-column label="来源" align="center" width="120">
          <template #default="{ row }">
            <el-tag :type="sourceOf(row.source).tone" size="small" effect="plain">{{ sourceOf(row.source).label }}</el-tag>
            <!-- 日志转来的示例可以下钻回那一刻：判断"它到底是不是真答对了"只能看原始日志 -->
            <div v-if="row.sourceLogId && canDetail">
              <el-button link type="primary" size="small" @click="openLog(row.sourceLogId)">
                日志 #{{ row.sourceLogId }}
              </el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="启用" align="center" width="80">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small" effect="plain">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" align="center" width="170" class-name="small-padding fixed-width">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              icon="Edit"
              @click="toggle(row)"
              v-hasPermi="['nl2sql:example:edit']"
            >{{ row.enabled ? '停用' : '启用' }}</el-button>
            <el-button
              link
              type="primary"
              icon="Delete"
              @click="handleDelete(row)"
              v-hasPermi="['nl2sql:example:remove']"
            >删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog :title="title" v-model="open" width="600px" append-to-body :close-on-click-modal="false">
      <el-form ref="exRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="问句" prop="question">
          <el-input v-model="form.question" placeholder="上个月各门店的净销售额" />
        </el-form-item>
        <el-form-item label="指标" prop="metric">
          <el-input v-model="form.metric" placeholder="net_sales_amount" />
        </el-form-item>
        <el-form-item label="类型" prop="kind">
          <el-select v-model="form.kind" style="width: 100%">
            <el-option label="FEWSHOT（通道 A，用 IR）" value="FEWSHOT" />
            <el-option label="FEWSHOT_SQL（通道 B，用 SQL）" value="FEWSHOT_SQL" />
            <el-option label="SUGGESTION（前端推荐位）" value="SUGGESTION" />
          </el-select>
        </el-form-item>
        <!-- 两种示例只有一种适用：A 的模型挑维度、JOIN 由编译器推导；B 的模型自己写整条 SQL -->
        <el-form-item v-if="form.kind === 'FEWSHOT_SQL'" label="SQL" prop="sqlText">
          <el-input
            v-model="form.sqlText"
            type="textarea"
            :rows="8"
            placeholder="SELECT warehouse_id, AVG(qty) AS avg_qty FROM inv_stock GROUP BY warehouse_id"
          />
          <div class="sub">保存时会过一遍通道 B 的安全网关（表 / 列 / 函数 / 只读），存的是校验后的那一份</div>
        </el-form-item>
        <el-form-item v-else label="IR" prop="ir">
          <el-input
            v-model="form.ir"
            type="textarea"
            :rows="6"
            placeholder='{"metric":"net_sales_amount","dimensions":[{"field":"s_store.store_name"}],"filters":[],"timeRange":{...},"orderBy":"DESC","limit":20}'
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="saving" @click="submitForm">确 定</el-button>
          <el-button @click="cancel">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <QueryLogDetail v-model="detailOpen" :log-id="detailId" />
  </div>
</template>

<script setup name="Nl2sqlExample">
import { computed, getCurrentInstance, reactive, ref, toRefs, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import admin from '@/utils/adminApi'
import auth from '@/plugins/auth'
import useMetaStore from '@/store/modules/meta'
import useTenantColumn from '@/composables/useTenantColumn'
import QueryLogDetail from '../components/QueryLogDetail.vue'

const { proxy } = getCurrentInstance()
const route = useRoute()
const router = useRouter()
const meta = useMetaStore()
// 平台视角下数据集下拉会列出所有租户的数据集，选项必须带租户名才能分辨
const { isPlatformView, tenantLabel, ensureTenantList } = useTenantColumn()

/** 数据集下拉的显示名。 */
function dsLabel(d) {
  const base = d.code + ' · ' + (d.name || '')
  return isPlatformView.value ? base + '（' + tenantLabel(d.tenantId) + '）' : base
}

const datasets = ref([])
const examples = ref([])
const candidates = ref({ promote: [], retry: [], promotableTotal: 0 })
/** 兼容旧版后端的「能力未开放」说明：DDD 侧候选已移植，正常不会走到这个分支 */
const candidateNotice = ref('')
const loading = ref(false)
const candLoading = ref(false)
const adopting = ref(false)
const saving = ref(false)
const picked = ref([])
const showRetry = ref(false)
const open = ref(false)
const showSearch = ref(true)
const title = ref('')

/** 两个动作各有一个权限点：能看原始日志（含 IR/SQL）≠ 能把日志变成示例。 */
const canAdopt = computed(() => auth.hasPermi('nl2sql:example:adopt'))
const canDetail = computed(() => auth.hasPermi('nl2sql:log:detail'))

const detailOpen = ref(false)
const detailId = ref(null)

function openLog(id) {
  if (!id) return
  detailId.value = id
  detailOpen.value = true
}

const data = reactive({
  form: { question: '', metric: '', kind: 'FEWSHOT', ir: '', sqlText: '' },
  queryParams: { ds: route.query.ds || '' },
  rules: {
    question: [{ required: true, message: '问句不能为空', trigger: 'blur' }]
  }
})
const { form, queryParams, rules } = toRefs(data)

/** 当前数据集编码的简写：整页到处要用，避免每个函数各读一遍 queryParams */
const ds = computed(() => queryParams.value.ds)

const sqlKind = computed(() => form.value.kind === 'FEWSHOT_SQL')

const statsText = computed(() => {
  const few = examples.value.filter((r) => r.kind === 'FEWSHOT').length
  const sql = examples.value.filter((r) => r.kind === 'FEWSHOT_SQL').length
  const sug = examples.value.filter((r) => r.kind === 'SUGGESTION').length
  return `FEWSHOT ${few} · SQL ${sql} · SUGGESTION ${sug}`
})

/** 三种类型的色调：IR 与 SQL 是两条通道的示例，别让它们看起来像同一种东西 */
const kindTone = (kind) => (kind === 'FEWSHOT' ? 'primary' : kind === 'FEWSHOT_SQL' ? 'warning' : 'info')

const SOURCE = {
  seed: { label: 'seed', tone: 'info' },
  manual: { label: '人工', tone: 'warning' },
  promoted: { label: '日志转来', tone: 'success' },
  freeform: { label: '日志转来（SQL）', tone: 'success' }
}
const sourceOf = (s) => SOURCE[s] || { label: s || '-', tone: 'info' }

function loadExamples() {
  loading.value = true
  return admin
    .get('/examples?dataset=' + encodeURIComponent(ds.value))
    .then((rows) => {
      examples.value = rows || []
    })
    .catch((e) => {
      proxy.$modal.msgError('读取示例失败：' + e.message)
    })
    .finally(() => {
      loading.value = false
    })
}

function loadCandidates() {
  candLoading.value = true
  return admin
    .get('/examples/candidates?dataset=' + encodeURIComponent(ds.value))
    .then((c) => {
      candidates.value = c || { promote: [], retry: [], promotableTotal: 0 }
      // 后端显式声明"能力未开放"：如实展示原因，不要弹错误，也不要让下面的 空态文案把用户引到"先去问几句"这条永远走不通的路上
      candidateNotice.value = c && c.unsupported ? (c.reason || '示例候选推荐暂未开放') : ''
      if (candidateNotice.value) {
        picked.value = []
        return
      }
      // 推荐项默认勾上（服务端标的 recommended），但人仍然可以取消
      picked.value = (c.promote || []).filter((x) => x.recommended).map((x) => x.queryLogId)
    })
    .catch((e) => {
      candidates.value = { promote: [], retry: [], promotableTotal: 0 }
      candidateNotice.value = ''
      proxy.$modal.msgError('候选加载失败：' + e.message)
    })
    .finally(() => {
      candLoading.value = false
    })
}

function loadAll() {
  if (!ds.value) return Promise.resolve()
  return Promise.all([loadExamples(), loadCandidates()])
}

function switchDs(code) {
  router.replace({ path: route.path, query: { ...route.query, ds: code } })
  loadAll()
}

function togglePick(id, on) {
  picked.value = on ? [...picked.value, id] : picked.value.filter((x) => x !== id)
}

function adopt() {
  if (!picked.value.length) return
  adopting.value = true
  admin
    .post('/examples/candidates/adopt', { dataset: ds.value, queryLogIds: picked.value })
    .then((r) => {
      proxy.$modal.msgSuccess(
        `已转 ${r.added} 条示例` +
          ((r.skipped || []).length ? `，${r.skipped.length} 条跳过：${r.skipped[0]}` : '')
      )
      return loadAll()
    })
    .catch((e) => {
      proxy.$modal.msgError(e.message)
    })
    .finally(() => {
      adopting.value = false
    })
}

function reset() {
  form.value = { question: '', metric: '', kind: 'FEWSHOT', ir: '', sqlText: '' }
  proxy.resetForm('exRef')
}

function handleAdd() {
  reset()
  open.value = true
  title.value = '手动新增示例'
}

function cancel() {
  open.value = false
  reset()
}

function submitForm() {
  proxy.$refs['exRef'].validate((valid) => {
    if (!valid) return
    saving.value = true
    admin
      .post('/examples', {
        dataset: ds.value,
        kind: form.value.kind,
        question: form.value.question.trim(),
        metric: form.value.metric.trim() || null,
        tags: [],
        ir: sqlKind.value ? null : form.value.ir.trim() || null,
        sqlText: sqlKind.value ? form.value.sqlText.trim() || null : null
      })
      .then(() => {
        proxy.$modal.msgSuccess('新增成功')
        open.value = false
        reset()
        return loadExamples()
      })
      .catch((e) => {
        proxy.$modal.msgError(e.message)
        if (e.hint) proxy.$modal.msgWarning(e.hint)
      })
      .finally(() => {
        saving.value = false
      })
  })
}

function toggle(row) {
  admin
    .put('/examples/' + row.id, { dataset: ds.value, enabled: !row.enabled })
    .then(() => {
      proxy.$modal.msgSuccess(row.enabled ? '停用成功' : '启用成功')
      return loadExamples()
    })
    .catch((e) => {
      proxy.$modal.msgError(e.message)
    })
}

function handleDelete(row) {
  proxy.$modal
    .confirm(`是否确认删除示例"${row.id}"？`)
    .then(function () {
      return admin.delete('/examples/' + row.id)
    })
    .then(() => {
      proxy.$modal.msgSuccess('删除成功')
      return loadExamples()
    })
    .catch((e) => {
      if (e && e.message && e !== 'cancel' && e !== 'close') proxy.$modal.msgError(e.message)
    })
}

watch(ds, () => {
  if (ds.value) loadAll()
})

async function init() {
  datasets.value = await meta.ensureDatasets(true).catch(() => [])
  if (!ds.value && datasets.value.length) {
    queryParams.value.ds = datasets.value[0].code
    router.replace({ path: route.path, query: { ...route.query, ds: queryParams.value.ds } })
  }
  await loadAll()
}
init()
// 下拉里的租户名要查清单；不是超管时内部静默跳过
ensureTenantList()
</script>

<style scoped>
.page-stats {
  font-size: 12px;
  color: var(--el-text-color-secondary);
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
.page-note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.8;
}
.panel-spacer {
  flex: 1;
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.sub.warn {
  color: var(--el-color-danger);
}
.mr4 {
  margin-right: 4px;
}
.fold {
  cursor: pointer;
  font-size: 12.5px;
  padding: 6px 0;
  user-select: none;
}
.retry-line {
  display: flex;
  gap: 8px;
  font-size: 12.5px;
  line-height: 1.6;
  padding: 5px 0;
  border-top: 1px dashed var(--el-border-color-lighter);
}
</style>
