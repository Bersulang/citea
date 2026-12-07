<script setup lang="ts">
import RouteProgress from './components/RouteProgress.vue'
</script>

<template>
  <RouteProgress />
  <!-- 登录页与主界面之间淡入淡出 -->
  <router-view v-slot="{ Component, route }">
    <Transition name="fade" mode="out-in">
      <component :is="Component" :key="route.matched[0]?.path" />
    </Transition>
  </router-view>
</template>
