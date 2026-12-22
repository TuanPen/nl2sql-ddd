<template>
  <div class="trace">
    <div class="trace-head" @click="open = !open">
      <span class="caret">{{ open ? '▾' : '▸' }}</span>
      <span class="t">执行过程</span>
      <el-tag size="small" effect="plain" type="info">debug</el-tag>
      <span class="spacer" />
      <span class="peek">{{ peek }}</span>
    </div>

    <div v-show="open" class="trace-body">
      <div v-for="(b, i) in sqlBlocks" :key="'s' + i" class="blk">
        <div class="blk-head">
          <b>SQL</b>
          <span v-if="b.label" class="sub">{{ b.label }}</span>
          <span class="spacer" />
          <el-button link type="primary" size="small" @click="copy(b.text)">复制</el-button>
        </div>
        <pre class="code sql">{{ b.text }}</pre>
        <div v-if="b.params" class="params">参数 {{ b.params }}</div>
      </div>
      <!-- 没有 SQL 块有两种完全不同的原因，不能共用一句文案： ① 真的没执行（召回/校验阶段就停了）； ② 执行了，但部署把 SQL 明细关了（expose-sql=false）。 -->
      <div v-if="!sqlBlocks.length" class="sub">{{ emptySqlText }}</div>

      <el-collapse v-if="irBlocks.length" class="subs">
        <el-collapse-item
          v-for="(b, i) in irBlocks"
          :key="'i' + i"
          :name="'i' + i"
          :title="b.label ? 'IR · ' + b.label : 'IR'"
        >
          <div class="blk-head">
            <span class="spacer" />
            <el-button link type="primary" size="small" @click="copy(b.text)">复制</el-button>
          </div>
          <pre class="code">{{ b.text }}</pre>
        </el-collapse-item>
      </el-collapse>

      <el-collapse v-if="moreBlocks.length" class="subs">
        <el-collapse-item v-for="(b, i) in moreBlocks" :key="'m' + i" :name="'m' + i" :title="b.title">
          <pre class="code">{{ b.text }}</pre>
        </el-collapse-item>
      </el-collapse>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'

/** 问答的执行过程（SQL / IR / 召回 / 校验）。 */
const props = defineProps({
  /** { recall, ir[], validate[], sql[], sqlHidden }，来自 useAskStream */
  trace: { type: Object, required: true }
})

const open = ref(false)

const pretty = v => {
  try {
    return JSON.stringify(v, null, 2)
  } catch (e) {
    return String(v)
  }
}

/** 命名参数 → p0=2025-01-01, p1=2026-01-01。 */
const paramText = p => {
  const named = (p && p.named) || null
  if (!named || !Object.keys(named).length) return ''
  return Object.entries(named)
    .map(([k, v]) => k + '=' + (typeof v === 'string' ? v : JSON.stringify(v)))
    .join(', ')
}

/** 复合计划按段各推一次，detail 里带 plan/total；单计划没有这两个字段 */
const segLabel = d => (d && d.plan ? `第 ${d.plan}/${d.total} 段` : '')

/** SQL 来源标记。 */
const sqlLabel = d => (d && d.channel === 'freeform'
  ? '模型生成（未套用指标口径）'
  : segLabel(d))

const sqlBlocks = computed(() =>
  (props.trace.sql || [])
    .map(s => ({ label: sqlLabel(s), text: (s && s.sql) || '', params: paramText(s && s.params) }))
    .filter(b => b.text))

const irBlocks = computed(() =>
  (props.trace.ir || []).map(i => {
    const inner = i && i.ir !== undefined ? i.ir : i
    const label = i && i.plan ? segLabel(i) + (i.label ? ' · ' + i.label : '') : ''
    return { label, text: pretty(inner) }
  }))

const moreBlocks = computed(() => {
  const out = []
  if (props.trace.recall) out.push({ title: '召回', text: pretty(props.trace.recall) })
  if ((props.trace.validate || []).length) out.push({ title: '校验', text: pretty(props.trace.validate) })
  return out
})

const peek = computed(() => {
  const first = sqlBlocks.value[0]
  if (first) return first.text.replace(/\s+/g, ' ').slice(0, 90)
  // 收起时也要能看出"是没跑"还是"跑了但看不到语句"：两者该不该点开完全不同
  return props.trace.sqlHidden ? 'SQL 明细未展示（部署配置关闭）' : ''
})

/** 没有 SQL 块时说什么。 */
const emptySqlText = computed(() => (props.trace.sqlHidden
  ? 'SQL 已生成并执行；当前部署不展示语句明细（含表名列名）。本机排障可设 NL2SQL_ASK_EXPOSE_SQL=true 打开。'
  : '这次没有执行 SQL（在召回或校验阶段就停了）'))

async function copy(text) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch (e) {
    ElMessage.warning('浏览器不允许写剪贴板，请手动选中复制')
  }
}
</script>

<style scoped>
.trace {
  margin-top: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-blank);
}
.trace-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  cursor: pointer;
  font-size: 12.5px;
  user-select: none;
}
.trace-head:hover {
  background: var(--el-fill-color-light);
}
.caret {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
.t {
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.peek {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.trace-body {
  padding: 0 10px 10px;
}
.blk {
  margin-top: 8px;
}
.blk-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
  font-size: 12.5px;
}
.code {
  margin: 0;
  padding: 8px 10px;
  max-height: 280px;
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre;
  background: var(--el-fill-color-light);
  border-radius: 4px;
}
/* SQL 往往是一整行（编译器不换行），不折行只能横向滚着读 */
.code.sql {
  white-space: pre-wrap;
  word-break: break-word;
}
.params {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  word-break: break-all;
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}
.subs {
  margin-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
}
.subs :deep(.el-collapse-item__header) {
  font-size: 12.5px;
  height: 32px;
  line-height: 32px;
}
</style>
