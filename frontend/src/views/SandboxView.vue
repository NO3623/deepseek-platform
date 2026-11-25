<template>
  <div class="module-page">
    <header class="module-head">
      <div>
        <span class="eyebrow">Sandbox</span>
        <h1>沙箱执行</h1>
        <p>预留的隔离执行入口。当前版本尚未接入真实数据库执行器，回归测试只进行 dry-run 安全扫描。</p>
      </div>
      <el-tag effect="plain" type="info">待建设</el-tag>
    </header>

    <div class="empty-module">
      <div class="empty-module-card">
        <div class="empty-module-mark">▣</div>
        <h2>隔离执行器尚未接入</h2>
        <p>
          该页面用于后续执行已确认的断言 SQL、收集结果和日志。为避免把未执行的结果当作测试结论，
          当前入口保持空白。
        </p>
        <ul>
          <li>只读执行与超时、资源限制</li>
          <li>扫描分区、行数和执行计划证据</li>
          <li>结果比对、失败断言和日志裁剪</li>
          <li>高风险操作的人工审批</li>
        </ul>
      </div>
    </div>
  </div>
</template>

<script setup>
</script>
