/**
 * 回归测试: 抢票结果语义判定 + 时钟校准写入控制
 *
 * 覆盖两个曾经存在真实缺陷的点:
 *   1) 成功判定: 早期实现 `code == 200 ||` 会把「HTTP 200 + code:500 + 名额已满」
 *      误报成"抢票成功"并立即跳出重试循环 → 该场抢票必然失败却显示成功。
 *   2) 时钟校准: 抢票倒计时运行期间若被重新写入 clockOffset, 开火时刻会被平移;
 *      探测失败时更会被归零, 从而失去校准。
 *
 * 用法: node test/engine_regression.js
 */
import { SniperEngine } from '../src/sniper.js';
import { TimeSynchronizer } from '../src/timeSync.js';
import { ChdApi } from '../src/api.js';

let pass = 0;
let fail = 0;

function check(name, cond, detail = '') {
  if (cond) {
    pass++;
    console.log(`   ✅ ${name}`);
  } else {
    fail++;
    console.log(`   ❌ ${name}${detail ? '  → ' + detail : ''}`);
  }
}

// ---------- 1. 结果语义判定（纯函数） ----------

function testClassify() {
  console.log('\n【1】结果判定 classifyResult()\n');

  const cases = [
    // [说明, code, msg, 期望]
    ['真实成功: 200 + 报名成功', 200, '报名成功', 'success'],
    ['真实成功: 200 + 操作成功', 200, '操作成功', 'success'],
    ['真实成功: 200 + 无文本', 200, '', 'success'],
    ['★回归: 200 + 名额已满 不得判成功', 200, '名额已满！', 'final'],
    ['★回归: 200 + 票数不足 不得判成功', 200, '票数不足', 'final'],
    ['★回归: 200 + 已报名 不得判成功', 200, '您已报名该活动', 'final'],
    ['★回归: HTTP 200 + code:500 + 名额已满', 500, '名额已满', 'final'],
    ['未到时间 → 继续重试', 500, '尚未到抢票时间!', 'retry'],
    ['服务器繁忙 → 继续重试', 500, '系统繁忙，请稍后再试', 'retry'],
    ['未知响应 → 继续重试(不误报成功)', 500, '{"foo":"bar"}', 'retry'],
    ['500 + 报名成功 文本 → 不判成功', 500, '报名成功', 'retry'],
    ['票空: 已抢完', 500, '已抢完', 'final'],
    ['票空: 无票', 500, '无票', 'final'],
    ['时间冲突', 500, '与已报名活动时间冲突', 'final']
  ];

  for (const [name, code, msg, want] of cases) {
    const got = SniperEngine.classifyResult(code, msg);
    check(`${name} → ${want}`, got === want, `实际 ${got}`);
  }
}

// ---------- 2. 引擎行为（桩化 API, 无子进程、无真实网络） ----------

function targetsIn(startTimeMs, status, body) {
  const calls = { n: 0 };
  const api = {
    formatClientTime: () => '2026-9-14 19:00:00',
    submitRegistration: async () => {
      calls.n++;
      return { status, data: body };
    }
  };
  return { api, calls };
}

