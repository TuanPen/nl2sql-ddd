<template>
  <!-- 当前租户显示 + （仅平台超管）切换。 -->
  <div class="tenant-switch">
    <template v-if="tenantStore.canSwitch">
      <el-dropdown trigger="click" @command="onSwitch">
        <span class="tenant-chip is-switchable">
          <svg-icon icon-class="tree" class="chip-icon" />
          {{ tenantStore.currentName }}
          <el-icon class="chip-arrow"><ArrowDown /></el-icon>
        </span>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="0" :disabled="tenantStore.current === 0">
              平台视角
            </el-dropdown-item>
            <el-dropdown-item divided disabled>切换到租户</el-dropdown-item>
            <el-dropdown-item
              v-for="t in tenantStore.list"
              :key="t.id"
              :command="String(t.id)"
              :disabled="t.status !== '0'"
            >
              {{ t.name }}
              <span class="dd-code">{{ t.code }}</span>
              <span v-if="t.status !== '0'" class="dd-off">已停用</span>
            </el-dropdown-item>
            <!-- 租户管理页是 hidden 路由（不进侧栏），入口放这里：能切租户的人才该建租户 -->
            <el-dropdown-item divided command="manage">管理租户…</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </template>

    <!-- 普通用户：只显示，不给下拉（他们的归属租户登录后永不变） -->
    <span v-else-if="tenantStore.home !== null" class="tenant-chip">
      <svg-icon icon-class="tree" class="chip-icon" />
      {{ tenantStore.currentName }}
    </span>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown } from '@element-plus/icons-vue'
import useTenantStore from '@/store/modules/tenant'

/** 租户切换器。 */
const tenantStore = useTenantStore()
const router = useRouter()

function onSwitch (command) {
  if (command === 'manage') {
    /** 租户管理是平台视角专属（meta.platformOnly，后端也要求 acting=0）。 */
    if (tenantStore.current !== 0) {
      ElMessageBox.confirm(
        '租户管理只在「平台视角」下可用，当前停留在某个租户的视角里。要切回平台视角并打开吗？',
        '需要平台视角',
        { confirmButtonText: '切回并打开', cancelButtonText: '取消', type: 'warning' }
      ).then(() => {
        tenantStore.switchTo(0)
        // 走 assign 而不是 reload：目标页是确定的，重载当前页会多闪一次
        window.location.assign('/nl2sql/tenant')
      }).catch(() => {})
      return
    }
    router.push('/nl2sql/tenant')
    return
  }
  return doSwitch(Number(command))
}

async function doSwitch (id) {
  // 下拉项的 command 是字符串，解析失败会得到 NaN。
  if (!Number.isFinite(id) || id < 0) return
  if (id === tenantStore.current) return

  const hit = tenantStore.list.find(t => t.id === id)
  const target = id === 0 ? '平台视角' : ((hit && hit.name) || ('租户 ' + id))
  try {
    await ElMessageBox.confirm(
      `切换到「${target}」后页面会重新加载，之后看到的都是该租户的数据。`,
      '切换租户',
      { confirmButtonText: '切换', cancelButtonText: '取消', type: 'warning' }
    )
  } catch (e) {
    return
  }
  tenantStore.switchTo(id)
  ElMessage.success('已切换到 ' + target)
  // 给提示留一帧再重载，否则消息来不及看见
  setTimeout(() => window.location.reload(), 300)
}
</script>

<style scoped>
/* 这个组件在 Navbar 里带着 right-menu-item 类，那条通用规则会把它拉成 inline-block。
   覆盖写在 Navbar 的 .right-menu 里（同一份样式、写在通用规则之后），这里只声明意图。 */
.tenant-switch {
  display: inline-flex;
  align-items: center;
  height: 100%;
  line-height: normal;
}

.tenant-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  font-size: 13px;
  line-height: 1.4;
  color: #606266;
  background: #f4f4f5;
  border-radius: 12px;
  white-space: nowrap;
}

.tenant-chip.is-switchable {
  cursor: pointer;
  color: #409eff;
  background: #ecf5ff;
}

.chip-icon {
  width: 13px;
  height: 13px;
}

.chip-arrow {
  font-size: 12px;
}

.dd-code {
  margin-left: 8px;
  color: #a8abb2;
  font-size: 12px;
}

.dd-off {
  margin-left: 8px;
  color: #f56c6c;
  font-size: 12px;
}
</style>
