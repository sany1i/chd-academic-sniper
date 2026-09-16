import readline from 'node:readline/promises';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const CONFIG_PATH = path.resolve(__dirname, '../config.json');

export class CliApp {
  constructor({ api, auth, timeSync, sniper, notifier, config }) {
    this.api = api;
    this.auth = auth;
    this.timeSync = timeSync;
    this.sniper = sniper;
    this.notifier = notifier;
    this.config = config;
  }

  saveConfig() {
    try {
      fs.writeFileSync(CONFIG_PATH, JSON.stringify(this.config, null, 2), 'utf-8');
    } catch (err) {
      console.error('⚠️ 保存配置文件失败:', err.message);
    }
  }

  async run() {
    const rl = readline.createInterface({
      input: process.stdin,
      output: process.stdout
    });

    console.clear();
    console.log(`
╔══════════════════════════════════════════════════════════════╗
║               长安大学学术活动自动化抢票助手                 ║
║                   CHD Academic Activity Sniper               ║
╚══════════════════════════════════════════════════════════════╝
    `);

    // 启动时检查服务器时间校准
    process.stdout.write('🔄 正在同步校准校方服务器时钟... ');
    const syncRes = await this.timeSync.sync(2);
    if (syncRes.synced) {
      console.log(`✅ 同步完成 (网络延迟: ${syncRes.rtt}ms, 时间偏移: ${syncRes.clockOffset}ms)`);
    } else {
      console.log(`⚠️ 未能从服务器获取时间头，将使用本机系统时钟。`);
    }

    while (true) {
      console.log(`
----------------------- 功能菜单 -----------------------
  [1] 👤 查询与验证当前学生档案
  [2] 📋 浏览全校学术活动列表 (查看放票时间 & 剩余票数)
  [3] 🎯 选定活动并开启【定时自动抢票】
  [4] ⚡ 立即手动提交抢票 (捡漏/测试连通性)
  [5] 🎫 查看我已报名的活动列表
  [6] ⚙️ 快速修改参数配置 (Token / 冲刺提前量 / Webhook)
  [0] 🚪 退出程序
--------------------------------------------------------`);

      const choice = (await rl.question('👉 请输入操作编号 [0-6]: ')).trim();

      try {
        if (choice === '1') {
          await this.handleCheckAuth(rl);
        } else if (choice === '2') {
          await this.handleListActivities(rl);
        } else if (choice === '3') {
          await this.handleStartSniper(rl);
        } else if (choice === '4') {
          await this.handleDirectSignup(rl);
        } else if (choice === '5') {
          await this.handleMyRegistrations();
        } else if (choice === '6') {
          await this.handleConfigEdit(rl);
        } else if (choice === '0') {
          console.log('\n👋 感谢使用，再见！\n');
          rl.close();
          process.exit(0);
        } else {
          console.log('⚠️ 无效的选项，请重新输入。');
        }
      } catch (err) {
        console.error('\n❌ 操作发生错误:', err.message);
      }
    }
  }

  /**
   * 1. 检查与验证当前学生档案
   */
  async handleCheckAuth(rl) {
    if (!this.config.token) {
      console.log('\n⚠️ 当前尚未配置 Token！');
      const inputToken = (await rl.question('🔑 请粘贴您的登录 Token: ')).trim();
      if (inputToken) {
        this.config.token = inputToken;
        this.api.setToken(inputToken);
        this.saveConfig();
      } else {
        return;
      }
    }

    console.log('\n🔍 正在向服务器校验身份凭证...');
    const res = await this.auth.verifyAndFetchUser();
    if (res.valid) {
      const p = res.profile;
      console.log('----------------------------------------');
      console.log(`✅ 身份验证通过！`);
      console.log(`   学号: ${p.xh || p.id}`);
      console.log(`   姓名: ${p.xm}`);
      console.log(`   学院: ${p.szxy}`);
      console.log(`   年级: ${p.sznj}`);
      console.log('----------------------------------------');
    } else {
      console.log(`❌ 验证失败: ${res.error}`);
    }
  }

