import admin from '@/utils/adminApi'

/** 管理台的共享状态（旧前端 admin/app.js 里的 state + ensureDatasets）。 */
const useMetaStore = defineStore('meta', {
  state: () => ({
    datasets: [],
    datasources: [],
    /** 变更信号。 */
    revision: null,
    /** 是否有未提交改动（只用于顶栏小圆点，真正的判定在 Draft.summary） */
    dirty: false
  }),

  getters: {
    /** 只保留 active 的数据集：停用的域不该出现在"去编辑"的入口里 */
    activeDatasets: state => state.datasets.filter(d => d.status === 'active'),
    datasetCodes: state => state.datasets.map(d => d.code)
  },

  actions: {
    async ensureDatasets(force = false) {
      if (this.datasets.length && !force) return this.datasets
      this.datasets = await admin.get('/datasets')
      return this.datasets
    },

    async ensureDatasources(force = false) {
      if (this.datasources.length && !force) return this.datasources
      this.datasources = await admin.get('/datasources')
      return this.datasources
    },

    /** 变更信号。 */
    async loadRevision() {
      try {
        const r = await admin.get('/revision')
        this.revision = r.stamp
      } catch (e) {
        this.revision = null
      }
      return this.revision
    },

    /** 写完一个东西之后调它：清单与 revision 一起失效，避免"清单新了信号旧了" */
    async refresh() {
      await Promise.all([
        this.ensureDatasets(true),
        this.ensureDatasources(true),
        this.loadRevision()
      ])
    }
  }
})

export default useMetaStore
