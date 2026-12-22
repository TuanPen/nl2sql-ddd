<template>
  <div class="wb">
    <div class="wb-head">
      <h2 class="wb-title">
        {{ title }}
        <code class="wb-ds">{{ ds }}</code>
      </h2>
    </div>

    <div class="wb-toolbar">
      <el-select
        :model-value="ds"
        size="small"
        class="wb-ds-select"
        filterable
        @update:model-value="v => $emit('update:ds', v)"
      >
        <el-option v-for="d in datasets" :key="d.code" :label="d.code + ' · ' + (d.name || '')" :value="d.code" />
      </el-select>

      <el-button size="small" :loading="busy.introspect" @click="doIntrospect">从物理库生成</el-button>
      <el-button size="small" :loading="busy.validate" @click="doValidate">校验</el-button>
      <el-button size="small" :loading="busy.reload" @click="reload">重新载入</el-button>

      <span class="wb-spacer" />
      <span class="wb-stats">{{ statsText }}</span>
    </div>

    <el-alert
      v-if="draft.restored && summary.count"
      class="wb-draft-banner"
      type="warning"
      :closable="false"
      show-icon
    >
      <template #title>
        已恢复上次未提交的草稿（{{ summary.count }} 项改动<template v-if="savedAtText">，{{ savedAtText }} 保存</template>，未写入数据库）
        <el-button link type="primary" size="small" @click="dropDraft">丢弃草稿</el-button>
      </template>
    </el-alert>

    <!-- 跨标签页提示。 -->
    <el-alert
      v-if="otherTab"
      class="wb-draft-banner"
      type="error"
      show-icon
      @close="otherTab = null"
    >
      <template #title>
        <template v-if="otherTab.cleared">
          另一个标签页已提交或丢弃了这个域的草稿，本页的快照可能已过期。
          <el-button link type="primary" size="small" @click="reload">重新载入</el-button>
        </template>
        <template v-else>
          另一个标签页也在编辑这个域（最近保存 {{ clock(otherTab.at) }}）。两边各提交一次会互相覆盖，建议只保留一个标签页。
        </template>
      </template>
    </el-alert>

    <ProblemsPanel v-if="problems && !problemsClosed" :report="problems" @close="problemsClosed = true" />

    <IntrospectPanel
      v-if="introspectResult"
      :result="introspectResult"
      @adopt="adoptIntrospect"
      @cancel="introspectResult = null"
    />

    <div class="wb-body">
      <div class="wb-col wb-col-nav">
        <slot name="nav" />
      </div>
      <div class="wb-col wb-col-mid">
        <slot name="mid" />
      </div>
      <div class="wb-col wb-col-side">
        <slot name="side" />
      </div>
    </div>

    <!-- 提交栏。 -->
    <div v-if="summary.count" class="wb-subbar">
      <span class="wb-sub-n">待提交 <b>{{ summary.count }}</b> 项</span>
      <el-tag :type="summary.willReindex ? 'warning' : 'info'" size="small" effect="plain">
        {{ summary.willReindex ? '将重建向量索引' : '不重建索引' }}
      </el-tag>
      <span class="wb-sub-mode">{{ modeText }}</span>
      <span class="wb-spacer" />
      <el-button size="small" @click="drawer = true">查看改动</el-button>
      <el-button size="small" @click="revertAll">撤销全部</el-button>
      <el-button size="small" type="primary" :loading="busy.submit" @click="submit">提交</el-button>
    </div>

    <el-drawer v-model="drawer" title="待提交改动" size="520px">
      <div v-for="c in summary.changes" :key="c.id" class="chg">
        <div class="chg-head">
          <el-tag :type="CHANGE_TONE[c.action]" size="small" effect="dark">{{ ACTION_TEXT[c.action] }}</el-tag>
          <span class="chg-kind">{{ KIND_TEXT[c.kind] }}</span>
          <code class="chg-key">{{ c.key }}</code>
          <span class="wb-spacer" />
          <el-button link type="danger" size="small" @click="revertOne(c.id)">撤销</el-button>
        </div>
        <div v-for="f in c.fields" :key="f.name" class="chg-field">
          <span class="chg-k">{{ f.label }}</span>
          <!-- 显示折叠到 60 字（抽屉只有 520px），但 title 里给全文： 说明/口径这类字段上百字很常见，只显示前 60 字会让人以为存进去的也被截断了。 -->
          <span class="chg-v old" :title="fmtVal(f.from, 0)">{{ fmtVal(f.from) }}</span>
          <span class="chg-arrow">→</span>
          <span class="chg-v new" :title="fmtVal(f.to, 0)">{{ fmtVal(f.to) }}</span>
        </div>
      </div>
      <template #footer>
        <div class="chg-foot">
          {{ summary.willReindex
            ? '这次提交会重建向量索引，几百条 chunk 需要几秒。'
            : '这次提交只改口径/文案的 DB 值，不触碰向量索引。' }}
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import admin, { dsPath } from '@/utils/adminApi'
import {
  stripRid, fmtVal, ACTION_TEXT, KIND_TEXT, CHANGE_TONE,
  draftStorageKey, countByKind
} from '@/utils/metaCore'
import ProblemsPanel from './ProblemsPanel.vue'
import IntrospectPanel from './IntrospectPanel.vue'

