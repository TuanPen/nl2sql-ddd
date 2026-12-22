import { createWebHistory, createRouter } from 'vue-router'
/* Layout */
import Layout from '@/layout'

/** Note: 路由配置项 hidden: true // 当设置 true 的时候该路由不会再侧边栏出现 如401，login等页面。 */

// 公共路由
export const constantRoutes = [
  {
    path: '/redirect',
    component: Layout,
    hidden: true,
    children: [
      {
        path: '/redirect/:path(.*)',
        component: () => import('@/views/redirect/index.vue')
      }
    ]
  },
  {
    path: '/login',
    component: () => import('@/views/login'),
    hidden: true
  },
  {
    path: '/register',
    component: () => import('@/views/register'),
    hidden: true
  },
  {
    path: "/:pathMatch(.*)*",
    component: () => import('@/views/error/404'),
    hidden: true
  },
  {
    path: '/401',
    component: () => import('@/views/error/401'),
    hidden: true
  },
  {
    path: '',
    component: Layout,
    redirect: '/ask',
    children: [
      {
        // 问答页是静态路由，不走 getRouters： · 它必须在"刚建好租户、菜单还没配"的环境下也能打开（多租户场景的基础验证路径）。
        path: '/ask',
        component: () => import('@/views/ask/index.vue'),
        name: 'Ask',
        meta: { title: '问一问', icon: 'chat', affix: true }
      }
    ]
  },
  // 数据中台（数据中台） 静态路由，不走 getRouters（有意偏离动态菜单）。
  {
    path: '/nl2sql',
    component: Layout,
    redirect: '/nl2sql/overview',
    meta: { title: '数据中台', icon: 'chart' },
    children: [
      {
        // 概览的 permi 是 meta:view 而不是 dataset:list。
        path: 'overview',
        component: () => import('@/views/nl2sql/overview/index.vue'),
        name: 'Nl2sqlOverview',
        meta: { title: '概览', icon: 'dashboard', permi: 'nl2sql:meta:view' }
      },
      {
        // 平台看板（开放平台 续作）：权限点 nl2sql:platform:view 在 seed_perms 里 不授给任何租户角色（nl2sql:% 那条授权排除了 nl2sql:platform:%）。
        path: 'platform',
        component: () => import('@/views/nl2sql/platform/index.vue'),
        name: 'Nl2sqlPlatform',
        meta: {
          title: '平台看板', icon: 'monitor', permi: 'nl2sql:platform:view',
          // platformOnly：权限点之外还要求"站在平台视角"。
          platformOnly: true
        }
      },
      {
        path: 'datasource',
        component: () => import('@/views/nl2sql/datasource/index.vue'),
        name: 'Nl2sqlDatasource',
        meta: { title: '数据源', icon: 'server', permi: 'nl2sql:datasource:list' }
      },
      {
        path: 'dataset',
        component: () => import('@/views/nl2sql/dataset/index.vue'),
        name: 'Nl2sqlDataset',
        meta: { title: '数据集', icon: 'table', permi: 'nl2sql:dataset:list' }
      },
      {
        path: 'columns',
        component: () => import('@/views/nl2sql/columns/index.vue'),
        name: 'Nl2sqlColumns',
        meta: { title: '表与列', icon: 'list', permi: 'nl2sql:meta:view' }
      },
      {
        path: 'metric',
        component: () => import('@/views/nl2sql/metric/index.vue'),
        name: 'Nl2sqlMetric',
        meta: { title: '指标', icon: 'component', permi: 'nl2sql:meta:view' }
      },
      {
        path: 'relation',
        component: () => import('@/views/nl2sql/relation/index.vue'),
        name: 'Nl2sqlRelation',
        meta: { title: '关系', icon: 'tree', permi: 'nl2sql:meta:view' }
      },
      {
        path: 'example',
        component: () => import('@/views/nl2sql/example/index.vue'),
        name: 'Nl2sqlExample',
        meta: { title: '示例', icon: 'education', permi: 'nl2sql:example:list' }
      },
      {
        path: 'todo',
        component: () => import('@/views/nl2sql/todo/index.vue'),
        name: 'Nl2sqlTodo',
        meta: { title: '待办', icon: 'checkbox', permi: 'nl2sql:meta:view' }
      },
      {
        path: 'log',
        component: () => import('@/views/nl2sql/log/index.vue'),
        name: 'Nl2sqlLog',
        meta: { title: '问答日志', icon: 'log', permi: 'nl2sql:log:list' }
      },
      {
        // 开放应用（docs/36）。
        path: 'app',
        component: () => import('@/views/nl2sql/app/index.vue'),
        name: 'Nl2sqlApp',
        meta: { title: '开放应用', icon: 'link', permi: 'nl2sql:app:list' }
      },
      {
        // 租户管理放这里而不是 /system/tenant：/system/ 在后端与 vite 代理里 都是基座的接口前缀，前端路由占了这个路径，开发期请求会被转发到后端。
        path: 'tenant',
        component: () => import('@/views/nl2sql/tenant/index.vue'),
        name: 'Nl2sqlTenant',
        // breadcrumbParent：面包屑的父级要跟侧栏归属一致（系统管理）， 而路由父级仍是 /nl2sql（见上面 URL 的约束）。
        meta: {
          title: '租户', icon: 'peoples', permi: 'nl2sql:tenant:list',
          // 同上：租户管理是平台唯一一处跨租户读写，租户管理员看到它只会得到 403， 更糟的是在修好之前能看到并点开别人家的租户（后端已补视角校验）。
          platformOnly: true,
          breadcrumbParent: '系统管理'
        }
      }
    ]
  },
  {
    path: '/lock',
    component: () => import('@/views/lock'),
    hidden: true,
    meta: { title: '锁定屏幕' }
  },
  {
    path: '/user',
    component: Layout,
    hidden: true,
    redirect: 'noredirect',
    children: [
      {
        path: 'profile/:activeTab?',
        component: () => import('@/views/system/user/profile/index'),
        name: 'Profile',
        meta: { title: '个人中心', icon: 'user' }
      }
    ]
  }
]

// 动态路由，基于用户权限动态去加载
export const dynamicRoutes = [
  {
    path: '/system/user-auth',
    component: Layout,
    hidden: true,
    permissions: ['system:user:edit'],
    children: [
      {
        path: 'role/:userId(\\d+)',
        component: () => import('@/views/system/user/authRole'),
        name: 'AuthRole',
        meta: { title: '分配角色', activeMenu: '/system/user' }
      }
    ]
  },
  {
    path: '/system/role-auth',
    component: Layout,
    hidden: true,
    permissions: ['system:role:edit'],
    children: [
      {
        path: 'user/:roleId(\\d+)',
        component: () => import('@/views/system/role/authUser'),
        name: 'AuthUser',
        meta: { title: '分配用户', activeMenu: '/system/role' }
      }
    ]
  },
  {
    path: '/system/dict-data',
    component: Layout,
    hidden: true,
    permissions: ['system:dict:list'],
    children: [
      {
        path: 'index/:dictId(\\d+)',
        component: () => import('@/views/system/dict/data'),
        name: 'Data',
        meta: { title: '字典数据', activeMenu: '/system/dict' }
      }
    ]
  },
  // 基座的 quartz（调度日志）与 generator（代码生成）两个模块已整体删除 （已随模块清理删除）。
]

const router = createRouter({
  history: createWebHistory(),
  routes: constantRoutes,
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition
    }
    return { top: 0 }
  },
})

export default router
