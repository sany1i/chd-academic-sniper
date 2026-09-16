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
  async sync(samples = 8, probeFn = null, options = {}) {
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
      // 取「所有样本 offset 的均值」, 而不是「RTT 最小那一次的单样本」。
      //
      // 为什么改: 既然 Date 头被截断到整秒(见 ChdApi.DATE_TRUNCATION_COMPENSATION_MS),
      // 每次采样的 offset 都带一个 [0,1000) 的相位误差, 它是**独立同分布**的、
      // 与 RTT 大小无关 —— 所以"挑 RTT 最小的那一次"并不能把它挑掉。
      // 实测(4 组独立分组, 每组 8 次)组间标准差:
      //     最小 RTT 单样本 259ms   →   多样本均值 18ms
      // 均值把相位误差平均掉了, 精度提升一个数量级; 对毫秒级抢票这是决定性的。
      //
      // 注: 实测过"先剔除 RTT 离群值再平均", 反而更差(σ=41ms) ——
      // 离群样本的相位误差并不比别的样本大, 剔除只会白丢样本数。
      const offsets = results.map(r => r.offset);
      const avgOffset = Math.round(offsets.reduce((a, b) => a + b, 0) / offsets.length);
      const minRtt = Math.min(...results.map(r => r.rtt));

      if (apply) {
        this.clockOffset = avgOffset;
        this.rtt = minRtt;
        this.synced = true;
      }
      return {
        synced: true,
        applied: apply,
        locked: this.locked,
        lockReason: this.lockReason || undefined,
        reached: probedOk,
        clockOffset: apply ? this.clockOffset : avgOffset,
        rtt: minRtt,
        samples: offsets.length,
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
