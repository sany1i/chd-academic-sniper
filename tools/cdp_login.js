/**
 * 一键登录获取 Token — Edge CDP 自动化登录捕获
 *
 * 流程:
 *   1. 自动探测本机 Edge/Chrome,以独立临时用户目录启动浏览器并打开校方"学术活动"页面
 *      (默认伪装为微信 iPhone 移动端 UA,兼容校方 H5 的 UA 校验;并对自签名证书放行);
 *   2. 用户在浏览器窗口中扫码/完成登录(页面 URL、localStorage、sessionStorage 或 Cookie 会携带 JWT Token);
 *   3. 脚本通过 Chrome DevTools Protocol (CDP) 实时轮询所有 http(s) 标签页,多渠道截获 JWT;
 *   4. 自动校验学生档案 → 写入 config.json → 实时同步本地 Web 大屏 → 退出并关闭浏览器。
 *
 * 使用方式: 双击「第1步_获取Token.bat」即可;亦支持命令行参数:
 *   node tools/cdp_login.js [--url=https://xshd.chd.edu.cn/] [--headless]
 *                           [--timeout=240000] [--port=9333] [--real-ua] [--ua=自定义UA]
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import dns from 'node:dns/promises';
import readline from 'node:readline';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { extractJwt, captureAndBind } from './token_common.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const DEFAULT_URL = 'https://xshd.chd.edu.cn/';
const BASE_PORT = 9333;
const POLL_INTERVAL_MS = 900;
const STATUS_INTERVAL_MS = 3000;
const DEFAULT_TIMEOUT_MS = 240 * 1000; // 默认最多等待 4 分钟登录

// 与 src/api.js 保持一致: 伪装为微信 iPhone 客户端标识,兼容校方 H5 的 UA 校验
const WECHAT_UA = 'Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 MicroMessenger/8.0.38';

const args = parseArgs();
const targetUrl = args.url || DEFAULT_URL;
const headless = !!args.headless;
const timeoutMs = Number(args.timeout) || DEFAULT_TIMEOUT_MS;
const realUA = !!args['real-ua'];
const userAgent = args.ua || WECHAT_UA;

let browser = null;      // 浏览器子进程
let profileDir = null;   // 临时用户目录 (用完即删)
let debugPort = BASE_PORT;
let browserDead = false; // 浏览器进程异常退出标记

function parseArgs() {
  const argv = process.argv.slice(2);
  const parsed = {};
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (!arg.startsWith('--')) continue;
    const eq = arg.indexOf('=');
    if (eq > -1) {
      parsed[arg.slice(2, eq)] = arg.slice(eq + 1);
    } else if (i + 1 < argv.length && !argv[i + 1].startsWith('--')) {
      parsed[arg.slice(2)] = argv[++i];
    } else {
      parsed[arg.slice(2)] = true;
    }
  }
  return parsed;
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

// ---------- 运行环境检查 ----------

function checkRuntime() {
  if (typeof WebSocket === 'undefined' || typeof fetch === 'undefined') {
    console.error('❌ 当前 Node.js 版本过低(需 Node.js ≥ 22,内置 WebSocket 支持)!');
    console.error('💡 请升级 Node.js,或改用以下任一方案:');
    console.error('   1) 双击「提取Token_剪贴板方式.bat」(剪贴板监听,对 Node 版本要求宽松);');
    console.error('   2) 微信复制链接后,在网页大屏点击「📋 一键读取剪贴板绑定」;');
    console.error('   3) 活动页面按 F12 粘贴 README 方案 3 的一键脚本。');
    return false;
  }
  return true;
}

// ---------- 连通性自检 ----------

/**
 * 启动前快速探测目标站点可达性 (DNS + TCP/HTTPS HEAD)
 * 校园网/VPN 未连接时会立即给出明确诊断,避免在浏览器里盲目等待
 */
async function probeReachability(urlStr) {
  let url;
  try {
    url = new URL(urlStr);
  } catch {
    return null; // 非 http(s) 地址(如测试用 file://)跳过自检
  }
  if (!/^https?:$/.test(url.protocol)) return null;

  const startedDns = Date.now();
  let dnsOk = false;
  let dnsMs = null;
  try {
    const addrs = await dns.lookup(url.hostname, { all: true });
    dnsOk = (addrs || []).length > 0;
    dnsMs = Date.now() - startedDns;
  } catch {}

  const startedConn = Date.now();
  let reachable = false;
  let status = 0;
  let errMsg = '';
  try {
    const resp = await fetch(urlStr, {
      method: 'HEAD',
      redirect: 'manual',
      signal: AbortSignal.timeout(8000),
      headers: { 'User-Agent': WECHAT_UA }
    });
    // 只要服务器有任意响应(含 405/302)即视为可达
    reachable = true;
    status = resp.status;
  } catch (err) {
    errMsg = err && err.message ? err.message : String(err);
  }
  const connMs = Date.now() - startedConn;

  return { hostname: url.hostname, dnsOk, dnsMs, reachable, status, connMs, errMsg };
}

