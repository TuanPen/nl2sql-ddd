import { removeToken } from '@/utils/auth'

/** 会话失效（401）后的唯一出口。 */

/** 生效租户：见 store/modules/tenant.js。 */
const ACTING_KEY = 'nl2sql-acting-tenant'

/** 去重窗口（毫秒）。 */
const DEDUPE_MS = 3000

let lastAt = 0

/** 这个错误是不是「会话没了」。 */
export function isUnauthorized(e) {
  if (!e) return false
  if (e.status === 401) return true
  return e.stage === 'UNAUTHORIZED'
}

/** 刚刚是否已经触发过跳转。 */
export function isRedirecting() {
  return Date.now() - lastAt < DEDUPE_MS
}

/** 回登录页。 */
export function redirectToLogin() {
  const now = Date.now()
  if (now - lastAt < DEDUPE_MS) return false
  lastAt = now

  // 已经在登录页：这里再跳一次只会让 redirect 参数越滚越长， 登录页自己的错误提示已经够说明问题
  if (window.location.pathname.replace(/\/+$/, '') === '/login') return false

  removeToken()
  try {
    sessionStorage.removeItem(ACTING_KEY)
  } catch (e) {
    /* 隐私模式下 sessionStorage 可能不可写，不该因此拦住跳转 */
  }

  const here = window.location.pathname + window.location.search
  const qs = new URLSearchParams({ expired: '1' })
  if (here && here !== '/') qs.set('redirect', here)

  // replace 而不是 href：过期页不该留在历史栈里， 否则用户按「后退」会回到那个必然再失败的页面
  window.location.replace('/login?' + qs.toString())
  return true
}
