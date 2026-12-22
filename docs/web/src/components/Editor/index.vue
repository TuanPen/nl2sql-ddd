<template>
  <div class="nl-editor" :class="{ 'is-focus': focused, 'is-disabled': disabled }">
    <div v-if="!disabled" class="nl-editor__bar">
      <button
        v-for="tool in tools"
        :key="tool.cmd + (tool.value || '')"
        type="button"
        class="nl-editor__btn"
        :class="{ 'is-active': tool.active && tool.active() }"
        :title="tool.title"
        @mousedown.prevent="run(tool)"
      >{{ tool.text }}</button>
    </div>
    <div
      ref="bodyRef"
      class="nl-editor__body"
      :style="{ minHeight: minHeight + 'px' }"
      :contenteditable="!disabled"
      :data-placeholder="placeholder"
      @input="onInput"
      @focus="focused = true"
      @blur="onBlur"
    ></div>
  </div>
</template>

<script setup name="Editor">
/** 轻量富文本编辑器：contenteditable + document.execCommand。 */
const props = defineProps({
  modelValue: { type: String, default: "" },
  minHeight: { type: Number, default: 200 },
  placeholder: { type: String, default: "" },
  disabled: { type: Boolean, default: false }
})

const emit = defineEmits(["update:modelValue"])

const bodyRef = ref(null)
const focused = ref(false)

const tools = [
  { cmd: "bold", text: "B", title: "加粗" },
  { cmd: "italic", text: "I", title: "斜体" },
  { cmd: "underline", text: "U", title: "下划线" },
  { cmd: "strikeThrough", text: "S", title: "删除线" },
  { cmd: "formatBlock", value: "h3", text: "标题", title: "标题" },
  { cmd: "formatBlock", value: "p", text: "正文", title: "正文" },
  { cmd: "insertUnorderedList", text: "• 列表", title: "无序列表" },
  { cmd: "insertOrderedList", text: "1. 列表", title: "有序列表" },
  { cmd: "createLink", text: "链接", title: "插入链接" },
  { cmd: "removeFormat", text: "清格式", title: "清除格式" },
  { cmd: "undo", text: "撤销", title: "撤销" },
  { cmd: "redo", text: "重做", title: "重做" }
]

function run(tool) {
  if (props.disabled) return
  bodyRef.value?.focus()
  if (tool.cmd === "createLink") {
    const url = window.prompt("请输入链接地址（含 http:// 或 https://）")
    if (!url) return
    document.execCommand("createLink", false, url)
  } else if (tool.cmd === "formatBlock") {
    document.execCommand("formatBlock", false, tool.value)
  } else {
    document.execCommand(tool.cmd, false, null)
  }
  onInput()
}

function onInput() {
  const html = bodyRef.value?.innerHTML || ""
  // 空编辑器会留下 ，统一成空串，否则"没填内容"会被当成有值
  emit("update:modelValue", html === "<br>" ? "" : html)
}

function onBlur() {
  focused.value = false
}

onMounted(() => {
  if (bodyRef.value) bodyRef.value.innerHTML = props.modelValue || ""
})

// 只在"外部值真的变了"时写回 DOM：每次输入都写会把光标顶到开头
watch(
  () => props.modelValue,
  value => {
    const el = bodyRef.value
    if (!el) return
    const html = value || ""
    if (el.innerHTML !== html) el.innerHTML = html
  }
)
</script>

<style scoped>
.nl-editor {
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-blank);
  transition: border-color 0.2s;
}
.nl-editor.is-focus {
  border-color: var(--el-color-primary);
}
.nl-editor.is-disabled {
  background: var(--el-fill-color-light);
}
.nl-editor__bar {
  display: flex;
  flex-wrap: wrap;
  gap: 2px;
  padding: 4px 6px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-light);
}
.nl-editor__btn {
  min-width: 26px;
  height: 26px;
  padding: 0 6px;
  border: 1px solid transparent;
  border-radius: 3px;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 12px;
  cursor: pointer;
}
.nl-editor__btn:hover {
  border-color: var(--el-border-color);
  background: var(--el-fill-color-blank);
}
.nl-editor__body {
  padding: 8px 10px;
  outline: none;
  overflow-y: auto;
  line-height: 1.7;
  font-size: 14px;
  color: var(--el-text-color-primary);
}
.nl-editor__body:empty::before {
  content: attr(data-placeholder);
  color: var(--el-text-color-placeholder);
  pointer-events: none;
}
.nl-editor__body :deep(h3) {
  margin: 8px 0;
  font-size: 16px;
  font-weight: 600;
}
.nl-editor__body :deep(ul),
.nl-editor__body :deep(ol) {
  padding-left: 22px;
}
.nl-editor__body :deep(a) {
  color: var(--el-color-primary);
}
</style>
