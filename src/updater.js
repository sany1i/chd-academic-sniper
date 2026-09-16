/**
 * 自动更新模块（检查 → 下载 → 校验 → 暂存 → 交给替换脚本）
 *
 * 设计要点
 * ---------
 * 1. **更新源可配置**：`config.json` 的 `updateBaseUrl` 指向一个静态目录，
 *    该目录下应有 `version.json` 清单与对应的更新包。默认走 jsDelivr（大陆校园网
 *    比 raw.githubusercontent 稳），学校网络环境不同时随时可换成自建/镜像地址。
 *
 * 2. **只下载"增量更新包"，不下载 33MB 完整包**：
 *    完整绿色包内含 92MB 的 node.exe，压完仍有 33MB；而更新只涉及
 *    src/web/tools/文档，压完约 200KB。所以发布时同时产出两种产物：
 *      · CHD_Academic_Sniper_v<版本>_Portable.zip → 给新同学全新安装（Release 资产）
 *      · CHD_Academic_Sniper_v<版本>_Update.zip   → 给老用户一键更新（按钮走这条）
 *
 * 3. **绝不触碰用户数据**：更新包内不含 `config.json`（含个人 Token）、
 *    `activity_cache.json`（含使用记录）与 `bin/`（运行时）。
 *    替换脚本按文件清单覆盖，这三样永远原地保留。
 *
 * 4. **强校验后才落地**：先按清单里的 `size` 与 `sha256` 校验，再用带 CRC-32
 *    条目校验的解压器展开，最后才允许替换 —— 任何一步不过关都直接中止，
 *    宁可更新失败也不能把半截/损坏的代码写进正在运行的程序里。
 *
 * 5. **不在当前进程里替换自己**：进程正在使用的代码被覆盖会引发难以排查的
 *    半新半旧状态，因此替换交给独立的 `tools/apply_update.js` 在服务退出后执行。
 */

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { extractZip, findContentRoot } from '../tools/unzip.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const APP_ROOT = path.resolve(__dirname, '..');

const STAGING_ROOT = path.join(APP_ROOT, 'update_staging');
const BACKUP_ROOT = path.join(APP_ROOT, 'update_backup');
const APPLY_LOG = path.join(APP_ROOT, 'update.log');

/** 更新包体积上限: 增量包只有几百 KB, 超过 20MB 说明清单异常或源不可信 */
const MAX_UPDATE_BYTES = 20 * 1024 * 1024;
/** 清单缓存时长: 避免用户反复点按钮时把更新源打爆 */
const MANIFEST_CACHE_MS = 60 * 1000;

/**
 * 默认更新源。发布到 GitHub 后把 OWNER/REPO 换成你的账号与仓库名即可：
 *   · jsDelivr（推荐, 大陆通常更稳）: https://cdn.jsdelivr.net/gh/OWNER/REPO@main/dist
 *   · GitHub raw（官方直连）      : https://raw.githubusercontent.com/OWNER/REPO/main/dist
 */
const DEFAULT_UPDATE_BASE_URL = 'https://cdn.jsdelivr.net/gh/OWNER/REPO@main/dist';
const UNCONFIGURED_RE = /OWNER\/REPO/;

let manifestCache = null; // { t, url, data }

// ---------- 版本号 ----------

export function getLocalVersion() {
  try {
    const pkg = JSON.parse(fs.readFileSync(path.join(APP_ROOT, 'package.json'), 'utf-8'));
    return pkg.version || '0.0.0';
  } catch {
    return '0.0.0';
  }
}

/**
 * 语义化版本比较（容忍 `v` 前缀与 `1.2` 这类缺位写法）。
 * @returns {number} a>b 返回 1, a<b 返回 -1, 相等返回 0
 */
export function compareVersions(a, b) {
  const parse = v => String(v == null ? '' : v).trim().replace(/^v/i, '')
    .split('-')[0]
    .split('.')
    .map(s => (s === '' || Number.isNaN(Number(s)) ? 0 : Number(s)));
  const pa = parse(a);
  const pb = parse(b);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const x = pa[i] || 0;
    const y = pb[i] || 0;
    if (x > y) return 1;
    if (x < y) return -1;
  }
  return 0;
}

// ---------- 网络 ----------

