/**
 * 活动列表持久缓存与同步模块
 *
 * 设计目标 (校园网慢、带宽敏感):
 *   1. 长缓存落盘 (activity_cache.json), 重启系统后仍然有效;
 *   2. TTL 内打开系统 = 0 校园请求, 直接读本地缓存秒开;
 *   3. 全量拉取列表(每页一次轻量列表请求): 保证全校活动都能被分页/搜索看到,
 *      列表本身只有几十 KB, 流量关键点在于详情——实时余票只对"抢票时间未过"
 *      的活跃活动抓取详情(带 45 秒短缓存 + 并发限流), 历史活动零详情请求;
 *   4. 首次启动: 先同步第 1 页快速出首屏, 剩余页面后台静默补齐。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const CACHE_PATH = path.resolve(__dirname, '../activity_cache.json');

const PAGE_SIZE = 20;        // 校方列表每页条数
const MAX_PAGES = 60;        // 全量列表页数上限(60 页 = 1200 条, 远超全校活动量, 兜底保护)
const HISTORY_BUFFER_MS = 6 * 3600 * 1000; // 抢票时间距今 6 小时内仍视为"活跃"(仅决定是否抓详情)
const DETAIL_TTL_MS = 45 * 1000;           // 详情短缓存
const DETAIL_BATCH = 5;                    // 详情并发上限(校园网慢, 限流更稳)
const BOOTSTRAP_COOLDOWN_MS = 8000;        // 首帧同步失败后的重试冷却(防止持续锤击校方)

/**
 * 活动排序: 按抢票时间倒序, 无抢票时间的排最后, 同时间按 id 稳定排序。
 * 抽成公共函数是因为"只拉第一页"和"全量拉取"两条路径都要用同一种排序,
 * 两处各写一遍迟早会漂移。
 */
function sortRows(list) {
  return list.sort((a, b) => {
    const ta = parseTime(a.academicTicketStarttime);
    const tb = parseTime(b.academicTicketStarttime);
    if (isNaN(ta) && isNaN(tb)) return String(a.id).localeCompare(String(b.id));
    if (isNaN(ta)) return 1;
    if (isNaN(tb)) return -1;
    return (tb - ta) || String(a.id).localeCompare(String(b.id));
  });
}

/** 解析校方时间串 "YYYY-M-D H:m:s" 为本地毫秒 (与 sniper.js 保持一致) */
function parseTime(str) {
  if (!str) return NaN;
  const ms = new Date(String(str).replace(/-/g, '/')).getTime();
  return isNaN(ms) ? NaN : ms;
}

export class ActivityCache {
  constructor({ api, ttlMinutes = 120, liveVotes = true, onSynced = null }) {
    this.api = api;
    this.ttl = ttlMinutes * 60 * 1000;
    this.liveVotes = liveVotes;
    this.onSynced = onSynced;
    this.cache = null;          // { savedAt, total, partial, activities: [...] }
    this.syncPromise = null;    // 防止并发重复同步
    this.bootstrapPromise = null; // 防止并发重复首帧同步
    this.lastBootstrapAt = 0;   // 最近一次首帧同步时间(失败冷却用)
    this.lastError = null;      // 最近一次同步失败原因(无数据时上报前端)
    this.detailCache = new Map(); // activityId -> { t, data } 45 秒短缓存
    // 全量同步进度(供界面显示"正在获取全部活动 x/y 页")
    this.progress = { page: 0, pages: null, rows: 0 };
  }

  // ---------- 缓存存取 ----------

  load() {
    if (this.cache) return this.cache;
    try {
      if (fs.existsSync(CACHE_PATH)) {
        const raw = JSON.parse(fs.readFileSync(CACHE_PATH, 'utf-8'));
        if (raw && Array.isArray(raw.activities) && raw.savedAt) {
          this.cache = raw;
          return raw;
        }
      }
    } catch {
      // 缓存文件损坏则忽略, 重新同步
    }
    return null;
  }

  save() {
    if (!this.cache) return;
    try {
      fs.writeFileSync(CACHE_PATH, JSON.stringify(this.cache), 'utf-8');
    } catch (err) {
      console.error('⚠️ 活动缓存写入失败:', err.message);
    }
  }

