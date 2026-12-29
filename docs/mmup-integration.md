# MMUp 1.1.0

依赖：`com.ads.mmup:com.earn.reelperks.drama.credit.dailyrewards_1.1.0:1.0.0`。
Maven 仓库使用 `https://maven.app-plat.com/repository/maven-public`，需要用户名和密码认证。Kotlin DSL 配置见根目录的 [settings.gradle.kts](../settings.gradle.kts)，位于 `dependencyResolutionManagement.repositories` 的 `maven { ... }` 块中，通过 `credentials { ... }` 配置认证。
Maven AAR 与提供的本地文件 SHA-256 一致：`d8229de1b8659849fe78ef0d9454f2231f3ab94efd86783d311a1426f795b941`。
接口映射保存在 [mapping](mmup/mapping-1.1.0-1.0.0.json)。当前 SDK 绑定原应用的包名，DramaPluse 的 dev/prod 均不会通过 SDK 包名校验。启用前需更换为目标包对应的依赖和接口映射。

## 已接入

- `Application.super.onCreate()` 后在所有进程启动初始化流程，使用 Firebase 已激活缓存；缓存异步加载和主进程首次远程参数激活后再次核对。
- 缺失、关闭、不完整的配置不调用 SDK。首次安装无缓存时，远程参数激活后再初始化，不阻塞启动等待网络。
- 初始化：`zbf.nhqks(context, application, edgeUrl, eventUrl, appId)`。
- 使用现有 ChannelUserController 买量状态及变化监听，初始化成功且确认 PAID 后调用一次 `zbf.drhy(context, application)`（文档的 unInit 买量入口）。
- 曝光收益：`zbf.tmoo(JSONObject)`；点击：`zbf.sgjj(JSONObject)`。
- revenue 使用 BigDecimal.valueOf，不重复除以 1000；adType 转换为标准大小写；extra_info 为 Adjust 完整归因信息的 JSON 字符串。
- SDK 调用异常独立处理，保留现有提现上报与收益账本。
- Maven 已声明 gRPC、protobuf、广告 ID 等传递依赖；AAR 自带 SDK 和依赖的 consumer keep 规则。
- 按用户要求不接 2.x 展示相关接口，不启用测试模式。

## 配置与限制

Firebase Remote Config 字符串参数 `MMUPConfig`：

```json
{"enable":"1","app_id":"生产 app_id","edge_url":"生产 edge 域名","event_url":"生产 event 域名"}
```

默认关闭，不硬编码文档的 QA 地址。初始化后更换 app_id 或服务地址，本进程停止投递，重启后使用新值。关闭参数停止宿主继续调用 SDK；1.1.0 文档未提供运行中的 SDK 销毁接口。

AAR 仅含 arm64-v8a/armeabi-v7a，不支持 x86 模拟器。ARM 模拟器启动不替代有效配置下的真实广告、买量归因和服务端收数联调。
SDK Manifest 合并 BLUETOOTH、READ_PHONE_STATE、网络/Wi-Fi 状态权限；宿主未新增运行时权限请求。

参考文档：https://pic6ktmsyi.feishu.cn/wiki/M3WkwxFHtiRphOku3gqcVc3Un2g
参考提交：TranslateGo `76c9ee3d`。

本次验证：Maven 解析成功，4 项回调单测通过，devDebug/devRelease 构建通过，ARM64 模拟器进入 MainActivity。运行日志显示 Firebase 尚无 MMUPConfig，因此本次未实际初始化 MMUp 或发送其广告事件。Release R8 对 SDK 加固字节码 stack map、gRPC 可选 OkHttp2/JNDI 类给出警告；构建成功不代表启用 SDK 后的链路已经联调成功。
