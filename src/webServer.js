import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { SniperEngine } from './sniper.js';
import { ActivityCache } from './activityCache.js';
import { checkForUpdate, downloadAndStage, spawnApplier, readApplyLog, getLocalVersion } from './updater.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const WEB_DIR = path.resolve(__dirname, '../web');
const CONFIG_PATH = path.resolve(__dirname, '../config.json');

/**
 * 抢票窗口合规校验（服务端闸门）
 *
 * 校方业务规则: 抢票仅在 [academicTicketStarttime, academicTicketEndtime) 内合法,
 * 截止后通道关闭; 此时无论是否存在退票回流余票都无法提交。
 *
 * 前端把按钮置灰只是"看不见的锁" —— 直接调 API、或窗口关闭时仍在跑的老挂起任务
 * 依然会继续砸校方服务器。因此这里在服务端也拦一道。
 *
 * @param allowOverride 来自 config.allowGrabAfterDeadline: 测试开关。
 *        开启后放行已截止活动, 用于联调抢票链路(平时几乎没有活动处于放票窗口内)。
 * @returns {string|null} 通过返回 null, 否则返回可直接展示给用户的中文原因
 */
function grabWindowError(activity, allowOverride = false) {
  if (!activity) return null;
  if (allowOverride) return null;   // 测试模式: 不做截止拦截
  const endStr = activity.academicTicketEndtime;
  if (!endStr) return null; // 校方未给截止时间 → 不做限制, 保持向后兼容
  const endMs = new Date(String(endStr).replace(/-/g, '/')).getTime();
  if (Number.isNaN(endMs)) return null;
  if (Date.now() >= endMs) {
    return `抢票已截止（校方截止时间 ${endStr}），校方通道已关闭，无法抢票或捡漏`;
  }
  return null;
}

export class WebServer {
  constructor({ api, auth, timeSync, sniper, notifier, config, port = 3000 }) {
    this.api = api;
    this.auth = auth;
    this.timeSync = timeSync;
    this.sniper = sniper;
    this.notifier = notifier;
    this.config = config;
    this.port = port;
    this.sseClients = new Set();
    this.snipers = new Map(); // activityId -> { engine, activity, profile, startedAt }
    this.updateInProgress = false;    // 防止并发触发多次更新
    this.shuttingDownForUpdate = false; // 已决定为更新而退出, 不再接受新的更新请求

    // 活动列表持久缓存(落盘 JSON): TTL 内打开系统 0 校园请求, 过期/强制时后台自适应同步
    this.activities = new ActivityCache({
      api: this.api,
      ttlMinutes: Number(config.cacheTtlMinutes) || 120,
      liveVotes: config.liveVotes !== false,
      onSynced: () => {
        this.broadcastSSE({
          type: 'activities-synced',
          total: this.activities.getTotal(),
          savedAt: this.activities.getSavedAt()
        });
      }
    });

    // 兼容原有的单个 sniper 实例事件监听
    if (this.sniper) {
      this.sniper.setEventListener(event => {
        this.broadcastSSE(event);
      });
    }
  }

  /**
   * 为应用更新而退出服务进程。
   *
   * 关键顺序: 先让响应/SSe 冲刷出去, 再关服务, 最后退出进程 ——
   * tools/apply_update.js 正是靠"父进程已消失"来判断可以安全覆盖文件了。
   * 若此时还有挂机任务在跑, 一并停止, 避免把请求发到一半就被强行拔掉。
   */
  scheduleShutdownForUpdate(delayMs = 1200) {
    if (this.shuttingDownForUpdate) return;
    this.shuttingDownForUpdate = true;

    for (const [, item] of this.snipers.entries()) {
      try { item.engine.stop(); } catch {}
    }
    this.snipers.clear();

    setTimeout(() => {
      console.log('\n🔄 正在应用更新，服务即将重启…');
      try { this.server.close(); } catch {}
      for (const client of this.sseClients) {
        try { client.end(); } catch {}
      }
      this.sseClients.clear();
      // 留足时间给响应体冲刷, 然后退出, 由替换脚本接管并重启
      setTimeout(() => process.exit(0), 400);
    }, delayMs);
  }

  createSniper(activity, profile) {
    const engine = new SniperEngine({
      api: this.api,
      timeSync: this.timeSync,
      notifier: this.notifier,
      config: this.config
    });
    engine.setEventListener(event => {
      this.broadcastSSE({
        activityId: activity.id,
        activityName: activity.academicName,
        ...event
      });
    });
    return engine;
  }