  /** 缓存是否新鲜: 非"未同步完"且未超过 TTL */
  isFresh() {
    const c = this.cache;
    return !!(c && !c.partial && Date.now() - c.savedAt < this.ttl);
  }

  getView() {
    const c = this.cache;
    const view = {
      ok: true,
      rows: c ? c.activities : [],
      total: c ? c.total : 0,
      savedAt: c ? c.savedAt : null,
      syncing: !!this.syncing,
      // 未全量同步过(只拉了第一页)时如实告知, 供界面提示"可点【获取所有活动】补齐"
      partial: c ? !!c.partial : true,
      progress: { ...this.progress }
    };
    // 完全没有数据且最后同步失败时, 把原因带给前端展示
    if (view.rows.length === 0 && this.lastError && !this.syncing) {
      view.error = this.lastError;
    }
    return view;
  }

  getTotal() {
    return this.cache ? this.cache.total : 0;
  }

  getSavedAt() {
    return this.cache ? this.cache.savedAt : null;
  }

  /**
   * 丢弃"0 场活动"的空缓存（内存与磁盘）。
   * 场景: 新用户先启动大屏、后绑定 Token —— 首次同步因未授权失败,
   * 旧实现会把空结果当作同步成功写盘, 导致整个 TTL 内都显示"暂无活动"。
   */
  clearEmpty() {
    if (this.cache && Array.isArray(this.cache.activities) && this.cache.activities.length === 0) {
      this.cache = null;
      try {
        if (fs.existsSync(CACHE_PATH)) fs.rmSync(CACHE_PATH, { force: true });
      } catch {
        // 删不掉也无妨: 下次启动仍会因 list.length===0 被忽略
      }
    }
  }

  // ---------- 详情 (45 秒短缓存 + 并发限流) ----------

  async getDetail(id) {
    const key = String(id);
    const hit = this.detailCache.get(key);
    if (hit && Date.now() - hit.t < DETAIL_TTL_MS) return hit.data;
    return this.getDetailFresh(id);
  }

  /** 强制拉取最新详情并写入短缓存 (用于单场手动刷新) */
  async getDetailFresh(id) {
    const key = String(id);
    const detailRes = await this.api.getActivityDetail(key);
    const detail = (detailRes && detailRes.data) || detailRes;
    if (detail) this.detailCache.set(key, { t: Date.now(), data: detail });
    return detail;
  }

  /** 抢票成功后使该活动详情与余票失效, 下次同步/刷新重新获取 */
  invalidateDetail(id) {
    this.detailCache.delete(String(id));
    const c = this.cache;
    if (c && c.activities) {
      const row = c.activities.find(r => String(r.id) === String(id));
      if (row) row.remainingVotes = undefined;
    }
  }

  /** 用最新详情更新缓存行内余票 (不延长列表缓存 TTL) */
  updateRowFromDetail(id, detail) {
    if (detail && detail.academicVotes !== undefined && detail.academicVotes !== null) {
      const c = this.cache;
      if (c && c.activities) {
        const row = c.activities.find(r => String(r.id) === String(id));
        if (row) {
          row.remainingVotes = Number(detail.academicVotes);
          row.academicVotes = detail.academicVotes;
        }
      }
    }
  }

  // ---------- 同步 ----------

  /** 拉取一页列表（业务失败即抛错, 由调用方保留旧缓存并上报原因） */
  async fetchPage(pageNum) {
    const res = await this.api.getActivityList({ lx: '', pageNum, pageSize: PAGE_SIZE });

    // 业务码校验: 校方在"未绑定 Token"等情况下返回 HTTP 200 + {"code":401,"msg":"token为空！"}。
    // 若把它当作"0 场活动"写进缓存, 大屏会长期(整个 TTL)显示"暂无活动"且不再自动同步 ——
    // 新用户先开大屏、后绑 Token 时就会踩到, 故此处必须区分"失败"与"真的没有活动"。
    const code = res && res.code;
    if (code !== undefined && code !== null && Number(code) !== 200) {
      const msg = (res && res.msg) || '';
      if (Number(code) === 401 || /token/i.test(msg)) {
        throw new Error('尚未绑定登录 Token（或 Token 已失效），请先完成「第 1 步：获取 Token」再刷新活动列表。');
      }
      throw new Error(`校方列表接口返回业务错误: [code ${code}] ${msg || '无描述'}`);
    }

    const data = res && res.data ? res.data : res;
    const rows = (data && (data.rows || data.list)) || [];
    const total = data && data.total !== undefined ? Number(data.total) : rows.length;
    return { rows, total };
  }

