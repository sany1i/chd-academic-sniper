import http from 'node:http';

const PORT = 3099;

// 模拟放票时间为服务启动后 3 秒
const launchTime = Date.now();
const releaseTimeMs = launchTime + 3000;
const releaseTimeStr = new Date(releaseTimeMs).toISOString().replace('T', ' ').slice(0, 19);

let remainingTickets = 5;

const server = http.createServer((req, res) => {
  res.setHeader('Content-Type', 'application/json;charset=UTF-8');
  res.setHeader('Date', new Date().toUTCString());

  let body = '';
  req.on('data', chunk => { body += chunk; });
  req.on('end', () => {
    const url = new URL(req.url, `http://localhost:${PORT}`);
    const pathname = url.pathname;

    // 1. 获取活动列表
    if (pathname === '/project/academic/getlist') {
      res.end(JSON.stringify({
        code: 200,
        msg: '操作成功',
        data: {
          total: 1,
          rows: [
            {
              id: '8888',
              academicName: '【模拟测试】长大智能网联汽车前沿讲座',
              academicAddress: '北区师生服务大厅一楼报告厅',
              academicTicketStarttime: releaseTimeStr,
              academicStarttime: '2026-09-09 19:00:00',
              academicType: '校级讲座',
              academicVotes: remainingTickets
            }
          ]
        }
      }));
      return;
    }

    // 2. 获取指定活动详情
    if (pathname === '/project/academic/get') {
      res.end(JSON.stringify({
        code: 200,
        msg: '操作成功',
        data: {
          id: '8888',
          academicName: '【模拟测试】长大智能网联汽车前沿讲座',
          academicAddress: '北区师生服务大厅一楼报告厅',
          academicTicketStarttime: releaseTimeStr,
          academicStarttime: '2026-09-09 19:00:00',
          academicType: '校级讲座',
          academicVotes: remainingTickets,
          academicLecturer: '李教授',
          academicOrganizer: '汽车学院',
          academicIntroduce: '面向未来的智慧交通与车路协同体系建设研讨。'
        }
      }));
      return;
    }

    // 3. 获取用户学生档案
    if (pathname === '/project/academic/getUserAcademic') {
      res.end(JSON.stringify({
        code: 200,
        msg: '操作成功',
        data: {
          user: {
            id: '10086',
            xh: '2023901234',
            xm: '测试同学',
            szxy: '信息工程学院',
            sznj: '2023级'
          },
          academic: {
            academicName: '【模拟测试】长大智能网联汽车前沿讲座',
            academicStarttime: '2026-09-09 19:00:00'
          }
        }
      }));
      return;
    }

    // 4. 提交报名抢票
    if (pathname === '/project/academicregistration/add') {
      const now = Date.now();
      if (now < releaseTimeMs) {
        res.end(JSON.stringify({
          code: 500,
          msg: '尚未到抢票时间!'
        }));
        return;
      }

      if (remainingTickets <= 0) {
        res.end(JSON.stringify({
          code: 500,
          msg: '抱歉，名额已满！'
        }));
        return;
      }

      remainingTickets--;
      res.end(JSON.stringify({
        code: 200,
        msg: '报名成功'
      }));
      return;
    }

    // 5. 查询已报名活动
    if (pathname === '/project/academicregistration/querysignup') {
      res.end(JSON.stringify({
        code: 200,
        msg: '操作成功',
        data: {
          rows: [
            {
              id: '8888',
              academicName: '【模拟测试】长大智能网联汽车前沿讲座',
              academicStarttime: '2026-09-09 19:00:00',
              academicAddress: '北区师生服务大厅一楼报告厅',
              ticketGrabbingState: '报名成功'
            }
          ]
        }
      }));
      return;
    }

    res.statusCode = 404;
    res.end(JSON.stringify({ code: 404, msg: 'Not Found' }));
  });
});

server.listen(PORT, () => {
  console.log(`📡 Mock 测试服务器已启动在 http://localhost:${PORT}`);
  console.log(`⏰ 模拟放票时间: ${releaseTimeStr} (将在 3 秒后放票)`);
});