  getTaskList() {
    return Array.from(this.snipers.entries()).map(([id, item]) => ({
      id,
      activityId: item.activity.id,
      activityName: item.activity.academicName,
      academicTheme: item.activity.academicTheme,
      academicLecturer: item.activity.academicLecturer,
      activityAddress: item.activity.academicAddress,
      academicTicketStarttime: item.activity.academicTicketStarttime,
      academicTicketEndtime: item.activity.academicTicketEndtime,
      academicStarttime: item.activity.academicStarttime,
      academicEndtime: item.activity.academicEndtime,
      academicInspect: item.activity.academicInspect,
      academicCode: item.activity.academicCode,
      academicType: item.activity.academicType,
      remainingVotes: item.activity.remainingVotes !== undefined ? item.activity.remainingVotes : item.activity.academicVotes,
      totalVotes: item.activity.totalVotes || item.activity.academicVotes,
      isRunning: item.engine.isRunning,
      startedAt: item.startedAt
    }));
  }

  hasRunningTasks() {
    for (const [, item] of this.snipers.entries()) {
      if (item.engine.isRunning) return true;
    }
    return !!(this.sniper && this.sniper.isRunning);
  }

  broadcastSSE(data) {
    const message = `data: ${JSON.stringify(data)}\n\n`;
    for (const client of this.sseClients) {
      try {
        client.write(message);
      } catch {
        this.sseClients.delete(client);
      }
    }
  }

  saveConfig() {
    try {
      fs.writeFileSync(CONFIG_PATH, JSON.stringify(this.config, null, 2), 'utf-8');
    } catch (err) {
      console.error('⚠️ 保存配置失败:', err.message);
    }
  }

