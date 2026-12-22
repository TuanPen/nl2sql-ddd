-- tenant_id / operator_tenant_id 的库内注释

-- 目录级：租户边界就是这三张表的可见边界
COMMENT ON COLUMN datasource.tenant_id IS '归属租户。0=平台（超管），>0=对应 sys_tenant.tenant_id。查不到即视为不存在（404 而非 403）';
COMMENT ON COLUMN dataset.tenant_id    IS '归属租户。决定 DatasetCatalog.resolve 的可见范围；跨租户按 code 访问返回 404';
COMMENT ON COLUMN example.tenant_id    IS '归属租户。示例召回只在本租户内匹配，不跨租户借样例句';

-- meta_*：tenant_id 是冗余列，真正的归属由 dataset 决定
COMMENT ON COLUMN meta_table.tenant_id    IS '归属租户（冗余列，真值取自 dataset.tenant_id）。用于免 join 的按租户扫描，写入时统一填';
COMMENT ON COLUMN meta_column.tenant_id   IS '归属租户（冗余列，真值取自 dataset.tenant_id）';
COMMENT ON COLUMN meta_metric.tenant_id   IS '归属租户（冗余列，真值取自 dataset.tenant_id）';
COMMENT ON COLUMN meta_relation.tenant_id IS '归属租户（冗余列，真值取自 dataset.tenant_id）';

-- 运行痕迹：写入时由过滤器从登录态填，不接受客户端传值
COMMENT ON COLUMN schema_chunk.tenant_id   IS '归属租户。向量召回按此过滤，缺了会跨租户召回别人的表结构';
COMMENT ON COLUMN query_log.tenant_id      IS '归属租户（提问者）。日志页只查本租户；平台视角不带条件看全部';
COMMENT ON COLUMN query_feedback.tenant_id IS '归属租户（反馈者），与对应 query_log 行一致';

-- 若依 7 张表
COMMENT ON COLUMN sys_user.tenant_id       IS '归属租户。超管（user_id=1）为 0，不是默认租户 1 —— 写错不报错，只会让他失去平台视角';
COMMENT ON COLUMN sys_role.tenant_id       IS '归属租户。授权时 assertGrantWithinOwnMenus 要求授出的菜单不超过本租户可见范围';
COMMENT ON COLUMN sys_dept.tenant_id       IS '归属租户。部门树只在本租户内展开，不跨租户挂子部门';
COMMENT ON COLUMN sys_post.tenant_id       IS '归属租户。岗位是租户自维护的字典，平台不下发';
COMMENT ON COLUMN sys_oper_log.tenant_id   IS '**生效**租户（操作发生在哪个租户上下文），不等于操作者归属；与 operator_tenant_id 成对使用';
COMMENT ON COLUMN sys_logininfor.tenant_id IS '归属租户（登录者），按登录时刻的归属填，不随之后调整归属而变';

-- 两级回退的第一级：平台默认值落 0，租户覆盖行落自己的 tenant_id。
COMMENT ON COLUMN sys_config.tenant_id     IS '配置作用域：0=平台默认值（所有租户可见），>0=该租户的覆盖值。读取时先查本租户再回退到 0';

-- 审计双列的第二列
COMMENT ON COLUMN sys_oper_log.operator_tenant_id IS '**操作者归属**租户。超管跨租户操作时本列为 0、tenant_id 为被操作租户；缺了这列，租户管理员在日志里只会看到一个陌生的 operator';
