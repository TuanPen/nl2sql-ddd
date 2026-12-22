package vip.changpeng.nl2sql.cases.sys;

import java.util.List;
import java.util.Map;

/** 基座「系统管理」里的组织相关用例：用户、组织（部门）、岗位、个人中心。 */
public interface ISysOrgCase {

    // 用户

    Map<String, Object> listUsers(Map<String, String> query, Long actingTenantId);

    Map<String, Object> getUser(long userId, Long actingTenantId);

    long createUser(Map<String, Object> body, Long actingTenantId, String operator);

    int updateUser(Map<String, Object> body, Long actingTenantId, String operator);

    int deleteUsers(List<Long> userIds, Long actingTenantId);

    int resetPassword(long userId, String rawPassword, Long actingTenantId, String operator);

    int changeUserStatus(long userId, String status, Long actingTenantId, String operator);

    /** 分配角色页：返回被分配用户 + 全部角色（带 flag 标记是否已分配） */
    Map<String, Object> authRole(long userId, Long actingTenantId);

    int updateAuthRole(long userId, Object roleIds, Long actingTenantId);

    /** 用户页左上角的组织树 */
    List<Map<String, Object>> deptTree(Long actingTenantId);

    // 组织

    Map<String, Object> listDepts(Map<String, String> query, Long actingTenantId);

    Map<String, Object> getDept(long deptId, Long actingTenantId);

    long createDept(Map<String, Object> body, Long actingTenantId, String operator);

    int updateDept(Map<String, Object> body, Long actingTenantId, String operator);

    int deleteDept(long deptId, Long actingTenantId);

    /** 批量改排序：deptIds="1,2"、orderNums="10,20" */
    int updateDeptSort(String deptIds, String orderNums);

    // 岗位

    Map<String, Object> listPosts(Map<String, String> query, Long actingTenantId);

    Map<String, Object> getPost(long postId, Long actingTenantId);

    long createPost(Map<String, Object> body, Long actingTenantId, String operator);

    int updatePost(Map<String, Object> body, Long actingTenantId, String operator);

    int deletePosts(List<Long> postIds, Long actingTenantId);

    // 个人中心

    Map<String, Object> getProfile(long userId);

    int updateProfile(Map<String, Object> body, long userId, String operator);

    int updateOwnPassword(long userId, String oldPassword, String newPassword, String operator);

    /** 只校验当前用户的密码，不改任何东西——锁屏解锁用。 */
    boolean verifyPassword(long userId, String rawPassword);
}
