<!--
  页面说明：404 兜底页。
-->
<template>
  <div class="simple-page" style="min-height:60vh;">
    <div style="font-size:70px;color:#d8c8b8;font-weight:800;">404</div>
    <h2 style="margin:0;">这一页还没有写进书里</h2>
    <p style="color:#9a8e82;">换一条路，或者回到首页继续阅读。</p>
    <el-button type="primary" round @click="$router.push('/')">回到首页</el-button>
  </div>
</template>