function resolveBaseUrl(config = {}) {
  const raw = String(config.updateBaseUrl || DEFAULT_UPDATE_BASE_URL).trim();
  return raw.replace(/\/+$/, '');
}

async function fetchBuffer(url) {
  const res = await fetch(url, {
    signal: AbortSignal.timeout(15000),
    headers: { 'User-Agent': 'CHD-Academic-Sniper-Updater' }
  });
  if (!res.ok) {
    throw new Error(`更新源返回 HTTP ${res.status} ${res.statusText}`);
  }
  const ab = await res.arrayBuffer();
  return Buffer.from(ab);
}

function describeNetworkError(err, url) {
  const msg = String((err && err.message) || err);
  if (/abort|timeout|timed out/i.test(msg)) {
    return `连接更新源超时：${url}\n（校园网访问 GitHub/jsDelivr 可能被拦截或极慢，可在【系统设置】里把「更新源」换成自建或可用镜像地址）`;
  }
  if (/ENOTFOUND|getaddrinfo/i.test(msg)) {
    return `无法解析更新源域名：${url}\n（多为校园网 DNS 限制，可改用镜像地址或自建更新源）`;
  }
  if (/ECONNREFUSED|ECONNRESET|fetch failed/i.test(msg)) {
    return `连接更新源失败：${url}\n（网络不可达或更新源已下线，请检查「更新源」配置）`;
  }
  return msg;
}

// ---------- 检查更新 ----------

/**
 * 拉取远端 version.json 并与本地 package.json 版本比较。
 * @returns {Promise<{ok:boolean, current:string, latest?:string, hasUpdate?:boolean,
 *                    notes?:string, publishedAt?:string, asset?:object,
 *                    baseUrl:string, error?:string}>}
 */
export async function checkForUpdate(config = {}, { force = false } = {}) {
  const baseUrl = resolveBaseUrl(config);
  const current = getLocalVersion();

  if (UNCONFIGURED_RE.test(baseUrl)) {
    return {
      ok: false,
      current,
      baseUrl,
      unconfigured: true,
      error: '更新源尚未配置：请把 config.json 的 updateBaseUrl 中的 OWNER/REPO 换成你的 GitHub 账号与仓库名（或在【系统设置】里填写）。'
    };
  }

  const manifestUrl = `${baseUrl}/version.json`;
  try {
    let manifest = null;
    if (!force && manifestCache && manifestCache.url === manifestUrl && Date.now() - manifestCache.t < MANIFEST_CACHE_MS) {
      manifest = manifestCache.data;
    } else {
      const buf = await fetchBuffer(manifestUrl);
      manifest = JSON.parse(buf.toString('utf-8'));
      manifestCache = { t: Date.now(), url: manifestUrl, data: manifest };
    }

    const latest = String(manifest.version || '').trim();
    if (!latest) throw new Error('version.json 缺少 version 字段');

    const asset = manifest.update || null;
    const hasUpdate = compareVersions(latest, current) > 0;

    return {
      ok: true,
      current,
      latest,
      hasUpdate,
      notes: manifest.notes || '',
      publishedAt: manifest.publishedAt || '',
      asset,
      baseUrl,
      // 有更新但清单里没有可下载的更新包 → 明确告知, 避免前端给出一个必然失败的重试
      error: hasUpdate && !(asset && asset.name)
        ? '远端清单声明了新版本，但未提供 update 更新包信息，无法自动更新。'
        : undefined
    };
  } catch (err) {
    return { ok: false, current, baseUrl, error: describeNetworkError(err, manifestUrl) };
  }
}

// ---------- 下载并暂存 ----------

