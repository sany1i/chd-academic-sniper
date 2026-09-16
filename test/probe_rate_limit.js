import { ChdApi } from '../src/api.js';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const CONFIG_PATH = path.resolve(__dirname, '../config.json');

const config = JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf-8'));
const api = new ChdApi(config);

async function probe() {
  console.log('======================================================');
  console.log('🔍 长安大学活动系统 [并发 / 速率限制] 探测工具');
  console.log(`📡 目标基地址: ${config.baseUrl}`);
  console.log('======================================================\n');

  // 测试梯度：每轮发送的并发请求数
  const tiers = [1, 2, 4, 6, 8, 10, 15, 20];

  for (const concurrency of tiers) {
    process.stdout.write(`⚡ 正在测试梯度: ${concurrency} 并发请求... `);
    const start = Date.now();

    const tasks = Array.from({ length: concurrency }).map(async (_, idx) => {
      try {
        const res = await api.request('/project/academic/getlist?lx=&pageNum=1&pageSize=1', {
          method: 'POST'
        });
        return { ok: true, status: res.status, code: res.data ? res.data.code : res.status };
      } catch (err) {
        return { ok: false, error: err.message };
      }
    });

    const results = await Promise.all(tasks);
    const cost = Date.now() - start;

    const successCount = results.filter(r => r.ok && (r.status === 200 || r.code === 200)).length;
    const rateLimitedCount = results.filter(r => r.status === 429 || r.status === 503).length;
    const errorCount = results.length - successCount - rateLimitedCount;

    console.log(`耗时 ${cost}ms`);
    console.log(`   └─ 成功: ${successCount} | 限流(429/503): ${rateLimitedCount} | 错误/超时: ${errorCount}`);

    if (rateLimitedCount > 0) {
      console.log(`\n🚨 警报: 在并发为 ${concurrency} 时已触发系统流控拦截 (HTTP 429/503)！`);
      console.log(`💡 结论: 建议实际抢票时并发数设置在 ${Math.max(1, concurrency - 2)} 以内。`);
      return;
    }

    if (errorCount > concurrency / 2) {
      console.log(`\n⚠️ 提示: 并发达到 ${concurrency} 时服务器开始出现较多超时或连接异常，建议降低并发。`);
      return;
    }

    // 梯度间平歇 1 秒，防止前一轮影响后一轮
    await new Promise(r => setTimeout(r, 1000));
  }

  console.log('\n🎉 测试完成！在最高 20 并发梯度下系统均未直接触发 503/429 封禁。');
  console.log('💡 综合建议：为了兼顾抢票速度和系统稳定性，日常抢票并发保持在 2~3 最佳。');
}

probe().catch(err => console.error('探测执行异常:', err));
