import request from '@/utils/api'
import useDatasetStore from '@/store/modules/dataset'

/** /api/ 业务端点。 */

/** 问答类请求必须在 body 里带 datasetCode。 */
function withDataset(data) {
  const code = useDatasetStore().code
  return code ? Object.assign({}, data, { datasetCode: code }) : data
}

/** 一句话问答：模型 → IR → SQL → 执行，一次请求拿到结果（不经过确认卡） */
export function ask(question) {
  return request({ url: '/api/ask', method: 'post', data: withDataset({ question }) })
}

/** 先看懂再执行：返回确认卡（确认后可通过流式接口执行）。 */
export function preview(question, assumptionEdits, forceFreeform) {
  const data = assumptionEdits && assumptionEdits.length
    ? { question, assumptionEdits }
    : { question }
  if (forceFreeform) {
    data.forceFreeform = true
  }
  return request({ url: '/api/ask/preview', method: 'post', data: withDataset(data) })
}

/** 执行服务端签发过的计划（planId 不透明，5 分钟过期） */
export function execute(planId, optionId) {
  return request({
    url: '/api/ask/execute', method: 'post', data: { planId, optionId }
  })
}

/** 澄清：带着对上一轮问题的回答重新生成（返回的仍是确认卡，不是结果）。 */
export function clarify(clarifyId, answers) {
  return request({
    url: '/api/ask/clarify', method: 'post', data: { clarifyId, answers }
  })
}

/** 点结果行下钻：不调模型，返回的还是确认卡 */
export function drill(token, column, value) {
  return request({
    url: '/api/ask/drill', method: 'post', data: { token, column, value }
  })
}

/** 数据集目录（管理面只读；路径带 /admin —— 后端没有裸 /api/datasets） */
export function listDatasets() {
  return request({ url: '/api/admin/datasets', method: 'get' })
}

/** 推荐问句（按 dataset 从 example 表取 SUGGESTION） */
export function listExamples(dataset) {
  return request({ url: '/api/admin/examples', method: 'get', params: dataset ? { dataset } : {} })
}

/** 输入热词词表（整包）。 */
export function lexicon(dataset) {
  return request({
    url: '/api/lexicon',
    method: 'get',
    params: dataset ? { dataset } : {}
  })
}

/** 语义层规模与状态（masked 模式下没有表名列名，只有计数） */
/** 问答页的运行档位徽标。 */
export function meta(datasetCode) {
  return request({ url: '/api/meta', method: 'get', params: { datasetCode } })
}

/** 本会话的最近提问。 */
export function history(limit = 20, datasetCode) {
  return request({ url: '/api/history', method: 'get', params: { limit, datasetCode } })
}

/** 本次请求的 traceId（在响应头里也有一份） */
export function trace() {
  return request({ url: '/api/trace', method: 'get' })
}

/** 反馈：verdict = GOOD / WRONG_ANSWER / WRONG_CALIBER / TOO_SLOW。 */
export function feedback(queryLogId, verdict, comment) {
  return request({
    url: '/api/feedback', method: 'post', data: { queryLogId, verdict, comment }
  })
}
