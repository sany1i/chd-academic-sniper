import fs from 'node:fs';
import path from 'node:path';
import readline from 'node:readline';
import { execSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { extractJwt, captureAndBind } from './token_common.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, '..');
const CONFIG_PATH = path.resolve(ROOT_DIR, 'config.json');

// 从 Windows 剪贴板中读取文本
function getClipboardText() {
  try {
    return execSync('powershell -NoProfile -Command Get-Clipboard', {
      encoding: 'utf8',
      stdio: ['pipe', 'pipe', 'ignore'],
      timeout: 1500
    }).trim();
  } catch {
    return '';
  }
}

async function main() {
  console.log('========================================================');
  console.log('🔑 长安大学学术活动平台 - 极速 Token 提取助手');
  console.log('   (剪贴板监听方案: 微信复制链接 → 自动捕获)');
  console.log('========================================================\n');

  console.log('💡 极速获取说明(仅需 5 秒,彻底免输代码与 F12):');
  console.log('   步骤 1:在手机微信或电脑微信中打开学校的“学术活动”页面;');
  console.log('   步骤 2:点击右上角三个点「…」➔ 点击「复制链接」;');
  console.log('   步骤 3:本程序会自动检测剪贴板中的链接并提取绑定!\n');
  console.log('   💡 若希望自动弹出浏览器窗口扫码登录,请改双击「第1步_获取Token.bat」。');
  console.log('--------------------------------------------------------');

  // 1. 先检查当前剪贴板中是否已有 Token
  const initialClip = getClipboardText();
  const initialToken = extractJwt(initialClip);
  if (initialToken) {
    console.log('📋 检测到当前剪贴板中已存在有效链接/Token!');
    await captureAndBind(initialToken);
    process.exit(0);
  }

  console.log('⏳ 正在实时监听剪贴板(请去微信点击“复制链接”),');
  console.log('   或者直接在下方窗口按 Ctrl+V 粘贴并按回车:\n');

  let resolved = false;

  // 2. 控制台键盘输入监听
  const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout
  });

  rl.question('👉 [在此处粘贴链接或Token后按回车]: ', async (answer) => {
    if (resolved) return;
    const token = extractJwt(answer.trim());
    if (token) {
      resolved = true;
      rl.close();
      await captureAndBind(token);
      process.exit(0);
    } else {
      console.log('❌ 未检测到有效 Token,请重新输入或在微信复制链接。');
    }
  });

  // 3. 后台轮询剪贴板 (每秒检查一次)
  let lastClip = initialClip;
  const timer = setInterval(async () => {
    if (resolved) {
      clearInterval(timer);
      return;
    }
    const currentClip = getClipboardText();
    if (currentClip && currentClip !== lastClip) {
      lastClip = currentClip;
      const token = extractJwt(currentClip);
      if (token) {
        resolved = true;
        clearInterval(timer);
        rl.close();
        console.log('\n\n📋 成功从剪贴板自动捕获微信链接!');
        await captureAndBind(token);
        process.exit(0);
      }
    }
  }, 1000);
}

main().catch(err => {
  console.error('\n💥 发生异常:', err);
  process.exit(1);
});