import request from '@/utils/request'

/** 登录取证（对接 DDD 后端 /api/admin/auth/login）。 */
export function login(username, password) {
  return request({
    url: '/api/admin/auth/login',
    headers: {
      // 登录本身不需要令牌：带上一个过期令牌会让"登录失败"的原因变得可疑
      isToken: false,
      repeatSubmit: false
    },
    method: 'post',
    data: { userName: username, password }
  }).then(body => {
    // utils/request 的成功分支返回的是整个响应体 {code,msg,data}，不是 unwrap 后的业务对象 （只有 utils/api.js 那个实例会 unwrap）。
    const data = (body && body.data) || body || {}
    return {
      token: data.token,
      // 顺带把身份带给上层：getInfo 之前顶栏就能显示名字（不必等第二个请求）
      userId: data.userId,
      userName: data.userName,
      nickName: data.nickName,
      tenantId: data.tenantId,
      tenantCode: data.tenantCode,
      superAdmin: data.superAdmin,
      permissions: data.permissions,
      roles: data.roles
    }
  })
}

/** 获取当前身份（GET /api/admin/auth/getInfo）。 */
export function getInfo() {
  return request({
    url: '/api/admin/auth/getInfo',
    method: 'get'
  }).then(body => {
    // 同 login：utils/request 返回的是 {code,msg,data} 整体
    const data = (body && body.data) || body || {}
    return {
      user: {
        userId: data.userId,
        userName: data.userName,
        nickName: data.nickName,
        // 后端没有头像字段：给空串，store 会兜底成默认头像
        avatar: ''
      },
      roles: data.roles || [],
      permissions: data.permissions || [],
      /** 超管标志。 */
      superAdmin: data.superAdmin === true,
      /** 租户形状必须给 {id, name, code} —— useTenantStore().init() 读的是这三个键。 */
      tenant: {
        id: data.tenantId,
        code: data.tenantCode,
        name: data.tenantCode || ''
      },
      // 后端没有这两个标记（密码过期/初始密码）：给 false，避免 store 弹不存在的提示
      isDefaultModifyPwd: false,
      isPasswordExpired: false,
      pwdChrtype: ''
    }
  })
}

/** 退出（POST /api/admin/auth/logout）。 */
export function logout() {
  return request({
    url: '/api/admin/auth/logout',
    method: 'post'
  })
}

/** 申请 SSE 一次性票据（POST /api/admin/auth/sse-ticket）。 */
export function sseTicket() {
  return request({
    url: '/api/admin/auth/sse-ticket',
    method: 'post'
  })
}

/** 验证码图片。 */
export function getCodeImg() {
  return request({
    url: '/captchaImage',
    headers: { isToken: false },
    method: 'get',
    timeout: 20000
  })
}

/** 锁屏解锁（views/lock.vue 用）。 */
export function unlockScreen(password) {
  return request({
    url: '/api/admin/auth/unlock',
    method: 'post',
    data: { password }
  })
}

/** 注册。 */
export function register() {
  return Promise.reject(new Error('平台未开放自助注册，请联系平台管理员开通账号'))
}
