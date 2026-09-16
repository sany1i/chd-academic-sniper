/**
 * 更新替换脚本（由服务进程以"脱离父进程"的方式启动）
 *
 * 为什么必须是独立进程：
 *   正在运行的 Node 进程已经把 src/*.js 载入内存并持有 index.js 等入口文件，
 *   在自己进程里就地覆盖这些文件，极易留下"半新半旧"的运行状态（新前端配旧后端），
 *   出错后也几乎无法自我恢复。因此替换动作必须等服务退出后，由本脚本完成。
 *
 * 执行顺序：
 *   1. 等待服务进程真正退出（轮询父进程存活状态，带超时兜底）
 *   2. 把即将被覆盖的文件备份到 update_backup/<版本>_<时间戳>/（失败可手工回滚）
 *   3. 按文件覆盖（只增改、不删除），并**强制跳过**用户数据与运行时
 *   4. 重新启动抢票助手（优先用原 bat，保持用户熟悉的启动方式与可见控制台）
 *
 * 永远保留、绝不覆盖：
 *   · config.json          → 用户本人的 Token 与个性化设置
 *   · activity_cache.json  → 用户本机的活动缓存
 *   · bin/                 → 内嵌 Node 运行时
 *   · update_staging/、update_backup/、update.log → 更新机制自身的工作目录
 *
 * 用法（由 src/updater.js 自动调用，一般无需手工执行）：
 *   node tools/apply_update.js --staging <新代码目录> --target <应用根目录> \
 *        --version 1.2.5 --parent <服务进程PID> [--log <日志路径>]
 */

import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';

// ---------- 参数 ----------

function parseArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith('--')) {
      const key = a.slice(2);
      const next = argv[i + 1];
      if (next !== undefined && !next.startsWith('--')) { out[key] = next; i++; }
      else out[key] = true;
    }
  }
  return out;
}

const args = parseArgs(process.argv.slice(2));
const STAGING = args.staging ? path.resolve(args.staging) : null;
const TARGET = args.target ? path.resolve(args.target) : null;
const VERSION = String(args.version || 'unknown');
const PARENT_PID = args.parent ? Number(args.parent) : null;
const LOG_PATH = args.log ? path.resolve(args.log) : path.join(TARGET || '.', 'update.log');

/** 这些顶层条目永远不参与覆盖（用户数据 / 运行时 / 更新机制自身） */
const PROTECTED = new Set([
  'config.json',
  'activity_cache.json',
  'bin',
  'update_staging',
  'update_backup',
  'update.log',
  'node_modules'
]);

let logStream = null;
function log(msg) {
  const line = `[${new Date().toLocaleString('zh-CN')}] ${msg}`;
  try { if (logStream) logStream.write(line + '\r\n'); } catch {}
}

function fail(msg) {
  log(`❌ 更新失败: ${msg}`);
  log('   应用未被修改或已尽力保留原状，请手工检查后重试。');
  try { if (logStream) logStream.end(); } catch {}
  process.exit(1);
}

// ---------- 等待服务进程退出 ----------

function isAlive(pid) {
  if (!pid) return false;
  try {
    process.kill(pid, 0); // 信号 0 = 只做存在性检查, 不真的发信号
    return true;
  } catch (err) {
    return err && err.code === 'EPERM'; // EPERM 表示进程存在但无权限, 仍算存活
  }
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

async function waitForParentExit() {
  if (!PARENT_PID) {
    await sleep(2500); // 未提供 PID 时退回固定等待
    return;
  }
  const deadline = Date.now() + 60000;
  while (Date.now() < deadline) {
    if (!isAlive(PARENT_PID)) {
      await sleep(600); // 再给文件句柄一点收尾时间
      return;
    }
    await sleep(250);
  }
  log(`⚠️ 等待服务进程(pid=${PARENT_PID})退出超时，仍将尝试覆盖（文件可能被占用）。`);
}

// ---------- 收集待更新文件 ----------

function walk(dir, base = dir, acc = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    const rel = path.relative(base, full).replace(/\\/g, '/');
    const top = rel.split('/')[0];
    if (PROTECTED.has(top)) continue;
    if (entry.isDirectory()) walk(full, base, acc);
    else if (entry.isFile()) acc.push(rel);
  }
  return acc;
}

// ---------- 备份 ----------

function backupFile(rel, backupDir) {
  const src = path.join(TARGET, rel);
  if (!fs.existsSync(src)) return false; // 新增文件无需备份
  const dest = path.join(backupDir, rel);
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.copyFileSync(src, dest);
  return true;
}

// ---------- 覆盖 ----------

