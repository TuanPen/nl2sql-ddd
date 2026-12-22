<template>
  <!-- spec 为 null 时父级直接不渲染本组件；这里仍留一层防御， 因为"能画"是父级根据 decide() 判的，判据一变就可能拿到 null -->
  <div v-if="spec" class="result-chart">
    <!-- 单图：柱 / 折线 / 环形 -->
    <template v-if="spec.mode === 'single'">
      <div v-if="spec.kind === 'donut' && spec.total" class="chart-caption">
        合计 {{ fullNum(spec.total) }}
      </div>
      <EChart
        :option="spec.option"
        :height="spec.height"
        :clickable="canDrill"
        @pick="onPick"
      />
    </template>

    <!-- 小倍数：每个指标一幅小图，各自一套 y 轴。 -->
    <template v-else>
      <div v-for="(p, i) in spec.panels" :key="'p' + i" class="panel">
        <div class="panel-title">{{ p.label }}</div>
        <EChart
          v-if="!p.empty"
          :option="p.option"
          :height="PANEL_HEIGHT"
          :clickable="canDrill"
          @pick="onPick"
        />
        <!-- 整列都没有值（例如复合结果里所有城市都没有退款单）时给一句说明， 而不是一张空轴 —— 空轴看起来像渲染失败 -->
        <div v-else class="panel-empty">这一列没有可画的数值</div>
      </div>
    </template>

    <div v-if="spec.note" class="viz-note">{{ spec.note }}</div>
    <div v-if="canDrill" class="viz-note">
      点柱子 / 扇区，可以在这一项的范围里继续下钻。
    </div>
  </div>
</template>

<script setup>
import { PANEL_HEIGHT } from '@/utils/chartOption'
import { fullNum } from '@/utils/result'
import EChart from './EChart.vue'

/** 把 buildChartSpec() 的产物画出来。 */
const props = defineProps({
  /** buildChartSpec() 的返回值 */
  spec: { type: Object, default: null },
  /** 可下钻的维度列 */
  dimCol: { type: String, default: '' },
  /** 是否允许点图下钻 */
  canDrill: { type: Boolean, default: false }
})

const emit = defineEmits(['drill'])

/** 点图 → 下钻。 */
function onPick(dataIndex) {
  const d = props.spec && props.spec.data && props.spec.data[dataIndex]
  if (!d || !d.row) return
  const value = d.row[props.dimCol]
  if (value === null || value === undefined) return
  emit('drill', { column: props.dimCol, value })
}
</script>

<style scoped>
.result-chart {
  padding: 4px 0 6px;
}

.chart-caption {
  font-size: 12.5px;
  color: #909399;
  margin: 2px 0 2px 6px;
}

.panel + .panel {
  margin-top: 6px;
}

.panel-title {
  font-size: 12.5px;
  font-weight: 600;
  color: #606266;
  margin: 8px 0 2px 6px;
}

.panel-empty {
  height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #a8abb2;
  font-size: 12.5px;
  background: #fafafa;
  border-radius: 4px;
}

.viz-note {
  font-size: 12px;
  color: #909399;
  margin-top: 8px;
  line-height: 1.7;
}
</style>
