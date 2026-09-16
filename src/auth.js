/**
 * 身份认证与学生档案解析模块
 */
export class AuthManager {
  constructor(api) {
    this.api = api;
    this.userProfile = null;
  }

  /**
   * 校验 Token 并拉取学生档案
   * @param {string} token 可选传入，未传则取 api 中的 token
   */
  async verifyAndFetchUser(token = null) {
    if (token) {
      this.api.setToken(token);
    }

    if (!this.api.token) {
      throw new Error('未配置 Token！请在 config.json 或通过菜单填入你的登录凭证。');
    }

    try {
      const res = await this.api.getUserAcademic('');
      if (res && res.code === 200 && res.data && res.data.user) {
        this.userProfile = res.data.user;
        return {
          valid: true,
          profile: this.userProfile
        };
      } else {
        return {
          valid: false,
          error: res.msg || 'Token 无效或已过期，请重新在微信中抓取。'
        };
      }
    } catch (err) {
      return {
        valid: false,
        error: `请求异常 (${err.message})。请检查校园内网/VPN连接状态或 Token 是否正确。`
      };
    }
  }

  getProfile() {
    return this.userProfile;
  }
}
