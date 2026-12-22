<template>
  <el-dialog
    v-model="visible"
    title="问答日志明细"
    width="900px"
    class="log-detail-dialog"
    append-to-body
    :close-on-click-modal="false"
  >
    <div v-if="loading" class="page-note">正在读取日志 #{{ logId }}…</div>

    <el-alert v-else-if="error" type="error" :closable="false" show-icon>
      <template #title>
        {{ error }}
        <div v-if="hint" class="sub">{{ hint }}</div>
      </template>
    </el-alert>

    <template v-else-if="log">
      <div class="head">
        <span class="q">{{ log.question }}</span>
        <el-tag :type="PILL[log.outcome] || 'info'" size="small" effect="plain">{{ log.outcome }}</el-tag>
        <el-tag v-if="log.cacheHit" size="small" effect="plain">缓存命中</el-tag>
      </div>

      <el-descriptions :column="3" border size="small" class="meta">
        <el-descriptions-item label="日志 id">{{ log.id }}</el-descriptions-item>
        <el-descriptions-item label="数据集"><code>{{ log.datasetId }}</code></el-descriptions-item>
        <el-descriptions-item label="时间">{{ when(log.createdAt) }}</el-descriptions-item>
        <el-descriptions-item label="指标">{{ log.metric || '-' }}</el-descriptions-item>
        <el-descriptions-item label="结果行数">{{ log.rowCount == null ? '-' : log.rowCount }}</el-descriptions-item>
        <el-descriptions-item label="耗时">{{ log.elapsedMs == null ? '-' : log.elapsedMs + 'ms' }}</el-descriptions-item>
        <el-descriptions-item label="编译轮次">{{ log.rounds == null ? '-' : log.rounds }}</el-descriptions-item>
        <el-descriptions-item label="元数据版本">{{ log.modelVersion || '-' }}</el-descriptions-item>
        <!-- 通道：排障第一句要问的就是"这条到底走没走 B"。 -->
        <el-descriptions-item label="生成通道">
          <el-tag v-if="log.channel === 'freeform'" type="warning" size="small" effect="plain">
            模型直写 SQL
          </el-tag>
          <span v-else-if="log.channel">IR 编译</span>
          <span v-else class="sub">（历史记录）</span>
        </el-descriptions-item>
        <el-descriptions-item label="会话">
          <code class="ellipsis">{{ log.sessionId || '-' }}</code>
        </el-descriptions-item>
        <!-- 澄清轮次：null = 加列前的历史行；0 = 没问过（含全部 IR 通道）。 -->
        <el-descriptions-item label="澄清轮次">
          <span v-if="log.clarifyRounds == null" class="sub">—</span>
          <span v-else-if="log.clarifyRounds === 0" class="sub">未澄清</span>
          <el-tag v-else size="small" effect="plain">{{ log.clarifyRounds }} 轮</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="失败阶段">{{ log.stage || '-' }}</el-descriptions-item>
        <el-descriptions-item label="反馈">
          <el-tag v-for="v in (log.feedback || [])" :key="v" size="small" effect="plain" class="mr4">{{ v }}</el-tag>
          <span v-if="!(log.feedback || []).length" class="sub">—</span>
        </el-descriptions-item>
        <el-descriptions-item label="分诊">
          {{ log.triageStatus || '-' }}
          <span v-if="log.triageNote" class="sub">· {{ log.triageNote }}</span>
        </el-descriptions-item>
      </el-descriptions>

      <div v-if="log.error" class="block">
        <div class="block-head"><b>错误原文</b></div>
        <pre class="code err">{{ log.error }}</pre>
      </div>

      <div class="block">
        <div class="block-head">
          <b>IR</b>
          <span class="sub">模型当时生成的结构化查询；采纳成示例时用的就是这一份</span>
          <span class="spacer" />
          <el-button link type="primary" icon="CopyDocument" @click="copy(log.ir)">复制</el-button>
        </div>
        <pre v-if="log.ir" class="code">{{ prettyIr(log.ir) }}</pre>
        <div v-else class="page-note">这条日志没有 IR（链路在产出 IR 之前就停了，例如拒答）。</div>
      </div>

      <div class="block">
        <div class="block-head">
          <b>SQL</b>
          <span class="sub">实际跑在业务库上的语句</span>
          <span class="spacer" />
          <el-button link type="primary" icon="CopyDocument" @click="copy(log.sqlText)">复制</el-button>
        </div>
        <pre v-if="log.sqlText" class="code sql">{{ log.sqlText }}</pre>
        <div v-else class="page-note">没有执行 SQL。</div>
        <!-- 绑定参数必须紧贴 SQL：语句里是 :p0/:p1，只看语句答不出"按什么范围查的"， 而这两样正是复现一次查询所需的全部输入。 -->
        <div v-if="paramText" class="sql-params">
          <span class="sub">绑定参数</span>
          <code>{{ paramText }}</code>
          <el-button link type="primary" size="small" @click="copy(paramText)">复制</el-button>
        </div>
        <div v-else-if="log.sqlText" class="page-note inline-note">
          这条 SQL 没有绑定参数（模型直写把条件直接写在语句里）。
        </div>
      </div>

      <div class="page-note warn-note">
        这一屏含业务库的表名与列名。只有拿到「日志明细」权限点的人能打开，每次打开都会记进操作日志。
      </div>
    </template>

    <template #footer>
      <el-button @click="visible = false">关 闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup name="QueryLogDetail">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import admin from '@/utils/adminApi'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  logId: { type: [Number, String], default: null }
})
const emit = defineEmits(['update:modelValue'])

