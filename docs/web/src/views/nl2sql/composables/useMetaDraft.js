import { computed, onUnmounted, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import admin, { dsPath } from '@/utils/adminApi'
import { Draft } from '@/utils/metaCore'

/** 「还没有快照」时的空壳。 */
const EMPTY_SNAP = { tables: [], metrics: [], relations: [] }

/** 三个元数据工作台（表与列 / 指标 / 关系）的公共装载逻辑。 */
export function useMetaDraft(dsRef) {
  const draft = shallowRef(null)
  const loading = ref(false)
  const error = ref('')
  /** 版本号：draft 每次通知就 +1，页面里的 computed 依赖它 */
  const ver = ref(0)
  let off = null

  async function load() {
    const ds = dsRef.value
    if (!ds) {
      draft.value = null
      return
    }
    loading.value = true
    error.value = ''
    try {
      const view = await admin.get(dsPath(ds) + '/meta')
      const d = new Draft(ds, view, {
        // 409 的"要不要覆盖"必须由人回答。
        confirm: msg => ElMessageBox.confirm(msg, '他人已修改', {
          type: 'warning',
          confirmButtonText: '覆盖',
          cancelButtonText: '放弃我的改动'
        }).then(() => true).catch(() => false)
      })
      if (off) off()
      off = d.subscribe(() => { ver.value++ })
      d.restore()
      draft.value = d
    } catch (e) {
      draft.value = null
      error.value = e.message + (e.hint ? ' · ' + e.hint : '')
    } finally {
      loading.value = false
    }
  }

  watch(dsRef, load, { immediate: true })
  onUnmounted(() => { if (off) off() })

  const snap = computed(() => {
    ver.value
    const d = draft.value
    if (!d) return EMPTY_SNAP
    /** reactive 不是为了"响应式改数据"，是让原地改属性也能触发重渲染。 */
    return reactive(d.snap)
  })

  const summary = computed(() => {
    ver.value
    return draft.value ? draft.value.summary : { changes: [], count: 0, willReindex: false, mode: 'none' }
  })

  return { draft, loading, error, ver, snap, summary, reload: load }
}
