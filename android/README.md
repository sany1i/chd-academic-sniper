# 学术活动抢票助手 · Android 版

> ## 📦 我要装到手机上，APK 在哪？
>
> ```
> D:\Projects\Project_6\dist\android\CHD_Academic_Sniper_Android_v1.1.4_release.apk
> ```
>
> 用 `release` 那个（10.4MB）。传到手机点击安装即可（需在设置里允许「未知来源」）。
>
> `debug` 那个是同一个应用的调试版（包名带 `.debug`，可与正式版共存），平时用不着。
>
> **两个位置的关系**：`android\app\build\outputs\apk\` 是 Gradle 的标准输出，
> 但那个目录有 300MB 构建产物、时常被清理；`dist\android\` 是**稳定的成品导出位置**，
> 每次跑 `build.ps1` 都会自动刷新它，所以认准 `dist\android\` 就不会找不到。

这是桌面版（`D:\Projects\Project_6` 根目录的 Node.js + Web 版本）的 **Android 原生 Kotlin 重写**。

## 为什么是重写而不是"打包"

桌面版是「Node HTTP 服务 + 网页」架构，其中运行时是 Windows 的 `node.exe`（92MB），
安卓根本跑不了。所以只能换运行时；而 iOS 完全不支持 Node，安卓也只能靠维护停滞的
nodejs-mobile。既然目标是只跑安卓、且后续不再频繁更新，**原生重写**是唯一能同时保住
体验与后台能力的路径（双代码库的维护代价在这个前提下可以接受）。

## 校园登录取凭证（推荐方式）

不用再从微信复制链接粘贴 —— 应用内直接走**学校统一身份认证**，与「长大课表」App 是同一条路。

### 为什么这条路走得通（已实测）

```
GET https://xshd.chd.edu.cn/teunk/index/login
  → 302  Location: http://ids.chd.edu.cn/authserver/login?service=https%3A%2F%2Fxshd.chd.edu.cn%2Fteunk%2Findex%2Flogin
```

**活动系统本身就是一个注册过的统一认证（Apereo CAS）服务**，而且微信 UA 与 PC UA 都会跳统一认证，
并不强制走微信。登录链路：

1. WebView 打开 `/teunk/index/login` → 自动跳到统一身份认证平台
2. 应用**自动填入学号**（记住上次的，密码绝不代填也不保存），用户输密码；如出现滑块则拖动
3. CAS 带 ticket 回调 `/teunk/index/login`
4. 该页面把 JWT 写入 `localStorage.token_info`
   （活动系统前端 bundle 里确认：先读 `localStorage.token_info`，再兜底读 URL 的 `?token=`，
   最后作为 `Authorization` 头发出 —— 与桌面版 `cdp_login.js` 扒的是同一个东西）
5. 应用注入脚本取出 JWT → 写入配置 → 自动校验并拉取档案

### 实现要点

- **注入脚本会轮询约 9 秒**：`/teunk/index/login` 是 Vue SPA，Token 是在前端 JS 跑起来之后
  才写进 localStorage 的，`onPageFinished` 那一刻往往还没有，固定延时一次容易漏。
- **只对 `ids.chd.edu.cn` 放开明文 HTTP**：登录入口会 302 到 `http://ids.chd.edu.cn/...`
  （随后才 301 升到 https），Android 9+ 默认禁明文，不放开会导致认证页加载失败。
  这里用 `network_security_config.xml` 精确放行单个域名，**不用全局 `usesCleartextTraffic`**，
  其余流量仍强制 HTTPS。
- **不保存密码**：只记住学号，用于下次自动填写。多打一次密码的成本，
  远小于把学校账号密码长期留在手机上的风险。

> 登录入口与 CAS 跳转、以及活动系统前端读 Token 的代码路径，都是实测/读 bundle 确认的；
> **完整的「输密码 → 回调 → 拿到 Token」闭环未在真机验证过**（我这边没有可用凭据，也不应该用别人的密码）。
> 万一学校改了登录流程，备选的「粘贴微信链接」路径仍然可用。

## 与桌面版的功能对齐