const PILL = { OK: 'success', EMPTY: 'warning', REFUSED: 'info', FAILED: 'danger' }

const log = ref(null)
const loading = ref(false)
const error = ref('')
const hint = ref('')

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

function when(s) {
  return s ? String(s).slice(0, 19).replace('T', ' ') : '-'
}

function prettyIr(ir) {
  try {
    return JSON.stringify(JSON.parse(ir), null, 2)
  } catch (e) {
    return ir
  }
}

/** 绑定参数 → p0=2025-01-01, p1=2026-01-01；解析不了就原样显示。 */
const paramText = computed(() => {
  const raw = log.value && log.value.sqlParams
  if (!raw) return ''
  let parsed
  try {
    parsed = JSON.parse(raw)
  } catch (e) {
    return raw
  }
  if (!parsed || typeof parsed !== 'object') return String(raw)
  const pairs = Object.entries(parsed)
  if (!pairs.length) return ''
  return pairs
    .map(([k, v]) => k + '=' + (typeof v === 'string' ? v : JSON.stringify(v)))
    .join(', ')
})

async function copy(text) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch (e) {
    ElMessage.warning('浏览器不允许写剪贴板，请手动选中复制')
  }
}

async function load(id) {
  log.value = null
  error.value = ''
  hint.value = ''
  if (!id) return
  loading.value = true
  try {
    log.value = await admin.get('/query-logs/' + id)
  } catch (e) {
    error.value = e.message || '读取日志失败'
    hint.value = e.hint || ''
  } finally {
    loading.value = false
  }
}

// 打开时按当前 logId 拉一次；没权限（403）也走同一个 catch —— 后端给的中文 hint 比"加载失败"有用
watch(
  () => [props.modelValue, props.logId],
  ([open, id]) => {
    if (open) load(id)
  },
  { immediate: true }
)
</script>

<style scoped>
/* IR 与 SQL 都可能很长：让弹窗内部滚，别把整个页面撑出屏幕外 */
.log-detail-dialog :deep(.el-dialog__body) {
  max-height: 68vh;
  overflow: auto;
}
.head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.head .q {
  font-size: 14.5px;
  font-weight: 600;
}
.meta {
  margin-bottom: 10px;
}
.block {
  margin-top: 10px;
}
.block-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
  font-size: 13px;
}
.spacer {
  flex: 1;
}
.code {
  margin: 0;
  padding: 8px 10px;
  max-height: 260px;
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}
.code.err {
  color: var(--el-color-danger);
  white-space: pre-wrap;
}
/* SQL 往往是一整行（编译器不换行）：不折行就只能横向滚着读，排查时最费劲 */
.code.sql {
  white-space: pre-wrap;
  word-break: break-word;
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.page-note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}
/* 参数紧贴 SQL 块，视觉上属于同一条语句：它是 :p0/:p1 的取值 */
.sql-params {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  flex-wrap: wrap;
}
.sql-params code {
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--el-fill-color-light);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
.inline-note {
  margin-top: 6px;
}
.warn-note {
  margin-top: 10px;
  color: var(--el-color-warning);
}
.ellipsis {
  display: inline-block;
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  vertical-align: bottom;
}
.mr4 {
  margin-right: 4px;
}
</style>
