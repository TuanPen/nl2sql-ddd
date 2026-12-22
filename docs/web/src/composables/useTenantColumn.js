import { computed } from 'vue'
import useTenantStore from '@/store/modules/tenant'

/** 平台视角下的「租户」列/筛选项。 */
export default function useTenantColumn() {
  const tenant = useTenantStore()

  /** 真·平台视角：既要是超管，又要没切到具体租户 */
  const isPlatformView = computed(() => tenant.isSuperAdmin && tenant.current === 0)

  /** 租户下拉的选项（筛选用） */
  const tenantList = computed(() => tenant.list)

  /** 租户 id → 显示名。 */
  function tenantLabel(id) {
    if (id === null || id === undefined || Number(id) === 0) return '平台'
    const hit = tenant.list.find(t => t.id === Number(id))
    return hit ? hit.name : '#' + id
  }

  /** 首次进页面时把租户清单拉起来（只有超管才拉得到，普通租户账号静默跳过） */
  async function ensureTenantList() {
    if (!tenant.isSuperAdmin || tenant.list.length) return
    await tenant.loadList().catch(() => {})
  }

  return { isPlatformView, tenantList, tenantLabel, ensureTenantList }
}
