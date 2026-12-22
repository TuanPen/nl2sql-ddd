<template>
  <div class="fb">
    <span class="fb-label">这条结果有问题？</span>
    <el-button
      v-for="v in VERDICTS"
      :key="v.key"
      size="small"
      :type="picked === v.key ? 'primary' : 'default'"
      :disabled="sending"
      @click="send(v.key)"
    >{{ v.label }}</el-button>
    <span class="fb-msg" :class="{ bad: failed }">{{ msg }}</span>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { feedback } from '@/api/ask'

/** 结果反馈。 */
const props = defineProps({
  /** 问答日志 id：没有它就不能反馈 */
  queryLogId: { type: Number, default: null }
})

const VERDICTS = [
  { key: 'WRONG_ANSWER', label: '答错了' },
  { key: 'WRONG_CALIBER', label: '口径不对' },
  { key: 'TOO_SLOW', label: '太慢' },
  { key: 'GOOD', label: '有用' }
]

const picked = ref('')
const msg = ref('')
const failed = ref(false)
const sending = ref(false)

async function send(verdict) {
  if (!props.queryLogId || sending.value) return
  sending.value = true
  failed.value = false
  try {
    await feedback(props.queryLogId, verdict)
    picked.value = verdict
    msg.value = '已记录，谢谢'
  } catch (e) {
    failed.value = true
    msg.value = e && e.stage === 'NETWORK' ? '网络异常，反馈没提交成功' : '反馈没提交成功'
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.fb {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed #ebeef5;
}

.fb-label {
  font-size: 12.5px;
  color: #909399;
}

.fb-msg {
  font-size: 12.5px;
  color: #0f9d58;
}

.fb-msg.bad {
  color: #b91c1c;
}
</style>
