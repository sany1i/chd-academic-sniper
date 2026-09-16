/**
 * 抢票结果提醒与通知模块
 */
export class Notifier {
  constructor(webhookUrl = '') {
    this.webhookUrl = webhookUrl;
  }

  setWebhookUrl(url) {
    this.webhookUrl = url;
  }

  /**
   * 终端响铃提醒 (ASCII Bell)
   */
  beep(times = 3) {
    for (let i = 0; i < times; i++) {
      setTimeout(() => {
        process.stdout.write('\u0007');
      }, i * 300);
    }
  }

  /**
   * 发送 Webhook 消息通知
   */
  async send(title, content) {
    this.beep(3);

    if (!this.webhookUrl) return;

    try {
      const isPushPlus = this.webhookUrl.includes('pushplus.plus');
      const isDingTalk = this.webhookUrl.includes('oapi.dingtalk.com');
      const isWeCom = this.webhookUrl.includes('qyapi.weixin.qq.com');
      const isServerChan = this.webhookUrl.includes('sctapi.ftqq.com');

      let body;
      if (isPushPlus) {
        body = JSON.stringify({
          title,
          content,
          template: 'markdown'
        });
      } else if (isDingTalk) {
        body = JSON.stringify({
          msgtype: 'markdown',
          markdown: {
            title,
            text: `### ${title}\n\n${content}`
          }
        });
      } else if (isWeCom) {
        body = JSON.stringify({
          msgtype: 'markdown',
          markdown: {
            content: `### ${title}\n\n${content}`
          }
        });
      } else if (isServerChan) {
        body = JSON.stringify({
          title,
          desp: content
        });
      } else {
        body = JSON.stringify({ title, content });
      }

      await fetch(this.webhookUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body
      });
    } catch (err) {
      console.error('⚠️ Webhook 推送失败:', err.message);
    }
  }
}
