/** SSE 的协议层（解析、校验、错误翻译），与网络和框架无关。 */

/** 把一个 body 文本翻成前端统一的错误对象（形状与 utils/api.js 一致）。 */
export function toError(status, text) {
  let body = null
  try {
    body = JSON.parse(text)
  } catch (e) {
    /* 非 JSON：HTML 登录页、网关错误页 */
  }
  const msg = (body && (body.error || body.msg)) || text || 'HTTP ' + status
  const e = new Error(msg.length > 300 ? msg.slice(0, 300) + '…' : msg)
  e.status = status || 0
  e.stage = (body && body.stage) || (status === 401 ? 'UNAUTHORIZED' : 'NETWORK')
  e.hint = (body && body.hint) || ''
  // 基座的「HTTP 200 但 code=401」必须显式标出来，否则排障时会看到 "请求是 200，为什么页面报错" 而对不上账
  if (body && typeof body.code === 'number' && body.code !== 200) {
    e.stage = body.code === 401 ? 'UNAUTHORIZED' : 'NETWORK'
    e.bizCode = body.code
  }
  return e
}

/** 断言这是一条 SSE 响应。 */
export async function assertEventStream(resp) {
  const ct = (resp.headers && resp.headers.get && resp.headers.get('content-type')) || ''
  if (resp.ok && ct.includes('text/event-stream')) return
  let text = ''
  try {
    text = await resp.text()
  } catch (e) {
    /* body 已被消费或连接已断：交给下面的 toError 用状态码兜底 */
  }
  throw toError(resp.status, text)
}

/** 解析一个事件块（\n\n 之间那一段）。 */
export function parseEvent(raw) {
  let name = 'message'
  const data = []
  for (const line of raw.split('\n')) {
    if (line.startsWith('event:')) name = line.slice(6).trim()
    else if (line.startsWith('data:')) data.push(line.slice(5).trim())
  }
  if (!data.length) return null
  try {
    return { name, data: JSON.parse(data.join('\n')) }
  } catch (e) {
    // 单个块解析失败不该拖垮整条流：服务端偶发半行（连接被断）时， 后面的 done 仍然会到，用户还能拿到答案
    return null
  }
}
