<template>
  <div class="page">
    <div v-if="error" class="page-err">{{ error }}</div>
    <Workbench
      v-if="draftRef"
      :draft="draftRef"
      :ds="ds"
      :datasets="datasets"
      title="指标"
      @update:ds="switchDs"
      @reload="afterChange"
      @saved="afterChange"
      @changed="afterChange"
    >
      <!-- 左栏：按主表分组 ---------------- -->
      <template #nav>
        <div class="pane-head">主表 <span class="pane-sub">{{ metrics.length }} 指标</span></div>
        <el-input v-model="search" size="small" placeholder="搜业务名 / code" clearable class="mb6" />
        <div class="row-item" :class="{ on: group === '', chg: anyChanged }" @click="group = ''">
          <span>全部</span><span class="row-sub">{{ metrics.length }}</span>
        </div>
        <div
          v-for="g in groups"
          :key="g.table"
          class="row-item"
          :class="{ on: group === g.table, chg: groupChanged(g.table) }"
          :title="tableHint(g)"
          @click="group = g.table"
        >
          <!-- 与「关系」页左栏同一种排法：物理表名在上、业务名在下小字。 -->
          <div class="row-text">
            <div class="row-name">{{ g.table }}</div>
            <div v-if="bizOf(g.table)" class="row-biz">{{ bizOf(g.table) }}</div>
          </div>
          <span class="row-sub">{{ g.count }}</span>
        </div>
      </template>

      <!-- 中栏：列表 ---------------- -->
      <template #mid>
        <!-- 与「表与列」同样的筛选条：从待办点进来时，页面必须说清 「你正在看一个筛过的子集」，否则 10 个指标里只看到 1 个会被当成数据丢了 -->
        <div v-if="filtered" class="filter-bar">
          <span>正在筛选：<b>{{ filterLabel }}</b> — {{ rows.length }} / {{ metrics.length }} 项</span>
          <span class="pane-spacer" />
          <el-button link size="small" @click="clearFilterQuery">清除筛选</el-button>
        </div>
        <div class="pane-head">
          <span>{{ filterLabel }}</span>
          <span class="pane-sub">{{ rows.length }}<template v-if="filtered"> / {{ metrics.length }}</template></span>
          <span class="pane-spacer" />
          <el-button size="small" @click="toggleSuggest">从结构推导</el-button>
          <el-button size="small" @click="toggleDrafts">从日志发现</el-button>
        </div>

        <!-- 派生指标候选：表达式由服务端给出（不接受前端拼的 SQL），采纳只进草稿 -->
        <div v-if="sugOpen" class="sug">
          <div class="sug-head">
            <b>从列结构推导</b>
            <span class="pane-sub">分子是「已完成」的量、分母是「应当完成」的量，同表同单位才配对</span>
          </div>
          <div v-if="sugLoading" class="pane-sub">正在从列结构推导…</div>
          <div v-else-if="!sugList.length" class="pane-sub">
            没有可推导的比率指标了 —— 要么都已经建过，要么这库里没有同单位、可相除的列对。
          </div>
          <template v-else>
            <label v-for="s in sugList" :key="s.code" class="sug-row">
              <el-checkbox v-model="sugPick[s.code]" />
              <span class="sug-name">{{ s.bizName }}</span>
              <el-tag v-if="!s.recognized" type="warning" size="small" effect="plain" title="这个组合没见过，业务名与口径需你确认">待</el-tag>
              <code class="sug-code">{{ s.code }}</code>
              <span class="sug-why">{{ s.rationale }}</span>
            </label>
            <div class="sug-foot">
              <el-button size="small" type="primary" :disabled="!sugCount" @click="adoptSuggestions">
                加入草稿（{{ sugCount }}）
              </el-button>
              <span class="pane-sub">加入后仍是「待确认」，口径也是空的 —— 表达式对了不等于口径对了</span>
            </div>
          </template>
        </div>

        <!-- 日志里反复手写的聚合：表达式由服务端聚类给出（只出聚合项、不出 SQL 原文） -->
        <div v-if="draftOpen" class="sug">
          <div class="sug-head">
            <b>从问答日志发现</b>
            <span class="pane-sub">近 30 天通道 B 反复手写同一段聚合（≥3 次）：说明它该是一个指标</span>
            <span class="pane-spacer" />
            <el-button link size="small" @click="draftOpen = false">收起</el-button>
          </div>
          <div v-if="draftLoading" class="pane-sub">正在从日志里聚类…</div>
          <div v-else-if="!draftList.length" class="pane-sub">
            最近 30 天没有反复出现的聚合 —— 要么这条通道答得少，要么问题确实都是一次性的。
          </div>
          <template v-else>
            <label v-for="d in draftList" :key="d.code" class="sug-row">
              <el-checkbox v-model="draftPick[d.code]" />
              <span class="sug-name">{{ d.bizName }}</span>
              <el-tag size="small" effect="plain">{{ d.hits }} 次</el-tag>
              <code class="sug-code">{{ d.expr }}</code>
              <span class="sug-why">
                {{ (d.samples || []).join('；') }}
                <template v-if="d.note"> · {{ d.note }}</template>
              </span>
            </label>
            <div class="sug-foot">
              <el-button size="small" type="primary" :disabled="!draftCount" :loading="draftAdopting"
                         @click="adoptDrafts">
                采纳入库（{{ draftCount }}）
              </el-button>
              <span class="pane-sub">
                直接写库、状态是「待确认」，口径留空 —— 日志只能说明这句话被反复问，不能说明该怎么算
              </span>
            </div>
          </template>
        </div>

        <!-- 点整行即选中：只让业务名那一个词可点，十次有八次点在空白处 -->
        <MetaTable
          dense
          :rows="rows"
          :height="'100%'"
          :row-class-name="metricRowClass"
          :empty-text="filtered ? '这个条件下没有指标' : '还没有指标'"
          @row-click="row => pick(row.i)"
        >
          <el-table-column label="业务名" min-width="150">
            <template #default="{ row }">
              <span class="link" @click.stop="pick(row.i)">{{ row.m.bizName || '（未命名）' }}</span>
              <el-tag v-if="row.m.reviewed === false" size="small" effect="plain" title="口径尚未确认">待</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="code" min-width="150">
            <template #default="{ row }"><code>{{ row.m.code }}</code></template>
          </el-table-column>
          <!-- 只在"全部/筛选"视图下出现：选中某个主表时，这一列每行都一样，纯占宽度 -->
          <el-table-column v-if="!group" label="主表" min-width="150">
            <template #default="{ row }">
              <code>{{ mainTableOf(row.m) }}</code>
              <span v-if="bizOf(mainTableOf(row.m))" class="cell-biz">{{ bizOf(mainTableOf(row.m)) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="口径" width="70">
            <template #default="{ row }">
              <!-- 填了但还在筛选列表里 = 只有草稿里有，没提交 —— 不标出来会被当成"还没填" -->
              <el-tag v-if="isPending(row.m)" type="warning" size="small" effect="plain" title="已填写，但只在草稿里，尚未提交">
                待提交
              </el-tag>
              <el-tag v-else-if="(row.m.baseFilter || '').trim()" size="small" effect="plain">已填</el-tag>
              <el-tag v-else type="warning" size="small" effect="plain" title="空口径 = 全表都算">缺</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="质疑" width="56">
            <template #default="{ row }">
              <el-tag v-if="fbCaliber(row.m.code)" type="danger" size="small" effect="plain">{{ fbCaliber(row.m.code) }}</el-tag>
              <span v-else class="pane-sub">—</span>
            </template>
          </el-table-column>
          <el-table-column label="单位" width="62">
            <template #default="{ row }">{{ row.m.unit || '' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="70" align="center" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click.stop="pick(row.i)">编辑</el-button>
            </template>
          </el-table-column>
        </MetaTable>
        <el-button size="small" class="mt6" @click="addMetric" v-hasPermi="['nl2sql:meta:edit']">
          + 新增指标
        </el-button>
      </template>

      <!-- 右栏：三段式表单 ---------------- -->
      <template #side>
        <template v-if="current">
          <div class="pane-head">
            指标 · <code>{{ current.code }}</code>
            <el-tag v-if="current.reviewed === false" type="warning" size="small" effect="plain">待确认</el-tag>
          </div>

          <div v-if="current.reviewed === false" class="note warn">
            口径与业务名由结构推导或规则生成，尚未人工确认
            <div class="note-act">
              <el-button size="small" type="warning" plain :loading="confirming" @click="confirmMetric">
                内容无误，确认
              </el-button>
            </div>
          </div>

          <div class="sec">人填</div>
          <el-form label-position="top" size="small">
            <el-form-item label="业务名">
              <el-input v-model="current.bizName" @input="touch" />
            </el-form-item>
            <el-form-item label="口径 baseFilter（可空）">
              <div class="filter-field">
                <el-input
                  v-model="current.baseFilter"
                  type="textarea"
                  :rows="3"
                  placeholder="sd_sales_order.order_status NOT IN ('6')"
                  @input="touch"
                />
                <!-- 手写要记住物理表名与列名，拼错只有提交时才报；这里让人从元数据里挑 -->
                <div class="filter-entry">
                  <el-button size="small" @click="builderOpen = true">按表与列构造</el-button>
                </div>
              </div>
            </el-form-item>
          </el-form>

          <!-- 口径建议：把「写一段 SQL」变成「勾几个选项」 -->
          <div v-if="adviceLoading" class="pane-sub">正在生成口径建议…</div>
          <div v-else-if="adviceError" class="pane-sub">建议加载失败：{{ adviceError }}</div>
          <div v-else-if="advice && !adviceRows.length" class="note">
            {{ (advice.notes || [])[0] || '主表没有可排除的状态字段。' }}
          </div>
          <div v-else-if="advice && adviceRows.length" class="adv">
            <div class="adv-title">口径建议 <span class="pane-sub">勾选后点「套用到口径框」，仍需提交</span></div>
            <div v-for="c in adviceRows" :key="c.column" class="adv-row">
              <div class="adv-head">
                <code>{{ c.column }}</code>
                <span class="pane-sub">{{ c.bizName || '' }}</span>
              </div>
              <div class="adv-opts">
                <el-checkbox
                  v-for="(label, k) in c.values"
                  :key="k"
                  :model-value="isChecked(c, k)"
                  :title="isStrong(c, k) ? '建议排除' : (isWeak(c, k) ? '需你判断' : '')"
                  @change="v => setChecked(c, k, v)"
                >
                  <span :class="isStrong(c, k) ? 'opt-strong' : (isWeak(c, k) ? 'opt-weak' : '')">
                    {{ k }}={{ label }}
                  </span>
                </el-checkbox>
              </div>
              <div class="adv-why">{{ c.why }}</div>
            </div>
            <div class="adv-foot">
              <el-button size="small" @click="applyAdvice">套用到口径框</el-button>
              <el-button size="small" @click="clearFilter">清空口径</el-button>
            </div>
            <div v-for="(n, i) in (advice.notes || [])" :key="i" class="adv-note">{{ n }}</div>
          </div>

          <div v-if="feedbackOf(current.code)" class="fb">
            用户反馈：{{ feedbackOf(current.code).caliber }} 次「口径不对」 ·
            {{ feedbackOf(current.code).wrongAnswer }} 次「答错了」 ·
            {{ feedbackOf(current.code).good }} 次「有用」
            <div v-for="(s, i) in (feedbackOf(current.code).samples || [])" :key="i" class="pane-sub">· {{ s.question }}</div>
          </div>

          <el-form label-position="top" size="small">
            <el-form-item label="口径说明（进 prompt，写边界与坑点）">
              <el-input v-model="current.description" type="textarea" :rows="2" @input="touch" />
            </el-form-item>
            <el-form-item label="人话口径（显示给用户，可空）">
              <el-input
                v-model="current.caliberDesc"
                type="textarea"
                :rows="2"
                placeholder="不含退款、不含运费，按支付时间归属"
                @input="touch"
              />
            </el-form-item>
            <el-form-item label="单位">
              <el-input v-model="current.unit" placeholder="元 / 个 / %" @input="touch" />
            </el-form-item>
          </el-form>

          <div v-if="!hasFilter" class="adv-note">
            这一条没有口径，意味着<b>整表所有行都算进来</b>。如果主表有取消/作废/删除标记，
            答案就是偏的，而 SQL 完全合法。
          </div>

          <div class="fold" @click="openMachine = !openMachine">
            {{ openMachine ? '▾' : '▸' }} 机器生成，通常不用动
            <span class="pane-sub">改错不会报错的字段</span>
          </div>
          <div v-show="openMachine">
            <el-form label-position="top" size="small">
              <el-form-item label="表达式（原样进 SELECT）">
                <el-input v-model="current.expr" type="textarea" :rows="3" @input="touch" />
              </el-form-item>
              <el-form-item label="requires（逗号分隔，决定 FROM 起点）">
                <el-input :model-value="joinList(current.requires)" @update:model-value="v => setList(current, 'requires', v)" />
              </el-form-item>
              <el-form-item label="默认时间列">
                <el-input v-model="current.defaultTimeCol" placeholder="t_order.created_at" @input="touch" />
              </el-form-item>
            </el-form>
            <div class="note">
              表达式里的 <code>表.列</code> 必须都已登记，且所在表要出现在 requires 里；
              出现子查询或写操作会在提交时被拦下。
            </div>
          </div>

          <div class="fold" @click="openMeta = !openMeta">{{ openMeta ? '▾' : '▸' }} 元信息</div>
          <div v-show="openMeta">
            <el-form label-position="top" size="small">
              <el-form-item label="别名（逗号分隔）">
                <el-input :model-value="joinList(current.aliases)" @update:model-value="v => setList(current, 'aliases', v)" />
              </el-form-item>
              <el-form-item label="同义词冲突优先级（越大越优先）">
                <el-input-number
                  :model-value="current.priority == null ? 0 : current.priority"
                  :min="0"
                  :max="99"
                  controls-position="right"
                  @update:model-value="v => setNum(current, 'priority', v)"
                />
              </el-form-item>
            </el-form>
          </div>

          <el-button size="small" type="danger" plain class="mt10" @click="delMetric">删除指标</el-button>
          <div class="note">「人话口径」会显示在答案下方给用户看，<b>不要写 SQL 或表名</b>。</div>

          <!-- 弹出层挂在 body 上，放在这层只为拿到 current；current 变 null 时随之销毁 -->
          <FilterBuilder
            v-model:visible="builderOpen"
            :model-value="current.baseFilter"
            :tables="snap.tables || []"
            :main-table="(current.requires && current.requires[0]) || ''"
            :title="'构造口径 · ' + (current.bizName || current.code)"
            @update:model-value="applyBuilder"
          />
        </template>
        <div v-else class="pane-empty">选一个指标</div>
      </template>
    </Workbench>

    <el-empty v-else-if="!loading" description="还没有数据集">
      <span class="note">先到「数据集」建一个，再回来维护指标。</span>
    </el-empty>

    <!-- 新增走弹窗、编辑留右栏（后续迭代）：新增只写进草稿，不落库 -->
    <el-dialog title="添加指标" v-model="addDlg" width="600px" append-to-body :close-on-click-modal="false">
      <el-form ref="mRef" :model="newMetric" :rules="metricRules" label-width="100px">
        <el-form-item label="指标 code" prop="code">
          <el-input v-model="newMetric.code" placeholder="net_sales_amount" />
        </el-form-item>
        <el-form-item label="业务名" prop="bizName">
          <el-input v-model="newMetric.bizName" placeholder="净销售额" />
        </el-form-item>
        <el-form-item label="表达式" prop="expr">
          <el-input v-model="newMetric.expr" placeholder="sum(t_order.net_amount)" />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="newMetric.unit" placeholder="元 / 单 / %" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitMetric">确 定</el-button>
          <el-button @click="addDlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, getCurrentInstance, nextTick, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import admin, { dsPath } from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import { splitList, joinList, changeSet } from '@/utils/metaCore'
import Workbench from '../components/Workbench.vue'
import MetaTable from '../components/MetaTable.vue'
import FilterBuilder from '../components/FilterBuilder.vue'
import { useMetaDraft } from '../composables/useMetaDraft'

const { proxy } = getCurrentInstance()
/** 新增指标的弹窗。 */
const addDlg = ref(false)
const newMetric = ref({ code: '', bizName: '', expr: '', unit: '' })
const metricRules = {
  code: [{ required: true, message: '指标 code 不能为空', trigger: 'blur' }],
  bizName: [{ required: true, message: '业务名不能为空', trigger: 'blur' }],
  expr: [{ required: true, message: '表达式不能为空', trigger: 'blur' }]
}

const route = useRoute()
const router = useRouter()
const meta = useMetaStore()

const datasets = ref([])
const ds = ref(route.query.ds || '')
const filterKey = computed(() => {
  const f = route.query.filter
  return f === 'metricNoFilter' || f === 'feedbackCaliber' ? f : ''
})
const filtered = computed(() => !!filterKey.value)
const filterLabel = computed(() => {
  if (filterKey.value === 'metricNoFilter') return '指标缺口径'
  if (filterKey.value === 'feedbackCaliber') return '口径被质疑'
  // 与左栏、与「关系」页的中栏标题同一个称呼：物理表名，业务名在左栏是那行小字
  return group.value || '指标'
})

const { draft: draftRef, loading, error, snap, ver, summary } = useMetaDraft(ds)

const group = ref('')
const search = ref('')
const selMetric = ref(0)
const confirming = ref(false)
const openMachine = ref(false)
const openMeta = ref(false)
const builderOpen = ref(false)
const feedback = ref({})
const advice = ref(null)
const adviceLoading = ref(false)
const adviceError = ref('')
const adviceCache = {}

const sugOpen = ref(false)
const sugLoading = ref(false)
const sugList = ref([])
const sugPick = reactive({})
const sugCount = computed(() => Object.values(sugPick).filter(Boolean).length)

const draftOpen = ref(false)
const draftLoading = ref(false)
const draftAdopting = ref(false)
const draftList = ref([])
const draftPick = reactive({})
const draftCount = computed(() => Object.values(draftPick).filter(Boolean).length)

const metrics = computed(() => (ver.value, snap.value.metrics || []))

/** 物理表名 → 业务名。 */
const tableBiz = computed(() => {
  const m = new Map()
  for (const t of (snap.value.tables || [])) {
    if (t && t.name) m.set(t.name, t.bizName || '')
  }
  return m
})

/** 只取业务名，取不到给空串 —— 这一行小字不能退回物理名，否则上下两行显示同一个词 */
const bizOf = name => tableBiz.value.get(name) || ''

/** 指标的"主表"就是 requires 的第一个元素；空的时候与左栏分组同样叫「(无主表)」 */
const mainTableOf = m => (m.requires && m.requires[0]) || '(无主表)'

/** 悬停给条数与业务名：左栏已经排了物理名 + 小字，这里只补一眼看不全的部分 */
const tableHint = g => `${g.table}${bizOf(g.table) ? `（${bizOf(g.table)}）` : ''} · ${g.count} 个指标`

const groups = computed(() => {
  const m = new Map()
  for (const x of metrics.value) {
    const t = mainTableOf(x)
    m.set(t, (m.get(t) || 0) + 1)
  }
  return [...m.entries()].map(([table, count]) => ({ table, count })).sort((a, b) => b.count - a.count)
})

/** 被质疑的权重：口径质疑比"答错了"更值得先看 —— 后者可能只是问法没懂， 前者意味着 SQL 跑通了但算错了行，自查发现不了。 */
const fbScore = m => {
  const f = feedback.value[m.code]
  return f ? f.caliber * 10 + f.wrongAnswer : 0
}

/* 改动高亮 */

/** 改动索引（metric:code）。 */
const changed = computed(() => changeSet(summary.value))

/** 口径被改过、且现在不为空、但还没提交的指标。 */
const pendingFilter = computed(() => {
  const out = new Set()
  for (const c of summary.value.changes || []) {
    if (c.kind !== 'metric' || c.action === 'remove') continue
    if (c.action === 'add' || (c.fields || []).some(f => f.name === 'baseFilter')) out.add(c.key)
  }
  return out
})

const isPending = m => !!(m.baseFilter || '').trim() && pendingFilter.value.has(m.code)

const rows = computed(() => {
  const kw = (search.value || '').trim().toLowerCase()
  return metrics.value
    .map((m, i) => ({ m, i }))
    /** 「指标缺口径」是待办清单，填完就该离开。 */
    .filter(x => filterKey.value !== 'metricNoFilter'
      || !(x.m.baseFilter || '').trim()
      || pendingFilter.value.has(x.m.code))
    .filter(x => filterKey.value !== 'feedbackCaliber' || (feedback.value[x.m.code]?.caliber || 0) > 0)
    .filter(x => !group.value || mainTableOf(x.m) === group.value)
    .filter(x => !kw || (x.m.code || '').toLowerCase().includes(kw)
      || (x.m.bizName || '').toLowerCase().includes(kw))
    .sort((a, b) => fbScore(b.m) - fbScore(a.m))
})

const current = computed(() => metrics.value[selMetric.value] || null)
const hasFilter = computed(() => !!((current.value?.baseFilter || '').trim()))

/* 改动高亮 */

const metricRowClass = ({ row }) => {
  const cls = []
  if (changed.value.has('metric:' + row.m.code)) cls.push('row-chg')
  // 列表原来没有任何"当前在看哪一条"的提示 —— 右栏换了对象，中栏看不出来
  if (row.i === selMetric.value) cls.push('row-on')
  return cls.join(' ')
}

/** 左栏按主表分组：这组里只要有一个指标改过就标一个点，否则"改了哪条"要找遍整张表 */
const groupChanged = table => metrics.value.some(m =>
  mainTableOf(m) === table && changed.value.has('metric:' + m.code))

const anyChanged = computed(() => metrics.value.some(m => changed.value.has('metric:' + m.code)))
const feedbackOf = code => feedback.value[code] || null
const fbCaliber = code => (feedback.value[code]?.caliber || 0)

const adviceRows = computed(() => {
  const a = advice.value
  if (!a) return []
  return (a.candidates || []).filter(c => (c.strong || []).length || (c.weak || []).length)
})

/* 装载 */

async function boot() {
  // 直接读 store 而不是依赖 ensureDatasets 的返回值： 两者本应相同。
  await meta.ensureDatasets(true).catch(e => {
    console.error('[metrics] 数据集清单刷新失败:', e && (e.message || e))
  })
  datasets.value = meta.datasets || []
  if (!ds.value && datasets.value.length) switchDs(datasets.value[0].code)
  // 待办页的「去处理」跳过来时带 filter=metricGap：直接把草稿面板展开
  if (route.query.filter === 'metricGap' && ds.value) toggleDrafts()
}

function switchDs(code) {
  if (!code) return
  ds.value = code
  router.replace({ path: route.path, query: { ...route.query, ds: code } })
}

/** 反馈单独拉：读不到不该挡住编辑（它只是"有人点过口径不对"的提示） */
async function loadFeedback() {
  feedback.value = {}
  if (!ds.value) return
  try {
    const list = await admin.get(`${dsPath(ds.value)}/meta/metric-feedback`)
    const map = {}
    for (const f of list) map[f.metric] = f
    feedback.value = map
  } catch (e) {
    // 忽略
  }
}

function ensureSel() {
  const all = metrics.value
  if (!all.length) {
    selMetric.value = 0
    return
  }
  if (filtered.value) {
    const visible = rows.value
    if (!visible.some(x => x.i === selMetric.value)) {
      selMetric.value = visible.length ? visible[0].i : 0
    }
    return
  }
  if (selMetric.value >= all.length) selMetric.value = all.length - 1
}

function afterChange() {
  ensureSel()
  loadAdvice()
}

watch(metrics, ensureSel, { immediate: true })
watch([rows, () => filterKey.value], () => {
  // 带筛选进来时，选中项必须是筛选结果里的第一条。
  if (filtered.value) {
    const visible = rows.value
    if (visible.length && !visible.some(x => x.i === selMetric.value)) selMetric.value = visible[0].i
  }
})
watch(ds, () => {
  selMetric.value = 0
  group.value = ''
  search.value = ''
  adviceCache && Object.keys(adviceCache).forEach(k => delete adviceCache[k])
  loadFeedback()
}, { immediate: true })

watch(current, () => {
  advice.value = null
  adviceError.value = ''
  loadAdvice()
}, { immediate: true })

/* 编辑 */

function touch() {
  if (draftRef.value) draftRef.value.touch()
}

function setList(obj, key, text) {
  obj[key] = splitList(text)
  touch()
}

function setNum(obj, key, v) {
  obj[key] = Number(v) || 0
  touch()
}

function pick(i) {
  selMetric.value = i
}

/** 单条「内容无误，确认」。 */
async function confirmMetric() {
  const m = current.value
  if (!m) return
  const code = m.code
  confirming.value = true
  let updated = 0
  try {
    const r = await admin.post(`${dsPath(ds.value)}/meta/metrics/confirm`, { keys: [code] })
    updated = (r && r.updated) || 0
  } catch (e) {
    ElMessage.error(e.message)
    return
  } finally {
    confirming.value = false
  }
  if (!updated) {
    // 草稿里新加、还没提交过的指标在服务端不存在
    ElMessage.warning('这一条还没保存到服务端，先点底部「提交」')
    return
  }
  if (changed.value.has('metric:' + code)) {
    // 有未提交改动时不 reload（会连草稿一起丢）。
    m.reviewed = true
    ElMessage.success('已确认；口径改动还在草稿里，记得提交')
  } else {
    ElMessage.success('已确认')
    await draftRef.value.reload()
    ensureSel()
  }
}

async function addMetric() {
  newMetric.value = { code: '', bizName: '', expr: '', unit: '' }
  addDlg.value = true
  await nextTick()
  proxy.resetForm('mRef')
}

function submitMetric() {
  proxy.$refs['mRef'].validate((valid) => {
    if (!valid) return
    const code = newMetric.value.code.trim()
    if (metrics.value.some((m) => m.code === code)) {
      return proxy.$modal.msgError('code 已存在：' + code)
    }
    snap.value.metrics.push({
      code,
      bizName: newMetric.value.bizName.trim(),
      aliases: [],
      expr: newMetric.value.expr.trim(),
      requires: [],
      baseFilter: '',
      unit: newMetric.value.unit.trim(),
      description: '',
      defaultTimeCol: '',
      caliberDesc: '',
      priority: 0,
      reviewed: false
    })
    selMetric.value = snap.value.metrics.length - 1
    group.value = ''
    search.value = ''
    touch()
    addDlg.value = false
  })
}

async function delMetric() {
  const m = current.value
  try {
    await ElMessageBox.confirm(`删除指标 ${m.code}？`, '确认', { type: 'warning' })
  } catch (e) {
    return
  }
  snap.value.metrics.splice(selMetric.value, 1)
  selMetric.value = Math.max(0, selMetric.value - 1)
  touch()
}

/* 口径建议 */

async function loadAdvice() {
  const m = current.value
  if (!m) return
  const code = m.code
  adviceLoading.value = true
  adviceError.value = ''
  try {
    let adv = adviceCache[code]
    if (!adv) {
      adv = await admin.get(`${dsPath(ds.value)}/meta/metrics/${encodeURIComponent(code)}/filter-suggestions`)
      adviceCache[code] = adv
    }
    // 异步回来时用户可能已经切到别的指标了
    if (!current.value || current.value.code !== code) return
    advice.value = adv
  } catch (e) {
    adviceError.value = e.message
  } finally {
    adviceLoading.value = false
  }
}

const isStrong = (c, k) => (c.strong || []).includes(k)
const isWeak = (c, k) => (c.weak || []).includes(k)

/** 勾选态： 强建议默认勾上，弱建议默认不勾 —— 有争议的判断不能替人做 （「已关闭」在销售单=执行完毕该算、采购单=协商终止不该算，同一个词两种含义）。 */
const checkedMap = reactive({})
function isChecked(c, k) {
  const key = c.column + '=' + k
  if (key in checkedMap) return checkedMap[key]
  return isStrong(c, k) || inCurrentFilter(c.column, k)
}
function setChecked(c, k, v) {
  checkedMap[c.column + '=' + k] = !!v
}

/** 现有口径里已经写了这个值吗 —— 重开表单时不该把已有的勾选丢掉。 */
function inCurrentFilter(col, val) {
  const f = current.value?.baseFilter || ''
  return f.includes(`'${val}'`) && f.includes(col)
}

/** 按勾选生成口径 SQL。 */
function applyAdvice() {
  const m = current.value
  const table = (m.requires && m.requires[0]) || advice.value?.mainTable || ''
  const parts = []
  for (const c of advice.value.candidates || []) {
    const picked = Object.keys(c.values || {}).filter(k => isChecked(c, k))
    if (!picked.length) continue
    const col = table ? table + '.' + c.column : c.column
    if (/^(del_flag|is_deleted|dr|deleted)$/i.test(c.column)) {
      parts.push(`${col} = '${picked[0]}'`)
    } else {
      parts.push(`${col} NOT IN (${picked.map(v => `'${v}'`).join(', ')})`)
    }
  }
  m.baseFilter = parts.join('\n  AND ')
  touch()
  ElMessage.success(m.baseFilter ? '已填入口径框，记得提交' : '没有勾选任何值，口径已清空')
}

function clearFilter() {
  current.value.baseFilter = ''
  touch()
}

/** 构造器点「应用」：只写进草稿，与手写共用同一条提交路径。 */
function applyBuilder(v) {
  if (!current.value) return
  current.value.baseFilter = v || ''
  touch()
  ElMessage.success(v ? '已填入口径框，记得提交' : '口径已清空')
}

/** 清除「去处理」带来的筛选（与上面清空口径是两件事，别合并） */
function clearFilterQuery() {
  const q = { ...route.query }
  delete q.filter
  router.replace({ path: route.path, query: q })
}

/* 派生指标候选 */

async function toggleSuggest() {
  sugOpen.value = !sugOpen.value
  if (!sugOpen.value || sugList.value.length) return
  sugLoading.value = true
  try {
    sugList.value = await admin.get(`${dsPath(ds.value)}/meta/metric-suggestions`)
    sugList.value.forEach(s => { sugPick[s.code] = !!s.recognized })
  } catch (e) {
    ElMessage.error('推导失败：' + e.message)
    sugList.value = []
  } finally {
    sugLoading.value = false
  }
}

/** 采纳进草稿，不是直接落库 —— "采纳不能撤销"是个真实的坑： 误点一次就得逐个删回去。 */
async function loadDrafts() {
  draftLoading.value = true
  try {
    draftList.value = await admin.get(`${dsPath(ds.value)}/meta/metric-drafts`)
  } catch (e) {
    ElMessage.error('读取指标草稿失败：' + e.message)
    draftList.value = []
  } finally {
    draftLoading.value = false
  }
}

function toggleDrafts() {
  draftOpen.value = !draftOpen.value
  if (draftOpen.value) loadDrafts()
}

/** 采纳日志草稿：调服务端接口（表达式由服务端重新聚类，不接受前端拼）， 成功后只把这批指标补进本地快照，不 reload —— reload 会丢掉页面上还没提交的其他改动。 */
function adoptDrafts() {
  const picked = draftList.value.filter(d => draftPick[d.code])
  if (!picked.length) return
  draftAdopting.value = true
  admin
    .post(`${dsPath(ds.value)}/meta/metric-drafts/adopt`, { codes: picked.map(d => d.code) })
    .then(r => {
      const exist = new Set(snap.value.metrics.map(m => m.code))
      for (const d of picked) {
        if (exist.has(d.code)) continue
        snap.value.metrics.push({
          code: d.code, bizName: d.bizName, aliases: [], expr: d.expr,
          requires: d.requires || [], baseFilter: '', unit: '', description: '',
          defaultTimeCol: '', caliberDesc: '', priority: 0, reviewed: false
        })
      }
      draftOpen.value = false
      ElMessage.success(`已写入 ${r.added == null ? picked.length : r.added} 个指标（待确认）`)
    })
    .catch(e => ElMessage.error(e.message))
    .finally(() => { draftAdopting.value = false })
}

function adoptSuggestions() {
  const codes = sugList.value.filter(s => sugPick[s.code]).map(s => s.code)
  const exist = new Set(metrics.value.map(m => m.code))
  let added = 0
  for (const s of sugList.value) {
    if (!codes.includes(s.code) || exist.has(s.code)) continue
    snap.value.metrics.push({
      code: s.code, bizName: s.bizName, aliases: [], expr: s.expr,
      requires: s.requires || [], baseFilter: '', unit: s.unit || '',
      description: s.description || '', defaultTimeCol: '',
      caliberDesc: s.caliberDesc || '', priority: 0, reviewed: false
    })
    added++
  }
  sugOpen.value = false
  group.value = ''
  search.value = ''
  touch()
  ElMessage.success(`已加入 ${added} 个指标到草稿，底部提交后写入`)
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
/* 口径输入框 + 构造入口。包一层是因为 el-form-item 的 content 是 flex，
   直接放两个子元素会让按钮跑到输入框右边 */
.filter-field {
  width: 100%;
}
.filter-entry {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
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
/* 左栏一行放两组信息：物理表名在上、业务名在下（与「关系」页同一套排法）。
   挤在同一行会和右侧的条数打架，而物理名才是指标表达式里写的那个 */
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
/* 表格里的「主表」列：物理名 + 业务名小字，同一行内 */
.cell-biz {
  margin-left: 6px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
/* 有未提交改动的分组/表：名字后一个圆点（选中态也有底色，所以不能只靠底色区分） */
.row-item.chg .row-name::after,
.row-item.chg > span:first-child::after {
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
.row-sub {
  margin-left: auto;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.link {
  cursor: pointer;
  color: var(--el-color-primary);
}
.sec {
  margin: 12px 0 6px;
  font-size: 12px;
  font-weight: 600;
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
.fold {
  cursor: pointer;
  font-size: 12px;
  padding: 7px 0;
  border-top: 1px dashed var(--el-border-color-lighter);
  margin-top: 6px;
  user-select: none;
}
.adv {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 5px;
  padding: 8px;
  margin: 6px 0;
  background: var(--el-fill-color-lighter);
}
.adv-title {
  font-size: 12px;
  font-weight: 600;
  margin-bottom: 6px;
}
.adv-row {
  margin-bottom: 8px;
}
.adv-head {
  font-size: 12px;
  display: flex;
  gap: 6px;
  align-items: baseline;
}
.adv-opts {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 10px;
}
.adv-opts :deep(.el-checkbox) {
  margin-right: 0;
  height: 22px;
}
.opt-strong {
  color: var(--el-color-danger);
}
.opt-weak {
  color: var(--el-color-warning);
}
.adv-why,
.adv-note {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.adv-foot {
  display: flex;
  gap: 6px;
  margin-top: 4px;
}
.fb {
  font-size: 11.5px;
  line-height: 1.7;
  border-left: 3px solid var(--el-color-danger-light-5);
  padding: 4px 8px;
  margin: 6px 0;
  background: var(--el-color-danger-light-9);
}
.sug {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 5px;
  padding: 8px;
  margin-bottom: 8px;
  background: var(--el-fill-color-lighter);
}
.sug-head {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin-bottom: 6px;
  font-size: 12px;
}
.sug-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  padding: 3px 0;
}
.sug-name {
  min-width: 96px;
}
.sug-code {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.sug-why {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.sug-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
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
