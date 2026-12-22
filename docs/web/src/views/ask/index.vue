<template>
  <div class="app-container ask-page">
    <!-- 顶部：域选择 + 语义层规模。 -->
    <div class="ask-head">
      <div class="left">
        <span class="label">业务域</span>
        <el-select
          v-model="datasetCode"
          placeholder="选择业务域"
          size="default"
          style="width: 240px"
          :loading="datasetStore.list.length === 0"
          :disabled="busy"
          @change="onDatasetChange"
        >
          <el-option
            v-for="d in datasetStore.list"
            :key="d.code"
            :label="d.name || d.code"
            :value="d.code"
          >
            <span>{{ d.name || d.code }}</span>
            <span class="opt-code">{{ d.code }}</span>
          </el-option>
        </el-select>
      </div>
      <div class="right">
        <el-tag v-if="metaSummary" type="info" effect="plain" size="small">
          {{ metaSummary }}
        </el-tag>
      </div>
    </div>

    <!-- 没有任何可用域：新租户的第一次访问。 -->
    <el-empty v-if="datasetStore.isEmpty" description="当前租户还没有可用的数据集">
      <span class="empty-hint">
        请管理员先在「数据源 / 数据集」里登记一个业务库，或切换到已有数据集的租户（顶栏可切）。
      </span>
    </el-empty>

    <template v-else>
      <el-card shadow="never" class="ask-card">
        <!-- 输入区成组。 -->
        <div class="ask-input-wrap">
          <!-- 上限 500 而不是 200：澄清答完后这里会被回填成「原问句（补充：口径=答案）」 的完整一句，那句同时是写进 query_log 的文本；卡在 200 会显示成「260/200」 -->
          <el-input
            ref="questionRef"
            v-model="question"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="用一句话描述你要看什么，例如：2024年华东区的销售额是多少"
            @input="onInput"
            @keydown="onKeydown"
            @click="closeLexicon"
            @blur="closeLexicon"
            @compositionstart="onCompositionStart"
            @compositionend="onCompositionEnd"
          />
          <LexiconPopover
            v-if="lex.open"
            :items="lex.items"
            :active="lex.active"
            :x="lex.x"
            :y="lex.y"
            :ctx="lex.ctx"
            @pick="applyLexicon"
            @activate="onLexiconActivate"
          />
        </div>
        <div class="ask-actions">
          <el-button
            v-if="!streaming"
            type="primary"
            :loading="phase === 'previewing'"
            :disabled="!question.trim()"
            @click="submit"
          >
            {{ phase === 'previewing' ? '正在理解…' : '查询' }}
          </el-button>
          <!-- 流式进行中必须能停：长问句在服务端可能要跑十几秒， 而模型一旦开始想就停不下来（中断只能靠放弃这次连接） -->
          <el-button v-else @click="stop">停止</el-button>

          <span class="tip">Enter 直接查询；Ctrl+Enter 换行</span>

          <el-tag v-if="cache" type="success" effect="plain" size="small" class="badge">
            语义缓存命中 v{{ cache.modelVersion || '' }} · 已跳过模型调用
          </el-tag>
          <el-tag v-if="traceId" type="info" effect="plain" size="small" class="badge">
            trace {{ traceId }}
          </el-tag>
        </div>

        <!-- 推荐问句：按域从 example 表取，运营可在管理台维护 -->
        <div v-if="examples.length" class="chips">
          <span class="chips-label">试试：</span>
          <el-tag
            v-for="(q, i) in examples"
            :key="'ex' + i"
            class="chip"
            effect="plain"
            @click="fillAndAsk(q)"
          >{{ q }}</el-tag>
        </div>

        <!-- 本会话历史：靠 X-Session-Id 取，没带就返回空，绝不退化成"全库最近 N 条" -->
        <div v-if="historyList.length" class="chips">
          <span class="chips-label">刚才问过：</span>
          <el-tag
            v-for="h in historyList"
            :key="'h' + h.id"
            class="chip"
            :type="h.outcome === 'OK' ? 'success' : 'info'"
            effect="plain"
            @click="fillAndAsk(h.question)"
          >{{ h.question }}</el-tag>
        </div>
        <!-- 空也要有解释：不显示任何东西会被理解成"这个页面没有历史功能" -->
        <div v-else-if="historyHint" class="chips">
          <span class="chips-label">刚才问过：</span>
          <span class="sub">{{ historyHint }}</span>
        </div>
      </el-card>

      <!-- 六步进度：让"还在跑"有具体的形状，而不是一个转圈 -->
      <PipelineSteps
        v-if="showSteps"
        :stage="stage"
        :channel="channel"
        :finished="phase === 'done' || phase === 'error'"
        :failed="phase === 'error'"
      />

      <!-- 拒答：只给改问法，绝不给确认按钮 -->
      <BlockedCard
        v-if="phase === 'blocked' && preview"
        :preview="preview"
        @reword="reword"
        @pick="fillAndAsk"
      />

      <!-- 我的理解 / 澄清：确认后才执行；澄清卡上只收集答案，不执行 -->
      <ConfirmCard
        v-if="(phase === 'confirming' || phase === 'clarifying') && preview"
        :preview="preview"
        @confirm="confirm"
        @clarify="onClarify"
        @revise="onRevise"
        @freeform="onFreeform"
        @cancel="cancel"
      />

      <!-- 错误：stage 决定用户该做什么，所以标题按 stage 映射而不是只显示 message -->
      <el-alert
        v-if="error"
        class="block"
        type="error"
        :closable="false"
        show-icon
        :title="stageTitle(error)"
      >
        <div class="err-body">
          <div>{{ error.message }}</div>
          <div v-if="error.hint" class="err-hint">{{ error.hint }}</div>
          <div style="margin-top: 6px">
            <el-button link type="primary" @click="reword">改一下问法</el-button>
          </div>
        </div>
      </el-alert>

      <!-- 结果区：流式过程中就挂上（表格/图先出来，答案继续逐字长） -->
      <ResultCard
        v-if="hasOutput"
        :answer="answer"
        :result="result"
        :warnings="warnings"
        :query-log-id="queryLogId"
        :elapsed-ms="elapsedMs"
        :streaming="streaming"
        @drill="onDrill"
        @retry="reword"
      />

      <!-- 排障面板：debug 档才有内容（masked 下 trace 为空、不渲染） -->
      <TracePanel v-if="hasTrace" :trace="trace" />
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import useDatasetStore from '@/store/modules/dataset'
import useAskStream from '@/composables/useAskStream'
import useLexicon, { caretPoint, matchTerms } from '@/composables/useLexicon'
import { history, listExamples, meta } from '@/api/ask'
import PipelineSteps from './components/PipelineSteps.vue'
import BlockedCard from './components/BlockedCard.vue'
import ConfirmCard from './components/ConfirmCard.vue'
import ResultCard from './components/ResultCard.vue'
import TracePanel from './components/TracePanel.vue'
import LexiconPopover from './components/LexiconPopover.vue'

