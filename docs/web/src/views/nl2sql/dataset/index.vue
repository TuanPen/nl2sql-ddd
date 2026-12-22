<template>
  <div class="app-container">
    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch">
      <el-form-item label="编码/名称" prop="keyword">
        <el-input
          v-model="queryParams.keyword"
          placeholder="请输入编码或名称"
          clearable
          style="width: 220px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="数据集状态" clearable style="width: 140px">
          <el-option label="启用" value="active" />
          <el-option label="停用" value="disabled" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button
          type="primary"
          plain
          icon="Plus"
          @click="handleAdd"
          v-hasPermi="['nl2sql:dataset:add']"
        >新增</el-button>
      </el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>

    <el-table v-loading="loading" :data="shown" row-key="code">
      <el-table-column label="编码" align="center" width="180">
        <template #default="{ row }"><code>{{ row.code }}</code></template>
      </el-table-column>
      <el-table-column v-if="isPlatformView" label="租户" align="center" width="120">
        <template #default="{ row }">
          <el-tag v-if="!row.tenantId" type="info" size="small" effect="plain">平台</el-tag>
          <span v-else>{{ tenantLabel(row.tenantId) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="name" label="名称" align="center" min-width="140" show-overflow-tooltip />
      <el-table-column label="数据源" align="center" width="150">
        <template #default="{ row }"><code>{{ row.datasourceCode }}</code></template>
      </el-table-column>
      <el-table-column label="方言" align="center" width="90">
        <template #default="{ row }">
          <el-tag size="small" effect="plain" :title="dialectHint(row)">{{ dialectOf(row) || '—' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" align="center" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'active' ? 'success' : 'info'" size="small" effect="plain">
            {{ row.status === 'active' ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="revision" label="rev" align="center" width="60" />
      <el-table-column label="操作" align="center" width="360" class-name="small-padding fixed-width">
        <template #default="{ row }">
          <el-button link type="primary" @click="go('columns', row.code)">表与列</el-button>
          <el-button link type="primary" @click="go('metric', row.code)">指标</el-button>
          <el-button
            link
            type="primary"
            icon="Edit"
            @click="handleUpdate(row)"
            v-hasPermi="['nl2sql:dataset:edit']"
          >修改</el-button>
          <el-button
            link
            type="primary"
            :loading="reindexing === row.code"
            @click="handleReindex(row)"
            v-hasPermi="['nl2sql:dataset:reindex']"
          >重建索引</el-button>
          <el-button
            link
            type="primary"
            icon="Delete"
            @click="handleDelete(row)"
            v-hasPermi="['nl2sql:dataset:remove']"
          >删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog :title="title" v-model="open" width="600px" append-to-body :close-on-click-modal="false">
      <el-form ref="dsRef" :model="form" :rules="rules" label-width="120px">
        <el-form-item label="编码">
          <el-input v-model="form.code" :disabled="!!editing" placeholder="留空则由名称生成" />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="销售域" />
        </el-form-item>
        <el-form-item label="绑定数据源" prop="datasourceCode">
          <el-select
            v-model="form.datasourceCode"
            :disabled="!!editing"
            placeholder="选一个数据源"
            style="width: 100%"
          >
            <el-option
              v-for="s in sources"
              :key="s.code"
              :label="s.code + ' · ' + s.name"
              :value="s.code"
            />
          </el-select>
        </el-form-item>
        <template v-if="editing">
          <el-form-item label="状态">
            <el-radio-group v-model="form.status">
              <el-radio value="active">启用</el-radio>
              <el-radio value="disabled">停用</el-radio>
            </el-radio-group>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="saving" @click="submitForm">确 定</el-button>
          <el-button @click="cancel">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="Nl2sqlDataset">
import { computed, getCurrentInstance, reactive, ref, toRefs } from 'vue'
import { useRouter } from 'vue-router'
import admin from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import useTenantColumn from '@/composables/useTenantColumn'

const { proxy } = getCurrentInstance()
const router = useRouter()
const meta = useMetaStore()
// 平台视角下列表跨租户，没有「租户」列就分不出这个数据集是谁的；租户视角下不显示
const { isPlatformView, tenantLabel, ensureTenantList } = useTenantColumn()

const list = ref([])
const sources = ref([])
const loading = ref(false)
const saving = ref(false)
const open = ref(false)
const showSearch = ref(true)
const title = ref('')
const reindexing = ref(null)
/** 正在修改的 code；null 表示新增 */
const editing = ref(null)
const applied = ref({ keyword: '', status: undefined })

const data = reactive({
  form: {},
  queryParams: { keyword: undefined, status: undefined }
})
const { form, queryParams } = toRefs(data)

const rules = computed(() => ({
  name: [{ required: true, message: '名称不能为空', trigger: 'blur' }],
  // 修改时数据源是只读展示，不该再校验它
  datasourceCode: editing.value
    ? []
    : [{ required: true, message: '必须选一个数据源', trigger: 'change' }]
}))

const shown = computed(() => {
  const kw = (applied.value.keyword || '').trim().toLowerCase()
  const st = applied.value.status
  return list.value.filter((r) => {
    if (st && r.status !== st) return false
    if (!kw) return true
    return (r.code || '').toLowerCase().includes(kw) || (r.name || '').toLowerCase().includes(kw)
  })
})

function getList() {
  loading.value = true
  // 数据源清单只为"新建时的下拉"服务。
  return Promise.all([
    meta.ensureDatasets(true),
    meta.ensureDatasources(true).catch(() => [])
  ])
    .then(([ds, src]) => {
      list.value = ds || []
      sources.value = src || []
    })
    .catch((e) => {
      proxy.$modal.msgError(e.message)
    })
    .finally(() => {
      loading.value = false
    })
}

/** 方言：数据集不再带 dialect 覆盖列（DatasetEntity 刻意去掉了）。 */
function dialectOf(row) {
  const src = (sources.value || []).find(s => s.code === row.datasourceCode)
  if (!src) return null
  const url = (src.jdbcUrl || '').toLowerCase()
  if (url.startsWith('jdbc:mysql')) return 'MySQL'
  if (url.startsWith('jdbc:postgresql')) return 'PG'
  return null
}

function dialectHint(row) {
  if (!row.datasourceCode) return '这个数据集没有绑定数据源'
  if (dialectOf(row)) return '按数据源 JDBC URL 推断（数据集不再单独设方言）'
  return sources.value.length
    ? '数据源的连接串识别不出方言，去「数据源」补 JDBC URL'
    : '看不到数据源：当前角色缺 nl2sql:datasource:list'
}

function handleQuery() {
  applied.value = { keyword: queryParams.value.keyword, status: queryParams.value.status }
}

function resetQuery() {
  proxy.resetForm('queryRef')
  applied.value = { keyword: '', status: undefined }
  getList()
}

function reset() {
  form.value = {
    code: '',
    name: '',
    datasourceCode: sources.value.length ? sources.value[0].code : '',
    status: 'active'
  }
  editing.value = null
  proxy.resetForm('dsRef')
}

function handleAdd() {
  reset()
  open.value = true
  title.value = '添加数据集'
}

function handleUpdate(row) {
  reset()
  form.value = {
    code: row.code,
    name: row.name || '',
    datasourceCode: row.datasourceCode || '',
    status: row.status || 'active'
  }
  editing.value = row.code
  open.value = true
  title.value = '修改数据集 ' + row.code
}

function cancel() {
  open.value = false
  reset()
}

function submitForm() {
  proxy.$refs['dsRef'].validate((valid) => {
    if (!valid) return
    saving.value = true
    const isEdit = !!editing.value
    const req = isEdit
      ? admin.put('/datasets/' + encodeURIComponent(editing.value), {
          // 不传 dialect：后端 DatasetSaveDTO 刻意没有这个字段（方言由 JDBC URL 推断）， 传了会被静默丢弃 —— 界面上的"方言"开关就等于一个改了没反应的假开关。
          name: form.value.name,
          status: form.value.status
        })
      : admin.post('/datasets', {
          code: form.value.code,
          name: form.value.name,
          datasourceCode: form.value.datasourceCode
        })
    req
      .then((r) => {
        proxy.$modal.msgSuccess(isEdit ? '修改成功' : '新增成功，编码 ' + r.code)
        open.value = false
        reset()
        return getList()
      })
      .catch((e) => {
        proxy.$modal.msgError(e.message)
        if (e.hint) proxy.$modal.msgWarning(e.hint)
      })
      .finally(() => {
        saving.value = false
      })
  })
}

/** 重建向量索引。 */
function handleReindex(row) {
  proxy.$modal
    .confirm(`是否确认重建"${row.code}"的向量索引？先删旧 chunk 再重算。`)
    .then(function () {
      reindexing.value = row.code
      return admin.post(`/datasets/${encodeURIComponent(row.code)}/reindex`)
    })
    .then((r) => {
      proxy.$modal.msgSuccess(`索引已重建：${r.chunks} 条 chunk`)
      getList()
    })
    .catch((e) => {
      if (e && e.message && e !== 'cancel' && e !== 'close') proxy.$modal.msgError(e.message)
    })
    .finally(() => {
      reindexing.value = null
    })
}

function handleDelete(row) {
  proxy.$modal
    .confirm(`是否确认删除数据集"${row.code}"？会级联删除它的元数据、向量索引与示例。`)
    .then(function () {
      return admin.delete('/datasets/' + encodeURIComponent(row.code))
    })
    .then(() => {
      getList()
      proxy.$modal.msgSuccess('删除成功')
    })
    .catch((e) => {
      if (e && e.message && e !== 'cancel' && e !== 'close') proxy.$modal.msgError(e.message)
    })
}

function go(page, code) {
  router.push({ path: '/nl2sql/' + page, query: { ds: code } })
}

getList()
ensureTenantList()
</script>

<style scoped>
</style>
