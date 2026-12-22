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
          v-hasPermi="['nl2sql:datasource:add']"
        >新增</el-button>
      </el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>

    <el-table v-loading="loading" :data="shown" row-key="code">
      <el-table-column label="编码" align="center" width="160">
        <template #default="{ row }"><code>{{ row.code }}</code></template>
      </el-table-column>
      <el-table-column v-if="isPlatformView" label="租户" align="center" width="120">
        <template #default="{ row }">
          <el-tag v-if="!row.tenantId" type="info" size="small" effect="plain">平台</el-tag>
          <span v-else>{{ tenantLabel(row.tenantId) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="名称" align="center" min-width="120">
        <template #default="{ row }">
          {{ row.name }}
          <div class="sub">{{ row.status }}</div>
        </template>
      </el-table-column>
      <el-table-column label="方言" align="center" width="150">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ row.dialect || '推断' }}</el-tag>
          <!-- 探测到的库身份：通道 B 按它决定写哪套函数，与手填方言不一致时标黄 -->
          <div class="sub" :class="{ mismatch: !dialectMatches(row) }">
            {{ dbLabel(row) || '未探测' }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="连接" align="center" min-width="260" show-overflow-tooltip>
        <template #default="{ row }">
          <code class="url">{{ row.jdbcUrl }}</code>
          <div class="sub">{{ row.username }} · {{ row.readOnly ? '只读' : '可写' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="池 / 超时" align="center" width="120">
        <template #default="{ row }">
          <!-- 超时字段名必须与后端 DTO 一致（queryTimeoutSeconds）。 -->
          {{ row.poolMax }} / {{ row.queryTimeoutSeconds }}s
          <div class="sub">maxRows {{ row.maxRows }}</div>
        </template>
      </el-table-column>
      <el-table-column label="密码" align="center" width="90">
        <template #default="{ row }">
          <el-tag :type="row.passwordConfigured ? 'success' : 'danger'" size="small" effect="plain">
            {{ row.passwordConfigured ? '已配置' : '未配置' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="revision" label="rev" align="center" width="60" />
      <el-table-column label="操作" align="center" width="160" class-name="small-padding fixed-width">
        <template #default="{ row }">
          <el-button
            link
            type="primary"
            icon="Edit"
            @click="handleUpdate(row)"
            v-hasPermi="['nl2sql:datasource:edit']"
          >修改</el-button>
          <el-button
            link
            type="primary"
            icon="Delete"
            @click="handleDelete(row)"
            v-hasPermi="['nl2sql:datasource:remove']"
          >删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog :title="title" v-model="open" width="600px" append-to-body :close-on-click-modal="false">
      <el-form ref="dsRef" :model="form" :rules="rules" label-width="120px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="业务库-门店" />
        </el-form-item>
        <el-form-item label="方言" prop="dialect">
          <el-select v-model="form.dialect" placeholder="按 URL 推断" style="width: 100%">
            <el-option label="按 URL 推断" value="" />
            <el-option label="PG" value="PG" />
            <el-option label="MYSQL" value="MYSQL" />
          </el-select>
        </el-form-item>
        <!-- 库自报的身份：只读。 -->
        <el-form-item v-if="editing" label="探测到">
          <span v-if="probedLabel" :class="{ mismatch: probedMismatch }">{{ probedLabel }}</span>
          <span v-else class="sub">未探测（这条连接是加版本列之前接入的，保存一次即可补上）</span>
          <div v-if="probedLabel" class="sub">接入自检时由库自报，不是手填值</div>
        </el-form-item>
        <el-form-item label="JDBC URL" prop="jdbcUrl">
          <el-input v-model="form.jdbcUrl" placeholder="jdbc:mysql://host:3306/db?socketTimeout=5000" />
        </el-form-item>
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="只读账号" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editing ? '留空＝不修改' : ''"
          />
        </el-form-item>
        <el-form-item label="池上限" prop="poolMax">
          <el-input-number v-model="form.poolMax" :min="1" :max="50" controls-position="right" />
        </el-form-item>
        <el-form-item label="查询超时（秒）" prop="queryTimeoutSeconds">
          <el-input-number v-model="form.queryTimeoutSeconds" :min="1" :max="600" controls-position="right" />
        </el-form-item>
        <el-form-item>
          <el-button
            :loading="testing"
            :disabled="!canTest"
            :title="canTest ? '' : '请先填写名称、JDBC URL、用户名（新增时还需密码）'"
            @click="test"
            v-hasPermi="['nl2sql:datasource:test']"
          >
            测试连接
          </el-button>
        </el-form-item>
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

<script setup name="Nl2sqlDatasource">
import { computed, getCurrentInstance, reactive, ref, toRefs } from 'vue'
import admin from '@/utils/adminApi'
import useMetaStore from '@/store/modules/meta'
import useTenantColumn from '@/composables/useTenantColumn'

const { proxy } = getCurrentInstance()
const meta = useMetaStore()
// 平台视角下列表跨租户，没有「租户」列就分不出这个数据源是谁的；租户视角下不显示
const { isPlatformView, tenantLabel, ensureTenantList } = useTenantColumn()

const list = ref([])
const loading = ref(false)
const testing = ref(false)
const saving = ref(false)
const open = ref(false)
const showSearch = ref(true)
const title = ref('')
/** 正在修改的 code；null 表示新增。 */
const editing = ref(null)
/** 点「搜索」后才生效的关键字 —— 边打字边筛会让「搜索」按钮变成摆设（基座语义是点了才筛）。 */
const appliedKeyword = ref('')

const data = reactive({
  form: {},
  queryParams: { keyword: undefined }
})

const { form, queryParams } = toRefs(data)

const rules = computed(() => ({
  name: [{ required: true, message: '名称不能为空', trigger: 'blur' }],
  jdbcUrl: [{ required: true, message: 'JDBC URL 不能为空', trigger: 'blur' }],
  username: [{ required: true, message: '用户名不能为空', trigger: 'blur' }],
  // 密码只在新增时必填：修改时留空＝沿用旧密文，强制重填会让每次微调都把密码经手一遍
  password: editing.value ? [] : [{ required: true, message: '密码不能为空', trigger: 'blur' }]
}))

/** 测试连接前先齐必填项。 */
const canTest = computed(() => {
  const f = form.value || {}
  const filled = ['name', 'jdbcUrl', 'username'].every((k) => String(f[k] || '').trim())
  return filled && (!!editing.value || !!String(f.password || '').trim())
})

const shown = computed(() => {
  const kw = appliedKeyword.value.trim().toLowerCase()
  if (!kw) return list.value
  return list.value.filter(
    (r) => (r.code || '').toLowerCase().includes(kw) || (r.name || '').toLowerCase().includes(kw)
  )
})

/** 库自报的产品 + 版本；老数据源（加列之前接入）两项都是空 → null */
function dbLabel(row) {
  const p = (row.dbProduct || '').trim()
  const v = (row.dbVersion || '').trim()
  return p || v ? (p + ' ' + v).trim() : null
}

/** 手填方言与库自报的产品是否一致。 */
function dialectMatches(row) {
  const p = (row.dbProduct || '').toLowerCase()
  if (!p) return true
  const d = row.dialect || ''
  if (d === 'PG') return p.includes('postgres')
  if (d === 'MYSQL') return p.includes('mysql') || p.includes('mariadb')
  return true
}

/** 正在编辑的那一行（探测结果从它取；null 表示新增，新增时还没探测过） */
const probedRow = ref(null)
const probedLabel = computed(() => (probedRow.value ? dbLabel(probedRow.value) : null))

/** 比较的是当前表单方言而不是 row 上的旧方言 —— 用户改了下拉，标黄要立刻跟着变 */
const probedMismatch = computed(() => probedRow.value
  ? !dialectMatches({ dbProduct: probedRow.value.dbProduct, dialect: form.value.dialect })
  : false)

function getList() {
  loading.value = true
  return meta
    .ensureDatasources(true)
    .then((rows) => {
      list.value = rows || []
    })
    .catch((e) => {
      proxy.$modal.msgError(e.message)
    })
    .finally(() => {
      loading.value = false
    })
}

function handleQuery() {
  appliedKeyword.value = queryParams.value.keyword || ''
}

function resetQuery() {
  proxy.resetForm('queryRef')
  appliedKeyword.value = ''
  getList()
}

function reset() {
  form.value = {
    name: '',
    jdbcUrl: '',
    username: '',
    password: '',
    dialect: '',
    poolMax: 5,
    queryTimeoutSeconds: 10
  }
  editing.value = null
  probedRow.value = null
  proxy.resetForm('dsRef')
}

function handleAdd() {
  reset()
  open.value = true
  title.value = '添加数据源'
}

function handleUpdate(row) {
  reset()
  form.value = {
    name: row.name || '',
    jdbcUrl: row.jdbcUrl || '',
    username: row.username || '',
    password: '',
    dialect: row.dialect || '',
    poolMax: row.poolMax || 5,
    queryTimeoutSeconds: row.queryTimeoutSeconds || 10
  }
  editing.value = row.code
  probedRow.value = row
  open.value = true
  title.value = '修改数据源 ' + row.code
}

function cancel() {
  open.value = false
  reset()
}

/** 测试不落库：先验再存。 */
function test() {
  // 按钮已置灰，这里是给程序化调用/状态竞态留的最后一道闸
  if (!canTest.value) {
    proxy.$modal.msgError('请先把名称、JDBC URL、用户名填完整再测试连接')
    return
  }
  testing.value = true
  admin
    .post('/datasources/test', { ...form.value, code: editing.value })
    .then((r) => {
      proxy.$modal[r.ok ? 'msgSuccess' : 'msgError'](r.message || (r.ok ? '连接正常' : '测试失败'))
    })
    .catch((e) => {
      proxy.$modal.msgError('测试失败：' + e.message)
    })
    .finally(() => {
      testing.value = false
    })
}

function submitForm() {
  proxy.$refs['dsRef'].validate((valid) => {
    if (!valid) return
    saving.value = true
    const isEdit = !!editing.value
    const req = isEdit
      ? admin.put('/datasources/' + encodeURIComponent(editing.value), { ...form.value })
      : admin.post('/datasources', { ...form.value })
    req
      .then((r) => {
        // code 由服务端生成，新增时必须回读：忽略入参之后，不拿它就不知道叫什么
        proxy.$modal.msgSuccess(isEdit ? '修改成功，下次请求将使用新连接池' : '新增成功，编码 ' + r.code)
        open.value = false
        reset()
        return getList().then(() => meta.ensureDatasets(true))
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

function handleDelete(row) {
  proxy.$modal
    .confirm(`是否确认删除数据源"${row.code}"？绑定它的数据集会一起失效（被引用时后端会拒绝删除）。`)
    .then(function () {
      return admin.delete('/datasources/' + encodeURIComponent(row.code))
    })
    .then(() => {
      getList()
      proxy.$modal.msgSuccess('删除成功')
    })
    .catch((e) => {
      // 取消是 'cancel'，不是错误；只有真失败才提示
      if (e && e.message && e !== 'cancel' && e !== 'close') proxy.$modal.msgError(e.message)
    })
}

getList()
ensureTenantList()
</script>

<style scoped>
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.url {
  word-break: break-all;
}
/* 手填方言与库自报产品不一致：这是"模型会写错方言"的现场，必须显眼 */
.mismatch {
  color: var(--el-color-warning);
  font-weight: 600;
}
</style>