/** 问答页（SSE + 确认卡 + 图表 + 下钻）。 */
const datasetStore = useDatasetStore()

const question = ref('')
const examples = ref([])
const historyList = ref([])
/** 历史为空时给一句解释，别让这行静默消失 */
const historyHint = ref('')
const metaInfo = ref(null)

/** 「刚才问过」最多显示 5 条。 */
const HISTORY_SHOWN = 5

/* 输入联想 ---------------- 词表整包拉一次（最大域 278 条、约 3 KB），之后每次按键都在本地匹配（4.5 μs、零请求）。 */
const questionRef = ref(null)
const { terms: lexiconTerms, load: loadLexiconData, reset: resetLexiconData } = useLexicon()

const lex = reactive({ open: false, items: [], active: 0, x: 0, y: 0, ctx: '' })

/** IME 组词中：拼音字母也在输入框里，此时匹配出来的全是没有意义的片段 */
let composing = false

function textareaEl() {
  const c = questionRef.value
  if (!c) return null
  return c.textarea || (c.$el && c.$el.querySelector('textarea')) || null
}

function closeLexicon() {
  lex.open = false
  lex.items = []
  lex.active = 0
  lex.ctx = ''
}

function refreshLexicon() {
  const el = textareaEl()
  if (!el) return closeLexicon()
  const text = question.value || ''
  const caret = el.selectionStart
  // 一个字就弹基本全是噪声（词表只有几百条，不像电商有上百万语料兜底）
  if (text.length < 2 || caret < 2) return closeLexicon()
  const { ctx, hits } = matchTerms(lexiconTerms.value, text, caret, 6)
  if (!hits.length) return closeLexicon()
  const p = caretPoint(el, caret)
  lex.ctx = ctx
  lex.items = hits
  lex.active = 0
  lex.x = p.x
  lex.y = p.y
  lex.open = true
}

function onInput() {
  if (composing) return
  refreshLexicon()
}

function onCompositionStart() {
  composing = true
  closeLexicon()
}