| 能力 | 状态 |
| :--- | :--- |
| Token 导入（**校园统一认证登录** / 粘贴 / 剪贴板 / 微信分享 intent） | 已实现 |
| 时钟对齐（多次采样取最小 RTT，运行期冻结偏移） | 已实现，语义逐条对齐 |
| 活动大厅（本地持久缓存 / 搜索 / 四维筛选 / 分页） | 已实现 |
| **筛选面板随列表滚动**（小屏也能看全全部筛选条件） | 已实现 |
| 活动刷新：**「更新」只拉第一页** / **「获取所有活动」全量拉取** | 已实现（与桌面版一致） |
| 余票展示：**状态标签 + 「余票 / 总票」数字**（与桌面版同构，未探测不谎报） | 已实现 |
| 学分认定分类（学术学分 vs 科创实践学分） | 已实现，判定顺序与桌面版一致 |
| 校区归类（含"线上优先判定"与"本部即北院"修正） | 已实现 |
| 抢票引擎（倒计时 / 自旋锁 / 重试预算 / 结果语义） | 已实现，29 项回归测试覆盖 |
| 抢票窗口合规闸门（启动校验 + 每轮校验 + 服务端拦截，判定抽成纯函数 `GrabGate`） | 已实现 |
| **测试开关：允许对已截止活动挂机**（默认关闭） | 已实现 |
| 时钟精度：Date 头秒截断 +500ms 补偿、多样本均值（σ 259ms→18ms） | 已实现 |
| **手动时钟校准入口**（控制台「📡 校准」，走多样本同步） | 已实现 |
| 挂机队列 / 立即抢票 / **任务卡「⚡ 立即测试单发」** / 查余票 | 已实现 |
| 我的票夹（简洁卡片 + 「详情」弹窗，字段与桌面版【检票状态】同为 10 项） | 已实现（判定抽成纯函数 `TicketRows`） |
| 学籍档案 + 五维统计 + 复制摘要 | 已实现 |
| 前台服务保活 + 抢票时屏幕常亮 | 已实现（可开关） |
| Webhook 推送 + 本地通知 | 已实现 |
| 应用内自动更新 | **未实现**（桌面版该功能已按要求默认隐藏） |

## 界面适配（重点）

针对手机 / 横屏 / 平板 / 大字体 / 深色模式分别做了处理：

- **断点**：`< 600dp` 底部导航 + 单列；`600~839dp` 侧边导航 + 双列；`>= 840dp` 侧边导航 + 三列
- **宽度取自实际可用宽度**（`BoxWithConstraints`）而非屏幕宽度 —— 分屏/小窗/折叠屏才准
- **中文长标签**：底部导航用短标签（"抢票"），侧边导航才用完整标签（"抢票控制台"），
  避免窄屏 + 大字体下标签换行或截断
- **筛选栏**用 `FlowRow` 自动折行：校区 7 项 + 状态 5 项 + 学分 3 项 + 时段 4 项，窄屏必然折行
- **字号一律 sp**，不写死 dp 高度，跟随系统「字体大小/显示大小」缩放
- **中文行高**在 Material3 默认基础上整体上调（约 1.5 倍字号），方块字不显拥挤
- **横屏（高度 < 480dp）** 抢票控制台改为左右分栏，避免日志区被挤成一条缝
- **平板限宽**：正文区最大宽度 720/960dp 并居中，不让单行文字长得无法阅读
- **Edge-to-edge + insets**：内容画到状态栏/手势条之下，导航栏与顶栏各自避让，挖孔屏不被遮挡
- **深色模式**：完整补齐（桌面版没有），并保留品牌蓝与学分语义色不被壁纸取色冲淡
- 已内置 4 组 `@Preview`：手机竖屏 / 手机横屏 / 平板 / 1.8 倍大字体

## 构建

