/**
 * 毫秒级抢票冲刺引擎
 */
export class SniperEngine {
  /**
   * 判定单次提交结果的语义（纯函数, 便于单测）
   *
   * 关键: 不能只看 HTTP 状态码。校方接口在业务失败时同样返回 HTTP 200,
   * 业务码放在响应体的 code 字段（如 HTTP 200 + {"code":500,"msg":"尚未到抢票时间!"}）。
   * 早期实现用 `code == 200 ||` 直接判成功, 会把 `code:500 + 名额已满` 这类
   * 业务失败误报为"抢票成功"并立即跳出重试循环, 从而彻底错失该场抢票。
   *
   * @param {number} code 业务码（缺失时由调用方传入 HTTP 状态码）
   * @param {string} msg  响应文本
   * @returns {'success'|'final'|'retry'}
   *   success = 确认报名成功, 停止一切重试;
   *   final   = 明确的终局失败(票空/已报名/时间冲突等), 记录原因, 不再重试;
   *   retry   = 暂未成功但值得继续重试(未到时间/服务繁忙/未知响应)
   */
  static classifyResult(code, msg = '') {
    const text = String(msg || '');
    const numCode = Number(code);

    // 1. 失败语义优先于状态码: 防止 "code 200 + 名额已满" 被误判成功
    const failureWords = ['不足', '已满', '抢完', '无票', '已报名', '重复', '冲突', '失败', '错误', '异常'];
    const hasFailureWord = failureWords.some(w => text.includes(w));

    // 2. 成功: 业务码 200 且文本不含任何失败语义; 或文本明确含成功语义且业务码非 5xx
    const explicitSuccess = ['报名成功', '抢票成功', '已成功', '操作成功'].some(w => text.includes(w));
    if (numCode === 200 && !hasFailureWord) return 'success';
    if (explicitSuccess && !hasFailureWord && !(numCode >= 500)) return 'success';

    // 3. 终局失败: 票空 / 已报名 / 时间冲突等, 继续重试无意义
    const finalWords = ['票数不足', '已抢完', '名额已满', '无票', '已报名', '重复报名', '时间冲突', '资格'];
    if (finalWords.some(w => text.includes(w))) return 'final';

    // 4. 其余(未到抢票时间/服务繁忙/未知响应)一律继续重试
    return 'retry';
  }

  constructor({ api, timeSync, notifier, config }) {
    this.api = api;
    this.timeSync = timeSync;
    this.notifier = notifier;
    this.config = config;
    this.abortController = null;
    this.isRunning = false;
    this.eventListener = null;
    this.ticketEndMs = null; // 校方抢票截止时刻(ms); null = 未提供, 不做截止限制
  }

  /**
   * 抢票窗口是否已关闭（校方截止时刻已过）
   *
   * 校方业务规则: 抢票仅在 [academicTicketStarttime, academicTicketEndtime) 内合法。
   * 截止后通道关闭, 即使有退票回流余票也无法提交, 继续冲刺只是空锤校方服务器。
   * 未提供截止时间时返回 false（保持向后兼容, 不做限制）。
   */
  isTicketWindowClosed() {
    // 测试开关: 开启「允许对已截止活动挂机」时不再按截止时刻收手。
    // 用途是联调抢票链路(开火→判结果→重试→收尾), 因为绝大多数活动平时都不在放票窗口内。
    // 默认关闭: 正常情况下截止后向校方发请求只会拿到"抢票已截止", 纯属无效流量。
    if (this.config && this.config.allowGrabAfterDeadline) return false;
    return this.ticketEndMs != null && this.remainingMs(this.ticketEndMs) <= 0;
  }

  setEventListener(listener) {
    this.eventListener = listener;
  }

  /**
   * 距目标时刻的剩余毫秒（时钟校准缺失时安全退回本机系统时间）
   * @param {number} targetTimeMs 目标时刻(本机时钟毫秒)
   */
  remainingMs(targetTimeMs) {
    if (this.timeSync && typeof this.timeSync.getRemainingMs === 'function') {
      return this.timeSync.getRemainingMs(targetTimeMs);
    }
    return targetTimeMs - Date.now();
  }