function sha256(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

/**
 * 下载更新包 → 校验 size/sha256 → 解压到 update_staging/<版本>/ → 返回内容根目录。
 * @param {object} config
 * @param {object} manifest  checkForUpdate 的返回值
 * @param {{onProgress?:(stage:string, percent:number)=>void}} [opts]
 * @returns {Promise<{stagingDir:string, version:string, bytes:number, files:number}>}
 */
export async function downloadAndStage(config, manifest, opts = {}) {
  const baseUrl = resolveBaseUrl(config);
  const asset = manifest && manifest.asset;
  if (!asset || !asset.name) throw new Error('更新清单未提供可下载的更新包');

  const version = String(manifest.latest || asset.version || '').trim();
  if (!version) throw new Error('更新清单缺少版本号');

  const notify = (stage, percent) => { if (opts.onProgress) opts.onProgress(stage, percent); };

  // 1) 下载
  notify('downloading', 0);
  const url = `${baseUrl}/${encodeURIComponent(asset.name)}`;
  let buf;
  try {
    buf = await fetchBuffer(url);
  } catch (err) {
    throw new Error(describeNetworkError(err, url));
  }

  // 2) 体积校验（防清单异常拉回巨大文件, 也防截断）
  if (buf.length > MAX_UPDATE_BYTES) {
    throw new Error(`更新包体积异常（${(buf.length / 1024 / 1024).toFixed(1)} MB，上限 ${MAX_UPDATE_BYTES / 1024 / 1024} MB），已中止`);
  }
  if (asset.size && buf.length !== Number(asset.size)) {
    throw new Error(`更新包大小与清单不符（期望 ${asset.size} 字节，实际 ${buf.length} 字节），下载可能不完整`);
  }
  notify('downloading', 100);

  // 3) 摘要校验
  notify('verifying', 0);
  if (asset.sha256) {
    const actual = sha256(buf);
    if (actual !== String(asset.sha256).toLowerCase()) {
      throw new Error('更新包 SHA-256 校验失败，文件可能被篡改或传输损坏，已中止更新');
    }
  }
  notify('verifying', 100);

  // 4) 解压到暂存目录（每次都清空, 避免上一次的残留混进来）
  notify('extracting', 0);
  const stageDir = path.join(STAGING_ROOT, version);
  fs.rmSync(stageDir, { recursive: true, force: true });
  fs.mkdirSync(stageDir, { recursive: true });

  const tmpZip = path.join(STAGING_ROOT, `_download_${version}.zip`);
  fs.mkdirSync(STAGING_ROOT, { recursive: true });
  fs.writeFileSync(tmpZip, buf);
  let result;
  try {
    result = extractZip(tmpZip, stageDir);
  } finally {
    fs.rmSync(tmpZip, { force: true });
  }

  const contentRoot = findContentRoot(stageDir);
  if (!fs.existsSync(path.join(contentRoot, 'index.js'))) {
    throw new Error('更新包结构异常：解压后未找到 index.js，已中止');
  }
  notify('extracting', 100);

  return { stagingDir: contentRoot, version, bytes: buf.length, files: result.files };
}

// ---------- 交给独立进程执行替换 ----------

/**
 * 启动独立的替换脚本。它会等服务进程退出后再覆盖文件，然后自动重启。
 * 本函数立即返回；调用方随后应主动退出服务进程。
 */
export function spawnApplier({ stagingDir, version }) {
  const script = path.join(APP_ROOT, 'tools', 'apply_update.js');
  if (!fs.existsSync(script)) throw new Error('缺少 tools/apply_update.js，无法执行替换');

  // 优先使用便携包自带运行时, 保证"零外部依赖"的同学机也能重启成功
  const bundledNode = path.join(APP_ROOT, 'bin', 'node.exe');
  const nodeBin = fs.existsSync(bundledNode) ? bundledNode : process.execPath;

  fs.mkdirSync(BACKUP_ROOT, { recursive: true });

  const child = spawn(nodeBin, [
    script,
    '--staging', stagingDir,
    '--target', APP_ROOT,
    '--version', version,
    '--parent', String(process.pid),   // 让替换脚本能等到本进程真正退出再动手
    '--log', APPLY_LOG
  ], {
    detached: true,
    stdio: 'ignore',   // 必须脱离父进程, 否则父进程退出会把替换进程一起带走
    windowsHide: true,
    cwd: APP_ROOT
  });
  child.unref();

  return { pid: child.pid, logPath: APPLY_LOG, backupRoot: BACKUP_ROOT };
}

/** 读取上一次更新的日志尾部（供界面展示结果） */
export function readApplyLog(maxChars = 4000) {
  try {
    if (!fs.existsSync(APPLY_LOG)) return '';
    const text = fs.readFileSync(APPLY_LOG, 'utf-8');
    return text.length > maxChars ? text.slice(-maxChars) : text;
  } catch {
    return '';
  }
}

export const PATHS = { STAGING_ROOT, BACKUP_ROOT, APPLY_LOG };