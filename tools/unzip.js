/**
 * 极简 ZIP 解压器（零依赖、自研）
 *
 * 为什么不用 PowerShell 的 Expand-Archive / 外部解压库：
 *   1. 本项目定位是"绿色免安装、零外部依赖"，解压是更新链路的核心步骤，不该依赖外部进程；
 *   2. 便携包常被放在 `C:\Users\张三\桌面\...` 这类**含中文与空格的路径**下，
 *      用命令行拼 PowerShell 字符串极易因编码/引号问题失败，且失败方式难以排查；
 *   3. 自研解压可以顺手把**路径穿越（zip slip）**挡在门外 —— 更新包来自网络，
 *      恶意/损坏的条目名（如 `../../x`）绝不能写到应用目录之外。
 *
 * 支持范围（覆盖 Windows 资源管理器与 Compress-Archive 生成的压缩包）：
 *   · 压缩方法 0（stored）与 8（deflate）
 *   · UTF-8 文件名（含中文），以及未置 UTF-8 标志但内容实为 UTF-8 的情况
 *   · 逐条目 CRC-32 校验，任何一字节损坏都会报错而不是静默解出坏文件
 */

import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const SIG_EOCD = 0x06054b50;      // 中央目录结尾记录
const SIG_CENTRAL = 0x02014b50;   // 中央目录文件头
const SIG_LOCAL = 0x04034b50;     // 本地文件头

// ---------- CRC-32 ----------

const CRC_TABLE = (() => {
  const table = new Int32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
    }
    table[n] = c;
  }
  return table;
})();

function crc32(buf) {
  let crc = -1;
  for (let i = 0; i < buf.length; i++) {
    crc = (crc >>> 8) ^ CRC_TABLE[(crc ^ buf[i]) & 0xFF];
  }
  return (crc ^ -1) >>> 0;
}

// ---------- 中央目录解析 ----------

function findEocd(buf) {
  // EOCD 至少 22 字节, 其后的注释最长 65535 字节, 故只在末尾 65557 字节内回溯
  const earliest = Math.max(0, buf.length - 65557);
  for (let i = buf.length - 22; i >= earliest; i--) {
    if (buf.readUInt32LE(i) === SIG_EOCD) return i;
  }
  return -1;
}

/**
 * 解析中央目录, 返回全部条目元数据。
 * @returns {Array<{name:string, method:number, crc:number, compSize:number, uncompSize:number, localOffset:number, isDirectory:boolean}>}
 */
export function readZipEntries(buf) {
  const eocd = findEocd(buf);
  if (eocd < 0) throw new Error('不是有效的 ZIP 文件（未找到中央目录结尾记录）');

  const total = buf.readUInt16LE(eocd + 10);
  let offset = buf.readUInt32LE(eocd + 16);

  const entries = [];
  for (let n = 0; n < total; n++) {
    if (offset + 46 > buf.length) throw new Error(`中央目录第 ${n} 项越界，压缩包已损坏`);
    if (buf.readUInt32LE(offset) !== SIG_CENTRAL) {
      throw new Error(`中央目录第 ${n} 项签名异常，压缩包已损坏`);
    }
    const flags = buf.readUInt16LE(offset + 8);
    const method = buf.readUInt16LE(offset + 10);
    const crc = buf.readUInt32LE(offset + 16);
    const compSize = buf.readUInt32LE(offset + 20);
    const uncompSize = buf.readUInt32LE(offset + 24);
    const nameLen = buf.readUInt16LE(offset + 28);
    const extraLen = buf.readUInt16LE(offset + 30);
    const commentLen = buf.readUInt16LE(offset + 32);
    const localOffset = buf.readUInt32LE(offset + 42);

    const nameRaw = buf.subarray(offset + 46, offset + 46 + nameLen);
    // 通用标志位 11 (0x0800) 表示文件名为 UTF-8；未置位时资源管理器/Compress-Archive
    // 实际仍写入 UTF-8 字节，按 UTF-8 解码即可正确还原中文名。
    const name = (flags & 0x0800) || true ? nameRaw.toString('utf8') : nameRaw.toString('latin1');

    entries.push({
      name: name.replace(/\\/g, '/'),
      method,
      crc,
      compSize,
      uncompSize,
      localOffset,
      isDirectory: name.endsWith('/')
    });

    offset += 46 + nameLen + extraLen + commentLen;
  }
  return entries;
}

// ---------- 路径安全 ----------

/**
 * 把压缩包内的条目名解析为"相对于目标目录"的安全路径。
 * 拒绝绝对路径、盘符、`..` 穿越，避免 zip slip 把文件写到应用目录之外。
 */