  emit(type, payload = {}) {
    if (this.eventListener) {
      try {
        this.eventListener({ type, timestamp: Date.now(), ...payload });
      } catch {}
    }
  }

  stop() {
    this.isRunning = false;
    if (this.abortController) {
      this.abortController.abort();
    }
    this.emit('stopped', { message: '抢票任务已手动终止' });
  }

  /**
   * 启动抢票任务
   * @param {Object} activity 活动对象，包含 id, academicName, academicTicketStarttime
   * @param {Object} userProfile 学生档案，包含 id, xm, szxy, sznj
   */
  async start(activity, userProfile) {
    this.isRunning = true;
    this.abortController = new AbortController();

    const advanceMs = Number(this.config.advanceMs) || 100;
    const intervalMs = Number(this.config.intervalMs) || 150;
    const maxRetries = Number(this.config.maxRetries) || 30;
    const concurrency = Number(this.config.concurrency) || 2;

    const startTimeStr = activity.academicTicketStarttime || '';
    if (!startTimeStr) {
      throw new Error('该活动没有设置放票时间 (academicTicketStarttime)');
    }

    // 抢票窗口合规校验(第一道闸门): 截止后直接拒绝启动, 不再发出任何请求。
    // 这里先用本机时间快速拦截"明显已过期"的活动; 时钟校准后的判断由重试循环里的
    // isTicketWindowClosed() 兜底, 两道合起来才覆盖"启动时未截止、冲刺中途截止"的场景。
    const endTimeStr = activity.academicTicketEndtime || '';
    const parsedEndMs = endTimeStr ? new Date(String(endTimeStr).replace(/-/g, '/')).getTime() : NaN;
    this.ticketEndMs = Number.isNaN(parsedEndMs) ? null : parsedEndMs;
    if (this.ticketEndMs != null && Date.now() >= this.ticketEndMs) {
      if (this.config && this.config.allowGrabAfterDeadline) {
        console.log('⚠️ 该活动抢票已截止，但已开启「允许对已截止活动挂机（测试）」，继续执行。');
      } else {
        throw new Error(`抢票已截止（校方截止时间 ${endTimeStr}），校方通道已关闭，无法抢票或捡漏`);
      }
    }

    // 解析目标放票时刻
    const targetDate = new Date(startTimeStr.replace(/-/g, '/'));
    const targetMs = targetDate.getTime();
    if (isNaN(targetMs)) {
      throw new Error(`无法解析的放票时间格式: ${startTimeStr}`);
    }

    const fireMs = targetMs - advanceMs;

    // 起飞前强制校准时钟: 倒计时与开火时刻全部依赖 timeSync.clockOffset,
    // 未校准时 offset=0 → 本机时钟若偏差, 请求会在放票窗口外发出而全军覆没。
    // 校准后立即冻结, 避免运行期间(如点「📡 测试连接」)被重新写入而平移开火时刻。
    if (this.timeSync && typeof this.timeSync.lock === 'function') {
      this.timeSync.lock(`活动「${activity.academicName}」抢票任务运行中`);
    }
    if (this.timeSync && typeof this.timeSync.sync === 'function') {
      try {
        // 采样 8 次: Date 头只有秒精度, 单次采样的相位误差有 ±289ms 抖动,
        // 多样本均值实测能把组间标准差压到 ~18ms —— 直接决定开火时刻的准确度。
        // 只在起飞前做一次, 8 个最轻量的列表请求(每次 1 条), 代价可忽略。
        const ts = await this.timeSync.sync(8);
        if (ts && ts.synced) {
          console.log(`🕒 时钟已校准: 服务器-本机偏差 ${ts.clockOffset >= 0 ? '+' : ''}${ts.clockOffset}ms (RTT ${ts.rtt}ms)，倒计时按校准后时间执行。`);
        } else {
          console.log('⚠️ 时钟校准失败，将退回本机系统时间倒计时（建议先点「📡 测试连接」确认网络与时钟偏移）');
        }
      } catch (err) {
        console.log(`⚠️ 时钟校准异常(${err.message})，将退回本机系统时间倒计时`);
      }
    }

    console.log('\n======================================================');
    console.log(`🎯 目标活动: ${activity.academicName} (ID: ${activity.id})`);
    console.log(`👤 报名学生: ${userProfile.xm} (${userProfile.xh || userProfile.id}) | ${userProfile.szxy || ''}`);
    console.log(`⏰ 官方放票时刻: ${startTimeStr}`);
    console.log(`⚡ 提前冲刺量: ${advanceMs}ms (将在 ${new Date(fireMs).toLocaleTimeString()}.${String(fireMs % 1000).padStart(3, '0')} 准时开抢)`);
    console.log(`🔄 并发度: ${concurrency} 并发 / 轮, 重试间隔: ${intervalMs}ms, 最大轮数: ${maxRetries}`);
    console.log('======================================================\n');

    this.emit('start', {
      activity,
      userProfile,
      fireMs,
      targetMs,
      startTimeStr,
      advanceMs,
      concurrency,
      intervalMs,
      maxRetries
    });

    // 1. 倒计时等待阶段
    while (this.isRunning) {
      const remainingMs = this.remainingMs(fireMs);
      this.emit('countdown', { remainingMs, fireMs, targetMs });

      if (remainingMs <= 0) {
        // 时间已到达或已过放票时间，立即开抢
        break;
      }

      if (remainingMs > 5000) {
        const totalSec = Math.floor(remainingMs / 1000);
        const m = Math.floor(totalSec / 60);
        const s = totalSec % 60;
        process.stdout.write(`\r⏳ 距离开抢还有: ${m}分 ${s}秒 (校正时间偏差: ${this.timeSync.clockOffset}ms)...  `);
        const sleepDuration = Math.min(remainingMs - 4500, 1000);
        await new Promise(r => setTimeout(r, sleepDuration));
      } else if (remainingMs > 300) {
        // 进入最后 5 秒高频刷新
        const sec = (remainingMs / 1000).toFixed(1);
        process.stdout.write(`\r🔥 即将开抢! 倒计时: ${sec}s ...   `);
        await new Promise(r => setTimeout(r, 100));
      } else {
        // 最后 300ms 进入高精度自旋等待 (Spin-lock)
        process.stdout.write(`\r🚀 进入毫秒自旋冲刺状态!   \n`);
        while (this.remainingMs(fireMs) > 0) {
          // busy wait
        }
        break;
      }
    }

    if (!this.isRunning) {
      console.log('\n🛑 抢票任务已手动取消。');
      // 提前退出同样要解冻时钟, 否则后续任务与手动「测试连接」将永远无法重新校准
      if (this.timeSync && typeof this.timeSync.unlock === 'function') {
        this.timeSync.unlock();
      }
      this.emit('stopped', { message: '用户取消' });
      return { success: false, message: '用户取消' };
    }

    console.log(`\n💥 [${new Date().toLocaleTimeString()}.${String(Date.now() % 1000).padStart(3, '0')}] 发射抢票冲刺请求！\n`);
    this.emit('firing', { time: Date.now() });

    // 2. 并发冲刺与快速重试阶段
    let attempt = 0;
    let isSuccess = false;
    let finalMessage = '';
    let terminalFailure = false; // 命中终局失败(票空/已报名/冲突) → 停止无意义重试
    let windowClosed = false;    // 冲刺途中撞上抢票截止 → 停止一切后续请求

    while (this.isRunning && attempt < maxRetries && !isSuccess && !terminalFailure) {
      // 抢票窗口合规校验(第二道闸门): 每一轮冲刺前检查截止时刻,
      // 截止瞬间立即收手, 绝不对已关闭的通道继续发请求。
      if (this.isTicketWindowClosed()) {
        windowClosed = true;
        break;
      }
      attempt++;
      const waveTag = `[第 ${attempt}/${maxRetries} 轮]`;
      this.emit('wave', { attempt, maxRetries });

      const requestPromises = Array.from({ length: concurrency }).map(async (_, idx) => {
        try {
          const res = await this.api.submitRegistration({
            academicId: activity.id,
            userId: userProfile.id,
            userName: userProfile.xm,
            userCollege: userProfile.szxy,
            userGrade: userProfile.sznj,
            registrationTime: this.api.formatClientTime(new Date())
          });
          return { ok: true, status: res.status, data: res.data, workerId: idx + 1 };
        } catch (err) {
          return { ok: false, error: err.message, workerId: idx + 1 };
        }
      });

      const results = await Promise.all(requestPromises);

      for (const res of results) {
        const timeNow = new Date().toLocaleTimeString() + '.' + String(Date.now() % 1000).padStart(3, '0');
        if (!res.ok) {
          console.log(`${waveTag} (${timeNow}) ⚠️ 网络异常: ${res.error}`);
          continue;
        }

        const body = res.data || {};
        const msg = body.msg || (body.data && body.data.msg) || (typeof body === 'string' ? body : JSON.stringify(body));
        // 业务码优先: 缺失或非数字时退回 HTTP 状态码
        const code = (body && body.code !== undefined && body.code !== null && !isNaN(Number(body.code)))
          ? Number(body.code)
          : res.status;

        console.log(`${waveTag} (${timeNow}) [线程${res.workerId}] 响应结果: [code: ${code}] ${msg}`);
        this.emit('log', {
          attempt,
          maxRetries,
          workerId: res.workerId,
          code,
          msg,
          timeNow
        });

        const verdict = SniperEngine.classifyResult(code, msg);

        // 判定成功: 必须业务码为 200 且响应文本不含失败语义
        if (verdict === 'success') {
          isSuccess = true;
          finalMessage = msg || '报名成功';
          break;
        }

        // 判定最终失败(票空/重复/冲突等, 重试无意义): 记录原因, 停止后续轮次, 且绝不误报成功
        if (verdict === 'final') {
          terminalFailure = true;
          if (!finalMessage) finalMessage = msg || `业务失败 (code ${code})`;
          console.log(`\n❌ ${msg || `业务失败 (code ${code})`}`);
        }

        // verdict === 'retry'(未到时间等) → 继续下一轮重试
      }

      if (isSuccess) break;

      if (terminalFailure) {
        console.log(`\n⛔ 已判定为终局失败(票空/已报名/时间冲突等)，停止继续冲刺以免无谓请求。`);
        break;
      }

      // 如果尚未成功，且仍在重试额度内，稍微等待后立即发起下一轮冲刺
      if (attempt < maxRetries && this.isRunning) {
        await new Promise(r => setTimeout(r, intervalMs));
      }
    }

    this.isRunning = false;

    // 任务结束: 解冻时钟, 允许后续任务/手动测试重新校准
    if (this.timeSync && typeof this.timeSync.unlock === 'function') {
      this.timeSync.unlock();
    }

    console.log('\n======================================================');
    if (isSuccess) {
      console.log('🎉🎉🎉 恭喜！抢票成功！🎉🎉🎉');
      console.log(`📌 活动: ${activity.academicName}`);
      console.log(`📌 提示: ${finalMessage}`);
      console.log('======================================================\n');
      this.emit('finish', { success: true, message: finalMessage });
      try {
        await this.notifier.send(
          '【长安大学抢票成功】',
          `恭喜！成功抢到学术活动门票！\n\n- **活动名称**: ${activity.academicName}\n- **学生**: ${userProfile.xm}\n- **放票时间**: ${activity.academicTicketStarttime}\n- **结果**: ${finalMessage}`
        );
      } catch (err) {
        // 通知失败绝不能影响抢票结果本身
        console.error('⚠️ 成功通知推送失败(不影响已完成的抢票):', err.message);
      }
      return { success: true, message: finalMessage, windowClosed: false };
    } else {
      if (windowClosed && !finalMessage) {
        finalMessage = `抢票窗口已于 ${activity.academicTicketEndtime || ''} 截止，已自动停止冲刺`;
      }
      console.log('❌ 抢票结束，未能成功获取门票。');
      console.log(`📌 最终状态: ${finalMessage || '已达最大重试次数'}`);
      if (windowClosed) {
        console.log('🛑 合规收尾: 校方抢票通道已关闭，本次冲刺已主动停止，不再产生无效请求。');
      }
      console.log('======================================================\n');
      this.emit('finish', { success: false, message: finalMessage || '已达最大重试次数', windowClosed });
      return { success: false, message: finalMessage || '已达最大重试次数', windowClosed };
    }
  }
}