function printNetworkAdvice(probe) {
  console.log(`\n🚨 校方服务器当前无法访问 (${probe ? probe.hostname : '目标站点'}):`);
  if (probe) {
    console.log(`   DNS 解析     : ${probe.dnsOk ? `✅ 成功(${probe.dnsMs}ms)` : '❌ 失败'}`);
    console.log(`   连接测试     : ${probe.reachable ? `✅ 可达(HTTP ${probe.status}, ${probe.connMs}ms)` : `❌ 失败 (${probe.errMsg || '连接超时'})`}`);
  }
  console.log('   💡 校方服务器仅限校园网访问,请按以下任一方式连接后再试:');
  console.log('      1) 连接校园 Wi-Fi(CHD-Student / CHD-Staff)或宿舍有线网;');
  console.log('      2) 校外请先登录长安大学官方 EasyConnect / WebVPN;');
  console.log('      3) 若使用 WebVPN,请用自定义地址重新运行:');
  console.log('         node tools/cdp_login.js --url=https://你的WebVPN地址/...');
  console.log('   (脚本仍将继续打开浏览器;页面若打不开,连接成功后按 F5 刷新即可)\n');
}

// ---------- 浏览器探测与启动 ----------

function findBrowser() {
  const candidates = [
    path.join(process.env.ProgramFiles || '', 'Microsoft/Edge/Application/msedge.exe'),
    path.join(process.env['ProgramFiles(x86)'] || '', 'Microsoft/Edge/Application/msedge.exe'),
    path.join(process.env.ProgramFiles || '', 'Google/Chrome/Application/chrome.exe'),
    path.join(process.env['ProgramFiles(x86)'] || '', 'Google/Chrome/Application/chrome.exe'),
    path.join(process.env.LOCALAPPDATA || '', 'Google/Chrome/Application/chrome.exe')
  ];
  return candidates.find(p => p && fs.existsSync(p)) || null;
}

async function portFree(port) {
  try {
    const res = await fetch(`http://127.0.0.1:${port}/json/version`, { signal: AbortSignal.timeout(1200) });
    return res.status !== 200;
  } catch {
    return true;
  }
}

async function pickFreePort() {
  for (let p = BASE_PORT; p < BASE_PORT + 10; p++) {
    if (await portFree(p)) return p;
  }
  throw new Error(`端口 ${BASE_PORT}~${BASE_PORT + 9} 均被占用,无法启动调试浏览器。`);
}

function launchBrowser(exe) {
  profileDir = fs.mkdtempSync(path.join(os.tmpdir(), 'chd-sniper-'));
  const browserArgs = [
    `--remote-debugging-port=${debugPort}`,
    `--user-data-dir=${profileDir}`,
    '--no-first-run',
    '--no-default-browser-check',
    '--remote-allow-origins=*',
    '--disable-gpu',
    '--disable-sync', // 避免新配置弹出 edge://sync-confirmation 等内置对话框干扰目标页
    // 校方内网常使用自签名证书,放行证书校验避免卡在"您的连接不是私密连接"错误页
    '--ignore-certificate-errors'
  ];
  if (!realUA) browserArgs.push(`--user-agent=${userAgent}`);
  if (headless) browserArgs.unshift('--headless=new');
  browserArgs.push(targetUrl);

  browser = spawn(exe, browserArgs, { stdio: 'ignore' });
  browser.on('error', err => {
    console.error(`❌ 浏览器启动失败: ${err.message}`);
    browserDead = true;
  });
  browser.on('exit', () => {
    browserDead = true;
  });
}

// ---------- CDP 客户端 ----------

async function getTargets() {
  try {
    const res = await fetch(`http://127.0.0.1:${debugPort}/json/list`, { signal: AbortSignal.timeout(3000) });
    if (res.status !== 200) return [];
    return await res.json();
  } catch {
    return [];
  }
}

/**
 * 目标页排序: 校方域名优先 → 普通 http(s) 页面 → 其它(内置页兜底)。
 * 避免 edge://sync-confirmation-dialog 等 Edge 内置页抢占第一个页面槽位。
 */