function writeFileRetry(src, dest, attempts = 12) {
  let lastErr = null;
  for (let i = 0; i < attempts; i++) {
    try {
      // 先写临时文件再改名: 避免写到一半崩溃留下截断的 .js 导致程序再也起不来
      const tmp = `${dest}.updnew`;
      fs.copyFileSync(src, tmp);
      fs.renameSync(tmp, dest);
      return true;
    } catch (err) {
      lastErr = err;
      // 文件被占用时同步等待重试
      const until = Date.now() + 300;
      while (Date.now() < until) { /* spin */ }
    }
  }
  throw new Error(`写入 ${dest} 失败: ${lastErr ? lastErr.message : '未知错误'}`);
}

// ---------- 重启 ----------

function restartApp() {
  const bats = ['第2步_启动抢票助手.bat', '启动抢票助手.bat'];
  for (const name of bats) {
    const batPath = path.join(TARGET, name);
    if (fs.existsSync(batPath)) {
      try {
        // start 的第一个参数是窗口标题; 传空串避免它把带引号的路径当成标题
        spawn('cmd.exe', ['/c', 'start', '', batPath], {
          cwd: TARGET, detached: true, stdio: 'ignore'
        }).unref();
        log(`🔄 已通过「${name}」重新启动抢票助手（新控制台窗口）。`);
        return true;
      } catch (err) {
        log(`⚠️ 通过 ${name} 重启失败: ${err.message}，改用内置运行时直接启动。`);
      }
    }
  }

  const bundledNode = path.join(TARGET, 'bin', 'node.exe');
  const nodeBin = fs.existsSync(bundledNode) ? bundledNode : process.execPath;
  try {
    spawn(nodeBin, [path.join(TARGET, 'index.js')], {
      cwd: TARGET, detached: true, stdio: 'ignore', windowsHide: true
    }).unref();
    log('🔄 已用内置运行时重新启动抢票助手（无控制台窗口）。');
    return true;
  } catch (err) {
    log(`⚠️ 自动重启失败: ${err.message}。请手工双击「第2步_启动抢票助手.bat」。`);
    return false;
  }
}

// ---------- 主流程 ----------

async function main() {
  if (!STAGING || !TARGET) {
    console.error('用法: node tools/apply_update.js --staging <目录> --target <目录> --version <版本> [--parent <PID>]');
    process.exit(2);
  }
  if (!fs.existsSync(path.join(STAGING, 'index.js'))) {
    console.error(`暂存目录缺少 index.js: ${STAGING}`);
    process.exit(2);
  }
  if (!fs.existsSync(path.join(TARGET, 'index.js'))) {
    console.error(`目标目录不像应用根目录（缺少 index.js）: ${TARGET}`);
    process.exit(2);
  }

  try { logStream = fs.createWriteStream(LOG_PATH, { flags: 'a' }); } catch { logStream = null; }

  log('========================================================');
  log(`开始应用更新 → 版本 ${VERSION}`);
  log(`  新代码: ${STAGING}`);
  log(`  应用目录: ${TARGET}`);

  await waitForParentExit();

  const files = walk(STAGING);
  if (files.length === 0) fail('更新包内没有可应用的文件');

  const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
  const backupDir = path.join(TARGET, 'update_backup', `${VERSION}_${stamp}`);
  fs.mkdirSync(backupDir, { recursive: true });

  let written = 0;
  let backedUp = 0;
  const failed = [];

  for (const rel of files) {
    try {
      if (backupFile(rel, backupDir)) backedUp++;
      writeFileRetry(path.join(STAGING, rel), path.join(TARGET, rel));
      written++;
    } catch (err) {
      failed.push(`${rel}: ${err.message}`);
    }
  }

  log(`📦 备份 ${backedUp} 个被覆盖的原文件 → ${path.relative(TARGET, backupDir)}`);
  log(`✅ 已写入 ${written} / ${files.length} 个文件`);

  if (failed.length > 0) {
    log(`⚠️ 有 ${failed.length} 个文件写入失败：`);
    for (const f of failed) log(`   · ${f}`);
    log('   若失败文件含 src/ 或 index.js，程序可能仍运行旧版本，请手工复制更新包内容。');
  }

  // 清理暂存目录（保留 update_backup 供回滚）
  try {
    fs.rmSync(path.join(TARGET, 'update_staging'), { recursive: true, force: true });
    log('🧹 已清理 update_staging 暂存目录。');
  } catch (err) {
    log(`⚠️ 暂存目录清理失败（不影响使用）: ${err.message}`);
  }

  if (written > 0) {
    restartApp();
    log(`🎉 更新完成 → ${VERSION}`);
  } else {
    log(' 没有任何文件被写入，未重启应用。');
  }

  log('========================================================');
  try { if (logStream) logStream.end(); } catch {}
}

main().catch(err => fail(err && err.message ? err.message : String(err)));