  /**
   * 判定该活动是否仍属"活跃"（未过时、仍存在退票/捡漏/放票机会） —— 仅决定是否向校方抓取实时余票详情。
   * 判定准则（满足任一即为活跃）：
   *   1. 活动尚未结束（以 academicEndtime 或 academicStarttime 判定，并在结束后 6 小时内仍保持缓冲）；
   *   2. 抢票时间尚未结束或处于未来（以 academicTicketEndtime 或 academicTicketStarttime 判定）。
   * 对全校历史 450+ 场活动而言，任意时刻活跃活动仅 2~5 场，因此抓详情仅发极少数轻量请求，完全不增加服务器负担。
   */
  isActiveRow(row) {
    if (!row) return false;
    const now = Date.now();
    // 1. 活动尚未结束 (包括进行中、即将开展的讲座，支持退票捡漏动态刷新)
    const actTime = parseTime(row.academicEndtime || row.academicStarttime);
    if (!isNaN(actTime) && actTime >= now - HISTORY_BUFFER_MS) {
      return true;
    }
    // 2. 抢票时间尚未结束或处于未来
    const tEnd = parseTime(row.academicTicketEndtime || row.academicTicketStarttime);
    if (!isNaN(tEnd) && tEnd >= now - HISTORY_BUFFER_MS) {
      return true;
    }
    return false;
  }

  /** 有限并发地为活跃行抓取实时余票详情 */
  async enrichRows(rows) {
    if (!this.liveVotes || rows.length === 0) return;
    let cursor = 0;
    const totalVotesOf = row => Number(row.academicVotes) || 0;
    const worker = async () => {
      while (cursor < rows.length) {
        const idx = cursor++;
        const row = rows[idx];
        if (!row) continue;
        try {
          const detail = await this.getDetail(row.id);
          if (detail && detail.academicVotes !== undefined && detail.academicVotes !== null) {
            row.remainingVotes = Number(detail.academicVotes);
            row.academicVotes = detail.academicVotes;
            if (detail.academicYbm !== undefined) row.academicYbm = detail.academicYbm;
          } else {
            row.remainingVotes = totalVotesOf(row);
          }
        } catch {
          row.remainingVotes = totalVotesOf(row);
        }
      }
    };
    await Promise.all(rows.slice(0, Math.min(DETAIL_BATCH, rows.length)).map(worker));
  }

