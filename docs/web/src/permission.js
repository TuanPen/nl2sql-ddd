import router from './router'
import { ElMessage } from 'element-plus'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'
import { getToken } from '@/utils/auth'
import { isHttp, isPathMatch } from '@/utils/validate'
import { isRedirecting } from '@/utils/relogin'
import useUserStore from '@/store/modules/user'
import useLockStore from '@/store/modules/lock'
import useSettingsStore from '@/store/modules/settings'
import useTenantStore from '@/store/modules/tenant'
import usePermissionStore from '@/store/modules/permission'
import auth from '@/plugins/auth'

NProgress.configure({ showSpinner: false })

const whiteList = ['/login', '/register']

const isWhiteList = (path) => {
  return whiteList.some(pattern => isPathMatch(pattern, path))
}

router.beforeEach(async (to, from) => {
  NProgress.start()
  if (getToken()) {
    to.meta.title && useSettingsStore().setTitle(to.meta.title)
    const isLock = useLockStore().isLock
    if (to.path === '/login') {
      NProgress.done()
      return { path: '/' }
    }
    if (isWhiteList(to.path)) {
      return true
    }
    if (isLock && to.path !== '/lock') {
      NProgress.done()
      return { path: '/lock' }
    }
    if (!isLock && to.path === '/lock') {
      NProgress.done()
      return { path: '/' }
    }
    if (useUserStore().roles.length === 0) {
      try {
        // 拉取user_info信息
        await useUserStore().getInfo()
        // 根据roles权限生成可访问的路由
        const accessRoutes = await usePermissionStore().generateRoutes()
        accessRoutes.forEach(route => {
          if (!isHttp(route.path)) {
            router.addRoute(route)
          }
        })
        // 重新导航到目标路由，确保动态路由已注册
        return { ...to, replace: true }
      } catch (err) {
        // 会话失效时 request.js 已经把人送去登录页了（见 utils/relogin.js）。
        if (isRedirecting()) {
          NProgress.done()
          return { path: '/login', query: { expired: '1' } }
        }
        await useUserStore().logOut()
        ElMessage.error(err)
        return { path: '/' }
      }
    }
    /** 数据中台页面采用静态路由并通过 meta.permi 控制权限。 */
    const permi = to.meta && to.meta.permi
    if (permi && !auth.hasPermi(permi)) {
      NProgress.done()
      return { path: '/401' }
    }
    /** 平台专属页（meta.platformOnly）：除了权限点，还要求站在平台视角。 */
    if (to.meta && to.meta.platformOnly && useTenantStore().current !== 0) {
      NProgress.done()
      return { path: '/401' }
    }
    return true
  } else {
    // 没有token
    if (isWhiteList(to.path)) {
      // 在免登录白名单，直接进入
      return true
    }
    NProgress.done()
    return `/login?redirect=${to.fullPath}` // 否则全部重定向到登录页
  }
})

router.afterEach(() => {
  NProgress.done()
})
