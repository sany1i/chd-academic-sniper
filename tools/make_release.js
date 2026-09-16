import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { execSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, '..');
const DIST_DIR = path.resolve(ROOT_DIR, 'dist/CHD_Academic_Sniper_Portable');
// 发布版本号: 直接取自 package.json, 避免 zip 名与代码版本各说各话
const VERSION = (() => {
  try {
    return JSON.parse(fs.readFileSync(path.join(ROOT_DIR, 'package.json'), 'utf-8')).version || '1.1.0';
  } catch {
    return '1.1.0';
  }
})();

function copyDirSync(src, dest, exclude = new Set()) {
  if (!fs.existsSync(dest)) fs.mkdirSync(dest, { recursive: true });
  const entries = fs.readdirSync(src, { withFileTypes: true });
  for (const entry of entries) {
    if (exclude.has(entry.name)) continue; // 用于产出"增量更新包"时剔除 bin/ 与用户数据
    const srcPath = path.join(src, entry.name);
    const destPath = path.join(dest, entry.name);
    if (entry.isDirectory()) {
      copyDirSync(srcPath, destPath, exclude);
    } else {
      fs.copyFileSync(srcPath, destPath);
    }
  }
}

/** 文件 SHA-256（写入 version.json 清单, 供更新按钮校验下载完整性） */
function sha256File(filePath) {
  return crypto.createHash('sha256').update(fs.readFileSync(filePath)).digest('hex');
}

/**
 * 从 更新日志.md 顶部抽取本次发布的主题行, 作为 version.json 里的更新说明,
 * 让用户点「检查更新」时能直接看到"这一版改了什么"。
 */
