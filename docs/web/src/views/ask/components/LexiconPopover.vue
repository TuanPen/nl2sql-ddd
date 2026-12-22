<template>
  <!-- 必须 Teleport 到 body：el-card 是 overflow:hidden、el-cardbody 是 overflow:auto。 -->
  <Teleport to="body">
  <div
    v-if="items && items.length"
    class="lex-pop"
    :style="{ left: x + 'px', top: y + 'px' }"
    @mousedown.prevent
  >
    <div
      v-for="(it, i) in items"
      :key="it.w"
      class="lex-item"
      :class="{ active: i === active }"
      @mouseenter="$emit('activate', i)"
      @click="$emit('pick', i)"
    >
      <span class="lex-word">
        <span class="lex-hit">{{ split(it).hit }}</span>
        <span>{{ split(it).pre }}{{ split(it).post }}</span>
      </span>
      <span class="lex-kind">{{ kindLabel(it.k) }}<template v-if="it.h"> · 示例 {{ it.h }} 次</template></span>
    </div>
    <div class="lex-tip">↑↓ 选择 · Tab 采纳 · Esc 关闭</div>
  </div>
  </Teleport>
</template>

<script setup>
/** 输入联想浮层（纯展示）。 */
const props = defineProps({
  items: { type: Array, default: () => [] },
  active: { type: Number, default: 0 },
  x: { type: Number, default: 0 },
  y: { type: Number, default: 0 },
  ctx: { type: String, default: '' }
})

defineEmits(['pick', 'activate'])

const KIND_CN = {
  metric: '指标',
  column: '字段',
  table: '表',
  alias: '别名',
  field: '字段'
}

function kindLabel(k) {
  return KIND_CN[k] || '词'
}

/** 命中片段可能在词中间（打「销售」→「商品销售金额」），所以按 indexOf 切成三段 */
function split(it) {
  const w = it.w || ''
  const idx = props.ctx ? w.indexOf(props.ctx) : -1
  if (idx < 0) {
    return { pre: w, hit: '', post: '' }
  }
  return {
    pre: w.slice(0, idx),
    hit: w.slice(idx, idx + props.ctx.length),
    post: w.slice(idx + props.ctx.length)
  }
}
</script>

<style scoped>
.lex-pop {
  position: fixed;
  z-index: 2100;
  min-width: 240px;
  max-width: 420px;
  padding: 4px 0 0;
  background: var(--el-bg-color-overlay, #fff);
  border: 1px solid var(--el-border-color-light, #e4e7ed);
  border-radius: 6px;
  box-shadow: var(--el-box-shadow-light, 0 2px 12px rgba(0, 0, 0, 0.1));
}

.lex-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 6px 12px;
  font-size: 14px;
  line-height: 20px;
  color: var(--el-text-color-primary, #303133);
  cursor: pointer;
}

.lex-item.active {
  background: var(--el-fill-color-light, #f5f7fa);
}

.lex-word {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 只给用户打的那几个字上色：和电商下拉里"高亮已输入部分"是同一个心思 */
.lex-hit {
  color: var(--el-color-primary, #409eff);
}

.lex-kind {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
}

.lex-tip {
  margin-top: 4px;
  padding: 4px 12px;
  font-size: 12px;
  line-height: 18px;
  color: var(--el-text-color-placeholder, #a8abb2);
  background: var(--el-fill-color-lighter, #fafafa);
  border-top: 1px solid var(--el-border-color-lighter, #ebeef5);
}
</style>
