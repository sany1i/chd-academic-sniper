/**
 * 便携包增量同步（轻量版「只拷贝、不打包」）
 *
 * 用途：改了源码/文档后，把改动同步进 dist/CHD_Academic_Sniper_Portable/，
 *       用于本地自测或快速交付；不复制 88MB 运行时、不生成 zip、不重写根目录脚本。
 *
 * 与 make_release.js 的关系：
 *   - make_release.js = 完整发布（重建 dist + 内置运行时 + 生成 zip + 反向生成根目录 bat/指南）；
 *   - 本脚本 = 增量同步（仅覆盖变更文件 + 按模板重新生成新手指南），秒级完成；
 *   - 两者都以「根目录为准」，绝不会把 dist 的内容反向覆盖到根目录。
 *
 * 用法: node tools/sync_release.js
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, '..');
const DIST_DIR = path.resolve(ROOT_DIR, 'dist/CHD_Academic_Sniper_Portable');

// 需要同步进便携包的路径（目录递归，文件直接覆盖）
// 注: 旧文件名脚本已废弃清理, 便携包与根目录都只保留新名字
const TARGETS = [
  'index.js',
  'package.json',
  'README.md',
  '更新日志.md',
  '第1步_获取Token.bat',
  '第2步_启动抢票助手.bat',
  '提取Token_剪贴板方式.bat',
  '学术活动抢票助手.ico',
  'src',
  'web',
  'tools'
];

// 便携包内必须保持空 Token 的脱敏配置（与 make_release.js 第 3 步保持一致）
const CLEAN_CONFIG = {
  token: '',
  baseUrl: 'https://xshd.chd.edu.cn/teunk',
  advanceMs: 120,
  intervalMs: 150,
  maxRetries: 35,
  concurrency: 5,
  webhookUrl: '',
  cacheTtlMinutes: 120,
  liveVotes: true
};

let copied = 0;
let skipped = 0;

function syncFile(src, dest) {
  const srcBuf = fs.readFileSync(src);
  if (fs.existsSync(dest)) {
    const destBuf = fs.readFileSync(dest);
    if (srcBuf.equals(destBuf)) {
      skipped++;
      return false;
    }
  }
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.writeFileSync(dest, srcBuf);
  copied++;
  console.log(`   ↻ ${path.relative(ROOT_DIR, dest).replace(/\\/g, '/')}`);
  return true;
}

function syncDir(srcDir, destDir) {
  for (const entry of fs.readdirSync(srcDir, { withFileTypes: true })) {
    const src = path.join(srcDir, entry.name);
    const dest = path.join(destDir, entry.name);
    if (entry.isDirectory()) {
      // 构建脚本自身不进便携包
      if (entry.name === 'node_modules') continue;
      syncDir(src, dest);
    } else {
      syncFile(src, dest);
    }
  }
}

/** 从 make_release.js 中提取「新手必读」模板并重新生成文件（避免两份文案漂移） */
function regenerateUserGuide() {
  const releaseSrc = fs.readFileSync(path.join(__dirname, 'make_release.js'), 'utf-8');
  const m = releaseSrc.match(/const readmeForUser = `([\s\S]*?)`;/);
  if (!m) {
    console.warn('   ⚠️ 未能从 make_release.js 提取新手指南模板，跳过重新生成');
    return;
  }
  const content = m[1].replace(/\r?\n/g, '\r\n');
  for (const dir of [ROOT_DIR, DIST_DIR]) {
    const dest = path.join(dir, '新手必读_使用指南.txt');
    const old = fs.existsSync(dest) ? fs.readFileSync(dest, 'utf-8') : null;
    if (old === content) continue;
    fs.writeFileSync(dest, content, 'utf-8');
    copied++;
    console.log(`   ↻ ${path.relative(ROOT_DIR, dest).replace(/\\/g, '/')}`);
  }
}

function main() {
  console.log('========================================================');
  console.log(' 便携包增量同步 (dist/CHD_Academic_Sniper_Portable)');
  console.log('========================================================\n');

  if (!fs.existsSync(DIST_DIR)) {
    console.error(`❌ 便携包目录不存在: ${DIST_DIR}`);
    console.error('   请先执行 npm run dist 完整构建一次。');
    process.exit(1);
  }

  for (const target of TARGETS) {
    const src = path.join(ROOT_DIR, target);
    if (!fs.existsSync(src)) {
      console.warn(`   ️ 源不存在，跳过: ${target}`);
      continue;
    }
    const dest = path.join(DIST_DIR, target);
    if (fs.statSync(src).isDirectory()) {
      syncDir(src, dest);
    } else {
      syncFile(src, dest);
    }
  }

  // 脱敏配置（只写 config.json，绝不把根目录的真实 Token 带进便携包）
  const cleanPath = path.join(DIST_DIR, 'config.json');
  fs.writeFileSync(cleanPath, JSON.stringify(CLEAN_CONFIG, null, 2), 'utf-8');
  console.log(`   ↻ config.json（已脱敏，token 置空）`);

  regenerateUserGuide();

  console.log(`\n✅ 同步完成：更新 ${copied} 个文件，${skipped} 个文件内容一致无需覆盖。`);
  console.log('ℹ️ 本脚本不生成 zip、不复制 bin/node.exe；需要完整发布包请运行 npm run dist。\n');
}

main();