工具链放在**独立目录** `D:\AndroidToolchain\`（不属于任何项目 —— 避免清理某个项目时连带毁掉构建能力）：

| 组件 | 位置 | 体积 |
| :--- | :--- | ---: |
| JDK 17.0.14 (Zulu) | `D:\AndroidToolchain\jdk17` | 308 MB |
| Android SDK（platform 34 / build-tools 34.0.0 / platform-tools） | `D:\AndroidToolchain\android-sdk` | 342 MB |
| Gradle 8.9 | `D:\AndroidToolchain\gradle-8.9` | 144 MB |

**一键构建**（脚本会自动查找工具链，也支持用 `JAVA_HOME` / `ANDROID_HOME` / `GRADLE_HOME` 覆盖）：

```powershell
.\build.ps1                  # debug + release + 单元测试
.\build.ps1 -Task test       # 只跑回归测试
.\build.ps1 -Clean           # 先清理再构建
.\build.ps1 -Install         # 构建后用 adb 装到已连接的手机
```

也可以手工调用（等价）：

```powershell
$env:JAVA_HOME = 'D:\AndroidToolchain\jdk17'
& 'D:\AndroidToolchain\gradle-8.9\bin\gradle.bat' -p $PWD assembleDebug
& 'D:\AndroidToolchain\gradle-8.9\bin\gradle.bat' -p $PWD testDebugUnitTest
```

产物：`app\build\outputs\apk\debug\app-debug.apk` 与 `app\build\outputs\apk\release\app-release.apk`

安装：把 APK 传到手机，点击安装（需在设置里允许"未知来源"）。应用未上架任何商店 ——
商店不接受此类自动化工具，只能侧载。

> `app\build\` 会有 300MB 左右的构建产物（已 gitignore）。不需要时直接删掉即可，
> 下次构建会重新生成；成品 APK 另有导出（见下）。

## 技术选型

- **Compose + Material3**：自适应布局能力最强（这正是本次的重点要求）
- **Kotlin 2.0.21 + `org.jetbrains.kotlin.plugin.compose`**：Kotlin 2.0 起 Compose 编译器随 Kotlin 发布，
  彻底免掉"Kotlin 版本 ↔ Compose 编译器版本对不上"的老问题
- **零第三方运行时依赖**：网络用 `HttpURLConnection`，JSON 用平台内置 `org.json`，
  与桌面版"零 npm 依赖"的取向一致，也少一整类版本兼容风险
- **不用 DI 框架**：`AppContainer` 手工装配，单元测试可直接 new 出对象来跑
- **抢票状态挂在 Application**：Activity 反复重建也不会打断倒计时（桌面版靠独立 Node 进程达到同样效果）
- **不用 java.time**：minSdk 24 上需要 core library desugaring，而本项目只需解析与格式化，
  `SimpleDateFormat` + `ThreadLocal` 足够

## 已知限制（诚实说明）

1. **后台保活不是免死金牌**。国产 ROM（小米/华为/OPPO/vivo）的省电策略仍可能清理后台。
   最可靠的做法是**放票前后把应用保持在前台、屏幕常亮**；前台服务只是第二道保险。
2. **校方时间字段只精确到秒**（`yyyy-M-d H:m:s`），无法表达毫秒级窗口。
   这也正是引擎采用"约 5 秒重试预算"而不是单次精确开火的原因 —— 抖动会被预算吸收。
3. **没有自动更新**。商店不接受，只能手动安装新 APK。
4. `退票` 接口已移植到网络层但**未接入界面** —— 避免误触发出会真实改变报名状态的操作。
5. 未在真机上验证过。已完成的验证是：编译通过、29 项回归测试通过、APK 结构校验通过。
   真机需重点验证：4G/5G 下校方接口可达性与那个硬编码微信 UA 是否被区别对待。

## 目录结构

```
android/app/src/main/java/com/chd/academicsniper/
├── SniperApp.kt              Application, 持有全局容器
├── SniperService.kt          挂机前台服务(保活 + 常驻通知)
├── MainActivity.kt           edge-to-edge + 通知权限 + 微信分享导入 Token
├── TokenLoginActivity.kt     WebView 校园统一认证登录, 取出 JWT
├── core/                     业务核心(与桌面版 src/ 一一对应)
│   ├── AppContainer.kt       手工装配(不用 DI 框架, 便于单测)
│   ├── ChdApi.kt             网络层(含 ActivityApi 接口, 便于单测桩化)
│   ├── Models.kt             Activity / UserProfile(JSONObject 包装)
│   ├── ConfigStore.kt        配置(对应 config.json)
│   ├── AuthManager.kt        身份校验(对应 auth.js)
│   ├── TimeSynchronizer.kt   时钟对齐(对应 timeSync.js)
│   ├── SniperEngine.kt       抢票引擎(对应 sniper.js)
│   ├── SniperTask.kt         任务快照与事件
│   ├── SniperCoordinator.kt  任务表 + 合规闸门(对应 webServer 的 snipe 路由)
│   ├── GrabGate.kt           抢票窗口合规判定(纯函数, 有单测钉住语义)
│   ├── CardAction.kt         卡片按钮判定(纯函数, 有单测钉住分支顺序)
│   ├── ActivityCache.kt      活动缓存(对应 activityCache.js)
│   ├── RegistrationService.kt 票夹与检票(对应 my-tickets / ticket-status)
│   ├── Classification.kt     学分/校区/时段/状态(纯函数, 便于单测)
│   ├── ActivityExt.kt        Activity → 分类的桥接
│   ├── TimeUtil.kt           时间解析与格式化
│   └── Notifier.kt           通知 + Webhook(对应 notifier.js)
── ui/
    ├── App.kt                自适应导航壳(底部栏/侧边栏切换)
    ├── AppViewModel.kt       界面状态中枢
    ├── LoginBus.kt           登录结果在 Activity 与 ViewModel 间回传
    ├── adaptive/WindowSize.kt 断点、限宽、insets 工具
    ├── theme/                主题(浅色/深色/中文行高)
    ├── components/Common.kt  徽章、筛选芯片、信息行
    └── screens/              五个页面
android/app/src/test/java/com/chd/academicsniper/
└── EngineRegressionTest.kt   桌面版 66 项断言的 Kotlin 移植(29 个测试方法)
```