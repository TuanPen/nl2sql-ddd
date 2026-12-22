<template>
  <div class="app-container">
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button
          type="primary"
          plain
          icon="Plus"
          @click="openCreate"
          v-hasPermi="['nl2sql:tenant:add']"
        >新增</el-button>
      </el-col>
      <right-toolbar :search="false" @queryTable="load" />
    </el-row>

    <div class="panel">
      <MetaTable :rows="rows" empty-text="还没有租户">
        <el-table-column prop="id" label="ID" width="60" align="right" />
        <el-table-column label="编码" width="130">
          <template #default="{ row }"><code>{{ row.tenantCode }}</code></template>
        </el-table-column>
        <el-table-column label="名称" min-width="160">
          <template #default="{ row }">
            {{ row.tenantName }}
            <div v-if="row.remark" class="sub">{{ row.remark }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'info'" size="small" effect="plain">
              {{ row.status === '0' ? '正常' : '停用' }}
            </el-tag>
            <el-tag v-if="expired(row)" type="danger" size="small" effect="plain">已过期</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="到期" width="120">
          <template #default="{ row }">{{ (row.expireAt || '').slice(0, 10) || '不限' }}</template>
        </el-table-column>
        <el-table-column label="数据源" width="110" align="center">
          <template #default="{ row }">
            <span :class="row.datasourceCount >= row.maxDatasources ? 'full' : ''">
              {{ row.datasourceCount }} / {{ row.maxDatasources }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="数据集" width="110" align="center">
          <template #default="{ row }">
            <span :class="row.datasetCount >= row.maxDatasets ? 'full' : ''">
              {{ row.datasetCount }} / {{ row.maxDatasets }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="用户" width="70" align="right">
          <template #default="{ row }">
            <span :class="row.userCount ? '' : 'warn'">{{ row.userCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="创建" width="120">
          <template #default="{ row }">{{ (row.createTime || '').slice(0, 10) }}</template>
        </el-table-column>
        <el-table-column label="操作" align="center" width="300" class-name="small-padding fixed-width">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              icon="Edit"
              @click="openEdit(row)"
              v-hasPermi="['nl2sql:tenant:edit']"
            >修改</el-button>
            <el-button
              link
              type="primary"
              @click="toggleStatus(row)"
              v-hasPermi="['nl2sql:tenant:edit']"
            >{{ row.status === '0' ? '停用' : '恢复' }}</el-button>
            <el-button link type="primary" @click="switchTo(row)">切过去</el-button>
            <el-button
              link
              type="primary"
              icon="Delete"
              @click="remove(row)"
              v-hasPermi="['nl2sql:tenant:remove']"
            >删除</el-button>
          </template>
        </el-table-column>
      </MetaTable>
    </div>

    <el-dialog :title="title" v-model="dlg" width="600px" append-to-body :close-on-click-modal="false">
      <el-form label-width="110px" label-position="left">
        <el-form-item label="编码">
          <el-input v-model="form.tenantCode" :disabled="!!editing" placeholder="acme / hz_mfg" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="form.tenantName" placeholder="杭州某制造" />
        </el-form-item>
        <el-form-item label="状态">
          <el-radio-group v-model="form.status">
            <el-radio value="0">正常</el-radio>
            <el-radio value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="到期时间">
          <el-date-picker
            v-model="form.expireAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="留空表示不限"
            clearable
          />
        </el-form-item>
        <el-form-item label="数据源上限">
          <el-input-number v-model="form.maxDatasources" :min="0" :max="99" controls-position="right" />
        </el-form-item>
        <el-form-item label="数据集上限">
          <el-input-number v-model="form.maxDatasets" :min="0" :max="99" controls-position="right" />
        </el-form-item>
        <el-form-item label="开放应用上限">
          <el-input-number v-model="form.openAppQuota" :min="0" :max="99" controls-position="right" />
          <div class="sub" style="line-height: 1.6">
            默认 5。<b>停用的应用也计数</b>（只排除已删除），否则「停用旧应用→新建」可以无限套用。
            每个应用独占一组 QPS，所以这是资源上限而不是限流。
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="saving" @click="save">确 定</el-button>
          <el-button @click="dlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { getCurrentInstance, onMounted, reactive, ref } from 'vue'
import admin from '@/utils/adminApi'
import useTenantStore from '@/store/modules/tenant'
import MetaTable from '@/views/nl2sql/components/MetaTable.vue'

const { proxy } = getCurrentInstance()
const tenantStore = useTenantStore()
const title = ref('')

const rows = ref([])
const loading = ref(false)
const saving = ref(false)
const dlg = ref(false)
const editing = ref(null)

// 字段名与后端 TenantSaveDTO 一致（tenantCode / tenantName）： 原来写成 code / name。
const form = reactive({
  tenantCode: '', tenantName: '', status: '0', expireAt: null,
  maxDatasources: 3, maxDatasets: 5, openAppQuota: 5, remark: ''
})

const expired = row => !!row.expireAt && new Date(row.expireAt) < new Date() && row.status === '0'

async function load() {
  loading.value = true
  try {
    rows.value = await admin.get('/tenants')
  } catch (e) {
    proxy.$modal.msgError(e.message)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  title.value = '添加租户'
  Object.assign(form, {
    tenantCode: '', tenantName: '', status: '0', expireAt: null,
    maxDatasources: 3, maxDatasets: 5, openAppQuota: 5, remark: ''
  })
  dlg.value = true
}

function openEdit(row) {
  editing.value = row
  title.value = '修改租户 ' + row.tenantName
  Object.assign(form, {
    tenantCode: row.tenantCode,
    tenantName: row.tenantName,
    status: row.status,
    expireAt: row.expireAt ? String(row.expireAt).slice(0, 19) : null,
    maxDatasources: row.maxDatasources,
    maxDatasets: row.maxDatasets,
    openAppQuota: row.openAppQuota,
    remark: row.remark || ''
  })
  dlg.value = true
}

async function save() {
  if (!form.tenantName.trim()) return proxy.$modal.msgError('名称必填')
  if (!editing.value && !form.tenantCode.trim()) return proxy.$modal.msgError('编码必填')
  saving.value = true
  try {
    if (editing.value) {
      // PUT 是整份替换：expireAt=null 表示"清空到期时间"，不是"不改"
      await admin.put('/tenants/' + editing.value.tenantId, { ...form })
      proxy.$modal.msgSuccess('已保存')
    } else {
      const r = await admin.post('/tenants', { ...form })
      proxy.$modal.msgSuccess('已创建，租户 ID ' + r.tenantId + '。下一步：切到该租户再建用户')
    }
    dlg.value = false
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
    if (e.hint) proxy.$modal.msgWarning(e.hint)
  } finally {
    saving.value = false
  }
}

/** 停用/恢复走同一个 PUT：服务端收的是整份状态，不是"切换"这个动作。 */
async function toggleStatus(row) {
  const next = row.status === '0' ? '1' : '0'
  if (next === '1') {
    try {
      await proxy.$modal.confirm(
        `是否确认停用租户"${row.tenantName}"？停用后仍可登录、仍能看历史问答，但不能提问、不能改元数据。`)
    } catch (e) {
      return
    }
  }
  try {
    await admin.put('/tenants/' + row.tenantId, {
      tenantCode: row.tenantCode, tenantName: row.tenantName, status: next,
      expireAt: row.expireAt ? String(row.expireAt).slice(0, 19) : null,
      maxDatasources: row.maxDatasources, maxDatasets: row.maxDatasets,
      openAppQuota: row.openAppQuota, remark: row.remark || ''
    })
    proxy.$modal.msgSuccess(next === '1' ? '已停用（最多 30 秒后对所有实例生效）' : '已恢复')
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

function switchTo(row) {
  // 整页重载：数据集目录、菜单、历史全都变，增量刷新迟早漏一个 store
  tenantStore.switchTo(row.tenantId)
  proxy.$modal.msgSuccess('已切到 ' + row.tenantName + '，正在刷新页面')
  setTimeout(() => window.location.reload(), 300)
}

async function remove(row) {
  try {
    await proxy.$modal.confirm(
      `是否确认删除租户"${row.tenantName}"？只有完全没有数据（数据集/数据源/用户都为 0）时才允许。`)
  } catch (e) {
    return
  }
  try {
    await admin.delete('/tenants/' + row.tenantId)
    proxy.$modal.msgSuccess('已删除')
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
    if (e.hint) proxy.$modal.msgWarning(e.hint)
  }
}

onMounted(load)
</script>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  row-gap: 8px;
  margin-bottom: 10px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
  padding: 10px 12px;
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.full {
  color: var(--el-color-warning);
  font-weight: 600;
}
.warn {
  color: var(--el-color-warning);
}

.page {
  padding: 14px 16px 24px;
}
</style>
