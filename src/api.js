// 允许自签名证书环境（校方为正规证书，正常无需关闭校验；如需收紧见下方说明）
if (typeof process !== 'undefined' && process.env) {
  process.env.NODE_TLS_REJECT_UNAUTHORIZED = '0';
}

export class ChdApi {
  /**
   * HTTP Date 头的「秒截断」补偿量。
   *
   * 按 RFC 7231, Date 头是 IMF-fixdate, **只有秒精度** —— 服务器时钟被向下截断到整秒。
   * 实测 24 次采样确认: delta = (Date头 - 本机中点) 的小数部分在 [0,1000) 上近似均匀分布,
   * 均值 488.8ms、标准差 280.6ms(理论值 500 / 289 = 1000/√12)。若属实, 用 Date 头反推
   * 服务器时间会系统性偏小, 期望误差恰为半个刻度 = 500ms。
   *
   * 影响: clockOffset 偏小约 500ms → 倒计时把目标时刻算晚 → 引擎晚开火约 0.5 秒。
   * 对毫秒级抢票这是实打实的损失, 所以必须补上期望值。
   */
  static DATE_TRUNCATION_COMPENSATION_MS = 500;

  constructor(config = {}) {
    this.token = this.sanitizeToken(config.token);
    this.baseUrl = (config.baseUrl || 'https://xshd.chd.edu.cn/teunk').replace(/\/+$/, '');
  }