function extractReleaseNotes() {
  try {
    const text = fs.readFileSync(path.join(ROOT_DIR, '更新日志.md'), 'utf-8');
    const head = text.split(/\r?\n/).slice(0, 12);
    for (const line of head) {
      const m = line.match(/^>\s*主题[：:]\s*(.+)$/);
      if (m) return m[1].replace(/\*\*/g, '').trim();
    }
    const title = head.find(l => l.startsWith('# '));
    return title ? title.replace(/^#\s*/, '').trim() : '';
  } catch {
    return '';
  }
}

/**
 * 列出 zip 内的全部条目路径(以 '/' 分隔), 用于校验压缩包是否带顶层文件夹。
 * Node 无内置 zip 读取, 借用 .NET ZipFile 列出中央目录; 强制 UTF-8 输出避免中文名乱码。
 */
function listZipEntries(zipPath) {
  const script = [
    '[Console]::OutputEncoding=[System.Text.Encoding]::UTF8;',
    'Add-Type -AssemblyName System.IO.Compression.FileSystem;',
    `$z=[System.IO.Compression.ZipFile]::OpenRead('${zipPath}');`,
    '$z.Entries | ForEach-Object { $_.FullName };',
    '$z.Dispose();'
  ].join(' ');
  const out = execSync(`powershell -NoProfile -Command "${script}"`, {
    encoding: 'utf8',
    maxBuffer: 64 * 1024 * 1024
  });
  return out.split(/\r?\n/).map(s => s.trim()).filter(Boolean);
}

/**
 * 发布前脱敏校验(打包的最后一道闸门)
 *
 * 用"根目录真实凭据的特征片段"去扫描将要打包的目录, 任何命中都视为泄露。
 * 目的: 即使将来有人误把根目录 config.json / activity_cache.json 加进复制清单,
 *       或往源码里写死了 Token, 也会在生成 zip 之前直接失败, 而不是把凭据发给同学。
 */
function guardCredentials(dir, { requireConfig = true, label = '便携包' } = {}) {
  const issues = [];
  const needles = [];

  // 1) 根目录真实 Token（完整串 + 三段特征片段, 避免整体比对被轻微改写绕过）
  try {
    const raw = fs.readFileSync(path.join(ROOT_DIR, 'config.json'), 'utf-8');
    const jwt = (raw.match(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/) || [])[0];
    if (jwt) {
      // 注意: 不要拿 jwt.slice(0, 40) 当特征 —— JWT 的前 36 个字符是固定头部
      // (`{"typ":"JWT","alg":"HS256"}` 的 base64), 任何 HS256 token 都一样,
      // 用它比对会把 test/fake_login.html 这类含"假 token"的文件误判为泄露。
      // slice(20,60) 跨过头部进入 payload 区, 与 slice(-30) 的签名段都具有唯一性。
      needles.push(jwt, jwt.slice(20, 60), jwt.slice(-30));
      // 2) 载荷里的学号（username / userName）也是个人身份信息
      try {
        const payload = JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString());
        const un = payload.userName || payload.username;
        if (un && String(un).length >= 6) needles.push(String(un));
      } catch { /* 载荷解析失败则跳过 */ }
    }
  } catch { /* 无根目录 config.json 时无需比对 */ }

  // 3) 关键文件必须存在且为空 Token
  //    增量更新包不含 config.json（刻意剔除, 由替换脚本保护用户原配置）,
  //    因此该检查按需开启。
  const distConfigPath = path.join(dir, 'config.json');
  if (!requireConfig) {
    if (fs.existsSync(distConfigPath)) {
      issues.push(`${label}内不应包含 config.json(更新不得覆盖用户 Token)`);
    }
  } else if (!fs.existsSync(distConfigPath)) {
    issues.push(`${label}内缺少 config.json`);
  } else {
    try {
      const dc = JSON.parse(fs.readFileSync(distConfigPath, 'utf-8'));
      if (dc.token) issues.push(`${label} config.json 的 token 非空`);
    } catch {
      issues.push(`${label} config.json 无法解析`);
    }
  }

  // 4) 不应出现的文件(活动缓存属于使用者本机数据)
  const forbidden = path.join(dir, 'activity_cache.json');
  if (fs.existsSync(forbidden)) {
    issues.push(`${label}内不应包含 activity_cache.json(活动缓存属于使用者本机数据)`);
  }

  // 5) 逐文件扫描凭据特征片段
  // 排除打包工具自身: 它需要读取真实 Token 来生成比对特征, 天然含有 Token 相关代码
  const SELF_SCRIPTS = new Set(['make_release.js', 'sync_release.js']);
  const active = needles.filter(Boolean);
  const walk = d => fs.readdirSync(d, { withFileTypes: true }).flatMap(e => {
    const p = path.join(d, e.name);
    return e.isDirectory() ? walk(p) : [p];
  });
  let files = 0;
  if (active.length > 0) {
    for (const p of walk(dir)) {
      if (SELF_SCRIPTS.has(path.basename(p))) continue; // 打包器自身不参与比对
      files++;
      const text = fs.readFileSync(p).toString('latin1'); // 二进制安全
      for (const n of active) {
        if (text.includes(n)) {
          issues.push(`凭据片段出现在 ${path.relative(dir, p)}`);
          break;
        }
      }
    }
  }

  return { ok: issues.length === 0, issues, files, checked: active.length };
}

