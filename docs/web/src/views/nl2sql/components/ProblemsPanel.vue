<template>
  <div v-if="report" class="pp">
    <div class="pp-head">
      <b>校验结果</b>
      <el-tag :type="report.errors.length ? 'danger' : 'success'" size="small" effect="plain">
        {{ report.errors.length }} 错误
      </el-tag>
      <el-tag type="warning" size="small" effect="plain">{{ report.warnings.length }} 提示</el-tag>
      <span class="pp-spacer" />
      <el-button link size="small" @click="$emit('close')">收起</el-button>
    </div>

    <div v-if="!report.errors.length && !report.warnings.length" class="pp-ok">
      校验通过：没有错误，也没有可疑项。
    </div>

    <div v-for="(p, i) in report.errors" :key="'e' + i" class="pp-line err">
      <el-tag type="danger" size="small" effect="dark">错误</el-tag>
      <span>
        <b>{{ p.where }}</b> — {{ p.message }}
        <div v-if="p.hint" class="pp-hint">{{ p.hint }}</div>
      </span>
    </div>
    <div v-for="(p, i) in report.warnings" :key="'w' + i" class="pp-line warn">
      <el-tag type="warning" size="small" effect="plain">提示</el-tag>
      <span>
        <b>{{ p.where }}</b> — {{ p.message }}
        <div v-if="p.hint" class="pp-hint">{{ p.hint }}</div>
      </span>
    </div>
  </div>
</template>

<script setup>
defineProps({
  /** MetaValidator.Report：{ errors: [{where,message,hint}], warnings: [...] } */
  report: { type: Object, default: null }
})
defineEmits(['close'])
</script>

<style scoped>
.pp {
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  margin-bottom: 10px;
  max-height: 260px;
  overflow: auto;
}
.pp-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: var(--el-fill-color-light);
  position: sticky;
  top: 0;
}
.pp-spacer {
  flex: 1;
}
.pp-ok {
  padding: 12px;
  font-size: 12.5px;
  color: var(--el-color-success);
}
.pp-line {
  display: flex;
  gap: 8px;
  padding: 7px 12px;
  font-size: 12.5px;
  line-height: 1.6;
  border-top: 1px solid var(--el-border-color-lighter);
}
.pp-line.warn {
  background: var(--el-color-warning-light-9);
}
.pp-hint {
  margin-top: 2px;
  color: var(--el-text-color-secondary);
}
</style>
