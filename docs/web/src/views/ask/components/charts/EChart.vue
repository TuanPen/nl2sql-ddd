<template>
  <div ref="host" class="echart-host" :style="{ height: height + 'px' }" />
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
// 按需引入（不是 import * as echarts from 'echarts'）：完整包 1MB+， 而这里只需要三种图 + 网格 + 提示框 + 图例。
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([
  BarChart, LineChart, PieChart,
  GridComponent, LegendComponent, TooltipComponent,
  CanvasRenderer
])

/** ECharts 的最小封装：只负责生命周期与尺寸，不负责配置。 */
const props = defineProps({
  /** 完整的 ECharts option */
  option: { type: Object, required: true },
  height: { type: Number, default: 300 },
  /** 是否允许点击（只有能下钻时才打开，否则鼠标变成手型会误导） */
  clickable: { type: Boolean, default: false }
})

const emit = defineEmits(['pick'])

const host = ref(null)
let chart = null
let ro = null

function render() {
  if (!chart || !props.option) return
  // notMerge=true：换结果时旧的 series 必须被彻底替换。
  chart.setOption(props.option, true)
}

onMounted(() => {
  chart = echarts.init(host.value, null, { renderer: 'canvas' })
  render()
  chart.on('click', p => {
    if (!props.clickable) return
    // 只交出 dataIndex：调用方拿它回查原始行。
    emit('pick', p.dataIndex)
  })
  // 侧边栏折叠 / 窗口缩放都会改变容器宽度，而 canvas 不会自己重排
  if (typeof ResizeObserver !== 'undefined') {
    ro = new ResizeObserver(() => chart && chart.resize())
    ro.observe(host.value)
  }
})

watch(() => props.option, render, { deep: true })

onBeforeUnmount(() => {
  if (ro) {
    ro.disconnect()
    ro = null
  }
  if (chart) {
    chart.dispose()
    chart = null
  }
})
</script>

<style scoped>
.echart-host {
  width: 100%;
}
</style>