function orderPages(targets) {
  const pages = (targets || []).filter(t => t.type === 'page');
  const byScore = page => (page.url.includes('chd.edu.cn') ? 0 : /^https?:/.test(page.url) ? 1 : 2);
  return pages.sort((a, b) => byScore(a) - byScore(b));
}

function connectWs(url) {
  return new Promise((resolve, reject) => {
    let ws;
    try {
      ws = new WebSocket(url);
    } catch (err) {
      return reject(err);
    }
    ws.onopen = () => resolve(ws);
    ws.onerror = () => reject(new Error('CDP WebSocket 连接失败'));
    setTimeout(() => reject(new Error('CDP WebSocket 连接超时')), 5000).unref?.();
  });
}

function sendCdp(ws, method, params = {}) {
  return new Promise((resolve, reject) => {
    const id = ++sendCdp._id;
    const onMessage = ev => {
      let msg;
      try { msg = JSON.parse(ev.data); } catch { return; }
      if (msg.id === id) {
        ws.removeEventListener('message', onMessage);
        if (msg.error) reject(new Error(msg.error.message));
        else resolve(msg.result);
      }
    };
    ws.addEventListener('message', onMessage);
    ws.send(JSON.stringify({ id, method, params }));
    setTimeout(() => {
      ws.removeEventListener('message', onMessage);
      reject(new Error(`CDP ${method} 响应超时`));
    }, 8000).unref?.();
  });
}
sendCdp._id = 0;

/**
 * 全渠道读取页面状态: 当前地址 + 标题 + localStorage/sessionStorage 全部键值 + Cookie
 * 兼容校方 H5 将 Token 放在 URL 参数、hash、localStorage、sessionStorage 或 Cookie 的任何情况
 */
async function readPageState(ws) {
  const expression = `(() => {
    const pick = o => { try { return Object.assign({}, o); } catch (e) { return {}; } };
    try {
      return JSON.stringify({
        href: location.href,
        title: document.title,
        ls: pick(localStorage),
        ss: pick(sessionStorage),
        cookie: document.cookie
      });
    } catch (e) {
      return JSON.stringify({ href: location.href, title: document.title, cookie: document.cookie });
    }
  })()`;
  const result = await sendCdp(ws, 'Runtime.evaluate', { expression, returnByValue: true });
  const raw = result && result.result && result.result.value;
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return { href: String(raw), title: '', ls: {}, ss: {}, cookie: '' };
  }
}

async function closeBrowser() {
  // 优先通过 CDP 优雅关闭浏览器
  try {
    const ver = await (await fetch(`http://127.0.0.1:${debugPort}/json/version`, { signal: AbortSignal.timeout(2000) })).json();
    if (ver && ver.webSocketDebuggerUrl) {
      const ws = await connectWs(ver.webSocketDebuggerUrl);
      ws.send(JSON.stringify({ id: 1, method: 'Browser.close' }));
      ws.close();
    }
  } catch {}
  // 兜底: 直接结束浏览器进程
  try { if (browser) browser.kill(); } catch {}
  // 等待进程释放文件句柄后,同步清理临时用户目录 (process.exit 会跳过定时器,不能依赖 setTimeout)
  await sleep(600);
  try { if (profileDir) fs.rmSync(profileDir, { recursive: true, force: true }); } catch {}
  profileDir = null;
}

// ---------- 排障指引 ----------

function printTroubleshooting() {
  console.log('\n📋 排障建议:');
  console.log('   1) 若窗口空白或一直转圈: 先确认能正常上网(校方服务器公网可直连,');
  console.log('      无需校园网/VPN);若开了代理或加速器,请临时关闭后重试;');
  console.log('   2) 若页面提示"请在微信中打开": 校方 H5 仅限微信环境,可改用');
  console.log('      「提取Token_剪贴板方式.bat」剪贴板方案(手机微信复制链接即可);');
  console.log('   3) 若您知道活动页的具体网址,可自定义打开地址:');
  console.log('        右键本脚本所在文件夹 -> 在终端中打开,执行:');
  console.log('        node tools/cdp_login.js --url=https://xshd.chd.edu.cn/xxxx');
  console.log('   4) 亦可使用 README 方案 1(网页「📋 一键读取剪贴板」)或方案 3(F12 控制台)。');
}

// ---------- 备用方案: 控制台粘贴监听 ----------

/**
 * 在等待浏览器登录的同时,监听控制台粘贴(微信复制的活动链接/Token)。
 * 即使浏览器页面一直加载不出来,粘贴即可秒级绑定,100% 可用。
 */
