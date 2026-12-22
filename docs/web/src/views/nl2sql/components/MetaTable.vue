<template>
  <div class="mt">
    <el-table
      v-bind="$attrs"
      :data="rows"
      :size="dense ? 'small' : 'default'"
      :border="dense"
      :stripe="dense"
      :height="height"
      :empty-text="emptyText"
    >
      <slot />
    </el-table>
    <div v-if="showCount" class="mt-count">共 {{ rows.length }} 行</div>
  </div>
</template>

<script setup>
/** 统一的表格形态。 */
defineProps({
  rows: { type: Array, default: () => [] },
  height: { type: [String, Number], default: undefined },
  emptyText: { type: String, default: '暂无数据' },
  showCount: { type: Boolean, default: false },
  /** 紧凑模式（小字号 + 边框 + 斑马纹）。 */
  dense: { type: Boolean, default: false }
})
</script>

<style scoped>
.mt-count {
  padding: 4px 2px 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: right;
}
</style>