export function safeJoin(destDir, entryName) {
  const cleaned = String(entryName).replace(/\\/g, '/');
  if (/^[a-zA-Z]:/.test(cleaned) || cleaned.startsWith('/')) {
    throw new Error(`压缩包内含绝对路径条目，已拒绝: ${entryName}`);
  }
  const segments = cleaned.split('/').filter(s => s !== '' && s !== '.');
  if (segments.some(s => s === '..')) {
    throw new Error(`压缩包内含目录穿越条目，已拒绝: ${entryName}`);
  }
  const full = path.resolve(destDir, ...segments);
  const rootWithSep = path.resolve(destDir) + path.sep;
  if (full !== path.resolve(destDir) && !full.startsWith(rootWithSep)) {
    throw new Error(`压缩包条目解析后越出目标目录，已拒绝: ${entryName}`);
  }
  return full;
}

// ---------- 解压 ----------

/**
 * 解压 zip 到目标目录。
 * @param {string} zipPath   zip 文件路径
 * @param {string} destDir   目标目录（不存在会自动创建）
 * @param {{onProgress?:(done:number,total:number,name:string)=>void}} [opts]
 * @returns {{files:number, dirs:number, bytes:number}}
 */
export function extractZip(zipPath, destDir, opts = {}) {
  const buf = fs.readFileSync(zipPath);
  const entries = readZipEntries(buf);
  fs.mkdirSync(destDir, { recursive: true });

  let files = 0;
  let dirs = 0;
  let bytes = 0;
  let done = 0;

  for (const entry of entries) {
    const target = safeJoin(destDir, entry.name);
    done++;

    if (entry.isDirectory) {
      fs.mkdirSync(target, { recursive: true });
      dirs++;
      if (opts.onProgress) opts.onProgress(done, entries.length, entry.name);
      continue;
    }

    // 本地文件头里的 name/extra 长度可能与中央目录不同，必须以本地头为准定位数据区
    const lo = entry.localOffset;
    if (lo + 30 > buf.length || buf.readUInt32LE(lo) !== SIG_LOCAL) {
      throw new Error(`条目 ${entry.name} 的本地文件头损坏`);
    }
    const localNameLen = buf.readUInt16LE(lo + 26);
    const localExtraLen = buf.readUInt16LE(lo + 28);
    const dataStart = lo + 30 + localNameLen + localExtraLen;
    const dataEnd = dataStart + entry.compSize;
    if (dataEnd > buf.length) {
      throw new Error(`条目 ${entry.name} 的数据区越界，压缩包已损坏`);
    }
    const raw = buf.subarray(dataStart, dataEnd);

    let data;
    if (entry.method === 0) {
      data = raw;
    } else if (entry.method === 8) {
      data = zlib.inflateRawSync(raw);
    } else {
      throw new Error(`条目 ${entry.name} 使用了不支持的压缩方法 ${entry.method}`);
    }

    if (data.length !== entry.uncompSize) {
      throw new Error(`条目 ${entry.name} 解压后大小不符（期望 ${entry.uncompSize}，实际 ${data.length}）`);
    }
    // 逐条目 CRC 校验: 宁可报错, 也不能把损坏的文件覆盖进应用目录
    if (crc32(data) !== entry.crc) {
      throw new Error(`条目 ${entry.name} CRC-32 校验失败，压缩包可能已损坏`);
    }

    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.writeFileSync(target, data);
    files++;
    bytes += data.length;
    if (opts.onProgress) opts.onProgress(done, entries.length, entry.name);
  }

  return { files, dirs, bytes };
}

/**
 * 定位解压结果中的"内容根目录"。
 * 发布包统一带一层顶层文件夹（避免解压散落），本函数把那一层剥掉，
 * 让调用方拿到真正含 index.js 的目录。
 */
export function findContentRoot(destDir) {
  if (fs.existsSync(path.join(destDir, 'index.js'))) return destDir;
  const kids = fs.readdirSync(destDir, { withFileTypes: true });
  const dirsOnly = kids.filter(k => k.isDirectory());
  const filesOnly = kids.filter(k => k.isFile());
  if (dirsOnly.length === 1 && filesOnly.length === 0) {
    const inner = path.join(destDir, dirsOnly[0].name);
    if (fs.existsSync(path.join(inner, 'index.js'))) return inner;
  }
  return destDir;
}

// CLI 用法: node tools/unzip.js <zip> <destDir>  （便于手工排查，也便于自测）
if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(new URL(import.meta.url).pathname.replace(/^\/([a-zA-Z]:)/, '$1'))) {
  const [, , zipArg, destArg] = process.argv;
  if (zipArg && destArg) {
    const r = extractZip(zipArg, destArg);
    console.log(`✅ 解压完成: ${r.files} 个文件 / ${r.dirs} 个目录 / ${(r.bytes / 1024).toFixed(1)} KB`);
    console.log(`📁 内容根目录: ${findContentRoot(destArg)}`);
  }
}