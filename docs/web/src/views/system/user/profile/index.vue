<template>
   <div class="app-container">
      <el-row :gutter="20">
         <el-col :span="6" :xs="24">
            <el-card class="box-card">
               <template v-slot:header>
                 <div class="clearfix">
                   <span>个人信息</span>
                 </div>
               </template>
               <div>
                  <!-- 头像上传（含裁剪）依赖 vue-cropper，该依赖已裁剪： 保留「基本资料 / 修改密码」，头像维护在管理台统一处理 -->
                  <div class="text-center avatar-fallback">
                     <el-avatar :size="72" :src="state.user.avatar || undefined">
                        {{ (state.user.nickName || state.user.userName || '?').slice(0, 1) }}
                     </el-avatar>
                  </div>
                  <ul class="list-group list-group-striped">
                     <li class="list-group-item">
                        <svg-icon icon-class="user" />用户名称
                        <div class="pull-right">{{ state.user.userName }}</div>
                     </li>
                     <li class="list-group-item">
                        <svg-icon icon-class="phone" />手机号码
                        <div class="pull-right">{{ state.user.phonenumber }}</div>
                     </li>
                     <li class="list-group-item">
                        <svg-icon icon-class="email" />用户邮箱
                        <div class="pull-right">{{ state.user.email }}</div>
                     </li>
                     <li class="list-group-item">
                        <svg-icon icon-class="tree" />所属部门
                        <!-- 岗位可以为空：原来直接写 部门 / 岗位，没岗位时尾部挂一个孤零零的斜杠 -->
                        <div class="pull-right" v-if="state.user.dept">
                           {{ state.user.dept.deptName }}<template v-if="state.postGroup"> / {{ state.postGroup }}</template>
                        </div>
                     </li>
                     <li class="list-group-item">
                        <svg-icon icon-class="peoples" />所属角色
                        <div class="pull-right">{{ state.roleGroup }}</div>
                     </li>
                     <li class="list-group-item">
                        <svg-icon icon-class="date" />创建日期
                        <div class="pull-right">{{ state.user.createTime }}</div>
                     </li>
                  </ul>
               </div>
            </el-card>
         </el-col>
         <el-col :span="18" :xs="24">
            <el-card>
               <template v-slot:header>
                 <div class="clearfix">
                   <span>基本资料</span>
                 </div>
               </template>
               <el-tabs v-model="selectedTab">
                  <el-tab-pane label="基本资料" name="userinfo">
                     <userInfo :user="state.user" />
                  </el-tab-pane>
                  <el-tab-pane label="修改密码" name="resetPwd">
                     <resetPwd />
                  </el-tab-pane>
               </el-tabs>
            </el-card>
         </el-col>
      </el-row>
   </div>
</template>

<script setup name="Profile">
import userInfo from "./userInfo"
import resetPwd from "./resetPwd"
import { getUserProfile } from "@/api/system/user"

const route = useRoute()
const router = useRouter()
const selectedTab = ref("userinfo")
const state = reactive({
  user: {},
  roleGroup: {},
  postGroup: {}
})

function getUser() {
  getUserProfile().then(response => {
    state.user = response.data
    state.roleGroup = response.roleGroup
    state.postGroup = response.postGroup
  })
}

// 两种写法都认： · 路由参数 /user/profile/resetPwd —— 底座原生写法。
const routeTab = computed(() => {
  const fromParams = route.params && route.params.activeTab
  const fromQuery = route.query && route.query.activeTab
  return fromParams || fromQuery
})

watch(routeTab, (tab) => {
  if (tab) {
    selectedTab.value = tab
  }
}, { immediate: true })

// 页签跟着 URL 走（replace，不产生历史记录）。
watch(selectedTab, (tab) => {
  if (route.query.activeTab === tab) return
  router.replace({ path: '/user/profile', query: { ...route.query, activeTab: tab } })
})

onMounted(() => {
  getUser()
})
</script>

<style scoped>
.avatar-fallback {
  margin-bottom: 12px;
}
</style>
