<template>
  <el-card shadow="never" class="blocked-card">
    <div class="head">
      <div class="left">
        <el-tag type="info" size="small">{{ stageText }}</el-tag>
        <b class="title">{{ preview.summary || '这句话我没能理解成一个可执行的查询。' }}</b>
      </div>
      <el-button @click="$emit('reword')">改一下问法</el-button>
    </div>

    <div v-if="preview.blockedReason" class="reason">{{ preview.blockedReason }}</div>

    <!-- 候选问法：点了填回输入框重新提问，不会直接执行 —— 拒答的语义是"我没懂"，让用户按建议重新问一遍，比替他猜一个更好的 -->
    <div v-if="(preview.suggestions || []).length" class="sug">
      <div class="sug-title">要不要这样问？点一下就重新查</div>
      <div class="opts">
        <el-tag
          v-for="(s, i) in preview.suggestions"
          :key="'s' + i"
          class="opt"
          effect="plain"
          @click="$emit('pick', s)"
        >{{ s }}</el-tag>
      </div>
    </div>
  </el-card>
</template>

<script setup>
import { computed } from 'vue'

/** 拒答卡（"没能理解"）。 */
const props = defineProps({
  /** AskPreviewView（blocked=true） */
  preview: { type: Object, required: true }
})

defineEmits(['reword', 'pick'])

/** 与旧前端 dom.js:STAGE_CN 同一张表 */
const STAGE_CN = {
  READ_ONLY: '只读系统',
  UNSUPPORTED: '这个暂时答不了',
  VALIDATE: '没能理解问题',
  COMPILE: '这个问题拼不出查询',
  PLAN_EXPIRED: '确认已过期',
  INPUT: '输入有误',
  NETWORK: '网络异常',
  UNAUTHORIZED: '需要登录',
  DATASET_NOT_FOUND: '数据集不可用',
  NO_DATASET: '还没有可用的数据集'
}

const stageText = computed(() =>
  STAGE_CN[props.preview.blockedStage] || props.preview.blockedStage || '没能理解')
</script>

<style scoped>
.blocked-card {
  margin-top: 14px;
}

.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.head .title {
  margin-left: 8px;
  font-size: 14px;
}

.reason {
  margin-top: 10px;
  font-size: 12.5px;
  color: #909399;
  line-height: 1.7;
}

.sug {
  margin-top: 12px;
}

.sug-title {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 6px;
}

.opts {
  line-height: 2;
}

.opt {
  margin: 0 8px 6px 0;
  cursor: pointer;
}
</style>