  /**
   * 2. 浏览学术活动列表
   */
  async handleListActivities(rl) {
    console.log(`
请选择要查看的活动类别:
  [0] 全部活动
  [1] 院级讲座
  [2] 校级讲座
  [3] 校级实践活动
    `);
    const tIdx = (await rl.question('选择类别 [0-3, 默认0]: ')).trim() || '0';
    const types = ['', '院级讲座', '校级讲座', '校级实践活动'];
    const selectedType = types[Number(tIdx)] || '';

    console.log('\n📥 正在拉取活动列表...');
    const res = await this.api.getActivityList({ lx: selectedType, pageNum: 1, pageSize: 15 });

    // api.getActivityList() 返回的已经是内层 data(count 与 msg 的所在层可能因接口而异),
    // 故此处需同时兼容 { rows, total } 与 { code, msg, data: { rows, total } } 两种外形。
    const payload = (res && res.data && (res.data.rows || res.data.list)) ? res.data : res;
    const rows = (payload && (payload.rows || payload.list)) || [];

    if (rows.length > 0) {
      console.log(`\n============== 活动列表 (共 ${payload.total || rows.length} 场) ==============`);
      rows.forEach((row, i) => {
        console.log(`[#${i + 1}] ID: ${row.id} | ${row.academicName}`);
        console.log(`     地点: ${row.academicAddress || '待定'} | 类型: ${row.academicType || '通用'}`);
        console.log(`     ⏰ 抢票时间: ${row.academicTicketStarttime || '未指定'}`);
        console.log(`     🎟️ 剩余票数: ${row.academicVotes !== undefined ? row.academicVotes : '未知'}`);
        console.log('----------------------------------------------------');
      });
    } else if (payload && payload.code === 200) {
      console.log('⚠️ 当前分类下暂无活动。');
    } else {
      console.log('❌ 获取活动列表失败:', (payload && payload.msg) || (res && res.msg) || '无响应或响应格式异常');
    }
  }

  /**
   * 3. 选定活动并开启定时自动抢票
   */
  async handleStartSniper(rl) {
    // 确保已有有效档案
    let profile = this.auth.getProfile();
    if (!profile) {
      const authRes = await this.auth.verifyAndFetchUser();
      if (!authRes.valid) {
        console.log(`\n❌ 请先配置有效 Token！错误: ${authRes.error}`);
        return;
      }
      profile = authRes.profile;
    }

    const inputId = (await rl.question('\n🎯 请输入目标活动 ID (可从菜单[2]中查询获取): ')).trim();
    if (!inputId) {
      console.log('⚠️ 未输入活动 ID，操作取消。');
      return;
    }

    console.log(`\n🔎 正在查询活动详情 (ID: ${inputId})...`);
    const detailRes = await this.api.getActivityDetail(inputId);
    if (!detailRes || detailRes.code !== 200 || !detailRes.data) {
      console.log('❌ 未能找到该活动详情，请确认 ID 是否正确。');
      return;
    }

    const activity = detailRes.data;
    console.log(`\n📌 确认目标活动: ${activity.academicName}`);
    console.log(`   抢票开始时间: ${activity.academicTicketStarttime}`);
    console.log(`   当前剩余票数: ${activity.academicVotes}`);

    const confirm = (await rl.question('\n🚀 是否立即进入倒计时与抢票冲刺挂机？(y/n) [y]: ')).trim().toLowerCase() || 'y';
    if (confirm !== 'y') {
      console.log('已取消。');
      return;
    }

    await this.sniper.start(activity, profile);
  }

