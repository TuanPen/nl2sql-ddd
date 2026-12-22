import request from '@/utils/api'

const ACTING_KEY = 'nl2sql-acting-tenant'

/** 生效租户（X-Acting-Tenant）。 */
const useTenantStore = defineStore('tenant', {
  state: () => ({
    /** 归属租户（来自 /getInfo 的 tenant.id）。 */
    home: null,
    /** 归属租户名（顶栏要显示，只显示 id 等于没显示） */
    homeName: '',
    /** 归属租户编码：新建用户时要显示"登录名会自动加这个前缀" */
    homeCode: '',
    /** 生效租户；null 表示"与 home 相同"（此时不发请求头） */
    acting: null,
    /** 可切换的租户列表，只有平台超管才拉 */
    list: []
  }),
  getters: {
    /** 是否是平台超管（能切换租户） */
    isSuperAdmin: state => state.home === 0,
    /** 当前生效租户 id */
    current: state => (state.acting === null || state.acting === undefined ? state.home : state.acting),
    /** 顶栏显示的名字：平台视角显示"平台视角"，其余显示租户名 */
    currentName: state => {
      const id = (state.acting === null || state.acting === undefined) ? state.home : state.acting
      if (id === 0) return '平台视角'
      const hit = state.list.find(t => t.id === id)
      if (hit) return hit.name
      return id === state.home ? (state.homeName || '租户 ' + id) : '租户 ' + id
    },
    /** 切换器是否可用 */
    canSwitch: state => state.home === 0 && state.list.length > 0,
    /** 当前生效租户的编码，用于新建用户时显示登录名前缀。 */
    currentCode: state => {
      const id = (state.acting === null || state.acting === undefined) ? state.home : state.acting
      if (id === 0 || id === null || id === undefined) return ''
      const hit = state.list.find(t => t.id === id)
      if (hit && hit.code) return hit.code
      return id === state.home ? state.homeCode : ''
    }
  },
  actions: {
    /** 登录后调一次：写入归属租户，并从 sessionStorage 还原上次的切换 */
    init(tenant) {
      this.home = tenant && tenant.id !== undefined ? Number(tenant.id) : null
      this.homeName = tenant && tenant.name ? tenant.name : ''
      this.homeCode = tenant && tenant.code ? tenant.code : ''
      const saved = sessionStorage.getItem(ACTING_KEY)
      const parsed = saved === null ? null : Number(saved)
      /** 只接受有限的数字。 */
      this.acting = Number.isFinite(parsed) ? parsed : null
      if (this.acting === null) {
        sessionStorage.removeItem(ACTING_KEY)
      }
      // 归属变了一个人（换账号登录）→ 上次的切换不再成立
      if (this.acting !== null && this.home !== 0) {
        this.acting = null
        sessionStorage.removeItem(ACTING_KEY)
      }
    },

    /** 平台超管才需要：拉可切换的租户清单 */
    async loadList() {
      if (this.home !== 0) {
        this.list = []
        return
      }
      const rows = await request({ url: '/api/admin/tenants', method: 'get' })
      /** 字段归一化：后端 TenantViewDTO 是 {tenantId, tenantCode, tenantName}。 */
      this.list = (rows || []).map(t => ({
        ...t,
        id: t.tenantId,
        name: t.tenantName,
        code: t.tenantCode
      }))
    },

    /** 切换租户。 */
    switchTo(id) {
      const n = Number(id)
      // NaN / 负数 / undefined 都不是租户：宁可停在原地，也不要把视角切到一个 不存在的租户上 —— 那种状态下每个请求的 X-Acting-Tenant 都是脏值。
      if (!Number.isFinite(n) || n < 0) return
      const next = n === 0 ? null : n
      this.acting = next
      if (next === null) {
        sessionStorage.removeItem(ACTING_KEY)
      } else {
        sessionStorage.setItem(ACTING_KEY, String(next))
      }
    },

    clear() {
      this.home = null
      this.homeName = ''
      this.homeCode = ''
      this.acting = null
      this.list = []
      sessionStorage.removeItem(ACTING_KEY)
    }
  }
})

export default useTenantStore
