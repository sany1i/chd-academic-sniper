// 在学术活动网页（或学校 WebVPN 页面）按 F12 打开 Console 控制台，粘贴以下代码并回车执行：
(function(){
  const t = localStorage.getItem('token_info') || (location.href.match(/[?&]token=([^&#]+)/) || [])[1];
  if (!t) {
    alert('❌ 未能在当前页面检测到 Token，请先登录活动系统！');
    return;
  }
  fetch('http://localhost:3000/api/config', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ token: t })
  }).then(r => r.json()).then(res => {
    alert('🎉 成功捕获 Token 并已自动同步至本地抢票助手！\n\n身份认证已完成，您可以直接刷新 http://localhost:3000 开始抢票！');
  }).catch(() => {
    prompt('🎉 已成功提取到 Token（本地助手未启动，请手动按 Ctrl+C 复制）：', t);
  });
})();
