import { computed, ref } from 'vue'
import { clarify as clarifyApi, drill as drillApi, preview as previewApi } from '@/api/ask'
import { streamConfirmed } from '@/utils/sse'
import { isUnauthorized, redirectToLogin } from '@/utils/relogin'

/** 把服务端下发的二维 rows 转成对象数组。 */
function normalizeRows(columns, rows) {
  if (!Array.isArray(rows) || !rows.length) return []
  // 已经是对象（后端将来若改回 Map，或本地 mock）就原样返回，避免二次转换
  if (rows[0] && !Array.isArray(rows[0])) return rows
  const cols = Array.isArray(columns) ? columns : []
  return rows.map((r) => {
    const row = {}
    cols.forEach((c, i) => {
      row[c] = i < r.length ? r[i] : null
    })
    return row
  })
}

/** 收帧时统一规整：rows 转对象，其余字段原样透传 */
function normalizeResult(detail) {
  if (!detail) return detail
  return Object.assign({}, detail, { rows: normalizeRows(detail.columns, detail.rows) })
}

/** 问答状态机（自原有编排层迁移而来）。 */
export default function useAskStream() {
  /** idle | previewing | blocked | confirming | streaming | done | error */
  const phase = ref('idle')
  /** 确认卡 / 拒答卡的数据（AskPreviewView） */
  const preview = ref(null)
  /** 执行通道：null（IR 通道 A）/ 'freeform'（模型直接写的 SQL）。 */
  const channel = ref(null)
  /** 正在回答的问题文本：下钻后要拿它做"这是同一个问题的新一步"的判断 */
  const question = ref('')

  const answer = ref('')
  /** result 事件的 detail：columns / rows / metricCols / labels / drillToken … */
  const result = ref(null)
  const warnings = ref([])
  const queryLogId = ref(null)
  const traceId = ref(null)
  const elapsedMs = ref(0)
  /** 当前走到哪一步（画进度条用）；cache 命中时是 cache */
  const stage = ref('')
  /** 语义缓存命中信息 { hit, modelVersion }，masked 下只有这两个字段 */
  const cache = ref(null)
  /** 执行过程（排障用）：{ recall, ir[], validate[], sql[], sqlHidden }。 */
  const trace = ref(emptyTrace())
  const error = ref(null)

  function emptyTrace() {
    return { recall: null, ir: [], validate: [], sql: [], sqlHidden: false }
  }

  /** 最近一次连线的中断器 */
  let ctl = null

  const busy = computed(() => phase.value === 'previewing' || phase.value === 'streaming')
  const streaming = computed(() => phase.value === 'streaming')
  /** 结果区该显示什么：有结果、有答案、或者正在流式（先显示答案骨架） */
  const hasOutput = computed(() =>
    !!result.value || !!answer.value || phase.value === 'streaming')

  function reset() {
    phase.value = 'idle'
    preview.value = null
    channel.value = null
    answer.value = ''
    result.value = null
    warnings.value = []
    queryLogId.value = null
    traceId.value = null
    elapsedMs.value = 0
    stage.value = ''
    cache.value = null
    trace.value = emptyTrace()
    error.value = null
  }

  /** 中断当前流。 */
  function stop() {
    if (ctl) {
      ctl.abort()
      ctl = null
    }
  }

  // 主流程

  async function start(q) {
    const text = (q || '').trim()
    if (!text) return
    stop()
    reset()
    question.value = text
    phase.value = 'previewing'
    let p
    try {
      p = await previewApi(text)
    } catch (e) {
      fail(e)
      return
    }
    route(p)
  }

  /** preview 之后按服务端的判定分流。 */
  function route(p) {
    preview.value = p
    // 通道随 preview 一起定下来：B 的确认卡与进度条都要靠它换一套说法
    channel.value = (p && p.channel) || null
    if (p.blocked) {
      phase.value = 'blocked'
      return
    }
    // 澄清卡：没有 planId。
    if (p.clarifyId && p.clarify && p.clarify.length) {
      phase.value = 'clarifying'
      return
    }
    if (p.needConfirm) {
      phase.value = 'confirming'
      return
    }
    // 通道 B：没有 IR 计划可暂存，preview 直接把查询跑完了。
    if (!p.planId && p.status && p.status !== 'preview' && Array.isArray(p.rows)) {
      applyResult(p)
      return
    }
    if (!p.planId) {
      // 三种句柄都没有：只在服务端判定"不可执行但也不算拒答"时出现。
      fail({ stage: 'UNSUPPORTED', message: '这次没有可执行的查询', hint: '换一种问法试试' })
      return
    }
    execute(p.planId, null, p.question || question.value)
  }

  /** 结果落地（不发起任何请求）。 */
  function applyResult(detail) {
    const normalized = normalizeResult(detail)
    result.value = normalized
    question.value = (normalized && normalized.question) || question.value
    answer.value = (normalized && normalized.answer) || answer.value
    if (normalized && Array.isArray(normalized.notes)) warnings.value = normalized.notes
    if (normalized && normalized.queryLogId != null) queryLogId.value = normalized.queryLogId
    if (normalized && normalized.elapsedMs != null) elapsedMs.value = normalized.elapsedMs
    if (normalized && normalized.channel) channel.value = normalized.channel
    stage.value = 'answer'
    phase.value = 'done'
  }

  /** 用户在澄清卡上答完一轮。 */
  async function submitClarify(answers) {
    const id = preview.value && preview.value.clarifyId
    if (!id || !Array.isArray(answers) || !answers.length) return
    phase.value = 'previewing'
    error.value = null
    let p
    try {
      p = await clarifyApi(id, answers)
    } catch (e) {
      fail(e)
      return
    }
    route(p)
  }

  /** 用户在确认卡上点了某个选项（或直接点"确认并查询"，optionId 为 null） */
  function confirm(optionId) {
    const p = preview.value
    if (!p || !p.planId) return
    execute(p.planId, optionId || null, p.question || question.value)
  }

  /** 用户在确认卡上改了模型的假设：按新口径重新生成，回到 previewing。 */
  async function reviseAssumptions(edits) {
    const p = preview.value
    const q = p && p.question
    if (!q || !Array.isArray(edits) || !edits.length) return
    phase.value = 'previewing'
    error.value = null
    let next
    try {
      next = await previewApi(q, edits)
    } catch (e) {
      // 走到这里说明服务端连"按新口径重写"都没接住（网络 / 输入被拒）。
      fail(e)
      return
    }
    route(next)
  }

  /** 用户在确认卡上点了「改用模型直接写 SQL」：跳过通道 A，强制走 B 重新生成。 */
  async function switchToFreeform() {
    const p = preview.value
    const q = p && p.question
    if (!q) return
    phase.value = 'previewing'
    error.value = null
    let next
    try {
      next = await previewApi(q, null, true)
    } catch (e) {
      fail(e)
      return
    }
    route(next)
  }

  /** 取消确认：回到输入态，不销毁 preview（用户可能只是想再看一眼摘要） */
  function cancel() {
    preview.value = null
    phase.value = 'idle'
  }

  async function execute(planId, optionId, q) {
    stop()
    question.value = q || question.value
    preview.value = null
    phase.value = 'streaming'
    answer.value = ''
    result.value = null
    warnings.value = []
    queryLogId.value = null
    elapsedMs.value = 0
    stage.value = ''
    cache.value = null
    trace.value = emptyTrace()
    error.value = null

    const controller = new AbortController()
    ctl = controller
    try {
      const r = await streamConfirmed(planId, optionId, handleEvent, controller.signal)
      traceId.value = (r && r.traceId) || traceId.value
    } catch (e) {
      if (e && e.name === 'AbortError') return
      fail(e)
    } finally {
      if (ctl === controller) ctl = null
      // 流结束但没收到 done/fail（服务端被 kill、连接被掐）： 不转成 error 就是在"看起来正常"的页面上停住，必须明确说失败。
      if (phase.value === 'streaming' && !controller.signal.aborted) {
        fail({
          stage: 'NETWORK',
          message: '连接中断，没有收到完整结果',
          hint: '服务可能正在重启，请稍后重试；已产生的部分结果仍显示在下方。'
        })
      }
    }
  }

  function handleEvent(name, payload) {
    if (name === 'stage') onStage(payload || {})
    else if (name === 'delta') answer.value += ((payload && payload.text) || '')
    else if (name === 'done') onDone(payload || {})
    else if (name === 'fail') {
      fail({
        stage: payload && payload.stage,
        message: payload && payload.message,
        hint: payload && payload.hint
      })
    }
  }

  function onStage(payload) {
    const s = payload.stage
    const detail = payload.detail

    if (s === 'cache') {
      // 语义缓存命中：跳过模型，只重放 SQL。
      cache.value = detail || { hit: true }
      stage.value = s
      return
    }

    // masked 模式下 recall/ir/validate 的明细是 {hidden:true}：当"没有数据"处理。
    const hidden = !detail || detail.hidden === true
    stage.value = s
    if (hidden) return

    if (s === 'result') {
      // 只落结果，不改 phase：done 帧随后就到，由 onDone 收尾
      result.value = normalizeResult(detail)
    } else if (s === 'recall') {
      trace.value.recall = detail
    } else if (s === 'ir') {
      trace.value.ir.push(detail)
    } else if (s === 'validate') {
      trace.value.validate.push(detail)
    } else if (s === 'sql') {
      // SQL 阶段发生了，但明细被部署配置关掉：只记一个事实，不往数组里塞空对象 （塞了之后面板会渲染一个内容为 "{}" 的 SQL 块，比不显示更费解）
      if (detail && detail.sqlHidden === true) trace.value.sqlHidden = true
      else trace.value.sql.push(detail)
    }
  }

  function onDone(payload) {
    if (payload.answer) answer.value = payload.answer
    if (payload.elapsedMs) elapsedMs.value = payload.elapsedMs
    if (Array.isArray(payload.warnings)) warnings.value = payload.warnings
    if (payload.queryLogId) queryLogId.value = payload.queryLogId
    stage.value = 'answer'
    phase.value = 'done'
  }

  function fail(e) {
    // 流式接口走的是裸 fetch（utils/sse.js），不经过 axios 拦截器， 401 只能在这里自己认。
    if (isUnauthorized(e)) redirectToLogin()
    error.value = {
      stage: (e && e.stage) || 'NETWORK',
      message: (e && e.message) || '请求失败',
      hint: (e && e.hint) || ''
    }
    // 已经拿到 result 的话保留它：部分结果比一片空白有用（用户至少能看到查到了什么）
    phase.value = 'error'
  }

  // 下钻

  /** 点一行 / 一根柱子 → 服务端在已确认的 IR 上加一个等值筛选 → 回到确认卡。 */
  async function drill(column, value) {
    const token = result.value && result.value.drillToken
    if (!token || column === undefined || column === null) return
    stop()
    const keepAnswer = answer.value
    const keepResult = result.value
    phase.value = 'previewing'
    error.value = null
    let p
    try {
      p = await drillApi(token, column, value)
    } catch (e) {
      // 下钻失败要保留上一次结果：否则用户点一下，屏幕就空了，还得重新问一遍
      answer.value = keepAnswer
      result.value = keepResult
      fail(e)
      return
    }
    route(p)
  }

  return {
    phase,
    preview,
    channel,
    question,
    answer,
    result,
    warnings,
    queryLogId,
    traceId,
    elapsedMs,
    stage,
    cache,
    trace,
    error,
    busy,
    streaming,
    hasOutput,
    start,
    confirm,
    submitClarify,
    reviseAssumptions,
    switchToFreeform,
    cancel,
    drill,
    stop,
    reset
  }
}
