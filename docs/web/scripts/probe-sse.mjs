/** SSE 协议层探针：Content-Type 守卫、错误体翻译、分块解析。 */
import { assertEventStream, parseEvent, toError } from '../src/utils/sseGuard.js'

let pass = 0
let fail = 0

function check(name, ok, detail) {
  if (ok) {
    pass++
    console.log('  ✓ ' + name)
  } else {
    fail++
    console.log('  ✗ ' + name + (detail ? '  → ' + detail : ''))
  }
}

/** 造一个最小的 Response 替身（只为守卫逻辑服务） */
function resp({ status = 200, ok = true, ct = 'text/event-stream', body = '' } = {}) {
  return {
    status,
    ok,
    headers: { get: k => (k.toLowerCase() === 'content-type' ? ct : null) },
    text: async () => body
  }
}

async function expectThrow(name, r, want) {
  try {
    await assertEventStream(r)
    check(name, false, '没有抛错')
  } catch (e) {
    const ok = e.stage === want.stage && (!want.status || e.status === want.status)
    check(name, ok, '得到 ' + e.stage + '/' + e.status + '，期望 ' + want.stage + '/' + want.status)
  }
}

console.log('# 一、Content-Type 守卫')

await assertEventStream(resp()).then(
  () => check('正常 SSE 放行', true),
  e => check('正常 SSE 放行', false, e.message))

// 底座的登录失效：HTTP 200 + {code:401}。
await expectThrow('HTTP 200 + {code:401}', resp({
  ct: 'application/json',
  body: JSON.stringify({ code: 401, msg: '认证失败，无法访问系统资源' })
}), { stage: 'UNAUTHORIZED', status: 200 })

// 业务端点的 422
await expectThrow('HTTP 422 + {error,stage}', resp({
  status: 422, ok: false, ct: 'application/json',
  body: JSON.stringify({ error: '没能理解这句话', stage: 'VALIDATE', hint: '换个说法' })
}), { stage: 'VALIDATE', status: 422 })

// 网关/HTML 登录页：根本不是 JSON
await expectThrow('HTTP 302 + HTML', resp({
  status: 302, ok: false, ct: 'text/html', body: '<html>login</html>'
}), { stage: 'NETWORK', status: 302 })

// 连接被掐：status 0
await expectThrow('网络层失败', resp({ status: 0, ok: false, ct: '', body: '' }),
  { stage: 'NETWORK', status: 0 })

console.log('\n# 二、错误体翻译')
{
  const e = toError(200, JSON.stringify({ code: 500, msg: '数据库连接失败' }))
  check('底座 200+code=500 视为失败', e.stage === 'NETWORK' && e.bizCode === 500, JSON.stringify(e.message))
  const e2 = toError(422, JSON.stringify({ error: '理解失败', hint: '换问法', stage: 'VALIDATE' }))
  check('业务错误保留 hint/stage', e2.hint === '换问法' && e2.stage === 'VALIDATE')
  const e3 = toError(503, 'x'.repeat(500))
  check('超长文本被截断', e3.message.length <= 301, String(e3.message.length))
}

console.log('\n# 三、分块解析')
{
  const ev = parseEvent('event:stage\ndata:{"stage":"result","detail":{"rows":[1]}}')
  check('event/data 正常解析', ev && ev.name === 'stage' && ev.data.detail.rows[0] === 1)

  const multi = parseEvent('event:done\ndata:{"a":1,\ndata:"b":2}')
  check('多行 data 拼接', multi && multi.data.a === 1)

  check('心跳块返回 null', parseEvent(': ping') === null)

  // 半行（连接被掐）：不能抛，后面的 done 还要能到
  let threw = false
  let half = null
  try {
    half = parseEvent('event:stage\ndata:{"stage":"res')
  } catch (e) {
    threw = true
  }
  check('半行不抛异常且返回 null', !threw && half === null)
}

console.log('\n结果：' + pass + ' 通过 / ' + fail + ' 失败')
if (fail > 0) process.exitCode = 1
