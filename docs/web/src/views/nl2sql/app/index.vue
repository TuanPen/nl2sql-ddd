<template>
  <div class="app-container">
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-tooltip :disabled="!quotaFull" content="已达上限，如需更多请联系平台" placement="bottom">
          <span>
            <el-button
              type="primary"
              plain
              icon="Plus"
              :disabled="quotaFull || !viewReady"
              @click="openCreate"
              v-hasPermi="['nl2sql:app:add']"
            >新建应用</el-button>
          </span>
        </el-tooltip>
      </el-col>
      <div v-if="quota.quota > 0" class="quota">
        应用 <b :class="{ full: quotaFull }">{{ quota.used }} / {{ quota.quota }}</b>
      </div>
      <right-toolbar :search="false" @queryTable="load" />
    </el-row>

    <div class="panel">
      <div class="filters">
        <el-input v-model="filter.name" placeholder="应用名" clearable style="width: 180px" />
        <el-select v-model="filter.status" placeholder="全部状态" clearable style="width: 130px">
          <el-option label="启用" value="0" />
          <el-option label="停用" value="1" />
        </el-select>
        <el-select v-model="filter.dataset" placeholder="全部业务域" clearable style="width: 180px">
          <el-option v-for="d in datasets" :key="d.code" :label="d.name" :value="d.code" />
        </el-select>
      </div>

      <MetaTable :rows="filtered" empty-text="还没有开放应用">
        <el-table-column label="应用名" width="140">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">{{ row.name }}</el-button>
            <div v-if="row.remark" class="sub">{{ row.remark }}</div>
          </template>
        </el-table-column>
        <el-table-column v-if="isPlatform" label="租户" width="100">
          <template #default="{ row }">{{ row.tenantName || row.tenantId }}</template>
        </el-table-column>
        <el-table-column label="业务域" width="120">
          <template #default="{ row }">{{ row.datasetName || row.datasetCode }}</template>
        </el-table-column>
        <!-- 凭证与 QPS 合并：10 列铺开会把操作列顶出视口（实测 1080px 下只看得到「编辑」） -->
        <el-table-column label="凭证" width="185">
          <template #default="{ row }">
            <code class="mono">{{ row.clientId }}</code>
            <el-button link icon="CopyDocument" @click="copy(row.clientId, 'client_id')" />
            <div class="sub mono">{{ row.secretPrefix }}… · {{ row.qps }} QPS</div>
          </template>
        </el-table-column>
        <el-table-column label="scope" width="110">
          <template #default="{ row }">
            <el-tooltip :content="scopesOf(row.scopes).join(' ')" placement="top">
              <span>
                <el-tag v-if="scopesOf(row.scopes).length" size="small" effect="plain">{{ scopesOf(row.scopes)[0] }}</el-tag>
                <span v-if="scopesOf(row.scopes).length > 1" class="sub">+{{ scopesOf(row.scopes).length - 1 }}</span>
              </span>
            </el-tooltip>
          </template>
        </el-table-column>
        <!-- 状态与最近调用合并：它们回答的是同一个问题 —— 这个应用还活着吗 -->
        <el-table-column label="状态 / 最近调用" width="130">
          <template #default="{ row }">
            <el-tag :type="row.status === '0' ? 'success' : 'info'" size="small" effect="plain">
              {{ row.status === '0' ? '启用' : '停用' }}
            </el-tag>
            <div class="sub" :class="{ stale: isStale(row.lastUsedAt) }">{{ relTime(row.lastUsedAt) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" align="center" width="150" class-name="small-padding fixed-width">
          <template #default="{ row }">
            <el-button link type="primary" icon="Edit" @click="openEdit(row)" v-hasPermi="['nl2sql:app:edit']">编辑</el-button>
            <el-dropdown trigger="click" @command="c => onRowCommand(c, row)">
              <el-button link type="primary">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="status" v-hasPermi="['nl2sql:app:status']">
                    {{ row.status === '0' ? '停用' : '启用' }}
                  </el-dropdown-item>
                  <el-dropdown-item command="secret" v-hasPermi="['nl2sql:app:secret']">重置秘钥</el-dropdown-item>
                  <el-dropdown-item command="delete" divided v-hasPermi="['nl2sql:app:remove']">删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </MetaTable>
    </div>

    <!-- 新建 / 编辑 -->
    <el-dialog :title="title" v-model="dlg" width="680px" append-to-body :close-on-click-modal="false">
      <el-form label-width="110px" label-position="left">
        <div class="group">归属</div>
        <el-form-item label="应用名">
          <el-input v-model="form.name" maxlength="64" show-word-limit placeholder="ERP 生产" />
        </el-form-item>
        <el-form-item v-if="isPlatform" label="所属租户">
          <el-select v-model="form.tenantId" placeholder="选择租户" style="width: 100%" @change="onTenantChange">
            <el-option v-for="t in tenants" :key="t.id" :label="t.name + '（' + t.code + '）'" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务域">
          <el-select v-model="form.datasetCode" placeholder="选择该租户下的业务域" style="width: 100%">
            <el-option v-for="d in domainOptions" :key="d.code" :label="d.name + '（' + d.code + '）'" :value="d.code" />
          </el-select>
          <div class="tip">决定了这个应用能查什么；一个应用只能绑一个域，要查两个域就建两个应用</div>
        </el-form-item>

        <el-form-item label="可见列">
          <!-- 空 = 不限制。 -->
          <el-select
            v-model="form.visibleColumns"
            multiple
            filterable
            allow-create
            default-first-option
            :disabled="!form.datasetCode"
            :placeholder="form.datasetCode ? '留空 = 允许全部列；填了就只下发这几列' : '先选业务域'"
            style="width: 100%"
          >
            <el-option v-for="c in columnOptions" :key="c" :label="c" :value="c" />
          </el-select>
          <div class="tip">
            留空 = 不限制（当前行为）。填了就只下发这几列；
            <b>选了列但一个都没匹配上，第三方会拿到空结果而不是全量</b>——这是刻意的，
            否则配错会静默把数据全给出去
          </div>
        </el-form-item>

        <div class="group">授权</div>
        <el-form-item label="scope">
          <el-checkbox-group v-model="form.scopes">
            <el-checkbox value="ask:query">ask:query 同步问答</el-checkbox>
            <el-checkbox value="ask:stream">ask:stream 流式问答</el-checkbox>
            <el-checkbox value="feedback:write">feedback:write 反馈</el-checkbox>
            <el-checkbox value="stats:read">stats:read 用量</el-checkbox>
          </el-checkbox-group>
          <div class="tip">默认勾前三个；stats:read 是给对接方看自己用量的，按需给</div>
        </el-form-item>

        <div class="group">限额</div>
        <div v-if="!isPlatform" class="tip group-tip">
          限流与令牌有效期由平台统一设定（每个应用独占 5 QPS，令牌最长 7 天）。需要调整请联系平台，
          这里改了也不会生效。
        </div>
        <el-form-item label="限流 QPS">
          <!-- 非平台视角置灰：后端同样会忽略入参，两边都拦住是为了别让人以为改得动 -->
          <el-input-number v-model="form.qps" :min="1" :max="50" :disabled="!isPlatform" controls-position="right" />
          <span class="tip inline">{{ isPlatform ? '该应用独占，与其他应用互不影响' : '由平台设定' }}</span>
        </el-form-item>

        <div class="group">浮窗文案（都可空，空了由平台默认值补齐）</div>
        <el-form-item label="标题">
          <el-input v-model="form.uiTitle" maxlength="32" placeholder="留空用平台默认「问一问」" />
        </el-form-item>
        <el-form-item label="欢迎语">
          <el-input v-model="form.uiWelcome" maxlength="255" placeholder="留空用平台默认；建议填你们自己的业务范围" />
        </el-form-item>
        <el-form-item label="输入框占位">
          <el-input v-model="form.uiPlaceholder" maxlength="64" placeholder="留空用平台默认「问点什么…」" />
        </el-form-item>

        <el-collapse>
          <el-collapse-item title="高级（改动会影响已接入的调用方）" name="adv">
            <el-form-item label="续期方式">
              <el-radio-group v-model="form.renewMode">
                <el-radio value="sliding">sliding（用着就续，默认）</el-radio>
                <el-radio value="manual">manual（到点必换）</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="闲置有效期">
              <el-input-number v-model="form.idleTtl" :min="60" :step="600" :disabled="!isPlatform" controls-position="right" /> 秒
              <span v-if="!isPlatform" class="tip inline">由平台设定</span>
            </el-form-item>
            <el-form-item label="绝对有效期">
              <el-input-number v-model="form.absoluteTtl" :min="300" :step="3600" :disabled="!isPlatform" controls-position="right" /> 秒
              <span v-if="!isPlatform" class="tip inline">由平台设定</span>
            </el-form-item>
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" />
            </el-form-item>
          </el-collapse-item>
        </el-collapse>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="saving" @click="save">确 定</el-button>
          <el-button @click="dlg = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 凭证：只显示一次 -->
    <el-dialog v-model="secretDlg" :title="secretTitle" width="560px" append-to-body :close-on-click-modal="false" :show-close="false">
      <div class="secret-row">
        <span class="k">client_id</span>
        <code class="mono v">{{ ack.clientId }}</code>
        <el-button link icon="CopyDocument" @click="copy(ack.clientId, 'client_id')" />
      </div>
      <div class="secret-row">
        <span class="k">client_secret</span>
        <code class="mono v">{{ ack.clientSecret }}</code>
        <el-button link icon="CopyDocument" @click="copy(ack.clientSecret, '秘钥')" />
      </div>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="秘钥只显示这一次，关闭后无法再次查看"
        description="丢了只能「重置秘钥」，重置后旧秘钥与在途 token 立即失效。"
        class="mt8"
      />
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="secretDlg = false">我已保存，关闭</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-drawer v-model="drawer" :title="detail.name" size="720px">
      <div class="drawer-tools">
        <el-button size="small" icon="Connection" :loading="testing" @click="runSelfTest">测试连接</el-button>
        <span class="sub">交付前跑一次：验应用状态、业务域、元数据、scope</span>
      </div>
      <div v-if="selfTest.steps.length" class="self-test">
        <div v-for="s in selfTest.steps" :key="s.name" class="st-row">
          <el-tag
            :type="s.status === 'OK' ? 'success' : (s.status === 'FAIL' ? 'danger' : 'info')"
            size="small"
            effect="plain"
            class="st-tag"
          >{{ s.status }}</el-tag>
          <span class="st-name">{{ s.name }}</span>
          <span class="st-detail">{{ s.detail }}</span>
        </div>
      </div>
      <el-tabs v-model="tab">
        <el-tab-pane label="用量" name="usage">
          <div class="usage-head">
            <el-radio-group v-model="usageDays" size="small" @change="loadUsage">
              <el-radio-button :value="7">近 7 天</el-radio-button>
              <el-radio-button :value="30">近 30 天</el-radio-button>
              <el-radio-button :value="90">近 90 天</el-radio-button>
            </el-radio-group>
            <span class="sub">共 {{ usage.total }} 条 · 与对接方看到的 /stats/usage 同一套聚合</span>
          </div>

          <div class="cards">
            <div class="card"><div class="k">总调用</div><div class="v">{{ usage.total }}</div></div>
            <div class="card"><div class="k">成功</div><div class="v ok">{{ pct(usage.okRate) }}</div></div>
            <div class="card"><div class="k">空结果</div><div class="v">{{ usage.empty }}</div></div>
            <div class="card"><div class="k">拒答</div><div class="v">{{ usage.refused }}</div></div>
            <div class="card"><div class="k">失败</div><div class="v danger">{{ usage.failed }}</div></div>
            <div class="card"><div class="k">平均耗时</div><div class="v">{{ usage.avgMs }} ms</div></div>
          </div>

          <div class="sec">按天</div>
          <div v-if="!usage.byDay.length" class="tip">这个窗口内没有调用。</div>
          <div v-else class="bars">
            <div v-for="d in usage.byDay" :key="d.date" class="bar-row">
              <span class="bar-date">{{ (d.date || '').slice(5) }}</span>
              <div class="bar-track">
                <div class="bar-fill" :style="{ width: barWidth(d.total) }"></div>
              </div>
              <span class="bar-num">{{ d.total }}</span>
            </div>
          </div>

          <div class="sec">按通道</div>
          <div v-if="!usage.byChannel.length" class="tip">没有数据。</div>
          <div v-for="c in usage.byChannel" :key="c.channel" class="chan-row">
            <span class="chan-name">{{ c.label }}</span>
            <el-progress
              :percentage="Math.round((c.share || 0) * 100)"
              :show-text="false"
              :stroke-width="8"
              :color="c.channel === 'freeform' ? '#e6a23c' : '#409eff'"
              style="flex: 1"
            />
            <span class="chan-meta">{{ c.queries }} 条 · 成功 {{ pct(c.okRate) }} · {{ c.avgMs }} ms</span>
          </div>

          <div class="sec">按终端用户<span class="sub">（X-User-Ref，取前 20）</span></div>
          <div v-if="!usage.byUser.length" class="tip">
            没有按用户的数据：调用方没传 X-User-Ref 时，整批调用只会落进「未传」那一桶。
          </div>
          <el-table v-else :data="usage.byUser" size="small" class="user-table">
            <el-table-column label="用户" min-width="160">
              <template #default="{ row }">
                <span v-if="row.userRef" class="mono">{{ row.userRef }}</span>
                <span v-else class="sub">未传 X-User-Ref</span>
              </template>
            </el-table-column>
            <el-table-column label="调用" width="90" align="right">
              <template #default="{ row }">{{ row.total }}</template>
            </el-table-column>
            <el-table-column label="成功率" width="90" align="right">
              <template #default="{ row }">{{ pct(row.okRate) }}</template>
            </el-table-column>
          </el-table>
          <div class="tip mt8">
            这一维与对接方 /stats/usage 里的 byUser 是同一份数据 —— 对方拿某几个用户的
            失败数来问时，这里能对上账。
          </div>

          <div class="sec">反馈</div>
          <div class="tip">
            有用 {{ usage.good }} · 答错 {{ usage.wrongAnswer }} ·
            口径不对 {{ usage.wrongCaliber }} · 太慢 {{ usage.tooSlow }}
            （有反馈的占比 {{ pct(usage.feedbackRate) }}）
          </div>

          <div class="sec">Top 问句</div>
          <div v-if="!usage.topQuestions.length" class="tip">还没有积累。</div>
          <div v-for="q in usage.topQuestions" :key="q.question" class="top-q">
            <span class="top-num">{{ q.total }}</span>
            <el-button link type="primary" class="top-text" @click="jumpToLogs">{{ q.question }}</el-button>
          </div>
        </el-tab-pane>

        <el-tab-pane label="接入信息" name="access">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="平台地址">{{ origin }}</el-descriptions-item>
            <el-descriptions-item label="client_id"><code class="mono">{{ detail.clientId }}</code></el-descriptions-item>
            <el-descriptions-item label="业务域">{{ detail.datasetName }}（{{ detail.datasetCode }}）</el-descriptions-item>
            <el-descriptions-item label="scope">{{ scopesOf(detail.scopes).join(' ') }}</el-descriptions-item>
            <el-descriptions-item label="限流">{{ detail.qps }} QPS</el-descriptions-item>
          </el-descriptions>
          <div class="tip mt8">client_secret 这里永远显示占位符：平台只存哈希，没法回填。</div>
          <pre class="curl">{{ curlText }}</pre>
          <el-button link icon="CopyDocument" @click="copy(curlText, 'curl')">复制这段 curl</el-button>
        </el-tab-pane>

        <el-tab-pane label="变更记录" name="changes">
          <el-table :data="changes" size="small" empty-text="还没有变更记录">
            <el-table-column label="时间" width="160">
              <template #default="{ row }">{{ (row.createdAt || '').replace('T', ' ').slice(0, 16) }}</template>
            </el-table-column>
            <el-table-column label="动作" width="90">
              <template #default="{ row }">{{ actionLabel(row.action) }}</template>
            </el-table-column>
            <el-table-column label="操作者" width="150">
              <template #default="{ row }">
                {{ row.operator || '-' }}
                <!-- 优先用后端解析好的租户名（docs/36 §5 要的是「张三（制造租户）」）； 拿不到才退回 id —— 租户管理员调不到租户清单，自己那行不该显示成「租户 100」 -->
                <span class="sub">（{{ row.operatorTenantName || (row.operatorTenantId ? '租户 ' + row.operatorTenantId : '平台') }}）</span>
              </template>
            </el-table-column>
            <el-table-column label="变化" min-width="240">
              <template #default="{ row }">
                <div class="diff">{{ describeChange(row) }}</div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, getCurrentInstance, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import admin from '@/utils/adminApi'
import MetaTable from '@/views/nl2sql/components/MetaTable.vue'

const { proxy } = getCurrentInstance()
const router = useRouter()

const rows = ref([])
const changes = ref([])
const tenants = ref([])
const datasets = ref([])
const isPlatform = ref(false)
/** 视角判定完成前不允许新建：QPS/有效期的可编辑性取决于它，抢在响应前打开会拿到置灰的默认值。 */
const viewReady = ref(false)
const quota = reactive({ used: 0, quota: 0 })

const filter = reactive({ name: '', status: '', dataset: '' })

const dlg = ref(false)
const drawer = ref(false)
const secretDlg = ref(false)
const saving = ref(false)
const title = ref('')
const secretTitle = ref('应用已创建，请立即保存凭证')
const editing = ref(null)
const tab = ref('access')
const detail = ref({})
const ack = reactive({ clientId: '', clientSecret: '' })

/** 用量（tab1）。 */
const usageDays = ref(7)
const testing = ref(false)
const selfTest = reactive({ ok: false, steps: [] })
const usage = reactive({
  total: 0, ok: 0, empty: 0, refused: 0, failed: 0, okRate: 0, avgMs: 0,
  // byUser 与对接方 /stats/usage 同源：这是唯一"对方看得到、平台也得看到"的切片
  byDay: [], byChannel: [], byUser: [], topQuestions: [],
  good: 0, wrongAnswer: 0, wrongCaliber: 0, tooSlow: 0, feedbackRate: 0
})

const origin = window.location.origin

const form = reactive({
  name: '', tenantId: null, datasetCode: '',
  scopes: ['ask:query', 'ask:stream', 'feedback:write'],
  qps: 5, renewMode: 'sliding', idleTtl: 7200, absoluteTtl: 604800,
  uiTitle: '', uiWelcome: '', uiPlaceholder: '', remark: '', visibleColumns: []
})

const quotaFull = computed(() => quota.quota > 0 && quota.used >= quota.quota)

/** scopes 的后端形态是空格分隔字符串（"ask:query ask:stream"），这是刻意的： 它同时出现在 /openapi/v1/profile 的对外响应里，第三方按字符串解析。 */
function scopesOf(v) {
  if (Array.isArray(v)) return v.filter(Boolean)
  if (typeof v === 'string') return v.trim().split(/\s+/).filter(Boolean)
  return []
}

/** 可见列候选项。 */
const columnOptions = ref([])

// 回填表单时 datasetCode 也会变，但那种变化不该清空已存的可见列。
let fillingForm = false

async function loadColumnOptions(code) {
  if (!code) { columnOptions.value = []; return }
  try {
    const r = await admin.get(`/datasets/${code}/meta`)
    const seen = new Set()
    for (const t of r.tables || []) {
      for (const c of t.columns || []) {
        if (!c.queryable) continue      // 不可查的列本来就不会出现在结果里
        const label = (c.bizName || '').trim() || c.name
        if (label) seen.add(label)
      }
    }
    for (const m of r.metrics || []) {
      const label = (m.bizName || '').trim() || m.code
      if (label) seen.add(label)        // 指标列也在结果里，能单独裁
    }
    columnOptions.value = [...seen].sort()
  } catch (e) {
    columnOptions.value = []
  }
}

watch(() => form.datasetCode, (code) => {
  // 换域要清空已选：旧域的列名在新域里不存在，留着提交会命中零列 → 第三方拿到空结果
  if (!fillingForm) form.visibleColumns = []
  loadColumnOptions(code)
})


const filtered = computed(() => rows.value.filter(r => {
  if (filter.name && !(r.name || '').includes(filter.name)) return false
  if (filter.status && r.status !== filter.status) return false
  if (filter.dataset && r.datasetCode !== filter.dataset) return false
  return true
}))

/** 平台视角才按选中的租户过滤；租户视角接口已经只返回自己的域。 */
const domainOptions = computed(() => {
  if (!isPlatform.value) return datasets.value
  if (!form.tenantId) return []
  return datasets.value.filter(d => d.tenantId === form.tenantId)
})

const curlText = computed(() => {
  const id = detail.value.clientId || '<client_id>'
  return 'curl -X POST ' + origin + '/openapi/v1/oauth/token \\\n'
    + "  -d 'grant_type=client_credentials' \\\n"
    + "  -d 'client_id=" + id + "' \\\n"
    + "  -d 'client_secret=<请粘贴你保存的那份>'"
})

function relTime(s) {
  if (!s) return '从未调用'
  const ms = Date.now() - new Date(s).getTime()
  if (ms < 60000) return '刚刚'
  if (ms < 3600000) return Math.floor(ms / 60000) + ' 分钟前'
  if (ms < 86400000) return Math.floor(ms / 3600000) + ' 小时前'
  return Math.floor(ms / 86400000) + ' 天前'
}

/** 超过 30 天标灰：一眼看出哪个应用已经死了、该回收配额。 */
function isStale(s) {
  return !s || Date.now() - new Date(s).getTime() > 30 * 86400000
}

const pct = v => ((v || 0) * 100).toFixed(1) + '%'

/** 按天条形的基准：全为 0 时给 1，避免除零算出 NaN 宽度（NaN 的百分比会让整条消失）。 */
const maxDay = computed(() => Math.max(1, ...usage.byDay.map(d => d.total)))
const barWidth = v => Math.round(((v || 0) / maxDay.value) * 100) + '%'

async function loadUsage() {
  if (!detail.value.id) return
  try {
    Object.assign(usage, await admin.get('/apps/' + detail.value.id + '/usage?days=' + usageDays.value))
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

/** 测试连接。 */
async function runSelfTest() {
  testing.value = true
  try {
    Object.assign(selfTest, await admin.post('/apps/' + detail.value.id + '/selftest'))
    // 服务端会记一条 SELFTEST 审计，顺手刷新变更记录
    changes.value = await admin.get('/apps/' + detail.value.id + '/changes')
  } catch (e) {
    proxy.$modal.msgError(e.message)
  } finally {
    testing.value = false
  }
}

/** Top 问句点进去：按应用筛日志，直接看到上下文（问句原文不再单独传，筛出来就是）。 */
function jumpToLogs() {
  router.push({
    path: '/nl2sql/log',
    query: { app: detail.value.id, ds: detail.value.datasetCode }
  })
}

function actionLabel(a) {
  return ({
    CREATE: '创建', UPDATE: '修改', STATUS: '启停', SECRET: '重置秘钥',
    SELFTEST: '测试连接', DELETE: '删除'
  })[a] || a
}

/** 把 before/after 压成一句人话；没有变化就给「—」。 */
function describeChange(row) {
  const b = row.before || {}
  const a = row.after || {}
  const keys = ['name', 'datasetCode', 'qps', 'status', 'renewMode', 'uiTitle', 'secretPrefix']
  const labels = {
    name: '名称', datasetCode: '业务域', qps: 'QPS', status: '状态',
    renewMode: '续期', uiTitle: '标题', secretPrefix: '秘钥'
  }
  const parts = keys.filter(k => String(b[k] ?? '') !== String(a[k] ?? ''))
    .map(k => labels[k] + '：' + (b[k] ?? '—') + ' → ' + (a[k] ?? '—'))
  if (row.action === 'CREATE') return '新建应用'
  if (row.action === 'DELETE') return '删除应用'
  if (row.action === 'SELFTEST') return '执行了一次测试连接'
  return parts.length ? parts.join('；') : '—'
}

async function copy(text, label) {
  try {
    await navigator.clipboard.writeText(text || '')
    proxy.$modal.msgSuccess(label + ' 已复制')
  } catch (e) {
    proxy.$modal.msgError('复制失败，请手动选中')
  }
}

async function load() {
  try {
    rows.value = await admin.get('/apps')
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
  try {
    const q = await admin.get('/apps/quota')
    quota.used = q.used
    quota.quota = q.quota
  } catch (e) {
    // 配额指示拿不到不该影响列表：置 0 表示不显示
    quota.used = 0
    quota.quota = 0
  }
}

/** 平台视角才拉得到租户清单；403 就说明是租户视角，不显示租户列与租户下拉。 */
async function loadTenantsAndDatasets() {
  try {
    tenants.value = await admin.get('/tenants')
    isPlatform.value = true
  } catch (e) {
    isPlatform.value = false
  }
  try {
    datasets.value = await admin.get('/datasets')
  } catch (e) {
    datasets.value = []
  }
  viewReady.value = true
}

function resetForm() {
  fillingForm = true
  Object.assign(form, {
    name: '', tenantId: isPlatform.value ? null : undefined, datasetCode: '',
    scopes: ['ask:query', 'ask:stream', 'feedback:write'],
    qps: 5, renewMode: 'sliding', idleTtl: 7200, absoluteTtl: 604800,
    uiTitle: '', uiWelcome: '', uiPlaceholder: '', remark: '', visibleColumns: []
  })
  // 清空后要同步把候选项也清掉，否则残留上一个域的列名
  columnOptions.value = []
  fillingForm = false
}

function openCreate() {
  if (quotaFull.value) return
  editing.value = null
  title.value = '新建开放应用'
  resetForm()
  dlg.value = true
}

function openEdit(row) {
  editing.value = row
  title.value = '编辑 ' + row.name
  fillingForm = true
  Object.assign(form, {
    name: row.name,
    tenantId: row.tenantId,
    datasetCode: row.datasetCode,
    scopes: scopesOf(row.scopes),
    qps: row.qps,
    renewMode: row.renewMode || 'sliding',
    idleTtl: row.idleTtl,
    absoluteTtl: row.absoluteTtl,
    uiTitle: row.uiTitle || '',
    uiWelcome: row.uiWelcome || '',
    uiPlaceholder: row.uiPlaceholder || '',
    remark: row.remark || '',
    visibleColumns: [...(row.visibleColumns || [])]
  })
  loadColumnOptions(row.datasetCode)
  fillingForm = false
  dlg.value = true
}

/** 换租户要清掉已选的域：域属于旧租户，留着提交必然被后端拒。 */
function onTenantChange() {
  form.datasetCode = ''
}

async function save() {
  if (!form.name.trim()) return proxy.$modal.msgError('应用名必填')
  if (isPlatform.value && !form.tenantId) return proxy.$modal.msgError('请选择所属租户')
  if (!form.datasetCode) return proxy.$modal.msgError('请选择业务域')
  if (!form.scopes.length) return proxy.$modal.msgError('至少勾选一个 scope')

  const payload = { ...form }
  // scopes 后端收空格分隔串；直接传数组会被 Jackson 判成非法 JSON（实测 400 「请求体不是合法的 JSON」，提示还是给指标的，容易误判成别的问题）
  payload.scopes = (form.scopes || []).join(' ')
  if (!isPlatform.value) delete payload.tenantId

  saving.value = true
  try {
    if (editing.value) {
      await admin.put('/apps/' + editing.value.id, payload)
      proxy.$modal.msgSuccess('已保存')
      dlg.value = false
    } else {
      const r = await admin.post('/apps', payload)
      dlg.value = false
      ack.clientId = r.clientId
      ack.clientSecret = r.clientSecret
      secretTitle.value = '应用已创建，请立即保存凭证'
      secretDlg.value = true
    }
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
    if (e.hint) proxy.$modal.msgWarning(e.hint)
  } finally {
    saving.value = false
  }
}

/** 行操作下拉的分发。 */
function onRowCommand(cmd, row) {
  if (cmd === 'status') toggleStatus(row)
  else if (cmd === 'secret') resetSecret(row)
  else if (cmd === 'delete') remove(row)
}

async function toggleStatus(row) {
  const next = row.status === '0' ? '1' : '0'
  if (next === '1') {
    try {
      await proxy.$modal.confirm(
        '停用「' + row.name + '」？该应用的所有在途 token 会立即失效，调用方会收到 401。')
    } catch (e) {
      return
    }
  }
  try {
    await admin.put('/apps/' + row.id + '/status', { status: next })
    proxy.$modal.msgSuccess(next === '1' ? '已停用' : '已启用')
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

/** 不可逆操作：要求输入应用名，不是"点确定"。 */
async function resetSecret(row) {
  let value
  try {
    const r = await proxy.$modal.prompt(
      '旧秘钥与在途 token 会立即失效，调用方下次换 token 会拿到 invalid_client。请输入应用名以确认：',
      '重置「' + row.name + '」的秘钥',
      { inputPlaceholder: row.name })
    value = (r.value || '').trim()
  } catch (e) {
    return
  }
  if (value !== row.name) return proxy.$modal.msgError('应用名不一致，已取消')
  try {
    const r = await admin.post('/apps/' + row.id + '/secret')
    ack.clientId = r.clientId
    ack.clientSecret = r.clientSecret
    secretTitle.value = '秘钥已重置，请立即保存'
    secretDlg.value = true
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

async function remove(row) {
  let value
  try {
    const r = await proxy.$modal.prompt(
      '删除不可逆，且历史用量会失去应用名。要求已停用满 7 天。请输入应用名以确认：',
      '删除「' + row.name + '」',
      { inputPlaceholder: row.name })
    value = (r.value || '').trim()
  } catch (e) {
    return
  }
  if (value !== row.name) return proxy.$modal.msgError('应用名不一致，已取消')
  try {
    await admin.delete('/apps/' + row.id)
    proxy.$modal.msgSuccess('已删除')
    await load()
  } catch (e) {
    proxy.$modal.msgError(e.message)
    if (e.hint) proxy.$modal.msgWarning(e.hint)
  }
}

async function openDetail(row) {
  try {
    detail.value = await admin.get('/apps/' + row.id)
    changes.value = await admin.get('/apps/' + row.id + '/changes')
    tab.value = 'usage'
    selfTest.steps = []
    selfTest.ok = false
    drawer.value = true
    await loadUsage()
  } catch (e) {
    proxy.$modal.msgError(e.message)
  }
}

onMounted(async () => {
  await loadTenantsAndDatasets()
  await load()
})
</script>

<style scoped>
.panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-bg-color);
  padding: 10px 12px;
}
.filters {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}
.quota {
  display: inline-flex;
  align-items: center;
  margin-left: 12px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.quota b {
  margin-left: 4px;
  color: var(--el-text-color-primary);
}
.full {
  color: var(--el-color-warning) !important;
}
.sub {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.stale {
  color: var(--el-text-color-placeholder);
}
.mono {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
}
.scope-tag {
  margin: 0 4px 2px 0;
}
.tip {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  line-height: 1.6;
}
.tip.inline {
  margin-left: 10px;
}
.group {
  margin: 6px 0 10px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--el-text-color-regular);
  border-left: 3px solid var(--el-color-primary);
  padding-left: 8px;
}
.group-tip {
  margin: -4px 0 10px 11px;
  max-width: 480px;
}
.secret-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.secret-row .k {
  width: 110px;
  color: var(--el-text-color-secondary);
  font-size: 12.5px;
}
.secret-row .v {
  flex: 1;
  word-break: break-all;
  background: var(--el-fill-color-light);
  padding: 6px 8px;
  border-radius: 4px;
}
.mt8 {
  margin-top: 8px;
}
.curl {
  margin: 10px 0 6px;
  padding: 10px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
.diff {
  font-size: 12.5px;
  line-height: 1.6;
}

/* ---- 测试连接 ---- */
.drawer-tools {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.self-test {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
  margin-bottom: 12px;
  background: var(--el-fill-color-lighter);
}
.st-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 3px 0;
}
.st-tag {
  width: 52px;
  text-align: center;
  flex: none;
}
.st-name {
  width: 74px;
  font-size: 12.5px;
  font-weight: 600;
  flex: none;
}
.st-detail {
  font-size: 12px;
  color: var(--el-text-color-regular);
  line-height: 1.6;
}

/* ---- 用量 tab ---- */
.usage-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}
.cards {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.card {
  flex: 1 1 100px;
  min-width: 100px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
}
.card .k {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
}
.card .v {
  font-size: 18px;
  font-weight: 600;
  margin-top: 2px;
}
.card .v.ok {
  color: var(--el-color-success);
}
.card .v.danger {
  color: var(--el-color-danger);
}
.sec {
  margin: 14px 0 6px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--el-text-color-regular);
  border-left: 3px solid var(--el-color-primary);
  padding-left: 8px;
}
.bars {
  max-height: 240px;
  overflow-y: auto;
}
.bar-row {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 20px;
}
.bar-date {
  width: 42px;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  font-family: Consolas, Monaco, monospace;
}
.bar-track {
  flex: 1;
  height: 8px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  overflow: hidden;
}
.bar-fill {
  height: 100%;
  background: var(--el-color-primary);
  border-radius: 4px;
  transition: width 0.2s;
}
.bar-num {
  width: 44px;
  text-align: right;
  font-size: 11.5px;
  color: var(--el-text-color-regular);
}
.chan-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.chan-name {
  width: 96px;
  font-size: 12.5px;
}
.chan-meta {
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.top-q {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 2px 0;
}
.top-num {
  width: 40px;
  text-align: right;
  font-size: 11.5px;
  color: var(--el-text-color-secondary);
  font-family: Consolas, Monaco, monospace;
}
.top-text {
  text-align: left;
  white-space: normal;
  word-break: break-all;
}
</style>
