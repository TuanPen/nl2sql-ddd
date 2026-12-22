import { ref } from 'vue'
import { lexicon } from '@/api/ask'

/** 输入联想：词表拉取 + 本地匹配 + 光标定位。 */

/** 光标前最长回溯 8 个字：覆盖"商品销售金额"这类长词，又不至于把整句都当上下文。 */
const MAX_CTX = 8

/** 词表缓存时长。 */
const TTL_MS = 60 * 1000

const CACHE_PREFIX = 'nl2sql-lexicon:'

function readCache(key) {
  try {
    const raw = sessionStorage.getItem(key)
    if (!raw) return null
    const hit = JSON.parse(raw)
    if (!hit || !Array.isArray(hit.terms)) return null
    if (Date.now() - (hit.at || 0) > TTL_MS) return null
    return hit
  } catch (e) {
    return null
  }
}

function writeCache(key, value) {
  try {
    sessionStorage.setItem(key, JSON.stringify(value))
  } catch (e) {
    // 超配额/隐私模式：缓存失败不影响使用，下次重拉而已
  }
}

/** 从光标处往前逐级取后缀，命中最长的一级就停。 */
export function matchTerms(terms, text, caret, limit = 6) {
  if (!Array.isArray(terms) || !terms.length || typeof text !== 'string' || caret == null) {
    return { ctx: '', hits: [] }
  }
  const upto = text.slice(0, Math.max(0, Math.min(caret, text.length)))
  for (let len = Math.min(MAX_CTX, upto.length); len >= 1; len--) {
    const ctx = upto.slice(-len)
    const hits = []
    for (const t of terms) {
      const w = t && t.w
      if (typeof w === 'string' && w.length > len && w.startsWith(ctx)) {
        hits.push(t)
      }
    }
    if (hits.length) {
      return { ctx, hits: rank(hits, len).slice(0, limit) }
    }
  }
  return { ctx: '', hits: [] }
}

/** 候选排序：示例里常用 > 补全得少（更贴）> 短词 > 字典序。 */
function rank(hits, ctxLen) {
  return hits.slice().sort((a, b) => {
    const ha = Number(a.h) || 0
    const hb = Number(b.h) || 0
    if (ha !== hb) return hb - ha
    const addA = a.w.length - ctxLen
    const addB = b.w.length - ctxLen
    if (addA !== addB) return addA - addB
    if (a.w.length !== b.w.length) return a.w.length - b.w.length
    return a.w.localeCompare(b.w)
  })
}

/** 隐藏的镜像节点：只用来量光标落在第几行第几列，用完不留在可见区域。 */
let mirror = null

const MIRROR_PROPS = [
  'fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'letterSpacing',
  'lineHeight', 'textTransform', 'wordSpacing', 'textIndent',
  'paddingTop', 'paddingRight', 'paddingBottom', 'paddingLeft',
  'boxSizing', 'whiteSpace', 'wordBreak', 'overflowWrap'
]

function ensureMirror(el) {
  if (!mirror) {
    mirror = document.createElement('div')
    mirror.setAttribute('aria-hidden', 'true')
    mirror.style.position = 'absolute'
    mirror.style.top = '0'
    mirror.style.left = '-99999px'
    mirror.style.visibility = 'hidden'
    mirror.style.overflow = 'hidden'
    document.body.appendChild(mirror)
  }
  const cs = window.getComputedStyle(el)
  MIRROR_PROPS.forEach(p => { mirror.style[p] = cs[p] })
  // clientWidth 已含 padding、不含边框与滚动条 —— 正是文本排版的可用宽度
  mirror.style.width = el.clientWidth + 'px'
  mirror.style.height = 'auto'
}

/** 算出光标在视口坐标系里的位置，供浮层定位。 */
export function caretPoint(el, caret) {
  if (!el) return { x: 0, y: 0 }
  ensureMirror(el)
  const before = el.value.slice(0, Math.max(0, caret))
  mirror.innerHTML = ''
  mirror.appendChild(document.createTextNode(before))
  const marker = document.createElement('span')
  marker.textContent = '\u200b'
  mirror.appendChild(marker)

  const mRect = mirror.getBoundingClientRect()
  const sRect = marker.getBoundingClientRect()
  const lineHeight = parseFloat(window.getComputedStyle(el).lineHeight) || 20
  const box = el.getBoundingClientRect()

  // padding box 原点 = 边框盒原点 + 左边框/上边框宽度（不能用 offsetWidth-clientWidth， 那个差里还含滚动条宽度，除一半会把浮层整体推偏）
  const originX = box.left + el.clientLeft
  const originY = box.top + el.clientTop
  return {
    x: Math.round(originX + (sRect.left - mRect.left) - el.scrollLeft),
    y: Math.round(originY + (sRect.top - mRect.top) - el.scrollTop + lineHeight)
  }
}

export default function useLexicon() {
  const terms = ref([])
  const version = ref('')
  const loading = ref(false)
  let loadedFor = ''

  /** 换域后必须重拉：词表是按 dataset 取的，不换就是上一个域的词 */
  async function load(datasetCode, force = false) {
    if (!datasetCode) {
      terms.value = []
      version.value = ''
      loadedFor = ''
      return
    }
    const key = CACHE_PREFIX + datasetCode
    if (!force) {
      const hit = readCache(key)
      if (hit) {
        terms.value = hit.terms
        version.value = hit.v || ''
        loadedFor = datasetCode
        return
      }
    }
    loading.value = true
    try {
      const data = await lexicon(datasetCode)
      const list = data && Array.isArray(data.terms) ? data.terms : []
      terms.value = list
      version.value = (data && data.v) || ''
      loadedFor = datasetCode
      writeCache(key, { v: version.value, terms: list, at: Date.now() })
    } catch (e) {
      // 拉不到就当作没有联想，绝不让它挡住提问
      terms.value = []
      version.value = ''
      loadedFor = datasetCode
    } finally {
      loading.value = false
    }
  }

  function reset() {
    terms.value = []
    version.value = ''
    loadedFor = ''
  }

  /** 当前域是否已经加载过（避免每次 focus 都重拉） */
  function isLoadedFor(datasetCode) {
    return !!datasetCode && loadedFor === datasetCode
  }

  return { terms, version, loading, load, reset, isLoadedFor }
}
