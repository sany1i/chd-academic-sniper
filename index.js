import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { ChdApi } from './src/api.js';
import { AuthManager } from './src/auth.js';
import { TimeSynchronizer } from './src/timeSync.js';
import { SniperEngine } from './src/sniper.js';
import { Notifier } from './src/notifier.js';
import { CliApp } from './src/cli.js';
import { WebServer } from './src/webServer.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const CONFIG_PATH = path.resolve(__dirname, 'config.json');

// 解析命令行参数
function parseArgs() {
  const args = process.argv.slice(2);
  const parsed = {};
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg.startsWith('--')) {
      const key = arg.slice(2);
      if (key.includes('=')) {
        const eqIdx = key.indexOf('=');
        const k = key.slice(0, eqIdx);
        const v = key.slice(eqIdx + 1);
        parsed[k] = v;
      } else if (i + 1 < args.length && !args[i + 1].startsWith('--')) {
        parsed[key] = args[++i];
      } else {
        parsed[key] = true;
      }
    }
  }
  return parsed;
}

// 加载配置
function loadConfig() {
  try {
    if (fs.existsSync(CONFIG_PATH)) {
      const raw = fs.readFileSync(CONFIG_PATH, 'utf-8');
      return JSON.parse(raw);
    }
  } catch (err) {
    console.error('⚠️ 读取 config.json 失败，使用内置默认参数:', err.message);
  }
  return {
    token: '',
    baseUrl: 'https://xshd.chd.edu.cn/teunk',
    advanceMs: 120,
    intervalMs: 150,
    maxRetries: 35,
    concurrency: 2,
    webhookUrl: '',
    cacheTtlMinutes: 120,
    liveVotes: true,
    updateBaseUrl: 'https://cdn.jsdelivr.net/gh/OWNER/REPO@main/dist',
    // 测试开关: 允许对"抢票已截止"的活动挂机, 用于联调抢票链路。
    // 默认关闭 —— 正常情况下截止后向校方发请求只会拿到"抢票已截止", 属无效流量。
    allowGrabAfterDeadline: false
  };
}

async function main() {
  const args = parseArgs();
  const config = loadConfig();

  // 命令行参数覆盖配置
  if (args.token) config.token = args.token;
  if (args.baseUrl) config.baseUrl = args.baseUrl;
  if (args.advance) config.advanceMs = Number(args.advance);
  if (args.interval) config.intervalMs = Number(args.interval);
  if (args.concurrency) config.concurrency = Number(args.concurrency);
  if (args.webhook) config.webhookUrl = args.webhook;

  // 初始化核心服务
  const api = new ChdApi(config);
  const auth = new AuthManager(api);
  const timeSync = new TimeSynchronizer(api);
  const notifier = new Notifier(config.webhookUrl);
  const sniper = new SniperEngine({ api, timeSync, notifier, config });

  // 判断是否为无交互直接挂机模式 (指定了 --id 参数)
  if (args.id) {
    console.log(`\n🚀 检测到命令行参数 --id=${args.id}，启动直接挂机模式...\n`);
    await timeSync.sync(2);

    const authRes = await auth.verifyAndFetchUser();
    if (!authRes.valid) {
      console.error(`❌ 身份认证失败: ${authRes.error}`);
      process.exit(1);
    }

    const detailRes = await api.getActivityDetail(args.id);
    if (!detailRes || detailRes.code !== 200 || !detailRes.data) {
      console.error(`❌ 获取活动详情失败 (ID: ${args.id})`);
      process.exit(1);
    }

    await sniper.start(detailRes.data, authRes.profile);
    process.exit(0);
  }

  // 若传入了 --cli 参数，启动终端控制台
  if (args.cli) {
    const cli = new CliApp({ api, auth, timeSync, sniper, notifier, config });
    await cli.run();
    return;
  }

  // 默认启动可视化 Web 前端服务
  const port = Number(args.port) || 3000;
  const webServer = new WebServer({ api, auth, timeSync, sniper, notifier, config, port });
  webServer.start();

  // 尝试在 Windows 下自动打开浏览器
  try {
    const { exec } = await import('node:child_process');
    exec(`start http://localhost:${port}`);
  } catch {}
}

main().catch(err => {
  console.error('\n💥 程序运行异常:', err);
  process.exit(1);
});
