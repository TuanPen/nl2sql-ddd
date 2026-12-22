/** 按 meta.permi 剪侧栏路由。 */
export function filterRoutesByPermi(routes, hasPermi, atPlatform) {
  const onPlatform = typeof atPlatform === 'function' ? atPlatform() : true
  const out = []
  for (const route of routes || []) {
    const meta = route.meta || {}
    if (meta.platformOnly && !onPlatform) continue
    if (meta.permi && !hasPermi(meta.permi)) continue

    if (route.children && route.children.length) {
      const kids = filterRoutesByPermi(route.children, hasPermi, atPlatform)
      // 子项全被剪掉 → 父项也不该留：留一个点开空白的「数据中台」比不显示更糟
      if (!kids.length) continue
      out.push(Object.assign({}, route, { children: kids }))
    } else {
      out.push(route)
    }
  }
  return out
}