function onCompositionEnd() {
  composing = false
  refreshLexicon()
}

function onLexiconActivate(i) {
  lex.active = i
}

function moveLexicon(step) {
  if (!lex.items.length) return
  const n = lex.items.length
  lex.active = (lex.active + step + n) % n
}

/** 只替换命中的那一段（ctx），用户已经写好的其余内容一个字都不动 */
function applyLexicon(i) {
  const item = lex.items[i]
  const el = textareaEl()
  if (!item || !el) return
  const text = question.value || ''
  const caret = el.selectionStart
  const start = caret - lex.ctx.length
  if (start < 0) return closeLexicon()
  question.value = text.slice(0, start) + item.w + text.slice(caret)
  const pos = start + item.w.length
  closeLexicon()
  // v-model 赋值后 textarea 光标会跳回末尾，必须复位，否则用户接着打字就错位
  nextTick(() => {
    el.focus()
    el.setSelectionRange(pos, pos)
  })
}

/** 键盘统一入口。 */
function onKeydown(e) {
  // 组词期间不拦任何键：打拼音时回车只是确认候选词
  if (e.isComposing) return
  const plain = !e.shiftKey && !e.ctrlKey && !e.altKey && !e.metaKey
  if (lex.open && lex.items.length) {
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      moveLexicon(1)
      return
    }
    if (e.key === 'ArrowUp') {
      e.preventDefault()
      moveLexicon(-1)
      return
    }
    if (e.key === 'Tab' || (e.key === 'Enter' && plain)) {
      e.preventDefault()
      applyLexicon(lex.active)
      return
    }
    if (e.key === 'Escape') {
      e.preventDefault()
      closeLexicon()
      return
    }
  }
  if (e.key === 'Enter' && plain) {
    e.preventDefault()
    submit()
  }
}

const {
  phase, preview, channel, answer, result, warnings, queryLogId, traceId, elapsedMs,
  stage, cache, trace, error, busy, streaming, hasOutput,
  start, confirm, submitClarify, reviseAssumptions, switchToFreeform, cancel, drill, stop, reset
} = useAskStream()

/** 有任一 stage 明细才显示。 */
const hasTrace = computed(() => {
  const t = trace.value
  return !!(t && (t.recall || t.ir.length || t.validate.length || t.sql.length || t.sqlHidden))
})

const datasetCode = computed({
  get: () => datasetStore.code,
  set: v => datasetStore.select(v)
})

/** stage → 标题。 */
const STAGE_CN = {
  READ_ONLY: '只读系统',
  UNSUPPORTED: '这个暂时答不了',
  VALIDATE: '没能理解问题',
  COMPILE: '这个问题拼不出查询',
  PLAN_EXPIRED: '确认已过期',
  INPUT: '输入有误',
  NETWORK: '网络异常',
  UNAUTHORIZED: '需要登录',
  DATASET_NOT_FOUND: '数据集不可用',
  NO_DATASET: '还没有可用的数据集'
}

const stageTitle = e => STAGE_CN[e && e.stage] || (e && e.stage) || '查询失败'

/** 语义层规模。 */
const metaSummary = computed(() => {
  const m = metaInfo.value
  if (!m) return ''
  const tables = Array.isArray(m.tables) ? m.tables.length : (m.tableCount || 0)
  const metrics = Array.isArray(m.metrics) ? m.metrics.length : (m.metricCount || 0)
  if (!tables && !metrics) return ''
  return tables + ' 表 / ' + metrics + ' 指标'
})

/** 进度条从"开始理解"就显示：preview 这一步在真实模型下也要几秒 */
const showSteps = computed(() => ['previewing', 'streaming', 'done', 'error'].includes(phase.value))

onMounted(async () => {
  // 浮层用 fixed 贴在光标下方：页面/输入框一滚动它就和光标脱开，直接关掉最省事 （capture 是为了把 textarea 内部的滚动也收进来）
  window.addEventListener('scroll', closeLexicon, true)
  window.addEventListener('resize', closeLexicon)
  try {
    await datasetStore.load()
  } catch (e) {
    // 目录都拿不到：交给页面顶部的空态提示，不把原始错误糊到用户脸上
    return
  }
  if (!datasetStore.code) return
  await Promise.all([loadExamples(), loadHistory(), loadMeta(), loadLexicon()])
})

onBeforeUnmount(() => {
  // 离开页面必须断流：否则服务端继续跑完并把答案写进日志， 而用户已经看不到了 —— 事后"这条为什么显示成功"永远解释不清
  stop()
  closeLexicon()
  window.removeEventListener('scroll', closeLexicon, true)
  window.removeEventListener('resize', closeLexicon)
})

