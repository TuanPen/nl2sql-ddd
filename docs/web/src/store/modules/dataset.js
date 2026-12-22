import { listDatasets } from '@/api/ask'

const STORAGE_KEY = 'nl2sql-dataset'

/** 当前数据集（业务域）上下文。 */
const useDatasetStore = defineStore('dataset', {
  state: () => ({
    /** 当前域 code，空表示"还没定"（由 load() 决定） */
    code: '',
    /** 可用域列表：[{ code, name, dialect }] */
    list: [],
    loaded: false
  }),
  getters: {
    current: state => state.list.find(d => d.code === state.code) || null,
    /** 一个可用域都没有：新租户会走到这里，页面要给出明确的引导而不是空白 */
    isEmpty: state => state.loaded && state.list.length === 0
  },
  actions: {
    /** 从 URL / localStorage 还原，再拉一次目录做校验（域可能已被下线） */
    async load() {
      const fromUrl = new URLSearchParams(window.location.search).get('dataset')
      const fromStore = localStorage.getItem(STORAGE_KEY)
      this.list = await listDatasets()
      this.loaded = true

      const wanted = fromUrl || fromStore || ''
      // 只有目录里真的存在才采用：被停用的域留在 localStorage 里是实现细节， 但绝不能因此让第一次提问必然失败（表现为"数据集不可见"的 404）
      if (wanted && this.list.some(d => d.code === wanted)) {
        this.code = wanted
      } else {
        this.code = this.list.length ? this.list[0].code : ''
      }
      this.syncUrl()
      return this.code
    },

    /** 切换域。 */
    select(code) {
      this.code = code || ''
      if (this.code) {
        localStorage.setItem(STORAGE_KEY, this.code)
      } else {
        localStorage.removeItem(STORAGE_KEY)
      }
      this.syncUrl()
    },

    /** 把当前域写回地址栏（replace 而不是 push：切域不该产生浏览器历史， 否则用户按"后退"会退到上一个域，看起来像页面在乱跳）。 */
    syncUrl() {
      const url = new URL(window.location.href)
      if (this.code) {
        url.searchParams.set('dataset', this.code)
      } else {
        url.searchParams.delete('dataset')
      }
      window.history.replaceState(window.history.state, '', url.toString())
    }
  }
})

export default useDatasetStore
