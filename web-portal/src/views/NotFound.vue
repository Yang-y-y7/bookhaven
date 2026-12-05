<!--
  页面说明：404 兜底页「寻书启事」：大号衬线 404 + 一句话 + 返回头版文字链接。
  F9：随 PortalLayout 子路由渲染（保留报头/搜索/导航），启事块在视口剩余高度内垂直居中。
  版式基准见根目录 design.md（书评版），全局类词汇见 src/style.css。
-->
<template>
  <!-- 外层撑起主区剩余高度做垂直居中，内层是上下双细线夹出的一则启事（像报眼角落的寻书栏） -->
  <div class="notfound-wrap">
    <div class="notice-404">
      <p class="notice-code">404</p>
      <h1 class="notice-title">这一页还没有写进书里</h1>
      <p class="notice-sub">换一条路，或者回到头版继续阅读。</p>
      <!-- 返回头版：纯文字链接，砖红下划线悬停态 -->
      <router-link to="/" class="notice-link">返回头版</router-link>
    </div>
  </div>
</template>

<style scoped>
/* F9：撑起视口剩余高度（100vh 减去报头约 68px 与页脚/主区留白约 200px 的经验值），
   flex 让启事块在剩余视口内垂直 + 水平居中；报头/页脚由 PortalLayout 提供 */
.notfound-wrap {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: calc(100vh - 268px);
}
/* 启事纸面：窄栏 + 上下 3px 双细线（报纸启事式）；水平居中交给外层 flex，
   已清理原先为「无报头独立页」写的大 margin-top 补偿 */
.notice-404 {
  width: 100%;
  max-width: 520px;
  padding: 34px 0 38px;
  border-top: 3px double var(--color-rule-2);
  border-bottom: 3px double var(--color-rule-2);
}
/* 大号衬线 404：数字是版面主角 */
.notice-code {
  margin: 0;
  font-family: var(--font-display);
  font-size: 54px;
  font-weight: 700;
  line-height: 1;
  color: var(--color-ink);
  font-variant-numeric: tabular-nums;
}
/* 一句话标题：标题轨衬线 */
.notice-title {
  margin: 18px 0 0;
  font-family: var(--font-display);
  font-size: 28px;
  font-weight: 700;
  color: var(--color-ink);
}
/* 提要：正文轨，两端对齐 */
.notice-sub {
  margin: 10px 0 0;
  color: var(--color-muted);
  font-family: var(--font-body);
  font-size: 15px;
  line-height: 1.8;
  text-align: justify;
}
/* 返回头版：ui 轨文字链接，砖红 + 悬停下划线（不用箭头字符） */
.notice-link {
  display: inline-block;
  margin-top: 22px;
  color: var(--color-accent);
  font-family: var(--font-ui);
  font-size: 14px;
}
.notice-link:hover { text-decoration: underline; text-underline-offset: 3px; }
</style>