async function main() {
  console.log('========================================================');
  console.log('📦 正在自动构建「长安大学学术活动抢票助手」绿色便携免安装发布包...');
  console.log('========================================================\n');

  try {
    if (fs.existsSync(DIST_DIR)) {
      fs.rmSync(DIST_DIR, { recursive: true, force: true });
    }
  } catch (err) {
    // 若当前文件夹正被资源管理器或进程占用，改用安全清空内部文件
    try {
      const entries = fs.readdirSync(DIST_DIR);
      for (const entry of entries) {
        if (entry === 'bin') continue;
        try { fs.rmSync(path.join(DIST_DIR, entry), { recursive: true, force: true }); } catch {}
      }
    } catch {}
  }
  fs.mkdirSync(DIST_DIR, { recursive: true });
  fs.mkdirSync(path.join(DIST_DIR, 'bin'), { recursive: true });

  // 1. 复制嵌入式精简运行环境 (node.exe)
  console.log('1️⃣ 正在打包嵌入式运行环境 (Node.js 运行时)...');
  const nodeExePath = process.execPath;
  if (fs.existsSync(nodeExePath)) {
    try {
      fs.copyFileSync(nodeExePath, path.join(DIST_DIR, 'bin/node.exe'));
      console.log(`   ✅ 已打包精简运行时: ${nodeExePath}`);
    } catch (err) {
      if (fs.existsSync(path.join(DIST_DIR, 'bin/node.exe'))) {
        console.log(`   ℹ️ 运行时 bin/node.exe 已存在且正在运行，保留现有文件。`);
      } else {
        throw err;
      }
    }
  } else {
    console.warn('   ⚠️ 未找到当前 node.exe，便携包将使用系统环境变量 node');
  }

  // 2. 复制源码与前端网页
  console.log('2️⃣ 正在打包程序源码与前端控制面板...');
  fs.copyFileSync(path.join(ROOT_DIR, 'index.js'), path.join(DIST_DIR, 'index.js'));
  fs.copyFileSync(path.join(ROOT_DIR, 'package.json'), path.join(DIST_DIR, 'package.json'));
  fs.copyFileSync(path.join(ROOT_DIR, 'README.md'), path.join(DIST_DIR, 'README.md'));
  fs.copyFileSync(path.join(ROOT_DIR, '更新日志.md'), path.join(DIST_DIR, '更新日志.md'));
  copyDirSync(path.join(ROOT_DIR, 'src'), path.join(DIST_DIR, 'src'));
  copyDirSync(path.join(ROOT_DIR, 'web'), path.join(DIST_DIR, 'web'));
  copyDirSync(path.join(ROOT_DIR, 'tools'), path.join(DIST_DIR, 'tools'));
  console.log('   ✅ 源码与 Web 静态资源复制完成(含 CDP 登录捕获工具)。');

  // 清理历史遗留的旧名脚本: 改名过渡期已过, 避免根目录堆一堆用不到的 bat。
  // 桌面快捷方式由 tools/make_shortcut.ps1 直接指向新脚本, 不再依赖旧名。
  const RETIRED_BATS = ['双击启动抢票助手.bat', '一键登录获取Token.bat', '一键提取Token.bat'];
  for (const retired of RETIRED_BATS) {
    for (const dir of [ROOT_DIR, DIST_DIR]) {
      const oldPath = path.join(dir, retired);
      if (fs.existsSync(oldPath)) {
        fs.rmSync(oldPath, { force: true });
        console.log(`   🧹 已清理旧名脚本: ${retired}`);
      }
    }
  }

  // 3. 生成脱敏的干净配置 (绝对严防泄露个人账号与Token)
  console.log('3️⃣ 正在生成安全无污染的初始配置文件 (自动清除作者个人Token)...');
  const cleanConfig = {
    token: '',
    baseUrl: 'https://xshd.chd.edu.cn/teunk',
    advanceMs: 120,
    intervalMs: 150,
    maxRetries: 35,
    concurrency: 5,
    webhookUrl: '',
    cacheTtlMinutes: 120,
    liveVotes: true,
    // 自动更新源: 发布后把 OWNER/REPO 换成你的 GitHub 账号与仓库名
    // (jsDelivr 在大陆校园网通常比 raw.githubusercontent 更稳; 也可换自建地址)
    updateBaseUrl: 'https://cdn.jsdelivr.net/gh/OWNER/REPO@main/dist',
    // 测试开关: 允许对"抢票已截止"的活动挂机。出厂关闭(避免无效请求)。
    allowGrabAfterDeadline: false
  };
  fs.writeFileSync(path.join(DIST_DIR, 'config.json'), JSON.stringify(cleanConfig, null, 2), 'utf-8');
  console.log('   ✅ 安全配置生成完毕（Token 已重置为空，待使用者本人填入）。');

  // 4. 生成三个独立的一键脚本 (Windows Bat - 必须严格使用 CRLF 换行符以防 CMD 乱码解析)
  console.log('4️⃣ 正在生成「先取 Token / 再启动系统」两步脚本与指南...');
  const makeBat = (title, script, withPause, hintLines = []) => [
    '@echo off',
    'chcp 65001 >nul',
    'cd /d "%~dp0"',
    `title ${title}`,
    'echo ========================================================',
    `echo   ${title}`,
    'echo ========================================================',
    'echo.',
    ...hintLines,
    'echo.',
    'echo [提示] 正在启动，请稍候...',
    'echo.',
    'if exist "bin\\node.exe" (',
    `    "bin\\node.exe" ${script}`,
    ') else (',
    '    where node >nul 2>nul',
    '    if %errorlevel% equ 0 (',
    `        node ${script}`,
    '    ) else (',
    '        echo [错误] 未检测到内置运行时或系统 Node.js！',
    '        echo 请确保解压时完整保留了 bin 文件夹。',
    '        pause',
    '    )',
    ')',
    // 程序异常退出时暂停, 避免窗口一闪而过看不到报错信息
    'if errorlevel 1 (',
    '    echo.',
    '    echo [错误] 程序异常退出 - 错误码 %errorlevel% - 窗口即将关闭。',
    '    echo 请查看上方报错信息。常见原因：端口 3000 已被其它实例占用、',
    '    echo 网络不通/代理拦截、或 Node 运行环境异常。',
    '    pause',
    ')',
    ...(withPause ? ['pause'] : []),
    ''
  ].join('\r\n');

  const batPlans = [
    {
      name: '第1步_获取Token.bat',
      title: '第 1 步 - 获取 Token（微信扫码，自动写入配置）',
      script: 'tools\\cdp_login.js',
      pause: true,
      hints: [
        'echo   【第 1 步】获取 Token（只需做一次，长期有效）',
        'echo.',
        'echo   接下来会自动打开一个浏览器窗口并进入学校"学术活动"页面，',
        'echo   请用手机微信"扫一扫"登录；登录成功后窗口会自动关闭，',
        'echo   Token 会自动写入配置，然后就可以进入第 2 步了。'
      ]
    },
    {
      name: '第2步_启动抢票助手.bat',
      title: '第 2 步 - 启动抢票助手（自动打开控制大屏）',
      script: 'index.js',
      pause: false,
      hints: [
        'echo   【第 2 步】启动抢票大屏',
        'echo.',
        'echo   启动后会自动打开浏览器页面：http://localhost:3000',
        'echo   若浏览器没有自动打开，请手动在浏览器地址栏输入上面这个网址。',
        '',
        'REM 已绑定 Token（第 1 步做过）时无需再操作；未绑定时页面会自动提示。'
      ]
    },
    {
      name: '提取Token_剪贴板方式.bat',
      title: '备用方式 - 从微信剪贴板提取 Token',
      script: 'tools\\auto_login.js',
      pause: true,
      hints: [
        'echo   【备用方式】微信复制链接 → 自动提取 Token',
        'echo.',
        'echo   本窗口启动后，请在手机微信打开"学术活动"页面，',
        'echo   点右上角"..."→"复制链接"，本程序会自动提取并写入配置。'
      ]
    }
  ];
  for (const plan of batPlans) {
    const content = makeBat(plan.title, plan.script, plan.pause, plan.hints);
    fs.writeFileSync(path.join(DIST_DIR, plan.name), content, 'utf-8');
    fs.writeFileSync(path.join(ROOT_DIR, plan.name), content, 'utf-8');
    console.log(`   ✅ 已生成 ${plan.name}`);
  }



  // 5. 生成新手使用指南文档 (采用 CRLF 保证 Windows 记事本完美排版)
  const readmeForUser = `==============================================================
     长安大学学术活动抢票助手 · 使用说明（新手版）
==============================================================

这份说明书是给第一次使用的人看的，照着做就行，不需要任何电脑基础。


──────────────────────────────────────────────────────────────
【这个软件是干什么的】
──────────────────────────────────────────────────────────────
学校有些讲座/学术活动要"抢票"，票少人多，往往放票几秒钟就没了，
手动点很难抢到。

这个小工具的作用是：
  · 把全校活动列出来，直接看到每场还剩多少票；
  · 帮你盯着时间，到放票那一刻自动替你点（比手动快很多）；
  · 抢到票后会弹出提示并响铃通知你。


──────────────────────────────────────────────────────────────
【用之前只需要知道 3 件事】
──────────────────────────────────────────────────────────────
1. 能上网就行。不用连校园网、不用挂 VPN，家里宽带、手机热点都可以。

2. 先把整个文件夹解压出来再运行（不要在压缩包里面直接双击）。
   路径别太深、最好不含空格，例如：D:\\抢票助手

3. 需要"绑定"一次你的身份（叫 Token，相当于你的登录凭证）。
   只需做一次，长期有效，以后不用再弄（详见第 1 步）。


──────────────────────────────────────────────────────────────
【完整流程：只有 3 步】
──────────────────────────────────────────────────────────────
  第 1 步  获取 Token（绑定身份）      → 双击：第1步_获取Token.bat
  第 2 步  启动抢票大屏                → 双击：第2步_启动抢票助手.bat
  第 3 步  挑选讲座并加入抢票          → 在网页上点几下即可

  ※ 顺序很重要：先做第 1 步，再做第 2 步。


══════════════════════════════════════════════════════════════
第 1 步 · 获取 Token（绑定你的身份）
══════════════════════════════════════════════════════════════
双击运行：第1步_获取Token.bat

  1) 会弹出一个浏览器窗口，自动打开学校的"学术活动"页面；
  2) 用手机微信"扫一扫"登录（和平时在微信里进活动页面一样）；
  3) 登录成功后，窗口会自动关闭，Token 自动保存到配置里。

  看到窗口里提示"已成功写入 config.json"就表示成功了，可以进入第 2 步。

  ★ 如果这个窗口一直打不开或登录不了，用下面两个备用办法（任选其一）：
    A. 双击运行「提取Token_剪贴板方式.bat」，然后在手机微信里打开"学术活动"
       页面 → 点右上角"…" → 点"复制链接"，程序会自动提取；
    B. 直接跳过第 1 步，先做第 2 步：在打开的网页右上角点【⚙️ 参数设置】，
       把微信里复制的链接整条粘贴进"登录凭证 (Token)"输入框，点保存。

  ★ Token 是长期有效的（学校服务器不检查它的到期时间），
    所以绑定一次就够，以后抢票都不用再重新获取。


══════════════════════════════════════════════════════════════
第 2 步 · 启动抢票大屏
══════════════════════════════════════════════════════════════
双击运行：第2步_启动抢票助手.bat

  · 会弹出一个黑色命令行窗口（这是后台程序，不要关掉它）；
  · 同时自动打开浏览器，显示控制大屏：  http://localhost:3000
  · 如果浏览器没自动打开，请自己打开浏览器，在地址栏输入：
        localhost:3000        然后回车

  · 页面右上角能看到"网络延迟 / 时钟偏移"两个数字，说明连接正常。
    如果显示连不上，请看后面的【常见问题】。


══════════════════════════════════════════════════════════════
第 3 步 · 挑选讲座，让它自动抢
══════════════════════════════════════════════════════════════
①【📋 活动大厅】：这里列出全校所有活动，每张卡片显示
   "余票: 实时剩余 / 总数"，并按放票时间从近到远排列。
   可以先按关键词搜索，或按类别 / 校区 / 时段 / 状态筛选。

② 找到想去的讲座，点它卡片上的【🎯 加入抢票】。
   可以同时加入多场（放票时间一样的话会同时抢）。

③ 加入后切到【🎯 抢票控制台】，能看到每场活动的毫秒倒计时。
   到了放票时刻，程序会自动开始抢，日志会实时滚动显示结果。
   抢到了会弹窗提示 + 响铃。

④ 想取消：【⏹️ 移出挂机】；想把所有任务都停掉，
   点控制台右上角【⏹️ 终止全部】。

⑤【🎫 我的票夹】：查看你已经抢到/报名成功的活动；
   如果真的不去了，这里也可以退票（请谨慎，退了不一定能再抢到）。


──────────────────────────────────────────────────────────────
【可以不管，但了解一下的三件事】
──────────────────────────────────────────────────────────────
1. 提前量（默认 120 毫秒）：放票时间前提前一点点发请求，
   用来抵消网络在路上的时间。一般不用改。
   家里网络慢可以把【⚙️ 参数设置】里的 advanceMs 调到 150~200。

2. 抢票时可以先点一下右上角【📡 测试连接】，确认网络正常、
   并刷新"时钟偏移"。如果程序正在倒计时，它只会刷新延迟，
   不会打乱已经对好的时间（这是故意的，不用担心）。

3. 每次打开系统都会先读本地缓存的活动列表，所以刷页面很快。
   想强制拿最新数据，点活动大厅里的【🔄 刷新】即可。


──────────────────────────────────────────────────────────────
【常见问题】
──────────────────────────────────────────────────────────────
■ 网页打不开 / 显示"无法连接到校方活动接口"
  · 先确认能正常上其它网站；如果开了代理、加速器或公司防火墙，
    先临时关掉再试（学校地址走代理有时会被拦）；
  · 也可以用手机热点试一下：热点能用、原来的网络不能用，
    说明是那个网络到学校服务器的线路问题；
  · 都不行就等一会儿再点【🔄 重新尝试连接】。

■ 提示未绑定 Token / 身份校验失败
  · 重新做一次第 1 步；或者用【⚙️ 参数设置】粘贴微信复制来的链接。
  · 注意：参数设置里的 Token 输入框平时是"空白"的，
    这表示已绑定成功（出于安全它不再回显）。留空保存不会清掉 Token。

■ 双击 bat 后窗口一闪而过
  · 通常是端口被占用：可能已经有一个抢票助手在运行，
    先关掉旧的黑色命令行窗口再启动；
  · 窗口里会停留显示具体报错文字，照着看即可。

■ 加了讲座但没抢到
  · 看看控制台日志的最后一轮提示：
    "名额已满/票数不足"表示真的没票了；
    "尚未到抢票时间"表示时间还没到，程序会自己继续重试；
  · 没抢到可以等有人退票时再点【🎯 挂机捡漏】。

■ 电脑重启后要重新弄吗
  · 不用。Token 和活动缓存都保存在文件夹里，直接做第 2 步启动即可。


──────────────────────────────────────────────────────────────
【使用须知（请务必看一下）】
──────────────────────────────────────────────────────────────
1. 同一个学生可以报多场讲座，但两场"讲座开展时间"重叠的不能同时报，
   系统会拦，请自己规划好时间。

2. 本工具只是帮你按时点按钮，能不能抢到最终取决于票量和运气，
   不保证一定成功。

3. 不要把自己的 Token（或整个 config.json 文件）发给别人，
   那等于把你的账号凭证交出去。给别人用时，让对方自己做第 1 步。

4. 请合理设置并发与重试次数，不要恶意高频请求学校服务器。


祝抢票顺利，都能抢到想听的讲座！
`;

  fs.writeFileSync(path.join(DIST_DIR, '新手必读_使用指南.txt'), readmeForUser.replace(/\r?\n/g, '\r\n'), 'utf-8');
  fs.writeFileSync(path.join(ROOT_DIR, '新手必读_使用指南.txt'), readmeForUser.replace(/\r?\n/g, '\r\n'), 'utf-8');

  // 6. 自动压缩为 ZIP 包
  console.log('5️⃣ 正在生成绿色便携 ZIP 压缩包...');

  // ---- 发布前强制脱敏校验: 有任何凭据泄露迹象就直接终止打包(不生成可外发的 zip) ----
  const guard = guardCredentials(DIST_DIR);
  if (!guard.ok) {
    console.error('\n❌ 打包已中止：检测到便携包内可能包含个人凭据！');
    for (const issue of guard.issues) console.error(`   · ${issue}`);
    console.error('   请检查 make_release.js 的复制清单，确保根目录 config.json / activity_cache.json 未被复制。\n');
    process.exit(1);
  }
  console.log(`   🔒 脱敏校验通过：${guard.files} 个文件均不含个人 Token / 学号`);

  const zipPath = path.resolve(ROOT_DIR, `dist/CHD_Academic_Sniper_v${VERSION.replace(/\.0$/, '')}_Portable.zip`);
  // 压缩包根目录名: 必须与便携目录同名, 解压后才会自动收进同一个文件夹
  const ROOT_ENTRY = path.basename(DIST_DIR);
  try {
    if (fs.existsSync(zipPath)) {
      fs.unlinkSync(zipPath);
    }
    // 注意: 这里传「目录本身」而不是「目录\*」——带 \* 时压缩包内只有目录的“内容”,
    // 同学解压时会直接在下载文件夹里散落一堆 bat/src/web, 而不是收进一个文件夹。
    // Compress-Archive 对目录路径会自动带上顶层文件夹, 即 CHD_Academic_Sniper_Portable/...。
    execSync(`powershell -NoProfile -Command "Compress-Archive -Path '${DIST_DIR}' -DestinationPath '${zipPath}' -Force"`, { stdio: 'inherit' });

    // 回归校验: 拒绝生成“解压即散落”的压缩包
    const entries = listZipEntries(zipPath);
    if (entries.length === 0) {
      throw new Error('压缩包为空');
    }
    const bad = entries.filter(e => !e.startsWith(`${ROOT_ENTRY}/`));
    if (bad.length > 0) {
      throw new Error(`压缩包缺少顶层文件夹「${ROOT_ENTRY}/」，解压会散落 ${bad.length} 个条目（例如 ${bad[0]}）`);
    }
    const stat = fs.statSync(zipPath);
    console.log(`   ✅ 自动压缩完成: ${path.relative(ROOT_DIR, zipPath).replace(/\\/g, '/')} (${(stat.size / 1024 / 1024).toFixed(1)} MB)`);
    console.log(`    解压后自动收进文件夹「${ROOT_ENTRY}/」，不会散落在下载目录 (共 ${entries.length} 个条目)`);
  } catch (err) {
    console.error(`   ❌ 压缩 ZIP 失败或结构校验未通过: ${err.message}`);
    console.error('      已中止发布：宁可不产出压缩包，也不要产出会让同学解压散落一地的压缩包。');
    process.exit(1);
  }

  // ---- 7. 生成「增量更新包」与 version.json 清单（供"检查更新"按钮使用）----
  //
  // 完整绿色包 33MB(内含 92MB 的 node.exe)，每次更新都让同学下载一遍并不现实；
  // 而更新只涉及 src/web/tools/文档，压完仅几百 KB。因此额外产出一份不含
  // bin/(运行时)、config.json(Token)、activity_cache.json(本机数据) 的更新包，
  // 专供"一键更新"使用 —— 既快，也绝不会把用户自己的凭据打进分发包。
  console.log('6. 正在生成增量更新包与版本清单...');

  const UPDATE_BUILD_DIR = path.resolve(ROOT_DIR, 'dist/_update_build');
  const UPDATE_ROOT_NAME = path.basename(DIST_DIR); // 与便携目录同名, 解压后同样收进一个文件夹
  const updateStageDir = path.join(UPDATE_BUILD_DIR, UPDATE_ROOT_NAME);

  fs.rmSync(UPDATE_BUILD_DIR, { recursive: true, force: true });
  fs.mkdirSync(updateStageDir, { recursive: true });

  // 从已构建并通过脱敏校验的 DIST_DIR 复制, 但剔除"属于使用者本机"的部分
  const UPDATE_EXCLUDE = new Set(['bin', 'config.json', 'activity_cache.json']);
  copyDirSync(DIST_DIR, updateStageDir, UPDATE_EXCLUDE);

  // 更新包会分发给所有老用户, 因此复用同一套脱敏闸门再查一遍
  const updateGuard = guardCredentials(updateStageDir, { requireConfig: false, label: '增量更新包' });
  if (!updateGuard.ok) {
    console.error('\n[中止] 增量更新包检测到疑似个人凭据或本机数据！');
    for (const issue of updateGuard.issues) console.error(`   - ${issue}`);
    console.error('   更新包要分发给所有老用户，绝不能包含 Token / 学号 / 本机缓存。\n');
    process.exit(1);
  }
  if (fs.existsSync(path.join(updateStageDir, 'bin'))) {
    console.error('[中止] 增量更新包不应包含 bin/（92MB 运行时），否则更新按钮会变成下载大包。');
    process.exit(1);
  }

  const updateZipPath = path.resolve(ROOT_DIR, `dist/CHD_Academic_Sniper_v${VERSION.replace(/\.0$/, '')}_Update.zip`);
  // 清理历史版本的增量包: 更新包是全量源码而非差分包, 老用户直接升到最新即可,
  // 保留旧包只会让仓库里堆一堆用不到的 150KB 文件。
  try {
    for (const f of fs.readdirSync(path.resolve(ROOT_DIR, 'dist'))) {
      if (!/_Update\.zip$/i.test(f)) continue;
      const p = path.resolve(ROOT_DIR, 'dist', f);
      if (p !== updateZipPath) {
        fs.rmSync(p, { force: true });
        console.log(`   🧹 已清理旧版增量包: ${f}`);
      }
    }
  } catch { /* dist 不存在时忽略 */ }
  try {
    if (fs.existsSync(updateZipPath)) fs.unlinkSync(updateZipPath);
    execSync(`powershell -NoProfile -Command "Compress-Archive -Path '${updateStageDir}' -DestinationPath '${updateZipPath}' -Force"`, { stdio: 'inherit' });

    const entries = listZipEntries(updateZipPath);
    const bad = entries.filter(e => !e.startsWith(`${UPDATE_ROOT_NAME}/`));
    if (bad.length > 0) {
      throw new Error(`更新包缺少顶层文件夹「${UPDATE_ROOT_NAME}/」（例如 ${bad[0]}）`);
    }
    const updateStat = fs.statSync(updateZipPath);
    console.log(`   [OK] 增量更新包: ${path.relative(ROOT_DIR, updateZipPath).replace(/\\/g, '/')} (${(updateStat.size / 1024).toFixed(1)} KB, ${entries.length} 个条目)`);
    console.log(`        较完整包小约 ${(fs.statSync(zipPath).size / updateStat.size).toFixed(0)} 倍，不含 bin/ 运行时与用户配置`);
  } catch (err) {
    console.error(`   [失败] 增量更新包生成失败: ${err.message}`);
    process.exit(1);
  } finally {
    fs.rmSync(UPDATE_BUILD_DIR, { recursive: true, force: true });
  }

  // version.json: 「检查更新」按钮读取的清单。放在 dist/ 下随仓库提交,
  // 更新源(updateBaseUrl) 指向该目录即可, 无需任何后端服务或 Release 资产。
  const versionJsonPath = path.resolve(ROOT_DIR, 'dist/version.json');
  const manifest = {
    version: VERSION,
    publishedAt: new Date().toISOString(),
    notes: extractReleaseNotes(),
    update: {
      name: path.basename(updateZipPath),
      size: fs.statSync(updateZipPath).size,
      sha256: sha256File(updateZipPath)
    },
    full: {
      name: path.basename(zipPath),
      size: fs.statSync(zipPath).size,
      sha256: sha256File(zipPath)
    }
  };
  fs.writeFileSync(versionJsonPath, JSON.stringify(manifest, null, 2), 'utf-8');
  console.log(`   [OK] 版本清单: dist/version.json (version=${VERSION})`);

  console.log('\n==================== 构建成功 ====================');
  console.log(`便携发布目录     : ${DIST_DIR}`);
  console.log(`完整绿色包(发新同学): ${zipPath}`);
  console.log(`增量更新包(更新按钮): ${updateZipPath}`);
  console.log(`版本清单          : ${versionJsonPath}`);
  console.log('');
  console.log('发布到 GitHub 后，把 config.json 的 updateBaseUrl 换成你的仓库地址，');
  console.log('并把 dist/version.json 与 *_Update.zip 一起提交，「检查更新」按钮即可工作。');
}

main().catch(err => {
  console.error('构建失败:', err);
  process.exit(1);
});
