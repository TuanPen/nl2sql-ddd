import Cookies from 'js-cookie'

const TokenKey = 'Admin-Token'

/** 取当前令牌。 */
export function getToken() {
  const token = Cookies.get(TokenKey)
  if (!token || token === 'undefined' || token === 'null') {
    return undefined
  }
  return token
}

export function setToken(token) {
  if (!token || token === 'undefined' || token === 'null') {
    // 拒绝把无效值写进 cookie：写进去之后就得靠上面那段去兜，不如从一开始就不写
    return removeToken()
  }
  return Cookies.set(TokenKey, token)
}

export function removeToken() {
  return Cookies.remove(TokenKey)
}
