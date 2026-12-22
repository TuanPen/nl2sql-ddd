<template>
  <el-card shadow="never" class="intent-card">
    <div class="head">
      <div class="left">
        <el-tag :type="confType" effect="dark" size="small">{{ confText }}</el-tag>
        <b class="title">{{ title }}</b>
      </div>
      <div v-if="!isClarify" class="right">
        <!-- 改过假设就不能再"确认并查询"：那个按钮执行的是旧 SQL， 用户会以为自己的修改生效了。 -->
        <el-button v-if="pendingEdits.length" type="warning" @click="submitEdits">
          按新假设重新生成
        </el-button>
        <el-button v-else type="primary" @click="$emit('confirm', null)">确认并查询</el-button>
        <!-- 只有 IR 通道才需要「改用模型直写」：freeform 卡本身就是模型直写的，再给一个就是死循环 -->
        <el-button v-if="!isFreeform" @click="$emit('freeform')">改用模型直接写 SQL</el-button>
        <el-button @click="$emit('cancel')">改一下问法</el-button>
      </div>
      <!-- 澄清卡上没有可执行的东西：只给"继续"（把答案交给服务端重新生成）， 给"确认并查询"就是给一个点了必然失败的按钮 -->
      <div v-else class="right">
        <el-button type="primary" :disabled="!answers.length" @click="submitClarify">继续</el-button>
        <el-button @click="$emit('cancel')">不查了</el-button>
      </div>
    </div>

    <div class="summary">{{ preview.summary || '（这一段说明没有拿到，可以直接确认看结果）' }}</div>

    <!-- 通道 B 的第 0.5 步：模型还没把握写对，先问清口径。 -->
    <div v-if="isClarify" class="clarify">
      <div v-for="q in clarify" :key="q.id" class="cq">
        <div class="q-text">{{ q.question }}</div>
        <div class="opts">
          <el-tag
            v-for="o in q.options"
            :key="o"
            class="opt"
            :effect="picked[q.id] === o ? 'dark' : 'plain'"
            @click="pick(q, o)"
          >{{ o }}</el-tag>
        </div>
        <el-input
          v-if="q.allowFreeText"
          v-model="free[q.id]"
          class="free"
          size="small"
          placeholder="也可以直接写一句（选项没覆盖时）"
          @input="onFreeInput(q)"
        />
      </div>
      <div class="clarify-tip">
        现在还没有执行任何 SQL。补充后如果信息够了，会回到确认卡让你核对再执行；还差就继续问。
      </div>
    </div>

    <!-- 澄清过的：这些前提是用户自己答的，比模型假设更硬。 -->
    <div v-if="isFreeform && confirmed.length" class="confirmed">
      <div class="c-title">已确认口径（本次按这些前提生成）：</div>
      <ul>
        <li v-for="(c, i) in confirmed" :key="'c' + i">{{ c }}</li>
      </ul>
      <div class="c-tip">逐条核对：下面「模型的假设」里如有和这里不一致的，说明模型改了口径，先别确认。</div>
    </div>

    <!-- 通道 B（preview.channel === 'freeform'）：没有 IR 可复述，能核对的就是"模型自己加了什么假设"。 -->
    <div v-if="isFreeform && assumptions.length" class="assumptions">
      <div class="a-title">模型的假设（执行前请核对，不对的点「改」）：</div>
      <ul>
        <li v-for="(a, i) in assumptions" :key="'a' + i" class="a-item">
          <template v-if="editing !== i">
            <span class="a-text" :class="{ 'a-changed': edited[i] }">{{ edited[i] || a }}</span>
            <el-button link type="primary" class="a-btn" @click="startEdit(i, a)">改</el-button>
            <el-button v-if="edited[i]" link class="a-btn" @click="undoEdit(i)">撤销</el-button>
          </template>
          <template v-else>
            <el-input
              v-model="draft"
              class="a-input"
              size="small"
              placeholder="写成一句口径，例如：按入库日期距今超过 180 天"
              @keyup.enter="commitEdit(i)"
            />
            <el-button link type="primary" class="a-btn" @click="commitEdit(i)">确定</el-button>
            <el-button link class="a-btn" @click="cancelEdit">取消</el-button>
          </template>
        </li>
      </ul>
      <div v-if="pendingEdits.length" class="a-pending">
        已改 {{ pendingEdits.length }} 条，SQL 会按新口径重写（模型也可能顺带调整别的前提，请再核一遍）。
      </div>
    </div>

    <!-- 歧义点：每个问题一排选项，点选项即"按这个理解执行" -->
    <div v-for="q in (preview.questions || [])" :key="q.id" class="question">
      <div class="q-text">{{ q.text }}</div>
      <div class="opts">
        <el-tag
          v-for="o in (q.options || [])"
          :key="o.id"
          class="opt"
          effect="plain"
          :title="o.hint || ''"
          @click="$emit('confirm', o.id)"
        >{{ o.label }}</el-tag>
      </div>
    </div>

    <div v-if="normalReasons.length" class="reasons">
      {{ normalReasons.join(' · ') }}
    </div>
    <!-- 以「注意」开头的 reason 是警告（口径可疑、两段时间不一致、缺几期…）， 与「归一化：xxx」这类过程说明放在同一行灰字里会被一起忽略 -->
    <el-alert
      v-for="(r, i) in warnReasons"
      :key="'r' + i"
      class="warn"
      type="warning"
      :closable="false"
      show-icon
      :title="r"
    />

    <!-- SQL 只有 debug 暴露档才有。 -->
    <details v-if="preview.sql" class="sql">
      <summary>查看将要执行的 SQL</summary>
      <pre>{{ preview.sql }}</pre>
    </details>
  </el-card>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'