  /**
   * 只同步第一页 —— 与校方活动界面的行为一致(它同样只先给第一页)。
   *
   * 为什么单独做一个入口:
   *   全量同步要逐页拉 20+ 次列表请求 + 活跃行详情, 在慢速校园网下并不便宜;
   *   而绝大多数时候用户只想知道"有没有新活动放出来"。校方界面就是只给第一页,
   *   所以这里提供一个同样轻量的「更新」动作, 把"快速刷新"和"拉全校"彻底分开,
   *   由用户自己决定要不要付全量的代价(界面上是另一个【获取所有活动】按钮)。
   *
   * 合并策略: 第一页的行覆盖同 id 的旧行, 其余历史活动原样保留 ——
   * 这样"快速刷新"不会把本地已有的 450+ 场历史活动冲掉, 本地分页/搜索照旧可用。
   * 不触发后台全量同步, 不改变 partial 标记(没全量同步过就仍然是 partial)。
   */
  async refreshFirstPage() {
    if (this.syncPromise) return this.syncPromise;   // 正在全量同步时不要并发插队
    this.syncing = true;
    try {
      this.progress = { page: 1, pages: 1, rows: 0 };
      const { rows, total } = await this.fetchPage(1);
      if (rows && rows.length > 0) {
        for (const row of rows) row.totalVotes = Number(row.academicVotes) || 0;
        // 只为活跃行抓实时余票(第一页里通常只有几场是活跃的)
        await this.enrichRows(rows.filter(r => this.isActiveRow(r)));
        // 历史行(非活跃)与全量同步保持一致: 余票定格为 0, 由界面按状态显示"活动已结束"
        for (const row of rows) {
          if (!this.isActiveRow(row) && row.remainingVotes === undefined) {
            row.remainingVotes = 0;
          }
        }

        const prev = this.load();
        const byId = new Map();
        for (const oldRow of (prev && prev.activities) || []) byId.set(String(oldRow.id), oldRow);
        for (const row of rows) byId.set(String(row.id), row);   // 第一页覆盖同 id
        const merged = sortRows([...byId.values()]);

        this.cache = {
          savedAt: Date.now(),
          total: total || (prev ? prev.total : merged.length),
          // 从未全量同步过则仍标 partial, 界面可据此提示"建议点【获取所有活动】"
          partial: prev ? !!prev.partial : true,
          activities: merged
        };
        this.lastError = null;
        this.save();
      }
    } catch (err) {
      // 失败保留旧缓存, 只记录原因(由 getView 带给界面)
      this.lastError = err.message;
      console.error('⚠️ 第一页刷新失败(保留旧缓存):', err.message);
    } finally {
      this.syncing = false;
      this.progress = { page: 0, pages: null, rows: 0 };
    }
    if (this.onSynced) {
      try { this.onSynced(); } catch {}
    }
    return this.getView();
  }

  /** 全量同步: 逐页拉取全校列表直到最后一页(或拉满服务器声明总数), 封顶 MAX_PAGES 页 */
  async sync() {
    if (this.syncPromise) return this.syncPromise;
    this.syncPromise = this._doSync().finally(() => { this.syncPromise = null; });
    return this.syncPromise;
  }

  async _doSync() {
    this.syncing = true;
    const all = [];
    const seen = new Set();
    let total = 0;
    try {
      // 全量拉取列表(每页轻量列表请求): 保证全校活动都能被分页/搜索看到。
      // 流量关键点在于详情: 实时余票只对"抢票未过"的活跃行抓取, 历史行零详情请求。
      let pageTotal = 0;
      for (let page = 1; page <= MAX_PAGES; page++) {
        this.progress = { page, pages: null, rows: all.length };
        const { rows, total: t } = await this.fetchPage(page);
        // 服务器声明了总数就能算出总页数, 供界面显示进度
        if (t) this.progress.pages = Math.min(MAX_PAGES, Math.ceil(t / PAGE_SIZE));
        if (t) pageTotal = t;
        if (!rows || rows.length === 0) break;
        total = pageTotal || total;

        let newIds = 0;
        for (const row of rows) {
          const id = String(row.id);
          if (!seen.has(id)) {
            seen.add(id);
            newIds++;
            row.totalVotes = Number(row.academicVotes) || 0;
            all.push(row);
          }
        }
        // 最后一页(行数不足整页) → 结束
        if (rows.length < PAGE_SIZE) break;
        // 服务器重复返回同一批数据(分页异常) → 结束, 防止死循环
        if (newIds === 0) break;
        // 已拉满服务器声明的总数
        if (pageTotal && seen.size >= pageTotal) break;
      }

      // 仅对活跃行抓取实时余票详情; 历史行标记为已抢完(零请求)
      const activeRows = all.filter(r => this.isActiveRow(r));
      await this.enrichRows(activeRows);
      for (const row of all) {
        if (!this.isActiveRow(row) && row.remainingVotes === undefined) {
          row.remainingVotes = 0;
        }
      }

      // 网络中断等情况下, 用旧缓存补齐本次未能拉取的历史行
      const prev = this.load();
      if (prev && Array.isArray(prev.activities)) {
        for (const oldRow of prev.activities) {
          const id = String(oldRow.id);
          if (!seen.has(id)) {
            seen.add(id);
            if (oldRow.remainingVotes === undefined) oldRow.remainingVotes = 0;
            all.push(oldRow);
          }
        }
      }

      // 按抢票时间倒序稳定排序 (无抢票时间的排最后)
      sortRows(all);

      this.cache = { savedAt: Date.now(), total, partial: false, activities: all };
      this.lastError = null;
      this.save();
    } catch (err) {
      this.lastError = err.message;
      console.error('⚠️ 活动缓存同步失败(保留旧缓存):', err.message);
    } finally {
      this.syncing = false;
    }
    if (this.onSynced) {
      try { this.onSynced(); } catch {}
    }
    return this.getView();
  }

