<template>
  <div class="ip">
    <div class="ip-head">
      <b>从物理库读到的变更</b>
      <span class="ip-note">只读预览 · 尚未落库</span>
      <span class="ip-spacer" />
      <el-button link size="small" @click="$emit('cancel')">取消</el-button>
      <el-button size="small" type="primary" :disabled="empty" @click="$emit('adopt', result.suggested)">
        采纳并载入编辑器
      </el-button>
    </div>

    <div class="ip-body">
      <div v-if="empty" class="ip-line">物理库与当前元数据一致，没有可导入的内容。</div>
      <div v-for="b in blocks" :key="b.title" v-show="b.items.length" class="ip-line">
        <el-tag size="small" effect="plain">{{ b.items.length }}</el-tag>
        <span>
          <b>{{ b.title }}</b>
          <div class="ip-items">{{ b.items.slice(0, 12).join('、') }}{{ b.items.length > 12 ? ' …' : '' }}</div>
          <div v-if="b.note" class="ip-hint">{{ b.note }}</div>
        </span>
      </div>
    </div>

    <div class="ip-foot">
      采纳只是把它放进编辑器，<b>不会写库</b>；还要点底部「提交」才生效。
      人工填过的业务名、别名、说明、枚举字典会被保留，不会被这次导入覆盖。
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** SchemaIntrospector.Result：{ diff: {...}, suggested: MetaSnapshot } */
  result: { type: Object, required: true }
})
defineEmits(['adopt', 'cancel'])

const d = computed(() => props.result.diff || {})

const blocks = computed(() => [
  { title: '新增表', items: d.value.addedTables || [], note: '' },
  { title: '新增列', items: d.value.addedColumns || [], note: '角色与类型是按列名和数据类型猜的，需要人工核对' },
  {
    title: '物理库已无（保留，不自动删）',
    items: d.value.missingTables || [],
    note: '可能是表被改名，也可能是账号看不到——自动删会连累引用它的指标与示例'
  },
  { title: '元数据里有、物理库读不到的列', items: d.value.missingColumns || [], note: '同上，先确认再手动删' },
  { title: '由外键推导的关系', items: d.value.addedRelations || [], note: '基数（MANY_TO_ONE）需要确认' },
  { title: '候选指标', items: d.value.addedMetrics || [], note: '表达式已生成，口径 baseFilter 必须人工确认' }
])

const empty = computed(() => blocks.value.every(b => !b.items.length))
</script>

<style scoped>
.ip {
  border: 1px solid var(--el-color-primary-light-5);
  border-radius: 6px;
  margin-bottom: 10px;
  background: var(--el-color-primary-light-9);
}
.ip-head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.ip-note,
.ip-hint,
.ip-foot {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.ip-spacer {
  flex: 1;
}
.ip-body {
  max-height: 240px;
  overflow: auto;
}
.ip-line {
  display: flex;
  gap: 8px;
  padding: 6px 12px;
  font-size: 12.5px;
}
.ip-items {
  margin-top: 2px;
  color: var(--el-text-color-regular);
  word-break: break-all;
}
.ip-foot {
  padding: 8px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  line-height: 1.6;
}
</style>
