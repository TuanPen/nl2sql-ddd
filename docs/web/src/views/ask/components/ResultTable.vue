<template>
  <div class="result-table">
    <el-table v-if="rows.length" :data="rows" border stripe size="small" style="width: 100%">
      <el-table-column
        v-for="col in columns"
        :key="col"
        :label="labelOf(col)"
        :align="isMetric(col) ? 'right' : 'left'"
        show-overflow-tooltip
      >
        <template #default="{ row }">
          <!-- 数字格式化必须在渲染时做：原始值可能是 12345.678900000001 或 null -->
          <span
            v-if="canDrill(col, row)"
            class="drill-cell"
            :title="'点击下钻：' + row[col] + ' 的构成'"
            @click="$emit('drill', { column: col, value: row[col] })"
          >{{ cellText(row[col]) }}</span>
          <span v-else :class="{ 'num-cell': isMetric(col) }">{{ cellText(row[col]) }}</span>
        </template>
      </el-table-column>
    </el-table>

    <div v-else class="empty">
      没有查询到符合条件的数据
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { cellText, labelOf as labelOfResult, metricColsOf } from '@/utils/result'

const props = defineProps({
  /** 后端 AskResponse / SSE result 事件的 columns / rows / labels 四件套 */
  result: { type: Object, required: true },
  /** 已排好序的行。 */
  rows: { type: Array, required: true },
  /** 可下钻的列（服务端 drillable）；空数组表示这张表不给下钻 */
  drillable: { type: Array, default: () => [] }
})

defineEmits(['drill'])

const columns = computed(() => props.result.columns || [])
const metricCols = computed(() => metricColsOf(props.result))

/** 表头文字。 */
const labelOf = col => labelOfResult(props.result, col)

const isMetric = col => metricCols.value.includes(col)

/** 只有维度列能下钻，且值不能是空。 */
function canDrill(col, row) {
  if (isMetric(col)) return false
  if (!props.drillable.includes(col)) return false
  if (!props.result.drillToken) return false
  const v = row[col]
  return v !== null && v !== undefined
}
</script>

<style scoped>
.result-table {
  margin-top: 4px;
}

.empty {
  padding: 28px 0;
  text-align: center;
  color: #909399;
  font-size: 13px;
  background: #fafafa;
  border-radius: 4px;
}

.num-cell {
  font-variant-numeric: tabular-nums;
}

/* 可下钻的单元格：只加下划线与手型，不加底色 ——
   整列铺底色会让表格看起来像"整列都可选"，而实际是逐行判断的 */
.drill-cell {
  color: #2f5bea;
  cursor: pointer;
  border-bottom: 1px dashed #a9c0f5;
  font-variant-numeric: tabular-nums;
}

.drill-cell:hover {
  background: #f0f5ff;
}
</style>