const props = defineProps({
  draft: { type: Object, required: true },
  ds: { type: String, required: true },
  datasets: { type: Array, default: () => [] },
  title: { type: String, required: true },
  /** 顶部右侧的一行统计（"9 表 · 337 列 · …"），由页面算，Workbench 不猜 */
  stats: { type: String, default: '' }
})

const emit = defineEmits(['update:ds', 'reload', 'saved', 'changed'])

const busy = reactive({ submit: false, reload: false, validate: false, introspect: false })
const drawer = ref(false)
const introspectResult = ref(null)
/** 面板收起是本地 UI 状态：draft.problems 是数据，收起不是"把校验结果删掉" */
const problemsClosed = ref(false)

/** Draft 是普通类，不是响应式对象 —— 它的 summary 变了 Vue 看不见。 */
const ver = ref(0)
props.draft.subscribe(() => { ver.value++ })

const summary = computed(() => {
  ver.value
  return props.draft.summary
})
const problems = computed(() => {
  ver.value
  return props.draft.problems
})

/** Draft 不是响应式对象，它内部改 problems 时 Vue 看不见 —— 提交/校验之后 必须手动 +1，否则"有 3 个错误"的结果永远不会出现在页面上（而控制台的 错误提示是弹了的。 */
function bump() {
  ver.value++
}

// 草稿时间 / 跨标签页

/** 另一个标签页对同一域的最新动作：{ at, cleared } / null */
const otherTab = ref(null)

const clock = ts => (ts ? new Date(ts).toLocaleTimeString('zh-CN', { hour12: false }) : '')

/** 草稿上次落本地的时刻。 */
const savedAtText = computed(() => {
  ver.value
  return clock(props.draft.savedAt)
})

/** storage 事件只在别的标签页写入时触发（本页写入不触发），正好是我们要的方向。 */
function onStorage(e) {
  if (e.key !== draftStorageKey(props.ds)) return
  if (!e.newValue) {
    otherTab.value = { at: Date.now(), cleared: true }
    return
  }
  let at = Date.now()
  try {
    const d = JSON.parse(e.newValue)
    if (d && d.at) at = d.at
  } catch (err) {
    // 见上：内容坏了不影响"有人也在改"这个事实
  }
  otherTab.value = { at, cleared: false }
}

onMounted(() => window.addEventListener('storage', onStorage))
onUnmounted(() => window.removeEventListener('storage', onStorage))

/** 顶部统计按已加载的快照现算。 */
const statsText = computed(() => {
  const d = props.draft
  const v = (d && d.snap) || (d && d.view)
  if (!v || !Array.isArray(v.tables)) {
    return props.stats || '— 表 · — 列 · — 指标 · — 关系'
  }
  const tables = v.tables.length
  const columns = v.tables.reduce((n, t) => n + (Array.isArray(t.columns) ? t.columns.length : 0), 0)
  const metrics = Array.isArray(v.metrics) ? v.metrics.length : 0
  const relations = Array.isArray(v.relations) ? v.relations.length : 0
  return props.stats || `${tables} 表 · ${columns} 列 · ${metrics} 指标 · ${relations} 关系`
})

const modeText = computed(() => {
  const m = summary.value.mode
  if (m === 'columns') return '只改列文案，批量写入'
  if (m === 'metrics') return '只改指标，批量写入'
  return '含结构/关系改动，整域提交'
})

function dropDraft() {
  props.draft.restored = false
  props.draft.revertAll()
  emit('changed')
}

function revertOne(id) {
  props.draft.revert(id)
  // 撤销必须让右栏跟着回退。
  emit('changed')
}

async function revertAll() {
  try {
    await ElMessageBox.confirm('撤销全部未提交的改动？', '确认', { type: 'warning' })
  } catch (e) {
    return
  }
  props.draft.revertAll()
  emit('changed')
}

async function reload() {
  if (summary.value.count) {
    try {
      await ElMessageBox.confirm('重新载入会丢弃未提交的改动，继续？', '确认', { type: 'warning' })
    } catch (e) {
      return
    }
  }
  busy.reload = true
  try {
    await props.draft.reload()
    otherTab.value = null
    emit('reload')
    ElMessage.success('已重新载入')
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    busy.reload = false
  }
}