  start() {
    const server = http.createServer(async (req, res) => {
      const parsedUrl = new URL(req.url, `http://localhost:${this.port}`);
      const pathname = parsedUrl.pathname;

      // CORS: 仅放行本机同源来源。
      // 本服务没有被外部站点调用的需求, 因此对其它来源一律不下发授权头 ——
      // 浏览器随即拒绝任意网页读取本服务响应(否则 * 会让任何网页读到 /api/config 里的 Token)。
      const reqOrigin = req.headers.origin || '';
      const localOrigins = [
        `http://localhost:${this.port}`,
        `http://127.0.0.1:${this.port}`,
        `http://[::1]:${this.port}`
      ];
      if (localOrigins.includes(reqOrigin)) {
        res.setHeader('Access-Control-Allow-Origin', reqOrigin);
        res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
        res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
        res.setHeader('Vary', 'Origin');
      }

      if (req.method === 'OPTIONS') {
        res.statusCode = 204;
        res.end();
        return;
      }

      // 1. SSE 事件流 (实时推送倒计时、日志和抢票结果)
      if (pathname === '/api/snipe/events') {
        res.writeHead(200, {
          'Content-Type': 'text/event-stream',
          'Cache-Control': 'no-cache',
          'Connection': 'keep-alive'
        });
        res.write(': keep-alive\n\n');
        this.sseClients.add(res);

        req.on('close', () => {
          this.sseClients.delete(res);
        });
        return;
      }

      // JSON 响应助手
      const sendJson = (data, code = 200) => {
        res.writeHead(code, { 'Content-Type': 'application/json;charset=UTF-8' });
        res.end(JSON.stringify(data));
      };

      // 解析 POST JSON 请求体
      const readBody = () => new Promise(resolve => {
        let body = '';
        req.on('data', c => { body += c; });
        req.on('end', () => {
          try {
            resolve(JSON.parse(body || '{}'));
          } catch {
            resolve({});
          }
        });
      });

      try {
        // 2. REST API 路由
        if (pathname === '/api/config' && req.method === 'GET') {
          // 不回吐 Token 明文(仅返回是否已绑定), 避免凭据被本机任意页面读取
          const safe = { ...this.config, token: this.config.token ? '******' : '' };
          return sendJson({ ok: true, data: safe, hasToken: !!this.config.token });
        }

        if (pathname === '/api/config' && req.method === 'POST') {
          const newConfig = await readBody();
          // 丢弃脱敏占位符(前端不回显 Token, 但避免任何形式的"******"被真的写成凭据)
          if (typeof newConfig.token === 'string' && /^\*+$/.test(newConfig.token.trim())) {
            delete newConfig.token;
          }
          if (newConfig.token) {
            newConfig.token = this.api.sanitizeToken(newConfig.token);
          }
          Object.assign(this.config, newConfig);
          if (newConfig.token) this.api.setToken(newConfig.token);
          if (newConfig.baseUrl) this.api.setBaseUrl(newConfig.baseUrl);
          if (newConfig.webhookUrl !== undefined) this.notifier.setWebhookUrl(newConfig.webhookUrl);
          // 缓存参数实时生效, 无需重启
          if (newConfig.cacheTtlMinutes !== undefined) this.activities.ttl = Number(newConfig.cacheTtlMinutes) * 60000;
          if (newConfig.liveVotes !== undefined) this.activities.liveVotes = newConfig.liveVotes !== false;
          this.saveConfig();
          return sendJson({ ok: true, data: this.config, message: '配置已更新' });
        }

        // ---------- 自动更新 ----------

        // 本地版本(供前端顶栏展示, 也供更新后轮询确认服务已重启到新版本)
        if (pathname === '/api/version') {
          return sendJson({ ok: true, version: getLocalVersion() });
        }

        // 检查更新: 拉取远端 version.json 与本地版本比对
        if (pathname === '/api/update/check') {
          const force = parsedUrl.searchParams.get('force') === '1';
          const result = await checkForUpdate(this.config, { force });
          return sendJson(result);
        }

        // 上一次更新的执行日志(用于更新后确认结果/排查失败原因)
        if (pathname === '/api/update/log') {
          return sendJson({ ok: true, log: readApplyLog() });
        }

        // 执行更新: 下载 → 校验 → 暂存 → 交给独立脚本替换并重启
        if (pathname === '/api/update/apply' && req.method === 'POST') {
          if (this.updateInProgress) {
            return sendJson({ ok: false, error: '已有更新任务正在进行中，请稍候再试' }, 409);
          }
          this.updateInProgress = true;
          try {
            const check = await checkForUpdate(this.config, { force: true });
            if (!check.ok) {
              return sendJson({ ok: false, error: check.error, current: check.current }, 502);
            }
            if (check.error) {
              return sendJson({ ok: false, error: check.error, current: check.current, latest: check.latest }, 409);
            }
            if (!check.hasUpdate) {
              return sendJson({
                ok: false,
                current: check.current,
                latest: check.latest,
                message: `当前已是最新版本 v${check.current}`
              });
            }

            const staged = await downloadAndStage(this.config, check);
            spawnApplier({ stagingDir: staged.stagingDir, version: staged.version });

            this.broadcastSSE({
              type: 'notice',
              level: 'info',
              message: `更新包校验通过（${staged.files} 个文件），正在重启到 v${staged.version}…`
            });

            // 先把响应发出去, 再退出进程 —— 否则前端会把"连接被重置"误报成更新失败。
            // 前端拿到 ok 后会轮询 /api/version, 以服务端真实版本作为最终结果。
            sendJson({
              ok: true,
              version: staged.version,
              files: staged.files,
              bytes: staged.bytes,
              message: `更新包已就绪，正在重启到 v${staged.version}…`
            });
            this.scheduleShutdownForUpdate();
            return;
          } catch (err) {
            return sendJson({ ok: false, error: err.message || String(err) }, 500);
          } finally {
            // 走到这里若进程还活着(即上面 return 的是失败分支), 必须解锁以便重试
            if (!this.shuttingDownForUpdate) this.updateInProgress = false;
          }
        }

        if (pathname === '/api/time-sync') {
          // 抢票任务运行期间时钟已冻结: 本次只测量, 不写入 clockOffset(否则开火时刻被平移)
          const running = this.hasRunningTasks();
          const syncRes = await this.timeSync.sync(2, null, { apply: !running });
          if (!syncRes.applied) {
            this.broadcastSSE({
              type: 'notice',
              level: 'warn',
              message: `检测到抢票任务运行中：本次仅测量延迟，未改动正在计时的时钟偏移（${syncRes.lockReason || '时钟已冻结'}）。`
            });
          }
          return sendJson({ ok: true, data: syncRes });
        }

        // 纯连通性测试: 不请求活动数据, 仅探测服务器根路径并刷新网络延迟与时钟偏移
        if (pathname === '/api/conn-test') {
          try {
            const running = this.hasRunningTasks();
            const syncRes = await this.timeSync.sync(2, () => this.api.ping(), { apply: !running });
            if (!syncRes.applied) {
              this.broadcastSSE({
                type: 'notice',
                level: 'warn',
                message: `任务运行中：已刷新网络延迟，但未改动正在计时的时钟偏移（${syncRes.lockReason || '时钟已冻结'}）。`
              });
            }
            return sendJson({
              ok: true,
              reachable: !!syncRes.reached,
              synced: !!syncRes.synced,
              applied: !!syncRes.applied,
              locked: !!syncRes.locked,
              rtt: syncRes.rtt,
              clockOffset: syncRes.clockOffset,
              error: syncRes.error || null
            });
          } catch (err) {
            return sendJson({ ok: false, reachable: false, error: err.message });
          }
        }

        if (pathname === '/api/user') {
          const userRes = await this.auth.verifyAndFetchUser();
          return sendJson({ ok: userRes.valid, data: userRes.profile, error: userRes.error });
        }

        // 活动大厅: 优先读本地持久缓存(校园网流量保护), 后台自适应同步
        //
        // 参数 scope 用来区分两种「刷新」的代价, 由用户自己决定:
        //   scope=page1 → 只同步第一页(与校方活动界面的行为一致, 轻量快速)
        //   scope=all   → 全量逐页拉取全校活动(20+ 次列表请求 + 活跃行详情, 较慢)
        //   不传        → 默认: 缓存优先, 过期/未同步完才在后台自适应同步
        // 参数 force=1 仅对默认路径有意义(强制后台重同步)。
        if (pathname === '/api/activities') {
          const force = parsedUrl.searchParams.get('force') === '1';
          const scope = parsedUrl.searchParams.get('scope');
          try {
            if (scope === 'page1') {
              return sendJson(await this.activities.refreshFirstPage());
            }
            if (scope === 'all') {
              // 全量同步耗时较长, 不阻塞这次请求: 立即返回当前缓存(带 syncing=true),
              // 完成时通过 SSE 的 activities-synced 事件通知前端静默刷新。
              // 这样即便校园网慢也不会把 HTTP 请求拖到超时。
              if (!this.activities.syncing) {
                this.activities.sync();
              }
              const view = this.activities.getView();
              view.syncing = true;
              return sendJson(view);
            }
            const view = await this.activities.serve(force);
            return sendJson(view);
          } catch (err) {
            return sendJson({ ok: false, error: err.message }, 500);
          }
        }

        // 单场活动最新详情 (手动刷新余票用, 不走短缓存, 并同步更新缓存行)
        if (pathname.startsWith('/api/activity/')) {
          const id = pathname.replace('/api/activity/', '');
          try {
            const activity = await this.activities.getDetailFresh(id);
            if (activity) {
              this.activities.updateRowFromDetail(id, activity);
              activity.remainingVotes = Number(activity.academicVotes) || 0;
            }
            return sendJson({ ok: true, data: activity });
          } catch (err) {
            return sendJson({ ok: false, error: err.message }, 500);
          }
        }

        if (pathname === '/api/my-tickets') {
          try {
            const myRes = await this.api.queryMyRegistrations();
            const rows = (myRes && myRes.data && myRes.data.rows) || (myRes && myRes.rows) || [];
            // 并发轻量回填各场报名详情（获取真实底层 useState 与 registrationId）
            await Promise.all(rows.map(async r => {
              try {
                const detail = await this.api.queryRegistrationDetail(r.id);
                if (detail) {
                  if (detail.useState !== undefined) r.useState = detail.useState;
                  if (detail.id !== undefined) r.registrationId = detail.id;
                  if (detail.registrationTime !== undefined) r.registrationTime = detail.registrationTime;
                }
              } catch {
                // 单场详情失败不影响主列表
              }
            }));
            return sendJson({ ok: true, rows, raw: myRes });
          } catch (err) {
            return sendJson({ ok: false, error: err.message }, 500);
          }
        }

        // 检票查询（只读）: 用官方"报名详情"接口读取本人报名记录的原始字段。
        // 本接口不做任何写入, 不改变任何报名/出勤记录。
        // 参数: registrationId = querysignup 返回行的 id（报名记录 ID, 非活动 ID）
        //       academicId     = 可选, 活动 ID; 只在需要给出"是否需要现场检票"时查询（多一次只读请求）
        if (pathname === '/api/ticket-status' && req.method === 'POST') {
          const body = await readBody();
          const registrationId = body.registrationId || body.id;
          if (!registrationId) {
            return sendJson({ ok: false, error: '缺少报名记录 ID (registrationId)' }, 400);
          }

          let detail = null;
          let detailError = null;
          try {
            // queryRegistrationDetail() 已解包, 直接返回报名记录本体
            detail = await this.api.queryRegistrationDetail(registrationId);
            if (detail && detail.ChdAcademicRegistration === null) detail = null;
            if (!detail && body.academicId && String(body.academicId) !== String(registrationId)) {
              detail = await this.api.queryRegistrationDetail(body.academicId);
              if (detail && detail.ChdAcademicRegistration === null) detail = null;
            }
            if (!detail) detailError = '未查询到报名详情';
          } catch (err) {
            detailError = err.message;
          }

          // 是否需要现场检票: 由活动详情的 academicInspect 决定(官方前端同款判据: 值为"是")
          let needInspect = null;
          const targetAcademicId = (detail && detail.academicId) || body.academicId;
          if (targetAcademicId) {
            try {
              const actRes = await this.api.getActivityDetail(targetAcademicId);
              const act = (actRes && actRes.data) || null;
              if (act && act.academicInspect !== undefined) {
                needInspect = String(act.academicInspect) === '是';
              }
            } catch {
              // 活动详情拿不到时不影响报名详情的返回
            }
          }

          return sendJson({
            ok: true,
            readOnly: true,
            needInspect,
            detail,
            detailError,
            note: detail
              ? '以上为校方返回的报名记录原始字段（未做任何推测性解释）；本接口只读，不会改变出勤记录。'
              : '未能取得报名详情。'
          });
        }

        if (pathname === '/api/refund' && req.method === 'POST') {
          const { id } = await readBody();
          const refundRes = await this.api.refundRegistration(id);
          return sendJson({ ok: true, data: refundRes });
        }

        // 查询当前正在挂机的任务列表
        if (pathname === '/api/snipe/tasks' && req.method === 'GET') {
          return sendJson({ ok: true, tasks: this.getTaskList() });
        }

        // 启动自动抢票任务（支持单场或多场活动并发挂机）
        if (pathname === '/api/snipe/start' && req.method === 'POST') {
          const { activityId, activityIds } = await readBody();
          const targetIds = activityIds || (activityId ? [activityId] : []);
          if (targetIds.length === 0) {
            return sendJson({ ok: false, error: '缺少目标活动 ID' }, 400);
          }

          let profile = this.auth.getProfile();
          if (!profile) {
            const authRes = await this.auth.verifyAndFetchUser();
            if (!authRes.valid) {
              return sendJson({ ok: false, error: `身份校验失败: ${authRes.error}` }, 401);
            }
            profile = authRes.profile;
          }

          const startedNames = [];
          const rejected = [];
          for (const rawId of targetIds) {
            const sId = String(rawId);
            if (this.snipers.has(sId) && this.snipers.get(sId).engine.isRunning) {
              continue; // 已经在挂机中
            }

            const detailRes = await this.api.getActivityDetail(sId);
            if (!detailRes || detailRes.code !== 200 || !detailRes.data) continue;
            const activity = detailRes.data;

            // 抢票窗口合规闸门: 截止后拒绝入队, 不创建任何引擎(也就不会有任何请求)
            const winErr = grabWindowError(activity, this.config.allowGrabAfterDeadline === true);
            if (winErr) {
              rejected.push({ id: sId, name: activity.academicName, reason: winErr });
              continue;
            }

            const engine = this.createSniper(activity, profile);
            this.snipers.set(sId, { engine, activity, profile, startedAt: Date.now() });

            // 异步启动引擎
            engine.start(activity, profile).catch(err => {
              this.broadcastSSE({
                activityId: activity.id,
                activityName: activity.academicName,
                type: 'error',
                message: err.message
              });
            });

            startedNames.push(activity.academicName);
          }

          // 一场都没能入队且全部因窗口截止被拒 → 明确报错, 而不是回一句"成功锁定 0 场"
          if (startedNames.length === 0 && rejected.length > 0) {
            return sendJson({
              ok: false,
              error: rejected.length === 1
                ? rejected[0].reason
                : `${rejected.length} 场活动均无法挂机：${rejected[0].reason}`,
              rejected
            }, 409);
          }

          const rejectNote = rejected.length > 0
            ? `；另有 ${rejected.length} 场因抢票已截止被拒绝入队`
            : '';

          return sendJson({
            ok: true,
            message: `成功锁定 ${startedNames.length} 场活动，并发挂机倒计时已启动！${rejectNote}`,
            rejected,
            tasks: this.getTaskList()
          });
        }

        // 终止抢票任务（支持终止单场或全部终止）
        if (pathname === '/api/snipe/stop' && req.method === 'POST') {
          const { activityId } = await readBody();
          if (!activityId || activityId === 'all') {
            for (const [, item] of this.snipers.entries()) {
              item.engine.stop();
            }
            this.snipers.clear();
            if (this.sniper) this.sniper.stop();
            return sendJson({ ok: true, message: '已全部终止所有挂机任务', tasks: [] });
          } else {
            const sId = String(activityId);
            if (this.snipers.has(sId)) {
              this.snipers.get(sId).engine.stop();
              this.snipers.delete(sId);
              return sendJson({ ok: true, message: '已终止该活动挂机任务', tasks: this.getTaskList() });
            }
            return sendJson({ ok: false, error: '未找到指定挂机任务' }, 404);
          }
        }

        // 立即强行提交单次抢票 (捡漏/测试)
        if (pathname === '/api/snipe/instant' && req.method === 'POST') {
          const { activityId } = await readBody();
          if (!activityId) {
            return sendJson({ ok: false, error: '缺少目标活动 ID' }, 400);
          }

          // 抢票窗口合规闸门: 校方截止后通道已关闭, 此处必须拦住,
          // 否则"前端置灰"可被直接调 API 绕过, 发出注定失败的无效请求。
          // getDetail 自带 45 秒短缓存, 命中时不产生额外校方请求。
          let act = null;
          try {
            act = await this.activities.getDetail(activityId);
          } catch {
            act = null; // 详情拿不到时放行, 由校方接口自身给出最终判定
          }
          const winErr = grabWindowError(act, this.config.allowGrabAfterDeadline === true);
          if (winErr) {
            return sendJson({ ok: false, error: winErr }, 409);
          }

          let profile = this.auth.getProfile();
          if (!profile) {
            const authRes = await this.auth.verifyAndFetchUser();
            if (!authRes.valid) return sendJson({ ok: false, error: authRes.error }, 401);
            profile = authRes.profile;
          }
          const res = await this.api.submitRegistration({
            academicId: activityId,
            userId: profile.id,
            userName: profile.xm,
            userCollege: profile.szxy,
            userGrade: profile.sznj
          });
          // 强发会改变真实余票, 使该活动详情/余票缓存失效
          this.activities.invalidateDetail(activityId);
          return sendJson({ ok: true, data: res.data, status: res.status });
        }

        // 3. 静态文件响应
        let filePath = path.join(WEB_DIR, pathname === '/' ? 'index.html' : pathname);
        if (fs.existsSync(filePath) && fs.statSync(filePath).isFile()) {
          const ext = path.extname(filePath).toLowerCase();
          const mimeTypes = {
            '.html': 'text/html; charset=utf-8',
            '.js': 'application/javascript; charset=utf-8',
            '.css': 'text/css; charset=utf-8',
            '.json': 'application/json',
            '.png': 'image/png',
            '.jpg': 'image/jpeg',
            '.svg': 'image/svg+xml'
          };
          const contentType = mimeTypes[ext] || 'application/octet-stream';
          res.writeHead(200, { 'Content-Type': contentType });
          return fs.createReadStream(filePath).pipe(res);
        }

        // 回退到 index.html (SPA)
        const indexPath = path.join(WEB_DIR, 'index.html');
        if (fs.existsSync(indexPath)) {
          res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
          return fs.createReadStream(indexPath).pipe(res);
        }

        res.writeHead(404, { 'Content-Type': 'text/plain;charset=utf-8' });
        res.end('404 Not Found');
      } catch (err) {
        console.error('Server error:', err);
        sendJson({ ok: false, error: err.message }, 500);
      }
    });

    // 仅监听回环地址: 本服务是单人自用控制台, 无需被局域网/其它设备访问
    server.listen(this.port, '127.0.0.1', () => {
      console.log(`\n=============================================================`);
      console.log(`🌐 抢票系统 Web 界面已启动: http://localhost:${this.port}`);
      console.log(`💡 提示: 请在浏览器中打开上方网址，即可享受可视化全功能抢票！`);
      console.log(`=============================================================\n`);
    });

    // 端口被占用等启动错误给出友好提示, 而不是裸崩溃
    server.on('error', err => {
      if (err.code === 'EADDRINUSE') {
        console.error(`\n❌ 端口 ${this.port} 已被占用！可能已有另一个抢票助手实例在运行。`);
        console.error(`   请先关闭旧实例，或使用 --port=端口号 指定新端口启动。\n`);
      } else {
        console.error('❌ Web 服务启动失败:', err.message);
      }
      process.exit(1);
    });

    return server;
  }
}