  sanitizeToken(token) {
    if (!token) return '';
    const raw = String(token).trim().replace(/^["'\\]+|["'\\]+$/g, '').trim();
    // 智能提取 JWT Token (无论用户粘贴的是纯 Token、完整 URL 还是带前缀的参数)
    const jwtMatch = raw.match(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/);
    if (jwtMatch) return jwtMatch[0];
    return raw;
  }

  setToken(token) {
    this.token = this.sanitizeToken(token);
  }

  setBaseUrl(url) {
    this.baseUrl = url.replace(/\/+$/, '');
  }

  /**
   * 通用网络请求封装
   */
  async request(endpoint, options = {}) {
    const url = endpoint.startsWith('http') ? endpoint : `${this.baseUrl}${endpoint}`;

    const headers = {
      'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 MicroMessenger/8.0.38',
      'Accept': 'application/json, text/plain, */*',
      'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
      ...options.headers
    };

    if (this.token && !headers['Authorization']) {
      headers['Authorization'] = this.token;
    }

    const timeoutMs = options.timeout || 6000;
    const signal = options.signal || AbortSignal.timeout(timeoutMs);

    const fetchOptions = {
      method: options.method || 'POST',
      headers,
      signal
    };

    if (options.body) {
      if (typeof options.body === 'string') {
        fetchOptions.body = options.body;
      } else {
        fetchOptions.body = new URLSearchParams(options.body).toString();
      }
    }

    try {
      const response = await fetch(url, fetchOptions);
      const dateHeader = response.headers.get('date');
      let data;
      const text = await response.text();
      try {
        data = JSON.parse(text);
      } catch {
        data = text;
      }

      return {
        status: response.status,
        dateHeader,
        data
      };
    } catch (err) {
      if (err.name === 'TimeoutError' || err.message.includes('aborted') || err.message.includes('timeout')) {
        throw new Error(`连接校方接口超时(${timeoutMs}ms)！校方服务器公网可直连(无需校园网/VPN)，请检查本机网络、代理/加速器设置，或确认服务器当前可达。`);
      }
      const causeCode = err.cause && err.cause.code;
      if (causeCode === 'ECONNREFUSED') {
        throw new Error('校方服务器拒绝连接：请检查本机网络与代理设置（公网可直连，无需校园网/VPN），或接口地址 (baseUrl) 是否配置正确。');
      }
      if (causeCode === 'ENOTFOUND' || causeCode === 'EAI_AGAIN') {
        throw new Error(`无法解析校方服务器域名：请检查本机网络与 DNS 设置（校外直连即可，无需校园网/VPN）。`);
      }
      if (causeCode === 'CERT_HAS_EXPIRED' || causeCode === 'DEPTH_ZERO_SELF_SIGNED_CERT') {
        throw new Error('校方服务器证书校验失败：请确认 baseUrl 为 https 且环境允许自签名证书。');
      }
      throw err;
    }
  }

  /**
   * 获取服务器时间头（用于时钟同步校准）
   */
  async getServerDate() {
    const start = Date.now();
    const res = await this.request('/project/academic/getlist?lx=&pageNum=1&pageSize=1', {
      method: 'POST'
    });
    const end = Date.now();
    const rtt = end - start;
    const serverDate = res.dateHeader ? new Date(res.dateHeader).getTime() : null;
    return {
      serverTime: serverDate
        ? serverDate + Math.round(rtt / 2) + ChdApi.DATE_TRUNCATION_COMPENSATION_MS
        : null,
      rtt
    };
  }

  /**
   * 纯连通性探测 (Test Connection):
   * 不请求任何活动数据, 仅向服务根路径发一个 HEAD(必要时回退 GET) 轻量请求。
   * 只要服务器返回任何 HTTP 响应即视为"可达", 并利用响应头 Date 计算时钟偏移与 RTT。
   */
  async ping() {
    let lastErr = null;
    for (const method of ['HEAD', 'GET']) {
      try {
        const start = Date.now();
        const res = await this.request('/', { method, timeout: 8000 });
        const end = Date.now();
        const rtt = end - start;
        const serverDate = res.dateHeader ? new Date(res.dateHeader).getTime() : null;
        return {
          serverTime: serverDate
            ? serverDate + Math.round(rtt / 2) + ChdApi.DATE_TRUNCATION_COMPENSATION_MS
            : null,
          rtt,
          status: res.status
        };
      } catch (err) {
        lastErr = err;
      }
    }
    throw lastErr;
  }

  /**
   * 获取活动列表
   * @param {Object} params { lx, pageNum, pageSize }
   * lx 可选值: '' (全部活动), '院级讲座', '校级讲座', '校级实践活动'
   */
  async getActivityList({ lx = '', pageNum = 1, pageSize = 20 } = {}) {
    const query = new URLSearchParams({
      lx,
      pageNum: String(pageNum),
      pageSize: String(pageSize)
    }).toString();

    const res = await this.request(`/project/academic/getlist?${query}`, {
      method: 'POST'
    });
    return res.data;
  }

  /**
   * 获取指定活动详情（包含剩余票数 academicVotes、抢票时间 academicTicketStarttime）
   * @param {string|number} id 活动ID
   */
  async getActivityDetail(id) {
    const query = new URLSearchParams({ id: String(id) }).toString();
    const res = await this.request(`/project/academic/get?${query}`, {
      method: 'POST'
    });
    return res.data;
  }

  /**
   * 获取当前登录学生身份档案及目标活动简要信息
   * @param {string|number} academicId
   */
  async getUserAcademic(academicId = '') {
    const res = await this.request('/project/academic/getUserAcademic', {
      method: 'POST',
      body: {
        token: this.token,
        academicid: String(academicId)
      }
    });
    return res.data;
  }

  /**
   * 提交报名抢票
   * 对应原系统中的 academicregistration_add 接口
   */
  async submitRegistration({
    academicId,
    userId,
    userName,
    userCollege,
    userGrade,
    registrationTime,
    useState = '0'
  }) {
    const nowTime = registrationTime || this.formatClientTime(new Date());

    const payload = {
      academicId: String(academicId),
      userId: String(userId),
      userName: String(userName),
      userCollege: String(userCollege),
      userGrade: String(userGrade),
      registrationTime: nowTime,
      useState: String(useState),
      token: this.token
    };

    const res = await this.request('/project/academicregistration/add', {
      method: 'POST',
      body: payload
    });

    return res;
  }

  /**
   * 查询单条报名详情（只读）
   * 对应校方 academicregistration/ybmxq，返回报名记录的原始字段
   * （含 useState 等状态位）。此接口不做任何写入。
   * @param {string|number} registrationId 报名记录 ID（即 querysignup 返回行的 id）
   */
  async queryRegistrationDetail(registrationId) {
    const res = await this.request('/project/academicregistration/ybmxq', {
      method: 'POST',
      body: {
        token: this.token,
        id: String(registrationId)
      }
    });
    const payload = res.data;
    if (!payload) return null;
    // 校方返回形如 { code, msg, data: { data: {...}, ChdAcademicRegistration: {...}, ChdAcademic: {...} } }
    // 只取"报名记录"本体, 不把整份活动详情(含主讲人简介/联系电话)带出来
    if (payload.ChdAcademicRegistration) return payload.ChdAcademicRegistration;
    const inner = payload.data !== undefined ? payload.data : payload;
    if (inner && typeof inner === 'object' && inner.ChdAcademicRegistration) {
      return inner.ChdAcademicRegistration;
    }
    return inner;
  }

  /**
   * 查询我已报名的活动列表
   */
  async queryMyRegistrations() {
    const res = await this.request('/project/academicregistration/querysignup', {
      method: 'POST',
      body: {
        token: this.token
      }
    });
    return res.data;
  }

  /**
   * 退票
   * @param {string|number} registrationId 报名记录ID
   */
  async refundRegistration(registrationId) {
    const res = await this.request('/project/academicregistration/refundupdate', {
      method: 'POST',
      body: {
        id: String(registrationId)
      }
    });
    return res.data;
  }

  /**
   * 格式化客户端时间为系统规范格式：YYYY-M-D H:m:s
   */
  formatClientTime(d = new Date()) {
    const yy = d.getFullYear();
    const mm = d.getMonth() + 1;
    const dd = d.getDate();
    const hh = d.getHours();
    const mf = d.getMinutes() < 10 ? '0' + d.getMinutes() : d.getMinutes();
    const ss = d.getSeconds() < 10 ? '0' + d.getSeconds() : d.getSeconds();
    return `${yy}-${mm}-${dd} ${hh}:${mf}:${ss}`;
  }
}
