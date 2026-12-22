import auth from '@/plugins/auth'
import router, { constantRoutes, dynamicRoutes } from '@/router'
import { getRouters } from '@/api/menu'
import Layout from '@/layout/index'
import ParentView from '@/components/ParentView'
import InnerLink from '@/layout/components/InnerLink'

// 匹配views里面所有的.vue文件
const modules = import.meta.glob('./../../views/**/*.vue')

const usePermissionStore = defineStore(
  'permission',
  {
    state: () => ({
      routes: [],
      addRoutes: [],
      defaultRoutes: [],
      topbarRouters: [],
      sidebarRouters: []
    }),
    actions: {
      setRoutes(routes) {
        this.addRoutes = routes
        this.routes = constantRoutes.concat(routes)
      },
      setDefaultRoutes(routes) {
        // 必须和 sidebarRouters 一样走搬家：导航模式为 1/3 时，Settings 的 watch （immediate）会拿 defaultRoutes 覆盖侧栏。
        this.defaultRoutes = relocateTenantMenu(constantRoutes.concat(routes))
      },
      setTopbarRoutes(routes) {
        this.topbarRouters = routes
      },
      setSidebarRouters(routes) {
        this.sidebarRouters = routes
      },
      generateRoutes(roles) {
        return new Promise(resolve => {
          /* 两套路由合并： · 静态（constantRoutes）：问一问 + 数据中台 12 个页面。 */
          const finish = (menuData) => {
            const sdata = JSON.parse(JSON.stringify(menuData))
            const rdata = JSON.parse(JSON.stringify(menuData))
            const sidebarRoutes = filterAsyncRouter(sdata)
            const rewriteRoutes = filterAsyncRouter(rdata, false, true)
            const asyncRoutes = filterDynamicRoutes(dynamicRoutes)
            asyncRoutes.forEach(route => { router.addRoute(route) })
            this.setRoutes(rewriteRoutes)
            this.setSidebarRouters(relocateTenantMenu(mergeRoutes(constantRoutes, sidebarRoutes)))
            this.setDefaultRoutes(sidebarRoutes)
            this.setTopbarRoutes(JSON.parse(JSON.stringify(menuData)))
            resolve(rewriteRoutes)
          }
          getRouters()
            .then(res => finish((res && res.data) || []))
            .catch(() => {
              // 菜单接口不可用：只用静态路由。
              console.warn('[permission] /getRouters 不可用，退回静态路由')
              finish([])
            })
        })
      }
    }
  })

/** 合并静态与动态路由：同名顶层路径以静态为准。 */
function mergeRoutes(staticRoutes, dynamicRoutes) {
  const taken = new Set(staticRoutes.map(r => r.path))
  return staticRoutes.concat(dynamicRoutes.filter(r => !taken.has(r.path)))
}


// 遍历后台传来的路由字符串，转换为组件对象
function filterAsyncRouter(asyncRouterMap, lastRouter = false, type = false) {
  return asyncRouterMap.filter(route => {
    if (type && route.children) {
      route.children = filterChildren(route.children)
    }
    if (route.component) {
      // Layout ParentView 组件特殊处理
      if (route.component === 'Layout') {
        route.component = Layout
      } else if (route.component === 'ParentView') {
        route.component = ParentView
      } else if (route.component === 'InnerLink') {
        route.component = InnerLink
      } else {
        route.component = loadView(route.component)
      }
    }
    if (route.children != null && route.children && route.children.length) {
      route.children = filterAsyncRouter(route.children, route, type)
    } else {
      delete route['children']
      delete route['redirect']
    }
    // 只挂了按钮权限点的空目录（menu_type='M' 且子节点全是 'F'）：后端会给它 Layout/ParentView， 但没有一条子路由 —— 落到侧栏就是一个点开白屏的菜单项。
    const shell = route.component === Layout || route.component === ParentView
    if (shell && (!route.children || route.children.length === 0)) {
      return false
    }
    return true
  })
}

function filterChildren(childrenMap, lastRouter = false) {
  var children = []
  childrenMap.forEach(el => {
    el.path = lastRouter ? lastRouter.path + '/' + el.path : el.path
    if (el.children && el.children.length && el.component === 'ParentView') {
      children = children.concat(filterChildren(el.children, el))
    } else {
      children.push(el)
    }
  })
  return children
}

// 动态路由遍历，验证是否具备权限
export function filterDynamicRoutes(routes) {
  const res = []
  routes.forEach(route => {
    if (route.permissions) {
      if (auth.hasPermiOr(route.permissions)) {
        res.push(route)
      }
    } else if (route.roles) {
      if (auth.hasRoleOr(route.roles)) {
        res.push(route)
      }
    }
  })
  return res
}

/** 侧栏归位：把「租户」从「数据中台」挪到「系统管理」下。 */
function relocateTenantMenu(routes) {
  const out = routes.map(route => ({ ...route }))
  let tenant = null
  for (const route of out) {
    if (route.path !== '/nl2sql' || !route.children) continue
    const idx = route.children.findIndex(child => child.path === 'tenant')
    if (idx < 0) continue
    tenant = { ...route.children[idx], path: '/nl2sql/tenant' }
    route.children = route.children.filter((_, i) => i !== idx)
  }
  if (!tenant) return out
  const system = out.find(route => route.path === 'system' || route.path === '/system')
  if (!system) return out
  system.children = [...(system.children || []), tenant]
  return out
}

export const loadView = (view) => {
  let res
  for (const path in modules) {
    const dir = path.split('views/')[1].split('.vue')[0]
    if (dir === view) {
      res = () => modules[path]()
    }
  }
  return res
}

export default usePermissionStore