  /**
   * 4. 立即手动提交抢票
   */
  async handleDirectSignup(rl) {
    let profile = this.auth.getProfile();
    if (!profile) {
      const authRes = await this.auth.verifyAndFetchUser();
      if (!authRes.valid) {
        console.log(`\n❌ 请先配置有效 Token！错误: ${authRes.error}`);
        return;
      }
      profile = authRes.profile;
    }

    const inputId = (await rl.question('\n🎯 请输入要立即报名的活动 ID: ')).trim();
    if (!inputId) return;

    console.log(`\n⚡ 正在提交报名请求...`);
    try {
      const res = await this.api.submitRegistration({
        academicId: inputId,
        userId: profile.id,
        userName: profile.xm,
        userCollege: profile.szxy,
        userGrade: profile.sznj
      });
      console.log('\n---------------- 提交反馈 ----------------');
      console.log(`HTTP 状态码: ${res.status}`);
      console.log('响应内容:', res.data);
      console.log('------------------------------------------');
    } catch (err) {
      console.log(`❌ 提交失败: ${err.message}`);
    }
  }

  /**
   * 5. 查看我已报名的活动列表
   */
  async handleMyRegistrations() {
    console.log('\n🎫 正在查询我报名的学术活动...');
    const res = await this.api.queryMyRegistrations();
    if (res && res.code === 200 && res.data && res.data.rows) {
      const list = res.data.rows;
      if (list.length === 0) {
        console.log('⚠️ 您目前没有已报名的活动记录。');
        return;
      }
      console.log(`\n=========== 已报名活动 (共 ${list.length} 条) ===========`);
      list.forEach((item, idx) => {
        console.log(`[${idx + 1}] ${item.academicName}`);
        console.log(`    活动时间: ${item.academicStarttime || ''}`);
        console.log(`    地点: ${item.academicAddress || ''}`);
        console.log(`    状态: ${item.ticketGrabbingState || '已出票'}`);
        console.log('----------------------------------------------------');
      });
    } else {
      console.log('❌ 查询失败:', res ? res.msg : '无响应');
    }
  }

  /**
   * 6. 参数修改
   */
  async handleConfigEdit(rl) {
    console.log(`
当前参数设置:
  [1] Token: ${this.config.token ? this.config.token.slice(0, 15) + '...' : '(未设置)'}
  [2] 提前冲刺时间 (advanceMs): ${this.config.advanceMs} ms
  [3] 重试间隔 (intervalMs): ${this.config.intervalMs} ms
  [4] 最大重试次数 (maxRetries): ${this.config.maxRetries} 次
  [5] 并发数 (concurrency): ${this.config.concurrency}
  [6] 接口基地址 (baseUrl): ${this.config.baseUrl}
  [7] Webhook 推送地址: ${this.config.webhookUrl || '(未设置)'}
  [0] 返回上级菜单
    `);

    const opt = (await rl.question('请选择要修改的项 [0-7]: ')).trim();
    if (opt === '1') {
      const val = (await rl.question('请输入新 Token: ')).trim();
      if (val) {
        this.config.token = val;
        this.api.setToken(val);
      }
    } else if (opt === '2') {
      const val = (await rl.question('请输入提前冲刺量 (毫秒，推荐 80-150): ')).trim();
      if (val) this.config.advanceMs = Number(val);
    } else if (opt === '3') {
      const val = (await rl.question('请输入重试间隔 (毫秒，推荐 100-200): ')).trim();
      if (val) this.config.intervalMs = Number(val);
    } else if (opt === '4') {
      const val = (await rl.question('请输入最大重试次数: ')).trim();
      if (val) this.config.maxRetries = Number(val);
    } else if (opt === '5') {
      const val = (await rl.question('请输入单轮并发请求数 (推荐 2-3): ')).trim();
      if (val) this.config.concurrency = Number(val);
    } else if (opt === '6') {
      const val = (await rl.question('请输入新 BaseURL: ')).trim();
      if (val) {
        this.config.baseUrl = val;
        this.api.setBaseUrl(val);
      }
    } else if (opt === '7') {
      const val = (await rl.question('请输入 Webhook 地址: ')).trim();
      this.config.webhookUrl = val;
      this.notifier.setWebhookUrl(val);
    }

    this.saveConfig();
    console.log('✅ 配置已更新并保存至 config.json。');
  }
}
