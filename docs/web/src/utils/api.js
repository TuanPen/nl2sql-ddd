import axios from 'axios'
import { getToken } from '@/utils/auth'
import useDatasetStore from '@/store/modules/dataset'
import useTenantStore from '@/store/modules/tenant'
import { isUnauthorized, redirectToLogin } from '@/utils/relogin'

/** 业务接口实例（对应 /api/，SSE 除外）。 */
const raw = axios.create({
  baseURL: '',
  timeout: 185000
})

const SESSION_KEY = 'nl2sql-session-id'

/** 本标签页的会话 id。 */
export function sessionId() {
  let id = sessionStorage.getItem(SESSION_KEY)
  if (!id) {
    id = (window.crypto && window.crypto.randomUUID)
      ? window.crypto.randomUUID()
      : 's-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10)
    sessionStorage.setItem(SESSION_KEY, id)
  }
  return id
}

/** 业务端点的请求头。 */
export function authHeaders(extra, inQueryUrl, opts) {
  const h = Object.assign({}, extra || {})
  const token = getToken()
  if (token) {
    h['Authorization'] = 'Bearer ' + token
  }
  const wantDataset = !(opts && opts.dataset === false)
  const inQuery = /\bdataset=/.test(inQueryUrl || '')
  const dataset = useDatasetStore().code
  if (wantDataset && !inQuery && dataset) {
    h['X-Dataset'] = dataset
  }
  const acting = useTenantStore().acting
  if (acting !== null && acting !== undefined && Number(acting) > 0) {
    h['X-Acting-Tenant'] = String(acting)
  }
  h['X-Session-Id'] = sessionId()
  return h
}

raw.interceptors.request.use(config => {
  const extra = authHeaders(null, config.url)
  Object.keys(extra).forEach(k => {
    // axios 1.x 的 config.headers 是 AxiosHeaders 实例；直接赋值也能用， 但走 set() 才会正确处理大小写不敏感的那些既有键
    if (typeof config.headers.set === 'function') config.headers.set(k, extra[k])
    else config.headers[k] = extra[k]
  })
  return config
})

/** 拆信封：{code:200, msg, data} → data。 */
const unwrap = body => {
  if (body && typeof body === 'object' && body.code === 200 && 'data' in body) return body.data
  if (body && typeof body === 'object' && typeof body.code === 'number') {
    console.warn('[api] 200 响应不是 AjaxResult 信封，按裸对象处理：', body)
  }
  return body
}

/** 同上。 */
export { unwrap }

/** 错误统一成 { status, stage, hint, message } 的 Error。 */
raw.interceptors.response.use(
  response => unwrap(response.data),
  error => Promise.reject(toBusinessError(error))
)

/** 把 axios 的错误统一成 { status, stage, hint, message } 的 Error。 */
export function toBusinessError(error) {
  const resp = error.response
  const body = resp && resp.data && typeof resp.data === 'object' ? resp.data : {}
  const e = new Error(friendlyMessage(error, resp, body))
  e.status = resp ? resp.status : 0
  e.stage = body.stage || (e.status === 401 ? 'UNAUTHORIZED' : 'NETWORK')
  e.hint = body.hint || ''
  // 会话没了 → 直接回登录页（utils/relogin.js 里有为什么必须集中处理的说明）。
  if (isUnauthorized(e)) redirectToLogin()
  return e
}

/** 错误文案。 */
function friendlyMessage(error, resp, body) {
  if (body.error) return body.error
  if (!resp) return '网络不可达，请检查网络连接或服务是否已启动'
  if (resp.status >= 500) {
    return '服务暂时不可用（HTTP ' + resp.status + '），请稍后重试'
  }
  return error.message || '请求失败'
}

export default raw
