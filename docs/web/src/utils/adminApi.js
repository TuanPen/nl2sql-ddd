import axios from 'axios'
import { authHeaders, toBusinessError, unwrap } from '@/utils/api'

/** 管理接口实例（/api/admin/）。 */
const admin = axios.create({
  baseURL: '/api/admin',
  timeout: 60000
})

admin.interceptors.request.use(config => {
  const extra = authHeaders(null, config.url, { dataset: false })
  Object.keys(extra).forEach(k => {
    if (typeof config.headers.set === 'function') config.headers.set(k, extra[k])
    else config.headers[k] = extra[k]
  })
  return config
})

admin.interceptors.response.use(
  response => unwrap(response.data),
  error => Promise.reject(toBusinessError(error))
)

/** 拼路径里的数据集编码。 */
export const dsPath = code => '/datasets/' + encodeURIComponent(code)

export default admin
