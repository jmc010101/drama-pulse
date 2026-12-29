# 提现与邮箱验证埋点

美国收款方式统一使用 `payment_method=tremendous`。巴西为 `pix`；印尼已绑定钱包为 `dana`、`ovo` 或 `shopeepay`，尚未绑定时为 `indonesia_wallet`。

`withdraw_submit`、`withdraw_confirm`、`withdraw_result` 包含 `payment_method`。`withdraw_result` 的成功表示应用提交流程完成，并不等于收款最终到账；通过 `is_real_payout` 区分调用出款接口与本地审核。

`withdraw_result` 新增布尔属性 `cap_hit`：本次满足真实出款地区、档位及广告收益条件，但提交前该档当日真实接口成功受理次数已达到当前用户日龄对应的上限、因此转为本地审核时为 `true`，其余为 `false`。成功和失败结果均携带提交时的判断值；上限为 N 时，第 N 次真实出款仍为 `false`，后续因上限转为本地审核才为 `true`。终身次数上限沿用提交门槛拦截，不额外产生 `withdraw_result`。

## 提现档位曝光

新增事件 `withdraw_tier_view`，进入提现页后，等待档位配置、签到、抽奖、余额、广告收益和提现记录首轮就绪再上报一次。在线配置读取失败时使用当前缓存/默认档位继续上报；页面重组、切换选中档位、余额变化及提现完成不重复上报，离开后重新进入会重新上报。

| 属性 | 类型 | 口径 |
| --- | --- | --- |
| visible_amount | 字符串数组 | 本次页面实际展示的前 6 档，经过地区、签到、抽奖和互斥过滤，顺序与两行网格一致；使用当前地区本币金额，优先采用页面地区固定价，无固定价时按页面汇率换算；直接复用页面档位金额文案，包含货币符号、地区数字格式及普通档位的 K/M 缩写（如 `"R$ 0,50"`、`"$1"`、`"Rp1.000"`） |
| balance | 数值 | 进入页面时首次读取的余额，按页面汇率换算为当前地区本币，以 Double 上报（如 `64.25`、`12.34`）；保留换算精度，不包含货币符号、分组符或页面显示取整 |
| ad_revenue_balance | 数值 | 进入页面时首次读取的广告收益余额，USD；无收益记录为 0 |
| today_used_count | 数值 | 进入页面所在本地自然日，所有档位真实接口成功受理的累计次数；serverRecordNo 非空即计入，包含旧档/已移除档及无 tierId 的旧记录；不计本地提现和接口直接失败。后续订单查询失败不回退已受理次数 |

数数链路的 `visible_amount` 保留 JSON 字符串数组；Firebase Analytics 沿用现有通用转换器的字符串兼容表示。统一入口继续附带 `app_language`、`app_market`、`display_currency`；本事件的 `amount_currency` 为当前地区币种（如 BRL / USD / IDR），对应档位和余额，`ad_revenue_currency=USD` 单独标识广告收益币种。本次不修改 `withdraw_submit.gate_result` 或提现分支。

## 邮箱验证流程

事件名：`payment_email_verification`。公共属性为 `payment_method`、`action`、`result`、`stage`；失败时附加 `error_code`。

| action | result | 触发时机 |
| --- | --- | --- |
| show | shown | 打开未绑定邮箱弹框，每次打开仅一次 |
| send | start / success / fail / cancelled | 首次发送及失败后的再次尝试 |
| resend | start / success / fail / cancelled | 首次成功发送后再次发送 |
| verify | start / success / fail / cancelled | 校验验证码 |
| cancel | cancelled | 验证成功前关闭弹框、返回或离开页面，仅一次 |

`stage=email` 表示当前邮箱尚未成功发送验证码，`stage=code` 表示当前邮箱已发送验证码。属性记录事件发生时的状态，所以发送成功后为 `code`。输入变更邮箱会回到 `email`。发送次数分类在当前弹框生命周期内计算，变更邮箱不重置。

`start` 仅在通过本地校验、实际发起请求时上报。冷却、格式不合法、过期或重复点击被阻止时不产生请求埋点。`cancelled` 表示请求协程取消，不算接口失败；可能同时存在弹框取消事件。

错误码为 `payout_result_<服务端结果码>`、`http_<HTTP状态码>`、`service_error`、`network_error`、`invalid_response` 或 `unexpected_error`。不上传邮箱、验证码、服务端 Message 或异常文本。埋点异常不会中断验证流程。

验证成功后继续上报原有 `pix_account_bind`，其中 `payment_method=tremendous`；该历史事件名保留供现有看板使用。重新打开已验证邮箱的详情不计入绑定流程曝光；点击「修改邮箱」后复用首次添加的验证码流程并上报曝光，验证成功后更新持久化账号，绑定事件按编辑上报。取消或验证失败时保留原账号。

所有事件经统一入口增加 `app_language`、`app_market` 和 `display_currency`。新版 `app_market` 优先按用户手动选择的 App 语言切换业务地区，未手动选择时按设备系统国家映射：美国 `us`、巴西 `br`、印尼 `id`，表格内普通国家使用小写国家码（如 `gb`、`mx`），未命中为 `default`；`app_language` 仍记录界面语言。旧版本按 App 语言映射，跨版本分析应区分版本，不要用语言过滤新版美国用户。除上述 `withdraw_tier_view` 的档位和余额使用本币外，既有事件的金额字段保持 USD 结算口径，美国两档为 1 / 3。
