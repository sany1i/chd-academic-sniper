/**
 * Token 捕获公共模块
 * 供「一键登录获取Token.bat (tools/cdp_login.js)」与「一键提取Token.bat (tools/auto_login.js)」复用:
 *   - extractJwt     : 从任意文本(纯 Token / 完整 URL / localStorage 内容)中剥离合法 JWT
 *   - captureAndBind : 联网验证学生档案 → 写入 config.json → 实时同步本地 Web 大屏
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, '..');
const CONFIG_PATH = path.resolve(ROOT_DIR, 'config.json');

/**
 * 从文本中提取合法 JWT Token (兼容纯 Token、完整链接、带前缀的参数串)
 * @param {*} str
 * @returns {string|null}
 */
export function extractJwt(str) {
  if (!str || typeof str !== 'string') return null;
  const m = str.match(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/);
  return m ? m[0] : null;
}

/**
 * 校验 Token 的学生档案 (校园网/VPN 内通过; 离线时也允许先绑定)
 */
async function verifyUser(token) {
  try {
    const res = await fetch('https://xshd.chd.edu.cn/teunk/project/academic/getUserAcademic', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
        'Authorization': token
      },
      body: new URLSearchParams({ token, academicid: '' }).toString()
    }).then(r => r.json());

    if (res && res.code === 200 && res.data && res.data.user) {
      const u = res.data.user;
      return {
        verified: true,
        studentName: u.xm || '',
        studentXh: u.xh || u.id || '',
        studentXy: u.szxy || ''
      };
    }
  } catch (err) {
    // 校园网外或离线时暂时无法校验,由调用方提示
  }
  return { verified: false, studentName: '', studentXh: '', studentXy: '' };
}

/**
 * 将捕获到的 Token 存入 config.json(保留其它配置项)并同步通知本地 Web 大屏
 * @param {string} token
 * @returns {Promise<{ok: boolean, verified: boolean, studentName: string, studentXh: string, studentXy: string, saved: boolean}>}
 */
export async function captureAndBind(token) {
  if (!token) {
    console.error('❌ 未捕获到有效 Token,操作中止。');
    return { ok: false };
  }

  console.log('\n🔍 检测到 Token 凭据,正在联网校验学生档案...');
  const userInfo = await verifyUser(token);

  // 1. 写入 config.json (保留原有其它字段)
  let saved = false;
  try {
    let cfg = {};
    if (fs.existsSync(CONFIG_PATH)) {
      cfg = JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf-8'));
    }
    cfg.token = token;
    fs.writeFileSync(CONFIG_PATH, JSON.stringify(cfg, null, 2), 'utf-8');
    saved = true;
    console.log('✅ 已成功写入 config.json 配置文件!');
  } catch (err) {
    console.error('⚠️ 写入 config.json 失败:', err.message);
  }

  // 2. 同步通知正在运行的 Web 服务 (未启动则自动跳过)
  try {
    await fetch('http://localhost:3000/api/config', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token })
    });
    console.log('✅ 已实时同步通知本地正在运行的抢票 Web 大屏!');
  } catch {}

  // 3. 结果展示
  console.log('\n========================================================');
  if (userInfo.verified && userInfo.studentName) {
    console.log(`🎉 认证成功!欢迎您,${userInfo.studentName} 同学!`);
    console.log(`👤 学号: ${userInfo.studentXh} | 学院: ${userInfo.studentXy}`);
  } else {
    console.log('🎉 Token 凭据捕获成功并已绑定!');
    console.log('💡 提示: 请确保电脑连入校园网(或登录 WebVPN/EasyConnect)以便正常访问校方接口。');
  }
  console.log('========================================================\n');
  console.log('✨ 您现在可以双击运行「第2步_启动抢票助手.bat」,开始添加讲座抢票了!\n');

  return { ok: true, saved, ...userInfo };
}