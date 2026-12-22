package vip.changpeng.nl2sql.infrastructure.adapter.repository;

import jakarta.annotation.Resource;
import org.springframework.stereotype.Repository;
import vip.changpeng.nl2sql.domain.identity.adapter.repository.ISysUserRepository;
import vip.changpeng.nl2sql.domain.identity.model.entity.SysUserEntity;
import vip.changpeng.nl2sql.infrastructure.dao.ISysUserDao;
import vip.changpeng.nl2sql.infrastructure.dao.po.SysUserPO;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 用户与权限仓储的实现：PO → 实体搬运，不吞异常。 */
@Repository
public class SysUserRepository implements ISysUserRepository {

    @Resource
    private ISysUserDao dao;

    @Override
    public SysUserEntity findByUserName(String userName) {
        return toEntity(dao.selectByUserName(userName));
    }

    @Override
    public SysUserEntity findById(Long userId) {
        return userId == null ? null : toEntity(dao.selectById(userId));
    }

    @Override
    public Set<String> findRoleKeys(Long userId) {
        if (userId == null) {
            return Set.of();
        }
        // LinkedHashSet：mapper 里已按 role_id 排序，保序让"多角色取第一个展示"稳定
        return new LinkedHashSet<>(dao.selectRoleKeys(userId));
    }

    @Override
    public Set<String> findPermissions(Long userId) {
        if (userId == null) {
            return Set.of();
        }
        List<String> perms = dao.selectPermissions(userId);
        return perms == null ? Set.of() : new LinkedHashSet<>(perms);
    }

    @Override
    public List<Long> findUserIdsOfTenant(Long tenantId) {
        if (tenantId == null) {
            return List.of();
        }
        List<Long> ids = dao.selectUserIdsOfTenant(tenantId);
        return ids == null ? List.of() : ids;
    }

    private SysUserEntity toEntity(SysUserPO po) {
        if (po == null) {
            return null;
        }
        return SysUserEntity.builder()
                .userId(po.getUserId())
                .userName(po.getUserName())
                .nickName(po.getNickName())
                .passwordHash(po.getPassword())
                .status(po.getStatus())
                .delFlag(po.getDelFlag())
                .tenantId(po.getTenantId())
                .build();
    }
}
