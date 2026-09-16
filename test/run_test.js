import { spawn } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

async function runTest() {
  console.log('🚀 正在启动 Mock 服务器与全链路抢票测试...\n');

  // 1. 启动 mock server
  const mockProcess = spawn('node', [path.resolve(__dirname, 'mock_server.js')], {
    stdio: ['inherit', 'pipe', 'inherit']
  });

  mockProcess.stdout.on('data', data => {
    process.stdout.write(`[MockServer] ${data}`);
  });

  // 等待 mock server 就绪
  await new Promise(r => setTimeout(r, 600));

  // 2. 启动 sniper 抢票进程
  const sniperProcess = spawn('node', [
    path.resolve(__dirname, '../index.js'),
    '--id=8888',
    '--baseUrl=http://localhost:3099',
    '--token=test_token_123',
    '--advance=80'
  ], {
    stdio: 'inherit'
  });

  sniperProcess.on('exit', code => {
    console.log(`\n🏁 抢票进程退出，退出码: ${code}`);
    mockProcess.kill();
    process.exit(code);
  });
}

runTest();