async function loadExamples() {
  try {
    // 必须带当前数据集：后端 /api/admin/examples 的 dataset 是必填参数， 不传是 400。
    const rows = await listExamples(datasetStore.code)
    examples.value = (rows || [])
      .map((r) => (typeof r === 'string' ? r : r && r.question))
      .filter((q) => !!q)
  } catch (e) {
    // 推荐问句拉不到不影响提问，静默降级（旧页面也是这个策略）
    examples.value = []
  }
}

async function loadHistory() {
  try {
    const rows = await history(12, datasetStore.code)
    // 同一个问句问过两次只留一条，否则历史区会被重复项占满。
    const seen = new Set()
    historyList.value = rows.filter(r => {
      if (seen.has(r.question)) return false
      seen.add(r.question)
      return true
    }).slice(0, HISTORY_SHOWN)
    historyHint.value = historyList.value.length
      ? ''
      : '本会话还没有提问记录（只显示当前标签页问过的问题）'
  } catch (e) {
    historyList.value = []
    historyHint.value = '会话历史暂时读不到，不影响提问'
  }
}

async function loadMeta() {
  try {
    metaInfo.value = await meta(datasetStore.code)
  } catch (e) {
    metaInfo.value = null
  }
}

/** 切域之后必须重拉推荐与历史：它们都按 dataset 取，不重拉就是上一个域的内容 */
async function loadLexicon() {
  await loadLexiconData(datasetStore.code)
}

async function onDatasetChange() {
  stop()
  reset()
  historyList.value = []
  examples.value = []
  closeLexicon()
  resetLexiconData()
  await Promise.all([loadExamples(), loadHistory(), loadMeta(), loadLexicon()])
}

function submit() {
  const q = question.value.trim()
  if (!q || busy.value) return
  start(q)
}

function fillAndAsk(q) {
  question.value = q
  submit()
}

/** 答完一轮澄清：除了继续走状态机，还要把服务端拼好的整句回填到输入框。 */
async function onClarify(answers) {
  await submitClarify(answers)
  const q = preview.value && preview.value.question
  if (q) question.value = q
}

/** 改完模型的假设：服务端按新口径重写一条 SQL，回到一张新的确认卡。 */
async function onRevise(edits) {
  await reviseAssumptions(edits)
  const q = preview.value && preview.value.question
  if (q) question.value = q
}

/** 用户点「改用模型直接写 SQL」：强制走 B，回到一张新的 B 通道确认卡 */
async function onFreeform() {
  await switchToFreeform()
  const q = preview.value && preview.value.question
  if (q) question.value = q
}

function reword() {
  cancel()
  // 聚焦并全选：改问法的时候人是想"在原来那句上动刀"，不是重新打一遍
  const el = document.querySelector('.ask-card textarea')
  if (el) {
    el.focus()
    el.select()
  }
}

async function onDrill({ column, value }) {
  await drill(column, value)
  // 下钻走完（确认卡出现或开始流式）之后刷历史， 与主流程保持一致：刚问的这一层也应该出现在"刚才问过"里
  if (phase.value === 'done') loadHistory()
}
</script>

<style scoped>
.ask-page {
  max-width: 1080px;
}

/* 输入区容器。浮层不在这里（Teleport 到 body + fixed），
   所以这里的 position 不是给浮层用的，别照着旧注释把浮层塞回来 */
.ask-input-wrap {
  position: relative;
}

.ask-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.ask-head .label {
  margin-right: 8px;
  font-size: 13px;
  color: #606266;
}

.opt-code {
  float: right;
  margin-left: 12px;
  color: #a8abb2;
  font-size: 12px;
}

.ask-card :deep(.el-card__body) {
  padding: 16px;
}

.ask-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
  flex-wrap: wrap;
}

.ask-actions .tip {
  font-size: 12px;
  color: #a8abb2;
}

.badge {
  font-variant-numeric: tabular-nums;
}

.chips {
  margin-top: 12px;
  line-height: 2;
}

.chips-label {
  font-size: 12px;
  color: #909399;
  margin-right: 6px;
}

.chip {
  margin: 0 8px 6px 0;
  cursor: pointer;
}

.block {
  margin-top: 14px;
}

.err-body {
  font-size: 13px;
  line-height: 1.7;
}

.err-hint {
  color: #909399;
}

.empty-hint {
  font-size: 13px;
  color: #909399;
  line-height: 1.8;
}
</style>