/** 确认卡（"我的理解"）。 */
const props = defineProps({
  /** AskPreviewView */
  preview: { type: Object, required: true }
})

const emit = defineEmits(['confirm', 'cancel', 'clarify', 'revise', 'freeform'])

const CONF = {
  high: ['理解明确', 'success'],
  medium: ['请确认', 'warning'],
  low: ['有歧义', 'danger']
}

/** 通道 B：preview.channel === 'freeform'。 */
const isFreeform = computed(() => props.preview.channel === 'freeform')

const confText = computed(() => {
  if (isClarify.value) return '缺信息'
  return isFreeform.value
    ? '未套用指标口径'
    : (CONF[props.preview.confidence] || [props.preview.confidence || '请确认'])[0]
})
const confType = computed(() => {
  if (isClarify.value) return 'primary'
  return isFreeform.value ? 'warning' : (CONF[props.preview.confidence] || ['', 'info'])[1]
})

/** masked 档下这些假设已被服务端洗掉物理标识符，可以直接展示 */
const assumptions = computed(() => props.preview.assumptions || [])

/** 澄清中用户确认过的口径；未澄清为空数组，整块不渲染（空着与"答过没显示"必须能区分） */
const confirmed = computed(() => props.preview.confirmed || [])

/* 逐条改假设 ---------------- 为什么改完是"重新生成"而不是"就地改 SQL"：假设已经写进 WHERE 里 （last_in_time > ...），改一句中文却不动语句。 */
const editing = ref(-1)
const draft = ref('')

/** index → 用户改写后的口径。 */
const edited = reactive({})

/** 真正算数的修改：改回原样、清空都不算（否则"已改 1 条"常亮，重新生成出来还是同一条 SQL） */
const pendingEdits = computed(() => Object.keys(edited)
  .map(k => Number(k))
  .filter(i => assumptions.value[i] && edited[i] && edited[i] !== assumptions.value[i])
  .map(i => ({ assumption: assumptions.value[i], value: edited[i] })))

function startEdit(i, text) {
  editing.value = i
  draft.value = edited[i] || text
}

function cancelEdit() {
  editing.value = -1
  draft.value = ''
}

function commitEdit(i) {
  const v = (draft.value || '').trim()
  if (!v || v === assumptions.value[i]) delete edited[i]
  else edited[i] = v
  cancelEdit()
}

function undoEdit(i) {
  delete edited[i]
  cancelEdit()
}

function submitEdits() {
  if (pendingEdits.value.length) emit('revise', pendingEdits.value)
}

// 换成新的一批假设（重新生成回来之后）：下标已经对不上， 留着旧修改会把 A 条的新口径贴到 B 条上
watch(() => props.preview, () => {
  cancelEdit()
  Object.keys(edited).forEach(k => delete edited[k])
})

const reasons = computed(() => props.preview.reasons || [])
const warnReasons = computed(() => reasons.value.filter(r => /^注意/.test(r)))
const normalReasons = computed(() => reasons.value.filter(r => !/^注意/.test(r)))