  /**
   * 首次启动快速首屏: 仅拉第 1 页 + 活跃行详情, 写入"未同步完"的缓存,
   * 同时后台触发全量同步补齐剩余页面。
   */
  async bootstrap() {
    if (this.cache) return this.getView();
    try {
      this.lastBootstrapAt = Date.now();
      const { rows, total: pageTotal } = await this.fetchPage(1);
      if (rows && rows.length > 0) {
        for (const row of rows) {
          row.totalVotes = Number(row.academicVotes) || 0;
          if (!this.isActiveRow(row) && row.remainingVotes === undefined) row.remainingVotes = 0;
        }
        await this.enrichRows(rows.filter(r => this.isActiveRow(r)));
        // 用旧缓存补齐历史行(若有)
        const prev = this.load();
        const merged = rows.slice();
        if (prev && Array.isArray(prev.activities)) {
          const got = new Set(merged.map(r => String(r.id)));
          for (const oldRow of prev.activities) {
            if (!got.has(String(oldRow.id))) {
              if (oldRow.remainingVotes === undefined) oldRow.remainingVotes = 0;
              merged.push(oldRow);
              got.add(String(oldRow.id));
            }
          }
        }
        this.lastError = null;
        this.cache = {
          savedAt: Date.now(),
          total: pageTotal || (prev ? prev.total : rows.length),
          partial: true,   // 未同步完, 下次打开仍会触发后台同步
          activities: merged
        };
        this.save();
      }
    } catch (err) {
      this.lastError = err.message;
      console.error('⚠️ 活动缓存首帧同步失败:', err.message);
      // 首帧失败时不要留下"0 场活动 + 时间戳"的假缓存, 否则 TTL 内会一直显示"暂无活动"
      this.clearEmpty();
    }
    // 无论成功与否, 后台全量同步补齐
    this.sync();
    return this.getView();
  }

  /**
   * 对外统一入口
   * @param {boolean} force true=强制重新同步(仍先返回现有缓存, 后台同步)
   */
  async serve(force = false) {
    const existed = !!this.cache || !!this.load();
    // 空缓存视为"没有缓存": 让后续请求有机会重新同步(否则要等整个 TTL 过去)
    this.clearEmpty();
    if (force) {
      // 强制刷新: 立即返回当前缓存, 后台同步
      this.sync();
    } else if (!existed || !this.cache) {
      // 首次(无任何缓存, 或缓存被判定为空): 等待首帧就绪或失败降级完成
      // (ensureBootstrap 内部有 8 秒失败冷却与并发去重, 不会反复锤击校方)
      await this.ensureBootstrap();
    } else if (!this.isFresh() || this.cache.partial) {
      // 缓存过期或未同步完: 先返回现有缓存, 后台同步
      this.sync();
    }
    return this.getView();
  }

  /**
   * 首帧同步去重 + 失败冷却:
   * 同一时刻只有一个 bootstrap 在跑; 失败后 8 秒内不再重复联网,
   * 避免"校方不可达"时每次刷新都重新锤击校方且 syncing 恒为 true。
   */
  async ensureBootstrap() {
    if (this.cache) return;
    if (this.bootstrapPromise) {
      await this.bootstrapPromise.catch(() => {});
      return;
    }
    // 失败冷却: 最近一次首帧失败且未过冷却期 → 直接返回当前视图
    if (this.lastError && Date.now() - this.lastBootstrapAt < BOOTSTRAP_COOLDOWN_MS) {
      return;
    }
    this.bootstrapPromise = this.bootstrap().finally(() => { this.bootstrapPromise = null; });
    await this.bootstrapPromise;
  }
}