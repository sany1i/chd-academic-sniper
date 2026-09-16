/**
 * 网络时间对齐模块
 * 计算本机系统时间与校方服务器时钟的偏差 (clockOffset = serverTime - localTime)
 */
export class TimeSynchronizer {
  constructor(api) {
    this.api = api;
    this.clockOffset = 0; // 毫秒偏移量
    this.synced = false;
    this.rtt = 0;
    this.locked = false;  // 冻结标记: 抢票任务运行期间禁止任何写入
    this.lockReason = '';
  }

  /**
   * 冻结时钟偏移(不锁定采样, 只禁止写入)。
   * 抢票引擎在起飞前完成校准后立即冻结, 直到任务结束才解冻:
   * 倒计时与开火时刻全程读取 clockOffset, 运行中任何写入都会平移开火时刻。
   */
  lock(reason = '抢票任务运行中') {
    this.locked = true;
    this.lockReason = reason;
    return this.clockOffset;
  }

  unlock() {
    this.locked = false;
    this.lockReason = '';
  }

  /**
   * 与服务器多次采样进行对时
   * @param {number} samples 采样次数
   * @param {Function|null} probeFn 自定义探测函数(如 api.ping 连通性探测);
   *        不传则使用默认的活动列表最小请求 (getServerDate)
   * @param {Object} options { apply: boolean } apply=false 时只测量不写入 clockOffset。
   *        冻结(lock)期间同样只测量不写入 —— 用于"抢票倒计时进行中"的连通性探测:
   *        倒计时全程读取 clockOffset, 若此时被重新写入, 开火时刻会被平移;
   *        探测失败时更会被归零而彻底失去校准。
   */
  async sync(samples = 3, probeFn = null, options = {}) {
    const apply = options.apply !== false && !this.locked;
    const probe = probeFn || (() => this.api.getServerDate());
    this.lastError = '';
    const results = [];
    let probedOk = false; // 只要收到任意 HTTP 响应即为"可达"
    for (let i = 0; i < samples; i++) {
      try {
        const localBefore = Date.now();
        const { serverTime, rtt } = await probe();
        const localAfter = Date.now();
        probedOk = true;

        if (serverTime) {
          const estimatedServer = serverTime;
          const localCenter = Math.round((localBefore + localAfter) / 2);
          const offset = estimatedServer - localCenter;
          results.push({ offset, rtt });
        }
      } catch (err) {
        this.lastError = err.message;
      }
      if (i < samples - 1) {
        await new Promise(r => setTimeout(r, 100));
      }
    }

    if (results.length > 0) {
      // 选取 RTT 最小的一次采样的 offset，作为最精确值
      results.sort((a, b) => a.rtt - b.rtt);
      if (apply) {
        this.clockOffset = results[0].offset;
        this.rtt = results[0].rtt;
        this.synced = true;
      }
      return {
        synced: true,
        applied: apply,
        locked: this.locked,
        lockReason: this.lockReason || undefined,
        reached: probedOk,
        clockOffset: apply ? this.clockOffset : results[0].offset,
        rtt: results[0].rtt,
        error: this.lastError || undefined
      };
    }

    // 本次一个采样都没成功: 仅在允许写入时才重置偏移
    if (apply) {
      this.clockOffset = 0;
      this.synced = false;
    }

    return {
      synced: false,
      applied: apply,
      locked: this.locked,
      lockReason: this.lockReason || undefined,
      reached: probedOk,
      clockOffset: this.clockOffset,
      rtt: this.rtt,
      error: this.lastError || undefined
    };
  }

  /**
   * 获取当前校准后的服务器时间毫秒值
   */
  getNow() {
    return Date.now() + this.clockOffset;
  }

  /**
   * 计算距离目标时间（毫秒）还剩多少毫秒
   */
  getRemainingMs(targetTimeMs) {
    return targetTimeMs - this.getNow();
  }
}