/** 澄清卡：有 clarify 且带 clarifyId 才是。 */
const isClarify = computed(() => !!(
  props.preview.clarifyId && props.preview.clarify && props.preview.clarify.length
))

const clarify = computed(() => (isClarify.value ? props.preview.clarify : []))

/** 标题按"这张卡要你干什么"分三档，别让人以为澄清卡也能直接执行 */
const title = computed(() => {
  if (isClarify.value) return '补充信息后再生成'
  return isFreeform.value ? '将执行模型直写的 SQL' : '我的理解'
})

/** 每题选中/填写的答案：qid → 文本。 */
const picked = reactive({})
const free = reactive({})

const answers = computed(() => clarify.value
  .map(q => ({ id: q.id, value: (picked[q.id] || free[q.id] || '').trim() }))
  .filter(a => a.value))

function pick(q, option) {
  // 再点一次取消选择：否则用户选错了只能刷新页面
  picked[q.id] = picked[q.id] === option ? '' : option
  if (picked[q.id]) free[q.id] = ''
}

function onFreeInput(q) {
  if (free[q.id]) picked[q.id] = ''
}

function submitClarify() {
  if (answers.value.length) emit('clarify', answers.value)
}
</script>

<style scoped>
.intent-card {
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

.summary {
  margin-top: 10px;
  font-size: 14px;
  line-height: 1.8;
  color: #303133;
}

.question {
  margin-top: 12px;
}

.confirmed {
  margin-top: 12px;
  padding: 10px 12px;
  background: #f0f9eb;
  border: 1px solid #e1f3d8;
  border-radius: 4px;
  font-size: 13px;
  line-height: 1.8;
  color: #3f7a2a;
}
.confirmed .c-title {
  font-weight: 600;
  margin-bottom: 2px;
}
.confirmed ul {
  margin: 0;
  padding-left: 18px;
}
.confirmed .c-tip {
  margin-top: 4px;
  color: #6a8f5b;
  font-size: 12px;
}

.assumptions {
  margin-top: 12px;
  padding: 10px 12px;
  background: #fffaf0;
  border: 1px solid #faecd8;
  border-radius: 4px;
  font-size: 13px;
  line-height: 1.8;
  color: #7a5b13;
}

.assumptions .a-title {
  font-weight: 600;
  margin-bottom: 2px;
}

.assumptions ul {
  margin: 0;
  padding-left: 18px;
}

/* 每条假设一行：文字 + 「改」/「撤销」。flex 是为了让输入框出现时
   文字不换行、按钮贴着文字走，而不是被挤到下一行成为孤立的一行按钮 */
.assumptions .a-item {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.assumptions .a-text {
  flex: 0 1 auto;
}

/* 已改的这条要明显不是模型原话，否则用户会以为自己只是点开看了一眼 */
.assumptions .a-text.a-changed {
  color: #b0740f;
  font-weight: 600;
}

.assumptions .a-btn {
  font-size: 12px;
  padding: 0;
  height: auto;
}

.assumptions .a-input {
  flex: 1 1 320px;
  margin: 4px 0;
}

.assumptions .a-pending {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed #f0dcb8;
  font-size: 12px;
  color: #a1741a;
}

.q-text {
  font-weight: 600;
  font-size: 13px;
  margin-bottom: 6px;
  color: #303133;
}

.opts {
  line-height: 2;
}

.opt {
  margin: 0 8px 6px 0;
  cursor: pointer;
}

.clarify {
  margin-top: 12px;
  padding: 12px;
  background: #f5f8ff;
  border: 1px solid #dbe6fb;
  border-radius: 4px;
}

.cq {
  margin-bottom: 12px;
}

.cq:last-of-type {
  margin-bottom: 4px;
}

.clarify .free {
  margin-top: 4px;
  max-width: 420px;
}

.clarify-tip {
  margin-top: 6px;
  font-size: 12px;
  color: #7a8aa8;
  line-height: 1.7;
}

.reasons {
  margin-top: 10px;
  font-size: 12px;
  color: #909399;
  line-height: 1.7;
}

.warn {
  margin-top: 8px;
}

.sql {
  margin-top: 10px;
  font-size: 12px;
  color: #909399;
}

.sql summary {
  cursor: pointer;
}

.sql pre {
  margin-top: 6px;
  padding: 10px;
  background: #f7f8fa;
  border-radius: 4px;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
  color: #303133;
}
</style>