function startPasteListener(binder) {
  if (!process.stdin.isTTY) return; // 非交互环境(静默/测试)不监听,避免挂起
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: false });
  rl.on('line', line => {
    const token = extractJwt(String(line).trim());
    if (token) {
      console.log('\n🎯 已从粘贴内容中截获 Token → 正在绑定...');
      binder(token); // 异步处理,错误由 binder 内部捕获
    } else {
      console.log('❌ 未检测到有效 Token(请完整粘贴微信中复制的活动链接)。');
    }
  });
}

/**
 * 捕获到 Token 后的统一收尾: 绑定 → 关闭浏览器 → 退出
 */
let binding = false;
async function bindAndFinish(token) {
  if (binding) return;
  binding = true;
  try {
    const result = await captureAndBind(token);
    process.exitCode = result.ok ? 0 : 1;
  } catch (err) {
    console.error('❌ 绑定失败:', err.message);
    process.exitCode = 1;
  }
  await closeBrowser();
  process.exit(process.exitCode);
}

// ---------- 主流程 ----------

async function main() {
  console.log('========================================================');
  console.log('🔑 长安大学学术活动平台 - 一键登录自动捕获 Token');
  console.log('========================================================\n');

  if (!checkRuntime()) process.exit(1);

  const exe = findBrowser();
  if (!exe) {
    console.error('❌ 未检测到本机 Edge / Chrome 浏览器!');
    console.error(' 请改用手动方案: 双击「提取Token_剪贴板方式.bat」(剪贴板监听) 或参考 README 方案 3 (F12 控制台)。');
    process.exit(1);
  }
  console.log(`🌐 检测到浏览器: ${exe.split(path.sep).slice(-2).join(path.sep)}`);

  debugPort = await pickFreePort();

  // 启动前连通性自检: 校园网/VPN 不通时立即给出明确诊断
  const probe = await probeReachability(targetUrl);
  const serverReachable = !probe || probe.reachable;
  if (probe && !probe.reachable) {
    printNetworkAdvice(probe);
  } else if (probe && probe.dnsOk) {
    console.log(`✅ 校方服务器可达: ${probe.hostname} (HTTP ${probe.status}, ${probe.connMs}ms)`);
  }

  let browserRestarted = false; // 浏览器意外退出时允许自动重开一次

  launchBrowser(exe);
  console.log(`🚀 已弹出浏览器窗口,正在打开: ${targetUrl}`);
  if (!realUA) console.log(`📱 已伪装为微信移动端标识打开(兼容校方 H5;如需真实标识可加 --real-ua)`);
  console.log(`⏱️  最长等待 ${Math.round(timeoutMs / 60000)} 分钟(Ctrl+C 可随时中断)...`);
  console.log('👉 请在窗口中用微信扫码完成登录,系统将全自动截获 Token...');
  console.log('💡 备用方案: 若页面一直加载/空白,在手机微信打开活动页点「…」→「复制链接」,');
  console.log('   回到本窗口直接粘贴后按回车,即可秒级绑定!\n');
  startPasteListener(bindAndFinish);

  // 等待调试端口就绪
  let targets = [];
  for (let i = 0; i < 40; i++) {
    if (browserDead) {
      if (!browserRestarted && serverReachable) {
        browserRestarted = true;
        console.warn('⚠️ 浏览器启动异常,正在自动重新打开一次...');
        await closeBrowser();
        browserDead = false;
        debugPort = await pickFreePort();
        launchBrowser(exe);
        continue;
      }
      console.error('❌ 浏览器启动后立即退出,可能被安全软件拦截。');
      if (!serverReachable) console.error('   (校方服务器在自检时已被判定为不可达,页面打不开属正常现象)');
      console.error('   请改用「提取Token_剪贴板方式.bat」剪贴板方案,或直接在下方粘贴微信复制的链接。');
      await closeBrowser();
      process.exit(1);
    }
    targets = await getTargets();
    if (targets.length > 0) break;
    await sleep(400);
  }
  if (targets.length === 0) {
    console.error('❌ 浏览器调试端口未就绪,捕获失败。请关闭占用 127.0.0.1 的其它调试实例后重试。');
    printTroubleshooting();
    await closeBrowser();
    process.exit(1);
  }

  // Ctrl+C 安全退出
  process.on('SIGINT', async () => {
    console.log('\n\n🛑 已手动终止,即将关闭浏览器窗口...');
    await closeBrowser();
    process.exit(130);
  });

  // 轮询所有页面截获 JWT (多标签页兼容)
  const deadline = Date.now() + timeoutMs;
  const wsCache = new Map();   // pageId -> WebSocket
  const lastHref = new Map();  // pageId -> 上次展示过的 href
  let closedCount = 0;
  let lastStatusAt = 0;
  let warnedErrorPage = false;

  while (Date.now() < deadline) {
    // 浏览器被关闭(用户关窗/程序崩溃/安全软件拦截)
    if (browserDead) {
      if (!browserRestarted && serverReachable) {
        browserRestarted = true;
        console.warn('\n⚠️ 浏览器进程意外退出,正在自动重新打开一次...');
        await closeBrowser();
        browserDead = false;
        wsCache.clear();
        lastHref.clear();
        closedCount = 0;
        debugPort = await pickFreePort();
        launchBrowser(exe);
        await sleep(1500);
        continue;
      }
      console.error('\n❌ 浏览器进程已退出,未捕获到 Token。');
      if (!serverReachable) console.error('   (校方服务器在自检时已被判定为不可达,页面打不开属正常现象)');
      printTroubleshooting();
      await closeBrowser();
      process.exit(1);
    }

    // 重新获取目标(页面可能发生跳转或新开窗口)
    targets = await getTargets();
    if (targets.length === 0) {
      if (++closedCount > 3) {
        console.error('\n❌ 浏览器窗口已全部关闭,未捕获到 Token。');
        printTroubleshooting();
        await closeBrowser();
        process.exit(1);
      }
      await sleep(POLL_INTERVAL_MS);
      continue;
    }
    closedCount = 0;

    // 识别浏览器错误页(如 ERR_CONNECTION_TIMED_OUT),给出即时提示
    const errPages = targets.filter(t => t.url.startsWith('chrome-error://') || t.url.startsWith('edge-error://'));
    if (errPages.length > 0 && !warnedErrorPage) {
      warnedErrorPage = true;
      console.log('\n⚠️ 浏览器报告目标页面无法访问(网络超时/连接被拒)。');
      console.log('   请检查校园网 / VPN 连接;连接成功后回到浏览器窗口按 F5 刷新即可。\n');
    }

    const pages = orderPages(targets).slice(0, 8);
    const activeIds = new Set(pages.map(p => p.id));

    // 清理已消失页面的连接
    for (const [id, ws] of wsCache) {
      if (!activeIds.has(id)) {
        try { ws.close(); } catch {}
        wsCache.delete(id);
      }
    }

    // 依次扫描每个目标页
    for (const page of pages) {
      // 跳过内置页(edge:// 等),避免误轮询
      if (page.url.startsWith('edge://') || page.url.startsWith('chrome://')) continue;

      let ws = wsCache.get(page.id);
      if (!ws || ws.readyState !== 1) {
        try {
          ws = await connectWs(page.webSocketDebuggerUrl);
          wsCache.set(page.id, ws);
        } catch {
          continue;
        }
      }

      try {
        const state = await readPageState(ws);
        if (!state || !state.href) continue;

        if (lastHref.get(page.id) !== state.href) {
          lastHref.set(page.id, state.href);
          console.log(`🌍 当前页面: ${state.href.slice(0, 110)}`);
        }

        const token = extractJwt(JSON.stringify(state));
        if (token) {
          console.log('🎯 已在页面中截获 Token → 正在绑定...');
          await bindAndFinish(token);
          return;
        }
      } catch {
        // 页面导航导致连接失效,断开后下一轮重连
        try { ws.close(); } catch {}
        wsCache.delete(page.id);
      }
    }

    // 定期状态提示
    const elapsedSec = Math.floor((Date.now() - (deadline - timeoutMs)) / 1000);
    const remainSec = Math.max(0, Math.round((deadline - Date.now()) / 1000));
    if (Date.now() - lastStatusAt > STATUS_INTERVAL_MS) {
      if (elapsedSec > 20 && elapsedSec < 26) {
        console.log('💡 页面还在加载? 可检查校园网/VPN;或直接在上方提示处粘贴微信复制的链接。');
      }
      console.log(`⏳ 等待登录中... (已等待 ${elapsedSec}s,剩余 ${remainSec}s,请完成扫码/登录)`);
      lastStatusAt = Date.now();
    }
    await sleep(POLL_INTERVAL_MS);
  }

  console.error(`\n⏰ 等待超时(${Math.round(timeoutMs / 60000)} 分钟),未能截获 Token。`);
  printTroubleshooting();
  await closeBrowser();
  process.exit(1);
}

main().catch(async err => {
  console.error('\n💥 发生异常:', err.message);
  printTroubleshooting();
  await closeBrowser();
  process.exit(1);
});