async function runEngine(label, { status, body, startTimeMs, config }) {
  const { api, calls } = targetsIn(startTimeMs, status, body);
  const engine = new SniperEngine({
    api,
    timeSync: null, // 本次不需要时钟校准(避免真实网络请求)
    notifier: { send: async () => {} },
    config: { advanceMs: 100, intervalMs: 50, maxRetries: 8, concurrency: 2, ...config }
  });

  const quiet = { log: console.log };
  console.log = () => {}; // 静音引擎日志, 只保留本测试输出
  let result;
  try {
    result = await engine.start(
      { id: '9999', academicName: label, academicTicketStarttime: new Date(startTimeMs).toLocaleString('zh-CN') },
      { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' }
    );
  } finally {
    console.log = quiet.log;
  }
  return { result, calls };
}

async function testEngine() {
  console.log('\n【2】引擎端到端行为（桩化 API，无子进程、无真实网络）\n');

  // 2.1 放票时间已到 + 200/名额已满 → 必须判失败, 且只发一轮(不再无意义重试)
  {
    const start = Date.now() - 5000;
    const { result, calls } = await runEngine('误报成功回归用例', {
      status: 200,
      body: { code: 500, msg: '名额已满' },
      startTimeMs: start
    });
    check('★回归: 200 + code:500 + 名额已满 → success=false', result.success === false, JSON.stringify(result));
    check('★回归: 判定为终局失败后停止重试(runs=concurrency=2)', calls.n === 2, `实际请求数 ${calls.n}`);
  }

  // 2.2 放票时间已到 + 200/报名成功 → 成功
  {
    const start = Date.now() - 5000;
    const { result, calls } = await runEngine('正常成功用例', {
      status: 200,
      body: { code: 200, msg: '报名成功' },
      startTimeMs: start
    });
    check('200 + code:200 + 报名成功 → success=true', result.success === true, JSON.stringify(result));
    check('成功后立即停止(请求数=并发度)', calls.n === 2, `实际请求数 ${calls.n}`);
    check('结果消息正确', result.message === '报名成功', result.message);
  }

  // 2.3 未到时间 → 重试多轮后才成功
  {
    const start = Date.now() - 5000;
    let wave = 0;
    const api = {
      formatClientTime: () => '2026-9-14 19:00:00',
      submitRegistration: async () => {
        wave++;
        return wave <= 2
          ? { status: 200, data: { code: 500, msg: '尚未到抢票时间!' } }
          : { status: 200, data: { code: 200, msg: '报名成功' } };
      }
    };
    const engine = new SniperEngine({
      api,
      timeSync: null,
      notifier: { send: async () => {} },
      config: { advanceMs: 100, intervalMs: 20, maxRetries: 8, concurrency: 1 }
    });
    const quiet = console.log;
    console.log = () => {};
    let result;
    try {
      result = await engine.start(
        { id: '9999', academicName: '重试用例', academicTicketStarttime: new Date(start).toLocaleString('zh-CN') },
        { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' }
      );
    } finally {
      console.log = quiet;
    }
    check('未到时间 → 持续重试直至成功', result.success === true, JSON.stringify(result));
    check('重试轮次符合预期(未到时间2轮+成功1轮=3次请求)', wave === 3, `实际 ${wave}`);
  }
}

// ---------- 3. 时钟校准写入控制 ----------

async function testTimeSync() {
  console.log('\n【3】时钟校准写入控制（apply 开关）\n');

  const fakeApi = {
    getServerDate: async () => ({ serverTime: Date.now() + 1500, rtt: 20 })
  };
  const ts = new TimeSynchronizer(fakeApi);

  const first = await ts.sync(2);
  check('常规同步会写入偏移', first.synced === true && first.applied === true, JSON.stringify(first));
  const applied = ts.clockOffset;
  check('偏移被真正写入(≈+1500ms)', Math.abs(applied - 1500) < 400, `实际 ${applied}`);

  // 模拟"任务运行中"的探测: 只测量不写入
  const probeOnly = await ts.sync(2, null, { apply: false });
  check('apply:false → applied=false', probeOnly.applied === false, JSON.stringify(probeOnly));
  check('★回归: apply:false 不改动 clockOffset', ts.clockOffset === applied, `写入前 ${applied} → 现在 ${ts.clockOffset}`);
  check('apply:false 仍返回测量值', Math.abs(probeOnly.clockOffset - 1500) < 400, `实际 ${probeOnly.clockOffset}`);

  // 探测全部失败时, apply:false 不得把偏移归零
  const deadApi = { getServerDate: async () => { throw new Error('模拟网络不可达'); } };
  const ts2 = new TimeSynchronizer(deadApi);
  ts2.clockOffset = 777;
  ts2.synced = true;
  const failed = await ts2.sync(2, null, { apply: false });
  check('★回归: 探测失败 + apply:false → 偏移不被归零', ts2.clockOffset === 777 && failed.synced === false, `实际 offset=${ts2.clockOffset}`);
  const failed2 = await ts2.sync(1, null, { apply: true });
  check('对照: 探测失败 + apply:true → 按旧行为归零', failed2.synced === false && ts2.clockOffset === 0, `实际 offset=${ts2.clockOffset}`);

  // 冻结(lock): 抢票任务运行期间即使调用方忘了传 apply:false 也不会被写入
  const ts3 = new TimeSynchronizer(fakeApi);
  await ts3.sync(1);
  const baseline = ts3.clockOffset;
  ts3.lock('测试任务运行中');
  const lockedRes = await ts3.sync(2); // 注意: 未传 apply:false
  check('★回归: 冻结期间 sync() 即使未传 apply:false 也不写入', ts3.clockOffset === baseline && lockedRes.applied === false, `实际 offset=${ts3.clockOffset}, applied=${lockedRes.applied}`);
  check('冻结期间返回 locked 与原因', lockedRes.locked === true && /测试任务运行中/.test(lockedRes.lockReason || ''), JSON.stringify(lockedRes));
  ts3.unlock();
  const unlockedRes = await ts3.sync(1);
  check('解冻后恢复可写入', unlockedRes.applied === true && ts3.clockOffset !== baseline + 12345, `applied=${unlockedRes.applied}`);
}

async function testLockLifecycle() {
  console.log('\n【4】时钟冻结生命周期（任务启动冻结 → 结束时解冻）\n');

  const st = {
    locked: false,
    lock(r) { this.locked = true; this.reason = r; },
    unlock() { this.locked = false; },
    getRemainingMs: t => t - Date.now()
  };

  const api = { formatClientTime: () => 'x', submitRegistration: async () => ({ status: 200, data: { code: 500, msg: '尚未到抢票时间!' } }) };
  const engine = new SniperEngine({ api, timeSync: st, notifier: { send: async () => {} }, config: { advanceMs: 100, intervalMs: 50 } });

  const startAt = Date.now() + 60000; // 1 分钟后, 足以让我们在倒计时途中手动终止
  const quiet = console.log;
  console.log = () => {};
  let promise;
  try {
    promise = engine.start(
      { id: '9999', academicName: '冻结生命周期用例', academicTicketStarttime: new Date(startAt).toLocaleString('zh-CN') },
      { id: '1', xm: '测试同学', szxy: 'x', sznj: '2023' }
    );
    await new Promise(r => setTimeout(r, 250));
    check('任务启动后进入冻结状态', st.locked === true, `locked=${st.locked}`);

    engine.stop(); // 模拟界面点「移出挂机 / 终止全部」
    const res = await promise;
    check('★回归: 手动终止后必须解冻时钟', st.locked === false, `locked=${st.locked}`);
    check('手动终止返回"用户取消"', res.success === false && res.message === '用户取消', JSON.stringify(res));
  } finally {
    console.log = quiet;
  }
}

// ---------- 5. 抢票窗口合规（截止闸门） ----------

async function testGrabWindow() {
  console.log('\n【5】抢票窗口合规（截止后不再产生任何请求）\n');

  const fmt = d => `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()} ${d.getHours()}:${d.getMinutes()}:${d.getSeconds()}`;
  const quiet = console.log;

  // 5.1 启动时窗口已截止 → 直接拒绝启动, 一个请求都不许发
  {
    let wave = 0;
    const api = {
      formatClientTime: () => '2026-9-16 19:00:00',
      submitRegistration: async () => { wave++; return { status: 200, data: { code: 200, msg: '报名成功' } }; }
    };
    const engine = new SniperEngine({
      api, timeSync: null, notifier: { send: async () => {} },
      config: { advanceMs: 100, intervalMs: 10, maxRetries: 5, concurrency: 1 }
    });
    console.log = () => {};
    let err = null;
    try {
      await engine.start(
        {
          id: '8801',
          academicName: '已截止用例',
          academicTicketStarttime: fmt(new Date(Date.now() - 7200_000)),
          academicTicketEndtime: fmt(new Date(Date.now() - 3600_000))
        },
        { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' }
      );
    } catch (e) { err = e; } finally { console.log = quiet; }
    check('★回归: 窗口已截止 → 启动被拒绝', err !== null && /抢票已截止/.test(err.message), err ? err.message : '未抛错');
    check('★回归: 被拒绝时零请求发出', wave === 0, `实际发出 ${wave} 个请求`);
  }

  // 5.2 冲刺途中撞上截止 → 立刻收手, 不再耗尽 maxRetries
  {
    let wave = 0;
    const api = {
      formatClientTime: () => '2026-9-16 19:00:00',
      submitRegistration: async () => { wave++; return { status: 200, data: { code: 500, msg: '尚未到抢票时间!' } }; }
    };
    const engine = new SniperEngine({
      api, timeSync: null, notifier: { send: async () => {} },
      config: { advanceMs: 100, intervalMs: 60, maxRetries: 60, concurrency: 1 }
    });
    console.log = () => {};
    let result;
    try {
      result = await engine.start(
        {
          id: '8802',
          academicName: '冲刺中截止用例',
          academicTicketStarttime: fmt(new Date(Date.now() - 5000)),
          academicTicketEndtime: fmt(new Date(Date.now() + 700))
        },
        { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' }
      );
    } finally { console.log = quiet; }
    check('★回归: 途中截止 → 返回 windowClosed', result.windowClosed === true, JSON.stringify(result));
    check('★回归: 途中截止 → 提前收手(远少于 maxRetries=60)', wave > 0 && wave < 30, `实际 ${wave} 次请求`);
    check('途中截止的最终消息说明截止原因', /截止/.test(result.message || ''), result.message);
  }

  // 5.3 校方未提供截止时间 → 不做限制（向后兼容, 绝不能误伤正常抢票）
  {
    let wave = 0;
    const api = {
      formatClientTime: () => '2026-9-16 19:00:00',
      submitRegistration: async () => {
        wave++;
        return wave <= 2
          ? { status: 200, data: { code: 500, msg: '尚未到抢票时间!' } }
          : { status: 200, data: { code: 200, msg: '报名成功' } };
      }
    };
    const engine = new SniperEngine({
      api, timeSync: null, notifier: { send: async () => {} },
      config: { advanceMs: 100, intervalMs: 20, maxRetries: 8, concurrency: 1 }
    });
    console.log = () => {};
    let result;
    try {
      result = await engine.start(
        { id: '8803', academicName: '无截止时间用例', academicTicketStarttime: fmt(new Date(Date.now() - 5000)) },
        { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' }
      );
    } finally { console.log = quiet; }
    check('★回归: 缺 academicTicketEndtime → 不限制, 仍能抢到', result.success === true, JSON.stringify(result));
    check('缺截止时间时按重试节奏正常冲刺(3 次)', wave === 3, `实际 ${wave}`);
  }
}

// ---------- 6. 时钟偏移估计量（多样本均值 vs 最小 RTT 单样本） ----------

async function testOffsetEstimator() {
  console.log('\n【6】时钟偏移估计量（截断补偿 + 多样本均值）\n');

  // 构造: 4 次采样里 RTT 最小的那次 offset 明显偏离(模拟 Date 头秒截断的相位误差),
  // 其余三次一致。若仍按"取最小 RTT 的单样本", 结果会等于那个偏离值 0;
  // 正确实现应返回四者均值 (-1000*3 + 0)/4 = -750。
  const desired = [-1000, -1000, -1000, 0];
  const rtts = [50, 60, 70, 10];
  let idx = 0;
  const ts = new TimeSynchronizer({
    getServerDate: async () => {
      const d = desired[idx], r = rtts[idx];
      idx++;
      return { serverTime: Date.now() + d, rtt: r };
    }
  });

  const res = await ts.sync(4);
  check('★新增: 偏移取多样本均值(≈ -750)', Math.abs(res.clockOffset - (-750)) < 60, `实际 ${res.clockOffset}`);
  check('★新增: 不再等于"最小 RTT 单样本"(0)', Math.abs(res.clockOffset - 0) > 300, `实际 ${res.clockOffset}`);
  check('rtt 仍报告最小值(网络质量指标)', res.rtt === 10, `实际 ${res.rtt}`);
  check('返回样本数, 便于排查', res.samples === 4, `实际 ${res.samples}`);

  // 单样本时退化为该样本本身(不应崩)
  let j = 0;
  const ts1 = new TimeSynchronizer({
    getServerDate: async () => ({ serverTime: Date.now() - 1234 + (j++ === 0 ? 0 : 0), rtt: 40 })
  });
  const r1 = await ts1.sync(1);
  check('单样本时结果即该样本(≈ -1234)', Math.abs(r1.clockOffset - (-1234)) < 60, `实际 ${r1.clockOffset}`);
}

// ---------- 7. HTTP Date 头秒截断补偿 ----------

async function testDateTruncationCompensation() {
  console.log('\n【7】HTTP Date 头「秒截断」补偿\n');

  check('补偿常量已定义且为 500ms', ChdApi.DATE_TRUNCATION_COMPENSATION_MS === 500,
    `实际 ${ChdApi.DATE_TRUNCATION_COMPENSATION_MS}`);

  // 桩化 fetch: 固定 Date 头, 观察反推出的 serverTime 是否包含补偿
  const origFetch = global.fetch;
  const fixedMs = Date.UTC(2026, 8, 16, 14, 0, 0);   // 整秒, 无小数
  const fixedDate = new Date(fixedMs).toUTCString();
  global.fetch = async () => ({
    status: 200,
    headers: { get: h => (String(h).toLowerCase() === 'date' ? fixedDate : null) },
    text: async () => '{"code":200}'
  });
  try {
    const api = new ChdApi({ token: 'x', baseUrl: 'https://example.com' });
    const { serverTime, rtt } = await api.getServerDate();
    const extra = serverTime - fixedMs;
    // extra = rtt/2 + 500; 本地 RTT 通常几毫秒, 但不设上限过严, 只要明确 >= 500 即证明补偿生效
    check('★新增: serverTime 已加 500ms 截断补偿', extra >= 500, `实际 +${extra}ms (rtt=${rtt}ms)`);
    check('补偿量合理(rtt/2 + 500 以内)', extra < 500 + Math.ceil(rtt / 2) + 60, `实际 +${extra}ms`);
  } finally {
    global.fetch = origFetch;
  }
}

// ---------- 8. 测试开关: 允许对已截止活动挂机 ----------

async function testAllowGrabAfterDeadline() {
  console.log('\n【8】测试开关「允许对已截止活动挂机」\n');

  const quiet = console.log;
  const fmtLocal = d => `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()} ${d.getHours()}:${d.getMinutes()}:${d.getSeconds()}`;
  const endedActivity = () => ({
    id: '8804',
    academicName: '已截止但开启测试开关',
    academicTicketStarttime: fmtLocal(new Date(Date.now() - 7200_000)),
    academicTicketEndtime: fmtLocal(new Date(Date.now() - 3600_000))
  });

  async function boot(config, label) {
    let wave = 0;
    const api = {
      formatClientTime: () => '2026-9-16 19:00:00',
      submitRegistration: async () => { wave++; return { status: 200, data: { code: 200, msg: '报名成功' } }; }
    };
    const engine = new SniperEngine({
      api, timeSync: null, notifier: { send: async () => {} },
      config: { advanceMs: 100, intervalMs: 10, maxRetries: 5, concurrency: 1, ...config }
    });
    const q = console.log;
    console.log = () => {};
    let err = null, result = null;
    try {
      result = await engine.start(endedActivity(), { id: '1', xm: '测试同学', szxy: '信息工程学院', sznj: '2023' });
    } catch (e) { err = e; } finally { console.log = q; }
    return { err, result, wave, label };
  }

  // 默认关闭: 必须拒绝启动且零请求(合规闸门不能因为加了开关就失效)
  {
    const { err, wave } = await boot({}, '默认');
    check('★回归: 默认关闭时, 已截止活动仍被拒绝启动', err !== null && /抢票已截止/.test(err.message),
      err ? err.message : '未抛错');
    check('★回归: 默认关闭时零请求发出', wave === 0, `实际 ${wave}`);
  }

  // 开启开关: 放行并真的发出请求
  {
    const { err, result, wave } = await boot({ allowGrabAfterDeadline: true }, '测试模式');
    check('★新增: 开启测试开关后不再拒绝启动', err === null, err ? err.message : '');
    check('★新增: 测试模式下确实发出了冲刺请求', wave > 0, `实际 ${wave}`);
    check('★新增: 测试模式下能正常判定成功', result && result.success === true, JSON.stringify(result));
    check('★新增: 测试模式下不会误报"窗口关闭"', result && result.windowClosed === false, JSON.stringify(result));
  }
}

// ---------- 9. 活动卡片按钮的分支顺序（结构性回归） ----------

async function testCardActionOrdering() {
  console.log('\n【9】活动卡片按钮的分支顺序（"开关开了却无效"缺陷的回归）\n');

  // 这个缺陷的表现是"参数设置里开了「允许对已截止活动挂机」，但活动还是加不进去"。
  // 根因: 历史活动**同时**满足 isActFinished 与 isGrabEnded, 而测试模式的放行
  //       原先只写在 isGrabEnded 分支里, 被排在更前面的 isActFinished 抢先拦截并置灰。
  // 这类"分支顺序"缺陷用肉眼看代码很难发现, 因此在源码层面把顺序钉死。
  const fs = await import('node:fs');
  const path = await import('node:path');
  const htmlPath = path.resolve(process.cwd(), 'web/index.html');
  const html = fs.readFileSync(htmlPath, 'utf-8');

  const startIdx = html.indexOf("let actionBtn = '';");
  check('能定位到卡片按钮判定链', startIdx >= 0);
  if (startIdx < 0) return;
  const chainEnd = html.indexOf('} else if (!isNaN(tGrabStart) && now < tGrabStart) {', startIdx);
  check('判定链边界可识别', chainEnd > startIdx);
  if (chainEnd <= startIdx) return;
  const chain = html.slice(startIdx, chainEnd);

  // 注意: 读文件时读不到 emoji(会被过滤), 所以只比对 ASCII/中文部分
  const testBranch = chain.indexOf('allowGrabAfterDeadline && (isActFinished || isGrabEnded || isActOngoing)');
  const finishedBranch = chain.indexOf('} else if (isActFinished) {');
  const grabEndedBranch = chain.indexOf('} else if (isGrabEnded) {');

  check('测试模式分支存在', testBranch >= 0, `位置 ${testBranch}`);
  check('已结束分支存在', finishedBranch >= 0, `位置 ${finishedBranch}`);
  check('抢票截止分支存在', grabEndedBranch >= 0, `位置 ${grabEndedBranch}`);
  check('★回归: 测试模式必须排在「已结束」之前', testBranch >= 0 && finishedBranch > testBranch,
    `测试模式@${testBranch} vs 已结束@${finishedBranch}`);
  check('★回归: 测试模式必须排在「抢票截止」之前', testBranch >= 0 && grabEndedBranch > testBranch,
    `测试模式@${testBranch} vs 抢票截止@${grabEndedBranch}`);
  check('★回归: 队列中的活动优先显示"移出挂机"', chain.indexOf('if (isQueued) {') < testBranch);

  // 设置页的这个开关必须真的提交给后端, 否则开了也只是界面自娱自乐
  check('★回归: 参数设置里存在该开关的表单项', html.includes('id="cfg-allowGrabAfterDeadline"'));
  check('★回归: saveSettings 会把该开关提交给 /api/config',
    /allowGrabAfterDeadline:\s*document\.getElementById\('cfg-allowGrabAfterDeadline'\)\.checked/.test(html));
  check('★回归: 保存设置后会重渲染活动卡片(否则按钮不会刷新)',
    /await loadConfig\(\);\s*\n\s*\/\/[^\n]*\n\s*\/\/[^\n]*\n\s*if \(allActivities\.length > 0\) renderActivityListView\(\);/.test(html)
    || html.includes('if (allActivities.length > 0) renderActivityListView();'));
}

async function main() {
  console.log('========================================================');
  console.log(' 回归测试: 抢票结果语义 + 时钟校准');
  console.log('========================================================');

  testClassify();
  await testEngine();
  await testTimeSync();
  await testLockLifecycle();
  await testGrabWindow();
  await testOffsetEstimator();
  await testDateTruncationCompensation();
  await testAllowGrabAfterDeadline();
  await testCardActionOrdering();

  console.log('\n========================================================');
  console.log(` 结果: ${pass} 通过, ${fail} 失败`);
  console.log('========================================================\n');
  process.exit(fail === 0 ? 0 : 1);
}

main().catch(err => {
  console.error('\n💥 测试自身异常:', err);
  process.exit(1);
});