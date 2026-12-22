import { authHeaders } from '@/utils/api'
import { assertEventStream, parseEvent } from '@/utils/sseGuard'

/** SSE 客户端（原生 fetch，不走 axios）。 */

/** 读一条 SSE 流，逐块回调。 */
async function readStream(resp, onEvent) {
  await assertEventStream(resp)

  const traceId = resp.headers.get('X-Trace-Id')
  const reader = resp.body.getReader()
  const dec = new TextDecoder()
  let buf = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buf += dec.decode(value, { stream: true })
    let i
    while ((i = buf.indexOf('\n\n')) >= 0) {
      const raw = buf.slice(0, i)
      buf = buf.slice(i + 2)
      const ev = parseEvent(raw)
      if (ev) onEvent(ev.name, ev.data)
    }
  }
  return { traceId }
}

/** 按服务端签发过的计划流式执行（页面主流程用这条）。 */
export function streamConfirmed(planId, optionId, onEvent, signal) {
  return fetch('/api/ask/stream/confirmed', {
    method: 'POST',
    headers: authHeaders({
      'Content-Type': 'application/json',
      Accept: 'text/event-stream'
    }, '/api/ask/stream/confirmed'),
    body: JSON.stringify({ planId, optionId }),
    signal
  }).then(resp => readStream(resp, onEvent))
}

/** 不经过确认卡，直接流式问答（GET /api/ask/stream）。 */
export function streamByQuestion(question, onEvent, signal) {
  const qs = '?question=' + encodeURIComponent(question)
  return fetch('/api/ask/stream' + qs, {
    method: 'GET',
    headers: authHeaders({ Accept: 'text/event-stream' }, '/api/ask/stream' + qs),
    signal
  }).then(resp => readStream(resp, onEvent))
}
