# Android Prayer Demo

入口：底部 `Function` → `Prayer Demo`。页面沿用 Compose + ViewModel，SDK 调用由 `PrayerDemoApi` 适配。

固定地点为 Casablanca, Morocco (MA)，WGS-84 纬度 33.58831、经度 -7.61138、海拔 27 米。无需搜索或申请定位权限。

1. 打开页面只调用 `getPrayerConfiguration` 回显保存的配置，不写默认值。
2. 选择自动模式，或手动选择计算方式、晡礼规则，再点击“保存配置”。设置通过 SDK 持久保存。
3. 点击“读取未来 7 天”，调用 `getPrayerTimes`。显示七天六项时间、实际规则、目标时区、每日数据来源和诊断信息；时间均为目标地点当地时间。
4. 连接手表后点击“下发给手表”。Demo 先调用 `getTable`，仅 `prayerOnline.isSupport` 为 true 时调用 `setPrayer(result.operate)`。不支持或缺少字段显示“该设备不支持祈祷功能”；读取功能表失败、未连接和下发失败分别提示。

配置修改后清除旧结果，保存后才能重新读取。读取不会自动下发；下发成功必须等设备回调。下发失败保留已读数据供重试。页面关闭会取消等待，迟到的功能表回调不会继续触发下发；已经发出的设备指令无法撤回。

运行包使用配套 `flutter_release:11.4` 与 `creek_aar_release:11.4`，已核实原生包包含三个新接口，Flutter 包包含内置城市数据库。此页面不开放在线时间表开关、时区或分钟修正输入。

验证命令：

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

`junit` 和 `kotlinx-coroutines-test` 仅为 `testImplementation`，用于验证配置回显、结果失效、设备能力判断、取消、超时等逻辑，不进入 APK。APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。

本次验证结果：7 项自动化测试通过，Debug APK 构建成功；已安装到连接的 Android 手机并实际打开页面，成功读取 Casablanca 七天数据，页面显示来源为服务器时间表。尚未向实际手表下发。
