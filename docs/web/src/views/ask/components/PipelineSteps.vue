<template>
  <div class="pipe">
    <template v-for="(s, i) in steps" :key="s.key">
      <div v-if="i" class="bar" :class="{ done: i <= activeIndex }" />
      <div class="step" :class="stateOf(i)">
        <div class="ball">{{ i + 1 }}</div>
        <div class="lbl">{{ s.label }}</div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed } from 'vue'

/** 进度条。 */
const props = defineProps({
  /** 当前阶段名：recall / ir / validate / sql / result / answer / cache */
  stage: { type: String, default: '' },
  /** 已经收尾（done 或 error）：全部置灰为完成，不再有"进行中" */
  finished: { type: Boolean, default: false },
  /** 收尾于失败：停在当前格并标红，而不是假装全绿 */
  failed: { type: Boolean, default: false },
  /** 执行通道：null（IR 通道 A）/ 'freeform'（模型直接写 SQL） */
  channel: { type: String, default: null }
})

const IR_STEPS = [
  { key: 'recall', label: '召回' },
  { key: 'ir', label: '生成IR' },
  { key: 'validate', label: '校验' },
  { key: 'sql', label: '编译' },
  { key: 'result', label: '执行' },
  { key: 'answer', label: '回答' }
]

const FREEFORM_STEPS = [
  { key: 'recall', label: '召回' },
  { key: 'sql', label: '生成SQL' },
  { key: 'result', label: '执行' },
  { key: 'answer', label: '回答' }
]

const steps = computed(() => (props.channel === 'freeform' ? FREEFORM_STEPS : IR_STEPS))

const activeIndex = computed(() => {
  if (props.finished && !props.failed) return steps.value.length
  return steps.value.findIndex(s => s.key === props.stage)
})

function stateOf(i) {
  const a = activeIndex.value
  if (a === steps.value.length) return 'done'
  if (i < a) return 'done'
  if (i === a) return props.failed ? 'fail' : 'active'
  return ''
}
</script>

<style scoped>
.pipe {
  display: flex;
  align-items: center;
  margin: 14px 0 4px;
  flex-wrap: wrap;
}

.step {
  display: flex;
  flex-direction: column;
  align-items: center;
  opacity: 0.45;
  transition: opacity 0.2s;
}

.step.active,
.step.done {
  opacity: 1;
}

.ball {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: #e4e7ed;
  color: #909399;
  font-size: 12px;
  line-height: 22px;
  text-align: center;
  font-weight: 600;
}

.step.active .ball {
  background: #2f5bea;
  color: #fff;
  box-shadow: 0 0 0 3px rgba(47, 91, 234, 0.15);
}

.step.done .ball {
  background: #d1fae5;
  color: #0f9d58;
}

.step.fail .ball {
  background: #fee2e2;
  color: #b91c1c;
}

.lbl {
  margin-top: 4px;
  font-size: 11.5px;
  color: #606266;
  white-space: nowrap;
}

.bar {
  width: 32px;
  height: 2px;
  background: #e4e7ed;
  margin: 0 4px 18px;
}

.bar.done {
  background: #0f9d58;
}
</style>
