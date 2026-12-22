/**
 * v-hasPermi 操作权限处理
 * Copyright (c) 2019 ruoyi
 *
 * ★ 判定必须委托给 `plugins/auth.js#hasPermi`，不要在这里再写一遍。
 *
 * 历史坑：这里原本独立遍历 permissions 数组，而超管的 permissions 只有底座那 62 个、
 * 不含 `nl2sql:*`。结果超管登录后，所有带 `v-hasPermi` 的按钮（新增 / 修改 / 删除 /
 * 测试连接 / 采纳草稿 …）被 `removeChild` 从 DOM 里删掉，管理台退化成只读——
 * 而后端 `@RequirePerm` 明明放行（admin 角色绕过权限点）。
 *
 * 症状极具误导性：按钮不是"禁用"而是**不存在**，页面上看不出任何错误，
 * 与"这个功能还没做"完全一样。同一套规则写两份，改一份就必然留下这个缺口。
 */
import auth from '@/plugins/auth'

export default {
  mounted(el, binding) {
    const { value } = binding

    if (value && value instanceof Array && value.length > 0) {
      // 语义与 auth.hasPermiOr 相同：满足其中任意一个即可
      if (!auth.hasPermiOr(value)) {
        el.parentNode && el.parentNode.removeChild(el)
      }
    } else {
      throw new Error(`请设置操作权限标签值`)
    }
  }
}