/** 提交前拦截。 */
async function submit() {
  const s = summary.value
  const digest = countByKind(s).map(g => {
    const bits = []
    if (g.add) bits.push('新增 ' + g.add)
    if (g.update) bits.push('修改 ' + g.update)
    if (g.remove) bits.push('删除 ' + g.remove)
    return `${g.label}：${bits.join(' / ')}`
  }).join('；')

  // 用内联样式而不是 scoped class：ElMessageBox 挂在 body 上，组件自己的 scoped 样式够不到它。
  try {
    await ElMessageBox.confirm(
      `<div>
        <p style="margin:0 0 6px">即将提交 <b>${s.count}</b> 项改动</p>
        <p style="margin:0 0 4px;color:var(--el-text-color-regular);font-size:12.5px">${digest}</p>
        <p style="margin:0 0 4px;color:var(--el-text-color-secondary);font-size:12.5px">提交方式：${modeText.value}</p>
        <p style="margin:0;color:${s.willReindex ? 'var(--el-color-warning)' : 'var(--el-text-color-secondary)'};font-size:12.5px">
          ${s.willReindex ? '索引：将重建向量索引，几百条 chunk 需要几秒' : '索引：不触碰向量索引'}</p>
      </div>`,
      '确认提交',
      {
        type: s.willReindex ? 'warning' : 'info',
        dangerouslyUseHTMLString: true,
        // 外层触发按钮也叫「提交」：同名会让用户（和自动化探针）分不清点的是哪一个。
        confirmButtonText: '确认提交',
        cancelButtonText: '再看看'
      })
  } catch (e) {
    return // 取消：什么都不做，草稿原样留着
  }

  busy.submit = true
  try {
    const r = await props.draft.submit()
    if (r.ok) {
      let msg = '已提交'
      if (r.res && r.res.reindexed) msg = `已提交，索引重建 ${r.res.chunks} 条`
      else if (r.res && r.res.updated) msg = `已提交 ${r.res.updated} 项，未重建索引`
      if (r.res && r.res.warning) msg += '（' + r.res.warning + '）'
      ElMessage.success(msg)
      problemsClosed.value = false
      otherTab.value = null
      bump()
      emit('saved')
    } else if (r.report) {
      problemsClosed.value = false
      bump()
      ElMessage.error(`有 ${r.report.errors.length} 个错误，未提交`)
    } else if (r.error) {
      ElMessage.error(r.error.message)
    }
    // aborted：用户在 409 弹窗里选了"不覆盖"，什么都不用做
  } finally {
    busy.submit = false
  }
}

/** 从物理库读结构。 */
async function doIntrospect() {
  busy.introspect = true
  try {
    introspectResult.value = await admin.post(`${dsPath(props.ds)}/meta/introspect`)
  } catch (e) {
    ElMessage.error(e.message)
    if (e.hint) ElMessage.warning(e.hint)
  } finally {
    busy.introspect = false
  }
}

function adoptIntrospect(suggested) {
  props.draft.replace(suggested)
  introspectResult.value = null
  emit('reload')
  ElMessage.success('已载入编辑器。检查后点底部「提交」写入。')
}

async function doValidate() {
  busy.validate = true
  try {
    const report = await admin.post(`${dsPath(props.ds)}/meta/validate`, stripRid(props.draft.snap))
    props.draft.problems = report
    problemsClosed.value = false
    bump()
    ElMessage[report.errors.length ? 'error' : 'success'](
      report.errors.length ? `有 ${report.errors.length} 个错误` : '校验通过')
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    busy.validate = false
  }
}

watch(() => props.ds, () => {
  introspectResult.value = null
  drawer.value = false
})

// 三个按钮的动作都在本组件里：三个工作台的长相必须一样， 否则用户要记"这一页的校验在哪、那一页的重载在哪"。
defineExpose({ doIntrospect, doValidate, reload })
</script>

<style scoped>
.wb {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}
.wb-head {
  padding: 4px 0 0;
}
.wb-title {
  margin: 0 0 4px;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.wb-ds {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
  margin-left: 6px;
}
.wb-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}
.wb-ds-select {
  width: 220px;
}
.wb-spacer {
  flex: 1;
}
.wb-stats {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.wb-draft-banner {
  margin-bottom: 10px;
}
.wb-body {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 210px minmax(0, 1fr) 340px;
  gap: 10px;
  padding-bottom: 8px;
}
.wb-col {
  min-height: 0;
  overflow: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
}
.wb-col-nav {
  padding: 8px;
}
.wb-col-mid {
  padding: 8px;
}
.wb-col-side {
  padding: 10px;
}
.wb-subbar {
  position: sticky;
  bottom: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  background: var(--el-bg-color-overlay);
  border-top: 1px solid var(--el-border-color);
  box-shadow: 0 -2px 10px rgb(0 0 0 / 6%);
  border-radius: 6px 6px 0 0;
}
.wb-sub-n {
  font-size: 13px;
}
.wb-sub-mode {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.chg {
  border-bottom: 1px dashed var(--el-border-color-lighter);
  padding: 8px 0;
}
.chg-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.chg-kind {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.chg-key {
  font-size: 12px;
  color: var(--el-text-color-primary);
}
.chg-field {
  display: flex;
  align-items: baseline;
  gap: 6px;
  padding: 2px 0 2px 6px;
  font-size: 12px;
}
.chg-k {
  width: 72px;
  color: var(--el-text-color-secondary);
  flex: none;
}
.chg-v {
  word-break: break-all;
}
.chg-v.old {
  color: var(--el-text-color-secondary);
  text-decoration: line-through;
}
.chg-v.new {
  color: var(--el-color-danger);
}
.chg-arrow {
  color: var(--el-text-color-placeholder);
}
.chg-foot {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
